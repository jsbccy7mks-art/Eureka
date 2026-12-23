// Axon for Mac: playing video inside the Axon window (beta).
//
// Instead of starting the mpv program (which opens its own window), this loads libmpv into Axon
// itself. libmpv draws each picture with OpenGL into a view that sits UNDER the web page, and the web
// page is made see-through while it plays, so Axon's own controls, menus and subtitle choices are on
// top of the video. Everything the page asks for and everything it is told goes through the same lines
// as with the separate window (see player.rs), so the page doesn't care which one is playing.
//
// Only the standard library is used (the system's own functions are declared by hand), so this file can
// be checked and tested without Tauri: the build service starts it for real before publishing it.
//
// Sections: the C functions (libmpv, and the system's loader) / the picture's view (Cocoa) / the player.
#![allow(dead_code)]

use std::collections::VecDeque;
use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicPtr, AtomicU64, AtomicUsize, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::{Duration, Instant};

use crate::player::{build_command, fmt_num, json_str, Arg, Cb, Ev, Reader, WATCHED};

// ---------------------------------------------------------------- the system's loader

extern "C" {
    fn dlopen(path: *const c_char, flags: c_int) -> *mut c_void;
    fn dlsym(handle: *mut c_void, name: *const c_char) -> *mut c_void;
    fn dlerror() -> *const c_char;
    fn setlocale(category: c_int, locale: *const c_char) -> *const c_char;
    fn pthread_main_np() -> c_int;
}
const RTLD_LAZY: c_int = 1;
const RTLD_NOW: c_int = 2;
/// LC_NUMERIC on macOS.
const LC_NUMERIC: c_int = 4;

fn last_dl_error() -> String {
    let p = unsafe { dlerror() };
    if p.is_null() {
        "unknown error".to_string()
    } else {
        unsafe { CStr::from_ptr(p) }.to_string_lossy().to_string()
    }
}

fn cstr(s: &str) -> CString {
    CString::new(s.replace('\0', "")).unwrap_or_default()
}

fn text_of(p: *const c_char) -> String {
    if p.is_null() {
        String::new()
    } else {
        unsafe { CStr::from_ptr(p) }.to_string_lossy().to_string()
    }
}

// ---------------------------------------------------------------- libmpv

type FnCreate = unsafe extern "C" fn() -> *mut c_void;
type FnInit = unsafe extern "C" fn(*mut c_void) -> c_int;
type FnSetOpt = unsafe extern "C" fn(*mut c_void, *const c_char, *const c_char) -> c_int;
type FnCommand = unsafe extern "C" fn(*mut c_void, *const *const c_char) -> c_int;
type FnWait = unsafe extern "C" fn(*mut c_void, f64) -> *mut MpvEvent;
type FnWake = unsafe extern "C" fn(*mut c_void);
type FnDestroy = unsafe extern "C" fn(*mut c_void);
type FnObserve = unsafe extern "C" fn(*mut c_void, u64, *const c_char, c_int) -> c_int;
type FnLogLevel = unsafe extern "C" fn(*mut c_void, *const c_char) -> c_int;
type FnErr = unsafe extern "C" fn(c_int) -> *const c_char;
type FnVersion = unsafe extern "C" fn() -> std::ffi::c_ulong;
type FnRcCreate = unsafe extern "C" fn(*mut *mut c_void, *mut c_void, *mut Param) -> c_int;
type UpdateCb = unsafe extern "C" fn(*mut c_void);
type FnRcSetCb = unsafe extern "C" fn(*mut c_void, Option<UpdateCb>, *mut c_void);
type FnRcUpdate = unsafe extern "C" fn(*mut c_void) -> u64;
type FnRcRender = unsafe extern "C" fn(*mut c_void, *mut Param) -> c_int;
type FnRcSwap = unsafe extern "C" fn(*mut c_void);
type FnRcFree = unsafe extern "C" fn(*mut c_void);
type GetProc = unsafe extern "C" fn(*mut c_void, *const c_char) -> *mut c_void;

/// mpv_event
#[repr(C)]
struct MpvEvent {
    id: c_int,
    error: c_int,
    reply: u64,
    data: *mut c_void,
}
/// mpv_event_property
#[repr(C)]
struct EventProperty {
    name: *const c_char,
    format: c_int,
    data: *mut c_void,
}
/// The start of mpv_event_end_file
#[repr(C)]
struct EventEndFile {
    reason: c_int,
    error: c_int,
}
/// mpv_event_log_message
#[repr(C)]
struct EventLog {
    prefix: *const c_char,
    level: *const c_char,
    text: *const c_char,
    log_level: c_int,
}
/// mpv_node (the value is one of: a string, a flag, a whole number, a decimal, a list)
#[repr(C)]
pub struct Node {
    u: u64,
    format: c_int,
}
/// mpv_node_list
#[repr(C)]
struct NodeList {
    num: c_int,
    values: *const Node,
    keys: *const *const c_char,
}
/// mpv_render_param
#[repr(C)]
pub struct Param {
    kind: c_int,
    data: *mut c_void,
}
/// mpv_opengl_init_params
#[repr(C)]
struct GlInit {
    get_proc_address: GetProc,
    get_proc_address_ctx: *mut c_void,
}
/// mpv_opengl_fbo
#[repr(C)]
struct GlFbo {
    fbo: c_int,
    w: c_int,
    h: c_int,
    internal_format: c_int,
}

const EV_NONE: c_int = 0;
const EV_SHUTDOWN: c_int = 1;
const EV_LOG: c_int = 2;
const EV_END_FILE: c_int = 7;
const EV_FILE_LOADED: c_int = 8;
const EV_PROPERTY: c_int = 22;
const FMT_NODE: c_int = 6;
const NODE_STRING: c_int = 1;
const NODE_FLAG: c_int = 3;
const NODE_INT64: c_int = 4;
const NODE_DOUBLE: c_int = 5;
const NODE_ARRAY: c_int = 7;
const NODE_MAP: c_int = 8;
const RP_API_TYPE: c_int = 1;
const RP_GL_INIT: c_int = 2;
const RP_GL_FBO: c_int = 3;
const RP_FLIP_Y: c_int = 4;
const RENDER_UPDATE_FRAME: u64 = 1;

/// libmpv, loaded from a folder.
pub struct Lib {
    create: FnCreate,
    initialize: FnInit,
    set_option: FnSetOpt,
    command: FnCommand,
    wait_event: FnWait,
    wakeup: FnWake,
    terminate_destroy: FnDestroy,
    observe: FnObserve,
    request_log: FnLogLevel,
    error_string: FnErr,
    api_version: FnVersion,
    rc_create: FnRcCreate,
    rc_set_cb: FnRcSetCb,
    rc_update: FnRcUpdate,
    rc_render: FnRcRender,
    rc_swap: FnRcSwap,
    rc_free: FnRcFree,
}
unsafe impl Send for Lib {}
unsafe impl Sync for Lib {}

fn sym<T: Copy>(h: *mut c_void, name: &str) -> Result<T, String> {
    assert_eq!(std::mem::size_of::<T>(), std::mem::size_of::<*mut c_void>());
    let c = cstr(name);
    let p = unsafe { dlsym(h, c.as_ptr()) };
    if p.is_null() {
        return Err(format!("libmpv is missing {name}"));
    }
    Ok(unsafe { std::mem::transmute_copy::<*mut c_void, T>(&p) })
}

/// libmpv's file inside the folder it was unpacked to.
pub fn find_lib(dir: &Path) -> Option<PathBuf> {
    ["libmpv.2.dylib", "libmpv.dylib"].iter().map(|n| dir.join(n)).find(|p| p.exists())
}

impl Lib {
    pub fn open(dir: &Path) -> Result<Lib, String> {
        let path = find_lib(dir).ok_or("The in-window player isn't downloaded yet.")?;
        let c = cstr(&path.to_string_lossy());
        let h = unsafe { dlopen(c.as_ptr(), RTLD_NOW) };
        if h.is_null() {
            return Err(format!("Couldn't load the in-window player: {}", last_dl_error()));
        }
        Ok(Lib {
            create: sym(h, "mpv_create")?,
            initialize: sym(h, "mpv_initialize")?,
            set_option: sym(h, "mpv_set_option_string")?,
            command: sym(h, "mpv_command")?,
            wait_event: sym(h, "mpv_wait_event")?,
            wakeup: sym(h, "mpv_wakeup")?,
            terminate_destroy: sym(h, "mpv_terminate_destroy")?,
            observe: sym(h, "mpv_observe_property")?,
            request_log: sym(h, "mpv_request_log_messages")?,
            error_string: sym(h, "mpv_error_string")?,
            api_version: sym(h, "mpv_client_api_version")?,
            rc_create: sym(h, "mpv_render_context_create")?,
            rc_set_cb: sym(h, "mpv_render_context_set_update_callback")?,
            rc_update: sym(h, "mpv_render_context_update")?,
            rc_render: sym(h, "mpv_render_context_render")?,
            rc_swap: sym(h, "mpv_render_context_report_swap")?,
            rc_free: sym(h, "mpv_render_context_free")?,
        })
    }

    pub fn version(&self) -> String {
        let v = unsafe { (self.api_version)() } as u64;
        format!("{}.{}", v >> 16, v & 0xffff)
    }

    fn err(&self, code: c_int) -> String {
        text_of(unsafe { (self.error_string)(code) })
    }
}

/// How mpv is set up for playing inside the window.
const OPTIONS: &[(&str, &str)] = &[
    ("vo", "libmpv"),
    ("hwdec", "auto-safe"),
    ("ytdl", "no"),
    ("config", "no"),
    ("terminal", "no"),
    ("idle", "yes"),
    ("keep-open", "yes"),
    ("sub-auto", "fuzzy"),
    ("cache", "yes"),
    ("demuxer-max-bytes", "300MiB"),
    ("demuxer-readahead-secs", "90"),
    ("save-position-on-quit", "no"),
    ("input-default-bindings", "no"),
    ("input-vo-keyboard", "no"),
    ("osc", "no"),
    ("audio-client-name", "Axon"),
    ("audio-fallback-to-null", "yes"),
    ("msg-level", "all=warn"),
];

// ---------------------------------------------------------------- mpv's values as JSON

/// One of mpv's values as JSON, the way mpv's own control socket writes it.
pub fn node_json(n: &Node, depth: u32, out: &mut String) {
    if depth > 8 {
        out.push_str("null");
        return;
    }
    match n.format {
        NODE_STRING => out.push_str(&json_str(&text_of(n.u as usize as *const c_char))),
        NODE_FLAG => out.push_str(if (n.u as u32) != 0 { "true" } else { "false" }),
        NODE_INT64 => out.push_str(&(n.u as i64).to_string()),
        NODE_DOUBLE => {
            let v = f64::from_bits(n.u);
            if v.is_finite() {
                out.push_str(&v.to_string());
            } else {
                out.push_str("null");
            }
        }
        NODE_ARRAY | NODE_MAP => {
            let list = n.u as usize as *const NodeList;
            if list.is_null() {
                out.push_str(if n.format == NODE_ARRAY { "[]" } else { "{}" });
                return;
            }
            let l = unsafe { &*list };
            let count = l.num.max(0) as usize;
            let map = n.format == NODE_MAP;
            out.push(if map { '{' } else { '[' });
            for i in 0..count {
                if i > 0 {
                    out.push(',');
                }
                if map && !l.keys.is_null() {
                    let k = unsafe { *l.keys.add(i) };
                    out.push_str(&json_str(&text_of(k)));
                    out.push(':');
                }
                if l.values.is_null() {
                    out.push_str("null");
                } else {
                    node_json(unsafe { &*l.values.add(i) }, depth + 1, out);
                }
            }
            out.push(if map { '}' } else { ']' });
        }
        _ => out.push_str("null"),
    }
}

/// What the page may do (checked by `build_command`) as the words mpv's own command takes.
pub fn to_mpv(args: &[Arg]) -> Result<Vec<String>, String> {
    build_command(args)?;
    let s = |a: &Arg| match a {
        Arg::Str(s) => s.clone(),
        Arg::Num(n) => fmt_num(*n),
        Arg::Bool(b) => (if *b { "yes" } else { "no" }).to_string(),
    };
    let name = s(&args[0]);
    Ok(if name == "set_property" { vec!["set".to_string(), s(&args[1]), s(&args[2])] } else { args.iter().map(s).collect() })
}

// ---------------------------------------------------------------- the player's core (no picture yet)

struct Core {
    lib: Arc<Lib>,
    h: usize,
    log: Arc<Mutex<VecDeque<String>>>,
    thread: Mutex<Option<std::thread::JoinHandle<()>>>,
    thread_id: Mutex<Option<std::thread::ThreadId>>,
    ended: Arc<AtomicBool>,
    quiet: Arc<AtomicBool>,
}

impl Core {
    /// Makes an mpv player with `options` (and the page's own: see OPTIONS) and starts it.
    fn new(lib: Arc<Lib>, options: &[(&str, &str)]) -> Result<Core, String> {
        unsafe {
            // mpv wants numbers written the plain way (a dot), whatever the Mac's language is.
            setlocale(LC_NUMERIC, cstr("C").as_ptr());
            let h = (lib.create)();
            if h.is_null() {
                return Err("The in-window player couldn't start (mpv_create).".to_string());
            }
            for (k, v) in options {
                // An option this build doesn't know isn't worth stopping for.
                let _ = (lib.set_option)(h, cstr(k).as_ptr(), cstr(v).as_ptr());
            }
            if let Some(d) = crate::player::fonts_dir() {
                let _ = (lib.set_option)(h, cstr("sub-fonts-dir").as_ptr(), cstr(&d.to_string_lossy()).as_ptr());
                // Inter Medium unless the page picks another font (the Subtitles menu sets sub-font once a film starts).
                let _ = (lib.set_option)(h, cstr("sub-font").as_ptr(), cstr("Inter Medium").as_ptr());
            }
            let r = (lib.initialize)(h);
            if r < 0 {
                let why = lib.err(r);
                (lib.terminate_destroy)(h);
                return Err(format!("The in-window player couldn't start ({why})."));
            }
            // (The build's own test can ask for more with AXON_MPV_LOG=v.)
            let level = std::env::var("AXON_MPV_LOG").unwrap_or_else(|_| "warn".to_string());
            (lib.request_log)(h, cstr(&level).as_ptr());
            Ok(Core {
                lib,
                h: h as usize,
                log: Arc::new(Mutex::new(VecDeque::new())),
                thread: Mutex::new(None),
                thread_id: Mutex::new(None),
                ended: Arc::new(AtomicBool::new(false)),
                quiet: Arc::new(AtomicBool::new(false)),
            })
        }
    }

    fn handle(&self) -> *mut c_void {
        self.h as *mut c_void
    }

    fn log_tail(&self, n: usize) -> String {
        let g = self.log.lock().map(|g| g.iter().rev().take(n).cloned().collect::<Vec<_>>()).unwrap_or_default();
        g.into_iter().rev().collect::<Vec<_>>().join(" / ")
    }

    /// Runs one mpv command (the first word is the command).
    fn run(&self, words: &[String]) -> Result<(), String> {
        let c: Vec<CString> = words.iter().map(|w| cstr(w)).collect();
        let mut p: Vec<*const c_char> = c.iter().map(|x| x.as_ptr()).collect();
        p.push(std::ptr::null());
        let r = unsafe { (self.lib.command)(self.handle(), p.as_ptr()) };
        if r < 0 {
            Err(format!("{} ({})", self.lib.err(r), words.first().cloned().unwrap_or_default()))
        } else {
            Ok(())
        }
    }

    fn run_str(&self, words: &[&str]) -> Result<(), String> {
        self.run(&words.iter().map(|w| w.to_string()).collect::<Vec<_>>())
    }

    /// Where it is up to, then the things the page's menus and Stream info read.
    fn observe_all(&self) {
        for (i, p) in ["time-pos", "duration", "pause", "eof-reached"].iter().chain(WATCHED.iter()).enumerate() {
            unsafe { (self.lib.observe)(self.handle(), (i + 1) as u64, cstr(p).as_ptr(), FMT_NODE) };
        }
    }

    /// Starts listening: mpv's news goes to `cb` in the same form as with the separate window.
    fn listen(&self, cb: Cb) {
        let lib = self.lib.clone();
        let h = self.h;
        let log = self.log.clone();
        let ended = self.ended.clone();
        let quiet = self.quiet.clone();
        let t = std::thread::spawn(move || {
            let h = h as *mut c_void;
            let mut rd = Reader::new();
            let mut out: Vec<Ev> = Vec::new();
            loop {
                let ev = unsafe { (lib.wait_event)(h, 0.25) };
                if ev.is_null() {
                    continue;
                }
                let e = unsafe { &*ev };
                let mut line: Option<String> = None;
                match e.id {
                    EV_NONE => {
                        if quiet.load(Ordering::SeqCst) {
                            break;
                        }
                    }
                    EV_SHUTDOWN => break,
                    EV_LOG => {
                        if !e.data.is_null() {
                            let m = unsafe { &*(e.data as *const EventLog) };
                            let t = text_of(m.text);
                            let t = t.trim();
                            if !t.is_empty() {
                                if let Ok(mut g) = log.lock() {
                                    g.push_back(format!("{}: {}", text_of(m.prefix), t));
                                    while g.len() > 40 {
                                        g.pop_front();
                                    }
                                }
                            }
                        }
                    }
                    EV_FILE_LOADED => line = Some("{\"event\":\"file-loaded\"}".to_string()),
                    EV_END_FILE => {
                        if !e.data.is_null() {
                            let f = unsafe { &*(e.data as *const EventEndFile) };
                            let reason = match f.reason {
                                0 => "eof",
                                2 => "stop",
                                3 => "quit",
                                4 => "error",
                                5 => "redirect",
                                _ => "other",
                            };
                            let mut l = format!("{{\"event\":\"end-file\",\"reason\":\"{}\"", reason);
                            if f.reason == 4 {
                                let mut why = text_of(unsafe { (lib.error_string)(f.error) });
                                if let Ok(g) = log.lock() {
                                    let more: Vec<String> = g.iter().rev().take(2).cloned().collect();
                                    if !more.is_empty() {
                                        why = format!("{} - {}", why, more.into_iter().rev().collect::<Vec<_>>().join(" / "));
                                    }
                                }
                                l.push_str(&format!(",\"file_error\":{}", json_str(&why)));
                            }
                            l.push('}');
                            line = Some(l);
                        }
                    }
                    EV_PROPERTY => {
                        if !e.data.is_null() {
                            let p = unsafe { &*(e.data as *const EventProperty) };
                            let mut l = format!("{{\"event\":\"property-change\",\"id\":{},\"name\":{}", e.reply, json_str(&text_of(p.name)));
                            if p.format == FMT_NODE && !p.data.is_null() {
                                l.push_str(",\"data\":");
                                node_json(unsafe { &*(p.data as *const Node) }, 0, &mut l);
                            }
                            l.push('}');
                            line = Some(l);
                        }
                    }
                    _ => {}
                }
                if let Some(l) = line {
                    out.clear();
                    rd.line(&l, &mut out);
                    for ev in out.drain(..) {
                        cb(ev);
                    }
                }
            }
            ended.store(true, Ordering::SeqCst);
            if !quiet.load(Ordering::SeqCst) {
                cb(Ev::Closed);
            }
        });
        if let Ok(mut g) = self.thread_id.lock() {
            *g = Some(t.thread().id());
        }
        if let Ok(mut g) = self.thread.lock() {
            *g = Some(t);
        }
    }

    /// Quits mpv and lets go of it. Call after the picture has been let go of.
    fn destroy(&self) {
        self.quiet.store(true, Ordering::SeqCst);
        let _ = self.run_str(&["quit"]);
        unsafe { (self.lib.wakeup)(self.handle()) };
        let me = std::thread::current().id();
        let had_listener = self.thread_id.lock().map(|g| g.is_some()).unwrap_or(false);
        let same = self.thread_id.lock().map(|g| *g == Some(me)).unwrap_or(false);
        // Nothing to wait for if it never listened, or if this is the listening thread (it is finished).
        let mut stopped = !had_listener || same;
        if !same {
            let t = self.thread.lock().ok().and_then(|mut g| g.take());
            if let Some(t) = t {
                let t0 = Instant::now();
                while !t.is_finished() && t0.elapsed() < Duration::from_secs(5) {
                    std::thread::sleep(Duration::from_millis(20));
                }
                if t.is_finished() {
                    let _ = t.join();
                    stopped = true;
                }
            }
        }
        // (If the listener didn't stop in time the player is left as it is rather than risk a hang.)
        if stopped {
            unsafe { (self.lib.terminate_destroy)(self.handle()) };
        }
    }
}

// ---------------------------------------------------------------- the picture's view (Cocoa)

/// A way to run something on the app's main thread (where windows and views may be touched).
pub type RunMain = Arc<dyn Fn(Box<dyn FnOnce() + Send>) + Send + Sync>;

/// What the player needs from the app around it.
pub struct Host {
    pub run_main: RunMain,
    /// The web page's own view (a WKWebView) inside the window, as a number.
    pub webview: usize,
    /// Whether the page must be made see-through (it must in the app; a test window has no web page).
    pub need_see_through: bool,
}

/// Hides the mouse pointer until it is next moved. Only call this on the main thread.
pub fn hide_cursor() {
    unsafe { cocoa::hide_cursor() }
}

/// Runs `f` on the main thread and waits for what it returns.
fn on_main<R: Send + 'static>(run: &RunMain, f: impl FnOnce() -> R + Send + 'static) -> Result<R, String> {
    if unsafe { pthread_main_np() } == 1 {
        return Ok(f());
    }
    let (tx, rx) = mpsc::channel();
    run(Box::new(move || {
        let _ = tx.send(f());
    }));
    rx.recv_timeout(Duration::from_secs(10)).map_err(|_| "The window didn't answer in time.".to_string())
}

#[cfg(any(target_os = "macos", fake_mac))]
mod cocoa {
    use super::*;

    pub type Id = *mut c_void;
    pub type Sel = *mut c_void;

    #[repr(C)]
    #[derive(Copy, Clone, Default)]
    pub struct NSPoint {
        pub x: f64,
        pub y: f64,
    }
    #[repr(C)]
    #[derive(Copy, Clone, Default)]
    pub struct NSSize {
        pub w: f64,
        pub h: f64,
    }
    #[repr(C)]
    #[derive(Copy, Clone, Default)]
    pub struct NSRect {
        pub origin: NSPoint,
        pub size: NSSize,
    }

    #[cfg_attr(target_os = "macos", link(name = "objc"))]
    #[cfg_attr(target_os = "macos", link(name = "AppKit", kind = "framework"))]
    #[cfg_attr(target_os = "macos", link(name = "WebKit", kind = "framework"))]
    extern "C" {
        fn objc_getClass(name: *const c_char) -> Id;
        fn sel_registerName(name: *const c_char) -> Sel;
        fn objc_msgSend();
        #[cfg(target_arch = "x86_64")]
        fn objc_msgSend_stret();
    }

    pub unsafe fn class(name: &str) -> Id {
        objc_getClass(cstr(name).as_ptr())
    }
    pub unsafe fn sel(name: &str) -> Sel {
        sel_registerName(cstr(name).as_ptr())
    }

    /// Sends a message: `send!(ReturnType, object, "selector:", ArgType: value, ...)`. Each call is cast
    /// to exactly the shape of that method (that is how Objective-C calls are made from C-like code).
    macro_rules! send {
        ($ret:ty, $obj:expr, $sel:expr $(, $t:ty : $a:expr)*) => {{
            let f: unsafe extern "C" fn(Id, Sel $(, $t)*) -> $ret = std::mem::transmute(objc_msgSend as unsafe extern "C" fn());
            f($obj, sel($sel) $(, $a)*)
        }};
    }

    #[cfg(target_arch = "aarch64")]
    pub unsafe fn frame_of(v: Id) -> NSRect {
        send!(NSRect, v, "frame")
    }
    #[cfg(target_arch = "x86_64")]
    pub unsafe fn frame_of(v: Id) -> NSRect {
        let mut r = NSRect::default();
        let f: unsafe extern "C" fn(*mut NSRect, Id, Sel) = std::mem::transmute(objc_msgSend_stret as unsafe extern "C" fn());
        f(&mut r, v, sel("frame"));
        r
    }

    pub unsafe fn ns_string(s: &str) -> Id {
        let c = cstr(s);
        send!(Id, class("NSString"), "stringWithUTF8String:", *const c_char: c.as_ptr())
    }

    /// The picture's view and its OpenGL context.
    #[derive(Copy, Clone)]
    pub struct GlView {
        pub view: Id,
        pub ctx: Id,
        pub sup: Id,
        pub web: Id,
    }

    /// Puts a new OpenGL view into the window, just below the web page's view.
    pub unsafe fn make_view(web: Id) -> Result<GlView, String> {
        if web.is_null() {
            return Err("The window has no web page to put the picture under.".to_string());
        }
        let sup = send!(Id, web, "superview");
        if sup.is_null() {
            return Err("The web page isn't in a window yet.".to_string());
        }
        let frame = frame_of(web);
        let mut pf: Id = std::ptr::null_mut();
        // The newest kind of OpenGL first, with a graphics chip; then without one (a test machine).
        'find: for accelerated in [true, false] {
            for version in [0x4100u32, 0x3200u32] {
                let attrs: [u32; 7] = [99, version, 5, if accelerated { 73 } else { 5 }, 96, 0, 0];
                let alloc = send!(Id, class("NSOpenGLPixelFormat"), "alloc");
                pf = send!(Id, alloc, "initWithAttributes:", *const u32: attrs.as_ptr());
                if !pf.is_null() {
                    break 'find;
                }
            }
        }
        if pf.is_null() {
            return Err("This Mac can't make an OpenGL picture.".to_string());
        }
        let alloc = send!(Id, class("NSOpenGLView"), "alloc");
        let view = send!(Id, alloc, "initWithFrame:pixelFormat:", NSRect: frame, Id: pf);
        if view.is_null() {
            return Err("Couldn't make the picture's view.".to_string());
        }
        send!((), view, "setWantsBestResolutionOpenGLSurface:", bool: true);
        // A view backed by a layer draws through a layer of its own, and what is drawn into the view's own OpenGL
        // context from outside never reaches it, so by default the view has no layer. (The build's test can try both.)
        if std::env::var("AXON_GL_LAYER").map(|v| v == "1").unwrap_or(false) {
            send!((), view, "setWantsLayer:", bool: true);
        }
        // Follows the window's size by itself (width and height can both change).
        send!((), view, "setAutoresizingMask:", u64: 18);
        // -1: below the web page's own view.
        send!((), sup, "addSubview:positioned:relativeTo:", Id: view, i64: -1, Id: web);
        let ctx = send!(Id, view, "openGLContext");
        if ctx.is_null() {
            send!((), view, "removeFromSuperview");
            return Err("Couldn't get the picture's OpenGL context.".to_string());
        }
        send!((), ctx, "makeCurrentContext");
        let one: i32 = 1;
        // 222: wait for the screen's refresh before showing each picture.
        send!((), ctx, "setValues:forParameter:", *const i32: &one, i64: 222);
        Ok(GlView { view, ctx, sup, web })
    }

    pub unsafe fn make_current(g: &GlView) {
        send!((), g.ctx, "makeCurrentContext");
    }
    pub unsafe fn update(g: &GlView) {
        send!((), g.ctx, "update");
    }
    pub unsafe fn flush(g: &GlView) {
        send!((), g.ctx, "flushBuffer");
    }

    /// The view's size in pixels (a Retina screen has two for each point).
    pub unsafe fn pixel_size(g: &GlView) -> (i32, i32) {
        let f = frame_of(g.view);
        let win = send!(Id, g.view, "window");
        let scale = if win.is_null() { 1.0 } else { send!(f64, win, "backingScaleFactor") };
        let scale = if scale >= 1.0 { scale } else { 1.0 };
        ((f.size.w * scale).round() as i32, (f.size.h * scale).round() as i32)
    }

    /// For the build's own test: hides or shows a view.
    pub unsafe fn set_hidden(v: usize, hidden: bool) {
        send!((), v as Id, "setHidden:", bool: hidden);
    }

    /// Hides the mouse pointer until it is next moved (macOS brings it back by itself).
    pub unsafe fn hide_cursor() {
        send!((), class("NSCursor"), "setHiddenUntilMouseMoves:", bool: true);
    }

    /// Makes the web page see-through (or solid again).
    pub unsafe fn see_through(web: Id, on: bool) -> Result<(), String> {
        let s = sel("_setDrawsBackground:");
        let ok = send!(bool, web, "respondsToSelector:", Sel: s);
        if !ok {
            return Err("This version of macOS won't let the web page be see-through.".to_string());
        }
        send!((), web, "_setDrawsBackground:", bool: !on);
        // Newer macOS also paints a colour under the page (white), which has to go as well.
        let under = sel("setUnderPageBackgroundColor:");
        if send!(bool, web, "respondsToSelector:", Sel: under) {
            let colour = if on {
                send!(Id, class("NSColor"), "clearColor")
            } else {
                std::ptr::null_mut()
            };
            send!((), web, "setUnderPageBackgroundColor:", Id: colour);
        }
        Ok(())
    }

    pub unsafe fn remove(g: &GlView) {
        send!((), class("NSOpenGLContext"), "clearCurrentContext");
        send!((), g.view, "removeFromSuperview");
        send!((), g.view, "release");
    }

    #[repr(C)]
    #[derive(Copy, Clone)]
    struct CGRect {
        x: f64,
        y: f64,
        w: f64,
        h: f64,
    }
    #[cfg_attr(target_os = "macos", link(name = "CoreGraphics", kind = "framework"))]
    #[cfg_attr(target_os = "macos", link(name = "CoreFoundation", kind = "framework"))]
    extern "C" {
        fn CGWindowListCreateImage(bounds: CGRect, option: u32, window: u32, image_option: u32) -> *mut c_void;
        fn CGImageGetWidth(i: *mut c_void) -> usize;
        fn CGImageGetHeight(i: *mut c_void) -> usize;
        fn CGImageGetBytesPerRow(i: *mut c_void) -> usize;
        fn CGImageGetBitsPerPixel(i: *mut c_void) -> usize;
        fn CGImageGetDataProvider(i: *mut c_void) -> *mut c_void;
        fn CGDataProviderCopyData(p: *mut c_void) -> *mut c_void;
        fn CFDataGetBytePtr(d: *mut c_void) -> *const u8;
        fn CFDataGetLength(d: *mut c_void) -> isize;
        fn CFRelease(o: *mut c_void);
    }

    /// For the build's own test: what the window really looks like on the screen (the window server's
    /// picture of it, so the OpenGL view and the views over it are as they are composed). The colour (red,
    /// green, blue) at each of `points` (0 to 1 across and down the window's content), or None if it can't be had.
    pub unsafe fn capture(web: usize, content_w: f64, content_h: f64, points: &[(f64, f64)]) -> Option<Vec<[u8; 3]>> {
        let win = send!(Id, web as Id, "window");
        if win.is_null() {
            return None;
        }
        let number = send!(i64, win, "windowNumber");
        // CGRectNull: the window's own size. 8: just that window; 1: without its frame and shadow.
        let null = CGRect { x: f64::INFINITY, y: f64::INFINITY, w: 0.0, h: 0.0 };
        let img = CGWindowListCreateImage(null, 8, number as u32, 1);
        if img.is_null() {
            return None;
        }
        let (iw, ih, stride, bits) = (CGImageGetWidth(img), CGImageGetHeight(img), CGImageGetBytesPerRow(img), CGImageGetBitsPerPixel(img));
        let data = CGDataProviderCopyData(CGImageGetDataProvider(img));
        let mut out = None;
        if !data.is_null() && bits == 32 && iw > 0 && ih > 0 {
            let len = CFDataGetLength(data).max(0) as usize;
            let bytes = std::slice::from_raw_parts(CFDataGetBytePtr(data), len);
            // The window's content is at the bottom of the picture (the title bar is above it); the picture may have
            // more pixels than points (a Retina screen).
            let scale = (iw as f64 / content_w).max(1.0);
            let ch = (content_h * scale) as usize;
            let top = ih.saturating_sub(ch);
            let mut v = Vec::new();
            for (fx, fy) in points {
                let x = ((iw as f64) * fx) as usize;
                let y = top + ((ch as f64) * fy) as usize;
                let at = y.min(ih - 1) * stride + x.min(iw - 1) * 4;
                if at + 3 < bytes.len() {
                    // Blue, green, red, alpha (the usual order for these pictures).
                    v.push([bytes[at + 2], bytes[at + 1], bytes[at]]);
                }
            }
            if v.len() == points.len() {
                out = Some(v);
            }
        }
        if !data.is_null() {
            CFRelease(data);
        }
        CFRelease(img);
        out
    }

    #[cfg_attr(target_os = "macos", link(name = "CoreFoundation", kind = "framework"))]
    extern "C" {
        static kCFRunLoopDefaultMode: *const c_void;
        fn CFRunLoopRunInMode(mode: *const c_void, seconds: f64, return_after_source: u8) -> i32;
    }

    /// For the build's own test: lets the window and the web page do their own work for a moment.
    pub unsafe fn pump(seconds: f64) {
        CFRunLoopRunInMode(kCFRunLoopDefaultMode, seconds, 0);
    }

    /// For the build's own test: a window with a web page in it (a real WKWebView, like Axon's own, showing a
    /// see-through page with a red box), or a plain view in its place if there is no web view. Returns that view
    /// and whether it is a real web view.
    pub unsafe fn test_window() -> (usize, bool) {
        let app = send!(Id, class("NSApplication"), "sharedApplication");
        send!(bool, app, "setActivationPolicy:", i64: 1);
        let rect = NSRect { origin: NSPoint { x: 100.0, y: 100.0 }, size: NSSize { w: 640.0, h: 360.0 } };
        let alloc = send!(Id, class("NSWindow"), "alloc");
        let win = send!(Id, alloc, "initWithContentRect:styleMask:backing:defer:", NSRect: rect, u64: 15, u64: 2, bool: false);
        let content = send!(Id, win, "contentView");
        let inner = NSRect { origin: NSPoint { x: 0.0, y: 0.0 }, size: NSSize { w: 640.0, h: 360.0 } };
        let mut real = false;
        let mut web: Id = std::ptr::null_mut();
        let wk = class("WKWebView");
        if !wk.is_null() {
            let cfg_alloc = send!(Id, class("WKWebViewConfiguration"), "alloc");
            let cfg = send!(Id, cfg_alloc, "init");
            let alloc = send!(Id, wk, "alloc");
            web = send!(Id, alloc, "initWithFrame:configuration:", NSRect: inner, Id: cfg);
            real = !web.is_null();
        }
        if web.is_null() {
            let alloc = send!(Id, class("NSView"), "alloc");
            web = send!(Id, alloc, "initWithFrame:", NSRect: inner);
            send!((), web, "setWantsLayer:", bool: true);
        }
        send!((), web, "setAutoresizingMask:", u64: 18);
        send!((), content, "addSubview:", Id: web);
        send!((), win, "makeKeyAndOrderFront:", Id: std::ptr::null_mut());
        if real {
            let html = ns_string("<html><body style='margin:0;background:transparent'><div style='position:fixed;left:540px;top:150px;width:100px;height:60px;background:#f00'></div></body></html>");
            send!(Id, web, "loadHTMLString:baseURL:", Id: html, Id: std::ptr::null_mut());
        }
        (web as usize, real)
    }
}

#[cfg(not(any(target_os = "macos", fake_mac)))]
mod cocoa {
    use super::*;
    pub type Id = *mut c_void;
    #[derive(Copy, Clone)]
    pub struct GlView {
        pub view: Id,
        pub ctx: Id,
        pub sup: Id,
        pub web: Id,
    }
    pub unsafe fn make_view(_web: Id) -> Result<GlView, String> {
        Err("In-window playing is only for the Mac.".to_string())
    }
    pub unsafe fn make_current(_g: &GlView) {}
    pub unsafe fn update(_g: &GlView) {}
    pub unsafe fn flush(_g: &GlView) {}
    pub unsafe fn pixel_size(_g: &GlView) -> (i32, i32) {
        (0, 0)
    }
    pub unsafe fn see_through(_web: Id, _on: bool) -> Result<(), String> {
        Ok(())
    }
    pub unsafe fn set_hidden(_v: usize, _hidden: bool) {}
    pub unsafe fn hide_cursor() {}
    pub unsafe fn remove(_g: &GlView) {}
    pub unsafe fn test_window() -> (usize, bool) {
        (0, false)
    }
    pub unsafe fn pump(_seconds: f64) {}
    pub unsafe fn capture(_web: usize, _w: f64, _h: f64, _points: &[(f64, f64)]) -> Option<Vec<[u8; 3]>> {
        None
    }
}

// ---------------------------------------------------------------- the player

static GL_HANDLE: AtomicUsize = AtomicUsize::new(0);
/// Set by the build's own test: after each picture, read a few pixels back and keep what was found.
static PROBE: AtomicBool = AtomicBool::new(false);
static PROBE_FBO: AtomicUsize = AtomicUsize::new(0);
static PROBE_BRIGHT: AtomicUsize = AtomicUsize::new(0);
static PROBE_SIZE: AtomicUsize = AtomicUsize::new(0);
static PROBE_INFO: Mutex<Vec<String>> = Mutex::new(Vec::new());

fn probe_note(m: String) {
    if let Ok(mut g) = PROBE_INFO.lock() {
        if g.len() < 8 && !g.contains(&m) {
            g.push(m);
        }
    }
}

unsafe extern "C" fn get_proc(_ctx: *mut c_void, name: *const c_char) -> *mut c_void {
    dlsym(GL_HANDLE.load(Ordering::SeqCst) as *mut c_void, name)
}

type GlGetIntegerv = unsafe extern "C" fn(u32, *mut i32);
type GlReadPixels = unsafe extern "C" fn(i32, i32, i32, i32, u32, u32, *mut c_void);

/// What the picture needs, shared between the player and the main thread.
struct Shared {
    lib: Arc<Lib>,
    run_main: RunMain,
    gl: cocoa::GlView,
    rc: AtomicPtr<c_void>,
    get_integerv: Option<GlGetIntegerv>,
    read_pixels: Option<GlReadPixels>,
    alive: AtomicBool,
    pending: AtomicBool,
    last_size: Mutex<(i32, i32)>,
    frames: AtomicU64,
}
unsafe impl Send for Shared {}
unsafe impl Sync for Shared {}

/// Draws the newest picture (when mpv has one, or when `force`). Only on the main thread.
unsafe fn render(sh: &Shared, force: bool) {
    if !sh.alive.load(Ordering::SeqCst) {
        return;
    }
    let rc = sh.rc.load(Ordering::SeqCst);
    if rc.is_null() {
        return;
    }
    cocoa::make_current(&sh.gl);
    let flags = (sh.lib.rc_update)(rc);
    if !force && flags & RENDER_UPDATE_FRAME == 0 {
        return;
    }
    let (w, h) = cocoa::pixel_size(&sh.gl);
    if w <= 0 || h <= 0 {
        return;
    }
    if let Ok(mut last) = sh.last_size.lock() {
        if *last != (w, h) {
            *last = (w, h);
            cocoa::update(&sh.gl);
        }
    }
    // The window's own picture buffer is number 0, but a view backed by a layer may use another one.
    let mut fbo_id: i32 = 0;
    if let Some(get) = sh.get_integerv {
        get(0x8CA6, &mut fbo_id);
    }
    let mut fbo = GlFbo { fbo: fbo_id, w, h, internal_format: 0 };
    let mut flip: c_int = 1;
    let mut params = [
        Param { kind: RP_GL_FBO, data: &mut fbo as *mut GlFbo as *mut c_void },
        Param { kind: RP_FLIP_Y, data: &mut flip as *mut c_int as *mut c_void },
        Param { kind: 0, data: std::ptr::null_mut() },
    ];
    let probing = PROBE.load(Ordering::Relaxed);
    let gh = GL_HANDLE.load(Ordering::SeqCst) as *mut c_void;
    if probing && !gh.is_null() {
        let status = dlsym(gh, cstr("glCheckFramebufferStatus").as_ptr());
        let getstr = dlsym(gh, cstr("glGetString").as_ptr());
        if !status.is_null() {
            let st: unsafe extern "C" fn(u32) -> u32 = std::mem::transmute(status);
            probe_note(format!("framebuffer {} status 0x{:X}", fbo_id, st(0x8D40)));
        }
        if !getstr.is_null() {
            let gs: unsafe extern "C" fn(u32) -> *const c_char = std::mem::transmute(getstr);
            for (n, label) in [(0x1F01u32, "renderer"), (0x1F02u32, "version")] {
                let p = gs(n);
                if !p.is_null() {
                    probe_note(format!("OpenGL {} {}", label, std::ffi::CStr::from_ptr(p).to_string_lossy()));
                }
            }
        }
    }
    let rr = (sh.lib.rc_render)(rc, params.as_mut_ptr());
    if probing {
        if rr < 0 {
            probe_note(format!("mpv's drawing answered {} ({})", rr, sh.lib.err(rr)));
        }
        let err = dlsym(gh, cstr("glGetError").as_ptr());
        if !err.is_null() {
            let ge: unsafe extern "C" fn() -> u32 = std::mem::transmute(err);
            let e = ge();
            if e != 0 {
                probe_note(format!("OpenGL error 0x{:X} after drawing", e));
            }
        }
        if let Some(read) = sh.read_pixels {
            let mut best = 0usize;
            for (fx, fy) in [(0.5, 0.5), (0.25, 0.25), (0.75, 0.25), (0.25, 0.75), (0.75, 0.75), (0.5, 0.2), (0.5, 0.8), (0.1, 0.5), (0.9, 0.5)] {
                let mut px = [0u8; 4];
                read(((w as f64) * fx) as i32, ((h as f64) * fy) as i32, 1, 1, 0x1908, 0x1401, px.as_mut_ptr() as *mut c_void);
                best = best.max(px[0] as usize + px[1] as usize + px[2] as usize);
            }
            if best > PROBE_BRIGHT.load(Ordering::SeqCst) {
                PROBE_BRIGHT.store(best, Ordering::SeqCst);
            }
        }
        PROBE_FBO.store(fbo_id.max(0) as usize, Ordering::SeqCst);
        PROBE_SIZE.store(((w as usize) << 16) | (h as usize & 0xffff), Ordering::SeqCst);
    }
    cocoa::flush(&sh.gl);
    (sh.lib.rc_swap)(rc);
    sh.frames.fetch_add(1, Ordering::SeqCst);
}

/// mpv says there is a new picture: have it drawn on the main thread (once, however often it says so).
unsafe extern "C" fn on_update(ctx: *mut c_void) {
    Arc::increment_strong_count(ctx as *const Shared);
    let sh: Arc<Shared> = Arc::from_raw(ctx as *const Shared);
    if !sh.alive.load(Ordering::SeqCst) {
        return;
    }
    if sh.pending.swap(true, Ordering::SeqCst) {
        return;
    }
    let run = sh.run_main.clone();
    run(Box::new(move || {
        sh.pending.store(false, Ordering::SeqCst);
        unsafe { render(&sh, false) };
    }));
}

/// The playing of one file at a time inside the window.
pub struct Embed {
    core: Core,
    shared: Arc<Shared>,
    /// The reference the update callback holds (given back when it has been switched off).
    callback_ref: Option<*const Shared>,
    need_see_through: bool,
    done: AtomicBool,
}
unsafe impl Send for Embed {}
unsafe impl Sync for Embed {}

struct Made {
    gl: cocoa::GlView,
    rc: usize,
    get_integerv: usize,
    read_pixels: usize,
}
unsafe impl Send for Made {}

/// On the main thread: the picture's view, and mpv's way of drawing into it.
unsafe fn make_picture(lib: &Lib, h: usize, web: usize, see_through: bool) -> Result<Made, String> {
    let gl = cocoa::make_view(web as cocoa::Id)?;
    if GL_HANDLE.load(Ordering::SeqCst) == 0 {
        let p = cstr("/System/Library/Frameworks/OpenGL.framework/OpenGL");
        let g = dlopen(p.as_ptr(), RTLD_LAZY);
        GL_HANDLE.store(g as usize, Ordering::SeqCst);
    }
    let gh = GL_HANDLE.load(Ordering::SeqCst) as *mut c_void;
    if gh.is_null() {
        cocoa::remove(&gl);
        return Err("Couldn't load OpenGL.".to_string());
    }
    let giv = dlsym(gh, cstr("glGetIntegerv").as_ptr()) as usize;
    let grp = dlsym(gh, cstr("glReadPixels").as_ptr()) as usize;
    let mut init = GlInit { get_proc_address: get_proc, get_proc_address_ctx: std::ptr::null_mut() };
    let api = cstr("opengl");
    let mut params = [
        Param { kind: RP_API_TYPE, data: api.as_ptr() as *mut c_void },
        Param { kind: RP_GL_INIT, data: &mut init as *mut GlInit as *mut c_void },
        Param { kind: 0, data: std::ptr::null_mut() },
    ];
    let mut rc: *mut c_void = std::ptr::null_mut();
    let r = (lib.rc_create)(&mut rc, h as *mut c_void, params.as_mut_ptr());
    if r < 0 || rc.is_null() {
        let why = lib.err(r);
        cocoa::remove(&gl);
        return Err(format!("mpv couldn't draw into the window ({why})."));
    }
    if let Err(e) = cocoa::see_through(web as cocoa::Id, true) {
        if see_through {
            (lib.rc_free)(rc);
            cocoa::remove(&gl);
            return Err(e);
        }
    }
    Ok(Made { gl, rc: rc as usize, get_integerv: giv, read_pixels: grp })
}

impl Embed {
    /// Starts playing `url` (from `start` seconds) inside the window. `dir` is where libmpv was unpacked.
    pub fn start(dir: &Path, host: Host, url: &str, title: &str, start: f64, cb: Cb) -> Result<Embed, String> {
        let lib = Arc::new(Lib::open(dir)?);
        let core = Core::new(lib.clone(), OPTIONS)?;
        let h = core.h;
        let (lib2, web, need) = (lib.clone(), host.webview, host.need_see_through);
        let made = match on_main(&host.run_main, move || unsafe { make_picture(&lib2, h, web, need) }) {
            Ok(Ok(m)) => m,
            Ok(Err(e)) => {
                core.destroy();
                return Err(e);
            }
            Err(e) => {
                core.destroy();
                return Err(e);
            }
        };
        let shared = Arc::new(Shared {
            lib: lib.clone(),
            run_main: host.run_main.clone(),
            gl: made.gl,
            rc: AtomicPtr::new(made.rc as *mut c_void),
            get_integerv: if made.get_integerv == 0 { None } else { Some(unsafe { std::mem::transmute::<usize, GlGetIntegerv>(made.get_integerv) }) },
            read_pixels: if made.read_pixels == 0 { None } else { Some(unsafe { std::mem::transmute::<usize, GlReadPixels>(made.read_pixels) }) },
            alive: AtomicBool::new(true),
            pending: AtomicBool::new(false),
            last_size: Mutex::new((0, 0)),
            frames: AtomicU64::new(0),
        });
        let raw = Arc::into_raw(shared.clone());
        unsafe { (lib.rc_set_cb)(made.rc as *mut c_void, Some(on_update), raw as *mut c_void) };
        let mut e = Embed { core, shared, callback_ref: Some(raw), need_see_through: need, done: AtomicBool::new(false) };
        e.core.observe_all();
        e.core.listen(cb);
        if let Err(err) = e.load(url, title, start) {
            let tail = e.core.log_tail(3);
            e.stop();
            return Err(if tail.is_empty() { err } else { format!("{err} - {tail}") });
        }
        Ok(e)
    }

    /// Plays another file in the same window.
    pub fn load(&self, url: &str, title: &str, start: f64) -> Result<(), String> {
        self.core.run_str(&["set", "force-media-title", title])?;
        let opts = format!("start={:.3}", if start > 1.0 { start } else { 0.0 });
        self.core.run_str(&["loadfile", url, "replace", "-1", &opts])
    }

    /// A command from the page (checked by `build_command`).
    pub fn command(&self, args: &[Arg]) -> Result<(), String> {
        self.core.run(&to_mpv(args)?)
    }

    /// A line of text on the picture.
    pub fn osd(&self, text: &str) -> Result<(), String> {
        self.core.run_str(&["show-text", text, "6000"])
    }

    /// Draw again (the window changed size).
    pub fn poke(&self) {
        let sh = self.shared.clone();
        (self.shared.run_main)(Box::new(move || unsafe { render(&sh, true) }));
    }

    /// How many pictures have been drawn so far.
    pub fn frames(&self) -> u64 {
        self.shared.frames.load(Ordering::SeqCst)
    }

    /// mpv's latest messages.
    pub fn log(&self, n: usize) -> String {
        self.core.log_tail(n)
    }

    pub fn alive(&mut self) -> bool {
        !self.done.load(Ordering::SeqCst) && !self.core.ended.load(Ordering::SeqCst)
    }

    /// Stops playing and gives the window back (the page solid again, the picture's view gone).
    pub fn stop(&mut self) {
        if self.done.swap(true, Ordering::SeqCst) {
            return;
        }
        let sh = self.shared.clone();
        sh.alive.store(false, Ordering::SeqCst);
        let rc = sh.rc.swap(std::ptr::null_mut(), Ordering::SeqCst) as usize;
        let sh2 = sh.clone();
        let freed = on_main(&sh.run_main, move || unsafe {
            cocoa::make_current(&sh2.gl);
            if rc != 0 {
                (sh2.lib.rc_set_cb)(rc as *mut c_void, None, std::ptr::null_mut());
                (sh2.lib.rc_free)(rc as *mut c_void);
            }
            let _ = cocoa::see_through(sh2.gl.web, false);
            cocoa::remove(&sh2.gl);
        });
        if let Some(raw) = self.callback_ref.take() {
            if freed.is_ok() {
                // The callback is off: give back the reference it held.
                drop(unsafe { Arc::from_raw(raw) });
            }
        }
        if freed.is_ok() {
            self.core.destroy();
        }
    }

    /// After mpv has quit by itself: let go of everything.
    pub fn reap(&mut self) {
        self.stop();
    }
}

/// What the build service uses to try the player for real before it is published (see desktop/ci).
#[doc(hidden)]
pub mod testkit {
    use super::*;

    /// Whether a test's notes say it went wrong.
    pub fn went_wrong(notes: &[String]) -> bool {
        const BAD: [&str; 9] = ["MISSING", "NO PICTURE", "NOTHING WAS DRAWN", "SHOWS NO PICTURE", "UPSIDE DOWN", "NOT SHOWING", "COVERS THE PICTURE", "FAILED", "FONT WASN'T FOUND"];
        notes.iter().any(|n| BAD.iter().any(|b| n.contains(b)) || n == "loaded 0" || n == "eof 0" || n == "positions 0")
    }

    /// The build's own test of the finished app: `Axon --axon-self-test headless|window <folder with libmpv>`.
    /// Returns the exit code.
    pub fn self_test(args: &[String]) -> i32 {
        let mode = args.first().map(|s| s.as_str()).unwrap_or("headless");
        let dir = PathBuf::from(args.get(1).cloned().unwrap_or_default());
        let r = if mode == "window" {
            play_in_window(&dir, "av://lavfi:smptebars=duration=6:size=640x360:rate=24", 12)
        } else {
            play_headless(&dir, "av://lavfi:testsrc=duration=3:size=640x360:rate=24", 15)
        };
        match r {
            Ok(notes) => {
                for n in &notes {
                    println!("{}", n);
                }
                if went_wrong(&notes) {
                    println!("FAILED");
                    1
                } else {
                    println!("OK");
                    0
                }
            }
            Err(e) => {
                println!("FAILED: {}", e);
                1
            }
        }
    }

    /// Plays `url` with no picture or sound for up to `secs` seconds and says what mpv reported.
    pub fn play_headless(dir: &Path, url: &str, secs: u64) -> Result<Vec<String>, String> {
        let lib = Arc::new(Lib::open(dir)?);
        let mut opts: Vec<(&str, &str)> = OPTIONS.to_vec();
        opts.push(("vo", "null"));
        opts.push(("ao", "null"));
        let core = Core::new(lib.clone(), &opts)?;
        let seen: Arc<Mutex<Vec<Ev>>> = Arc::new(Mutex::new(Vec::new()));
        let s2 = seen.clone();
        core.observe_all();
        core.listen(Arc::new(move |ev| {
            if let Ok(mut g) = s2.lock() {
                g.push(ev);
            }
        }));
        core.run_str(&["loadfile", url, "replace", "-1", "start=0.000"])?;
        let t0 = Instant::now();
        let mut eof = false;
        while t0.elapsed() < Duration::from_secs(secs) && !eof {
            std::thread::sleep(Duration::from_millis(50));
            eof = seen.lock().map(|g| g.iter().any(|e| matches!(e, Ev::Eof | Ev::Error(_)))).unwrap_or(false);
        }
        // The page's controls: pausing and seeking go through the same words as in the app.
        let a = |x: &str| Arg::Str(x.to_string());
        let mut notes = Vec::new();
        notes.push(format!("libmpv API {}", lib.version()));
        match core.run(&to_mpv(&[a("cycle"), a("pause")])?) {
            Ok(()) => notes.push("cycle pause: ok".to_string()),
            Err(e) => notes.push(format!("cycle pause: {e}")),
        }
        match core.run(&to_mpv(&[a("set_property"), a("sub-visibility"), Arg::Bool(true)])?) {
            Ok(()) => notes.push("set sub-visibility: ok".to_string()),
            Err(e) => notes.push(format!("set sub-visibility: {e}")),
        }
        let g = seen.lock().map(|g| g.clone()).unwrap_or_default();
        let count = |f: &dyn Fn(&Ev) -> bool| g.iter().filter(|e| f(e)).count();
        notes.push(format!("loaded {}", count(&|e| matches!(e, Ev::Loaded))));
        notes.push(format!("positions {}", count(&|e| matches!(e, Ev::Pos { .. }))));
        notes.push(format!("eof {}", count(&|e| matches!(e, Ev::Eof))));
        notes.push(format!("errors {}", count(&|e| matches!(e, Ev::Error(_)))));
        let prop = |name: &str| g.iter().find_map(|e| if let Ev::Prop(l) = e { if l.contains(&format!("\"name\":\"{}\"", name)) { Some(l.clone()) } else { None } } else { None });
        for name in ["track-list", "video-params", "video-codec"] {
            match prop(name) {
                Some(l) => notes.push(format!("{}: {}", name, l.chars().take(200).collect::<String>())),
                None => notes.push(format!("{}: MISSING", name)),
            }
        }
        notes.push(format!("log: {}", core.log_tail(5)));
        core.destroy();
        Ok(notes)
    }

    /// Plays `url` in a real window (made here, with a stand-in for the web page) for `secs` seconds, drawing
    /// into the picture's view. Returns what happened. Must be called on the main thread, which it then keeps busy.
    pub fn play_in_window(dir: &Path, url: &str, secs: u64) -> Result<Vec<String>, String> {
        let (web, real) = unsafe { cocoa::test_window() };
        if web == 0 {
            return Err("No window".to_string());
        }
        let queue: Arc<Mutex<VecDeque<Box<dyn FnOnce() + Send>>>> = Arc::new(Mutex::new(VecDeque::new()));
        let q2 = queue.clone();
        let host = Host {
            run_main: Arc::new(move |f| {
                if let Ok(mut g) = q2.lock() {
                    g.push_back(f);
                }
            }),
            webview: web,
            need_see_through: real,
        };
        let seen: Arc<Mutex<Vec<Ev>>> = Arc::new(Mutex::new(Vec::new()));
        let s2 = seen.clone();
        // The web page gets a moment to load before the picture goes under it.
        let t_load = Instant::now();
        while real && t_load.elapsed() < Duration::from_millis(1500) {
            unsafe { cocoa::pump(0.01) };
        }
        let mut e = Embed::start(dir, host, url, "Axon test", 0.0, Arc::new(move |ev| {
            if let Ok(mut g) = s2.lock() {
                g.push(ev);
            }
        }))?;
        PROBE.store(true, Ordering::SeqCst);
        let t0 = Instant::now();
        let mut shot: Option<Vec<[u8; 3]>> = None;
        let mut shot_bare: Option<Vec<[u8; 3]>> = None;
        let mut shot_tried = 0u8;
        while t0.elapsed() < Duration::from_secs(secs) {
            loop {
                let job = queue.lock().ok().and_then(|mut g| g.pop_front());
                match job {
                    Some(j) => j(),
                    None => break,
                }
            }
            // The colour bars: the top is light and colourful, the bottom is dark. Upside down would show the opposite.
            let pts = [(0.07, 0.15), (0.07, 0.92), (0.93, 0.15), (0.5, 0.15), (0.92, 0.5)];
            if shot_tried == 0 && e.frames() >= 12 {
                shot_tried = 1;
                e.poke();
                loop {
                    let job = queue.lock().ok().and_then(|mut g| g.pop_front());
                    match job {
                        Some(j) => j(),
                        None => break,
                    }
                }
                unsafe { cocoa::pump(0.1) };
                // First with the web page hidden: what the window shows of the picture on its own.
                if real {
                    unsafe {
                        cocoa::set_hidden(web, true);
                        cocoa::pump(0.15);
                    }
                }
                shot_bare = unsafe { cocoa::capture(web, 640.0, 360.0, &pts) };
                if real {
                    unsafe {
                        cocoa::set_hidden(web, false);
                        cocoa::pump(0.15);
                    }
                }
            } else if shot_tried == 1 && e.frames() >= 24 {
                shot_tried = 2;
                e.poke();
                loop {
                    let job = queue.lock().ok().and_then(|mut g| g.pop_front());
                    match job {
                        Some(j) => j(),
                        None => break,
                    }
                }
                unsafe { cocoa::pump(0.1) };
                shot = unsafe { cocoa::capture(web, 640.0, 360.0, &pts) };
            }
            if shot_tried == 2 && seen.lock().map(|g| g.iter().any(|x| matches!(x, Ev::Eof | Ev::Error(_)))).unwrap_or(false) {
                break;
            }
            if seen.lock().map(|g| g.iter().any(|x| matches!(x, Ev::Error(_)))).unwrap_or(false) {
                break;
            }
            unsafe { cocoa::pump(0.004) };
        }
        // A subtitle in the app's font: mpv's log (when asked to be chatty) says which font file it picked.
        let mut font_note: Option<String> = None;
        if crate::player::fonts_dir().is_some() {
            let srt = std::env::temp_dir().join("axon-test-subtitle.srt");
            if std::fs::write(&srt, "1\n00:00:00,000 --> 00:00:30,000\nAxon subtitle test\n").is_ok() {
                let _ = e.core.run(&["sub-add".to_string(), srt.to_string_lossy().to_string(), "select".to_string()]);
                let t_sub = Instant::now();
                while t_sub.elapsed() < Duration::from_millis(1500) {
                    e.poke();
                    loop {
                        let job = queue.lock().ok().and_then(|mut g| g.pop_front());
                        match job {
                            Some(j) => j(),
                            None => break,
                        }
                    }
                    unsafe { cocoa::pump(0.05) };
                }
                let tail = e.log(60);
                font_note = tail.split(" / ").filter(|l| l.contains("fontselect")).last().map(|l| l.to_string());
                if font_note.is_none() {
                    font_note = Some("no line about it in the log".to_string());
                }
            }
        }
        let mut notes = vec![format!("pictures drawn {} (web page: {})", e.frames(), if real { "a real WKWebView, see-through" } else { "a plain view" })];
        if let Some(l) = font_note {
            let found = l.contains("Inter-Medium");
            notes.push(format!("subtitle font: {}", l));
            if !found && l.contains("fontselect") {
                notes.push("THE SUBTITLE FONT WASN'T FOUND".to_string());
            }
        }
        let size = PROBE_SIZE.load(Ordering::SeqCst);
        notes.push(format!("picture buffer {} ({}x{}), brightest sample read back {}", PROBE_FBO.load(Ordering::SeqCst), size >> 16, size & 0xffff, PROBE_BRIGHT.load(Ordering::SeqCst)));
        if PROBE_BRIGHT.load(Ordering::SeqCst) == 0 {
            notes.push("NOTHING WAS DRAWN INTO THE PICTURE BUFFER".to_string());
        }
        if let Ok(g) = PROBE_INFO.lock() {
            for m in g.iter() {
                notes.push(m.clone());
            }
        }
        let sum = |c: &[u8; 3]| c[0] as i32 + c[1] as i32 + c[2] as i32;
        // smptebars: the top-left bar is light grey, the bottom-left one dark blue.
        let right_way = |p: &Vec<[u8; 3]>| sum(&p[0]) > sum(&p[1]) + 150;
        match &shot_bare {
            None => notes.push("window capture: not available here".to_string()),
            Some(p) => {
                notes.push(format!("window without the web page: top-left {:?}, bottom-left {:?}, top-right {:?}, top-middle {:?}", p[0], p[1], p[2], p[3]));
                if p.iter().all(|c| sum(c) < 12) {
                    notes.push("THE WINDOW SHOWS NO PICTURE".to_string());
                } else if sum(&p[1]) > sum(&p[0]) + 150 {
                    notes.push("THE PICTURE IS UPSIDE DOWN".to_string());
                } else if !right_way(p) {
                    notes.push("THE WINDOW SHOWS NO PICTURE (it shows something plain)".to_string());
                }
            }
        }
        if real {
            match &shot {
                None => notes.push("window capture with the web page: not available".to_string()),
                Some(p) => {
                    notes.push(format!("window with the web page: top-left {:?}, bottom-left {:?}, top-right {:?}, top-middle {:?}, red box {:?}", p[0], p[1], p[2], p[3], p[4]));
                    let r = p[4];
                    if !(r[0] > 180 && r[1] < 90 && r[2] < 90) {
                        notes.push("THE WEB PAGE IS NOT SHOWING OVER THE PICTURE".to_string());
                    }
                    if shot_bare.as_ref().map(|b| right_way(b)).unwrap_or(false) && !right_way(p) {
                        notes.push("THE WEB PAGE COVERS THE PICTURE".to_string());
                    }
                }
            }
        }
        let g = seen.lock().map(|g| g.clone()).unwrap_or_default();
        notes.push(format!("loaded {}", g.iter().filter(|x| matches!(x, Ev::Loaded)).count()));
        notes.push(format!("positions {}", g.iter().filter(|x| matches!(x, Ev::Pos { .. })).count()));
        notes.push(format!("eof {}", g.iter().filter(|x| matches!(x, Ev::Eof)).count()));
        notes.push(format!("errors {:?}", g.iter().filter_map(|x| if let Ev::Error(m) = x { Some(m.clone()) } else { None }).collect::<Vec<_>>()));
        notes.push(format!("log: {}", e.log(if std::env::var("AXON_MPV_LOG").is_ok() { 40 } else { 5 })));
        let drawn = e.frames();
        e.stop();
        // Whatever was left to do on the main thread when it stopped.
        loop {
            let job = queue.lock().ok().and_then(|mut g| g.pop_front());
            match job {
                Some(j) => j(),
                None => break,
            }
        }
        if drawn == 0 {
            notes.push("NO PICTURE WAS DRAWN".to_string());
        }
        Ok(notes)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn node(format: c_int, u: u64) -> Node {
        Node { u, format }
    }

    #[test]
    fn values_become_json() {
        let mut s = String::new();
        node_json(&node(NODE_FLAG, 1), 0, &mut s);
        assert_eq!(s, "true");
        let mut s = String::new();
        node_json(&node(NODE_INT64, (-5i64) as u64), 0, &mut s);
        assert_eq!(s, "-5");
        let mut s = String::new();
        node_json(&node(NODE_DOUBLE, 12.5f64.to_bits()), 0, &mut s);
        assert_eq!(s, "12.5");
        let mut s = String::new();
        node_json(&node(NODE_DOUBLE, f64::NAN.to_bits()), 0, &mut s);
        assert_eq!(s, "null");
        let c = CString::new("a \"b\"").unwrap();
        let mut s = String::new();
        node_json(&node(NODE_STRING, c.as_ptr() as usize as u64), 0, &mut s);
        assert_eq!(s, "\"a \\\"b\\\"\"");
        let mut s = String::new();
        node_json(&node(0, 0), 0, &mut s);
        assert_eq!(s, "null");
    }

    #[test]
    fn lists_and_maps_become_json() {
        let k1 = CString::new("id").unwrap();
        let k2 = CString::new("lang").unwrap();
        let v = CString::new("eng").unwrap();
        let vals = [node(NODE_INT64, 3), node(NODE_STRING, v.as_ptr() as usize as u64)];
        let keys = [k1.as_ptr(), k2.as_ptr()];
        let m = NodeList { num: 2, values: vals.as_ptr(), keys: keys.as_ptr() };
        let mut s = String::new();
        node_json(&node(NODE_MAP, &m as *const NodeList as usize as u64), 0, &mut s);
        assert_eq!(s, "{\"id\":3,\"lang\":\"eng\"}");
        let items = [node(NODE_MAP, &m as *const NodeList as usize as u64), node(NODE_FLAG, 0)];
        let a = NodeList { num: 2, values: items.as_ptr(), keys: std::ptr::null() };
        let mut s = String::new();
        node_json(&node(NODE_ARRAY, &a as *const NodeList as usize as u64), 0, &mut s);
        assert_eq!(s, "[{\"id\":3,\"lang\":\"eng\"},false]");
    }

    #[test]
    fn what_the_page_asks_becomes_mpv_words() {
        let s = |x: &str| Arg::Str(x.to_string());
        assert_eq!(to_mpv(&[s("set_property"), s("pause"), Arg::Bool(true)]).unwrap(), vec!["set", "pause", "yes"]);
        assert_eq!(to_mpv(&[s("set_property"), s("sid"), s("no")]).unwrap(), vec!["set", "sid", "no"]);
        assert_eq!(to_mpv(&[s("set_property"), s("aid"), Arg::Num(2.0)]).unwrap(), vec!["set", "aid", "2"]);
        assert_eq!(to_mpv(&[s("seek"), Arg::Num(90.5), s("absolute")]).unwrap(), vec!["seek", "90.5", "absolute"]);
        assert_eq!(to_mpv(&[s("cycle"), s("pause")]).unwrap(), vec!["cycle", "pause"]);
        assert_eq!(to_mpv(&[s("add"), s("sub-delay"), Arg::Num(-0.1)]).unwrap(), vec!["add", "sub-delay", "-0.1"]);
        assert_eq!(
            to_mpv(&[s("sub-add"), s("https://x.test/a.srt"), s("select"), s("online 1"), s("en")]).unwrap(),
            vec!["sub-add", "https://x.test/a.srt", "select", "online 1", "en"]
        );
    }

    #[test]
    fn what_the_page_may_not_ask_is_refused() {
        let s = |x: &str| Arg::Str(x.to_string());
        assert!(to_mpv(&[s("run"), s("/bin/sh")]).is_err());
        assert!(to_mpv(&[s("loadfile"), s("/etc/passwd")]).is_err());
        assert!(to_mpv(&[s("set_property"), s("script-opts"), s("x")]).is_err());
        assert!(to_mpv(&[s("sub-add"), s("file:///etc/passwd")]).is_err());
    }
}
