/* Axon's player: a full-screen layer over the page, not a small window.
 *
 * It plays in this window's own <video> (browsers), or in the Axon player (mpv) in the Mac app. Either way
 * the controls are Axon's: play and pause, seek, skip intro and recap, next episode, subtitles and sound
 * menus (with the subtitle style), the other versions of the file, and what the file is (Stream info).
 * What each player can do sits behind the same few calls (see videoEngine here and engine() in mac.js).
 *
 * It uses what app.js defines (sources, progress, prefs); app.js starts it with play(item).
 */
(function () {
  'use strict';
  const q = (id) => document.getElementById(id);
  let P = null; // the player on screen, if any

  // ------------------------------------------------------------------ languages
  const LANGS = [
    ['en', 'English', ['eng', 'en']], ['es', 'Spanish', ['spa', 'es']], ['fr', 'French', ['fre', 'fra', 'fr']], ['de', 'German', ['ger', 'deu', 'de']],
    ['it', 'Italian', ['ita', 'it']], ['pt', 'Portuguese', ['por', 'pt']], ['nl', 'Dutch', ['dut', 'nld', 'nl']], ['pl', 'Polish', ['pol', 'pl']],
    ['ru', 'Russian', ['rus', 'ru']], ['ja', 'Japanese', ['jpn', 'ja']], ['ko', 'Korean', ['kor', 'ko']], ['zh', 'Chinese', ['chi', 'zho', 'zh']],
    ['ar', 'Arabic', ['ara', 'ar']], ['hi', 'Hindi', ['hin', 'hi']], ['tr', 'Turkish', ['tur', 'tr']], ['sv', 'Swedish', ['swe', 'sv']],
    ['da', 'Danish', ['dan', 'da']], ['no', 'Norwegian', ['nor', 'nob', 'no']], ['fi', 'Finnish', ['fin', 'fi']], ['el', 'Greek', ['gre', 'ell', 'el']],
  ];
  const langName = (code) => { if (!code) return ''; const c = String(code).toLowerCase(); const l = LANGS.find((x) => x[2].includes(c)); return l ? l[1] : String(code).toUpperCase(); };
  const langIs = (code, want) => { const l = LANGS.find((x) => x[0] === want); return !!l && l[2].includes(String(code || '').toLowerCase()); };

  // ------------------------------------------------------------------ subtitle style (the choices live in Settings and in the player's Subtitles menu)
  const SUB = {
    // mpv's sizes follow the TV's (a fraction of the picture's height, in mpv's scale of a 720-high picture); the rem ones are for a <video>.
    sizes: [['Small', 24, '0.9rem'], ['Medium', 31, '1.2rem'], ['Large', 37, '1.55rem'], ['Extra large', 45, '2rem']],
    colors: [['white', 'White', '#FFFFFF'], ['yellow', 'Yellow', '#FFE45E'], ['cyan', 'Cyan', '#7FE7FF'], ['green', 'Green', '#9BFF9B']],
    styles: [['outline', 'Outline'], ['shadow', 'Shadow'], ['box', 'Dark box']],
    fonts: [['sans', 'Default (Inter)', 'Inter Medium', 'Inter,system-ui,-apple-system,Helvetica,Arial,sans-serif'], ['serif', 'Serif', 'Georgia', 'Georgia,serif'], ['mono', 'Monospace', 'Menlo', 'Menlo,Consolas,monospace']],
    positions: [['bottom', 'Bottom', 100], ['raised', 'Raised', 92], ['high', 'High', 82]],
  };
  const pick = (list, key, fallback = 0) => list.find((x) => x[0] === key) || list[fallback];
  /** What mpv is told: its own sub-* settings. */
  function mpvStyle() {
    const size = SUB.sizes[Math.max(0, Math.min(3, Number(pref('subSize'))))] || SUB.sizes[1];
    const col = pick(SUB.colors, pref('subColor'))[2];
    const font = pick(SUB.fonts, pref('subFont'))[2];
    const pos = pick(SUB.positions, pref('subPos'))[2];
    const st = pref('subStyle');
    const k = (n) => Math.round(size[1] * n * 10) / 10;   // outline and shadow grow and shrink with the text
    const edge = st === 'box'
      ? { 'sub-border-style': 'background-box', 'sub-border-size': k(0.022), 'sub-shadow-offset': 0, 'sub-back-color': '#C0000000' }
      : st === 'shadow'
        ? { 'sub-border-style': 'outline-and-shadow', 'sub-border-size': k(0.011), 'sub-shadow-offset': k(0.055), 'sub-shadow-color': '#B0000000', 'sub-back-color': '#00000000' }
        : { 'sub-border-style': 'outline-and-shadow', 'sub-border-size': k(0.055), 'sub-border-color': '#FF000000', 'sub-shadow-offset': 0, 'sub-back-color': '#00000000' };
    return { 'sub-font-size': size[1], 'sub-color': col, 'sub-font': font, 'sub-pos': pos, ...edge };
  }
  /** What a <video> is told: the ::cue rule. */
  function cueCss() {
    const size = SUB.sizes[Math.max(0, Math.min(3, Number(pref('subSize'))))] || SUB.sizes[1];
    const st = pref('subStyle');
    const shadow = st === 'box' ? 'none' : st === 'shadow' ? '2px 2px 4px rgba(0,0,0,.9)' : '-1.5px -1.5px 0 #000,1.5px -1.5px 0 #000,-1.5px 1.5px 0 #000,1.5px 1.5px 0 #000,0 0 5px #000';
    return `video::cue{font-size:${size[2]};color:${pick(SUB.colors, pref('subColor'))[2]};font-family:${pick(SUB.fonts, pref('subFont'))[3]};${pick(SUB.fonts, pref('subFont'))[0] === 'sans' ? 'font-weight:500;' : ''}background:${st === 'box' ? 'rgba(0,0,0,.75)' : 'transparent'};text-shadow:${shadow};}`;
  }
  /** How a sample line looks with the chosen style (for the preview in Settings). */
  function previewCss() {
    const size = SUB.sizes[Math.max(0, Math.min(3, Number(pref('subSize'))))] || SUB.sizes[1];
    const st = pref('subStyle');
    const shadow = st === 'box' ? 'none' : st === 'shadow' ? '2px 2px 4px rgba(0,0,0,.9)' : '-1.5px -1.5px 0 #000,1.5px -1.5px 0 #000,-1.5px 1.5px 0 #000,1.5px 1.5px 0 #000,0 0 5px #000';
    return `font-size:${size[2]};color:${pick(SUB.colors, pref('subColor'))[2]};font-family:${pick(SUB.fonts, pref('subFont'))[3]};${pick(SUB.fonts, pref('subFont'))[0] === 'sans' ? 'font-weight:500;' : ''}background:${st === 'box' ? 'rgba(0,0,0,.75)' : 'transparent'};text-shadow:${shadow};`;
  }
  const opt = (list, cur, label = (x) => x[1]) => list.map((x) => `<option value="${x[0]}"${String(cur) === String(x[0]) ? ' selected' : ''}>${esc(label(x))}</option>`).join('');
  /** The five subtitle style choices as drop-downs; [pre] makes their ids unique. */
  function styleFields(pre) {
    const f = (id, name, list, cur) => `<div class="field"><label for="${pre}${id}">${name}</label><select id="${pre}${id}">${opt(list, cur)}</select></div>`;
    return f('Size', 'Size', SUB.sizes.map((s, i) => [i, s[0]]), Number(pref('subSize')))
      + f('Color', 'Colour', SUB.colors, pref('subColor')) + f('Style', 'Style', SUB.styles, pref('subStyle'))
      + f('Font', 'Font', SUB.fonts, pref('subFont')) + f('Pos', 'Position', SUB.positions, pref('subPos'));
  }
  const STYLE_PREFS = [['Size', 'subSize', Number], ['Color', 'subColor', String], ['Style', 'subStyle', String], ['Font', 'subFont', String], ['Pos', 'subPos', String]];
  function wireStyle(pre, changed) {
    for (const [id, name, cast] of STYLE_PREFS) {
      const el = q(pre + id);
      if (el) el.onchange = () => { setPref(name, cast(el.value)); if (changed) changed(); };
    }
  }
  const langOptions = (cur, any) => (any ? `<option value="">${any}</option>` : '') + LANGS.map((l) => `<option value="${l[0]}"${cur === l[0] ? ' selected' : ''}>${l[1]}</option>`).join('');

  // ------------------------------------------------------------------ intro, recap and credits (IntroDB, the same timings the TV uses)
  const ext = (url, init) => (window.__TAURI__ && window.__TAURI__.http && window.__TAURI__.http.fetch ? window.__TAURI__.http.fetch(url, init) : fetch(url, init));
  const segCache = new Map();
  async function segmentsFor(item) {
    const imdb = (/^(tt\d{7,9})/.exec(item.id || '') || [])[1];
    if (!imdb) return null;
    if (segCache.has(item.id)) return segCache.get(item.id);
    const part = item.type === 'series' && item.season != null ? `season=${item.season}&episode=${item.episode}` : 'is_movie=true';
    let out = null;
    try {
      const r = await ext(`https://api.introdb.app/segments?imdb_id=${imdb}&${part}`);
      if (r && r.ok) {
        const o = await r.json();
        const seg = (n) => { const x = o && o[n]; return x && x.start_ms >= 0 && x.end_ms > x.start_ms ? { s: x.start_ms / 1000, e: x.end_ms / 1000 } : null; };
        out = { intro: seg('intro'), recap: seg('recap'), outro: seg('outro') };
      }
    } catch (e) { out = null; }
    segCache.set(item.id, out);
    return out;
  }

  // ------------------------------------------------------------------ online subtitles (OpenSubtitles through the Stremio add-on, like the TV)
  const SUBS_ADDON = 'https://opensubtitles-v3.strem.io';
  const subCache = new Map();
  async function onlineSubs(item) {
    if (!/^tt\d{7,9}/.test(item.id || '')) return [];
    if (subCache.has(item.id)) return subCache.get(item.id);
    let out = [];
    try {
      const r = await ext(`${SUBS_ADDON}/subtitles/${item.type === 'series' ? 'series' : 'movie'}/${encodeURIComponent(item.id)}.json`);
      if (r && r.ok) {
        const o = await r.json();
        out = ((o && o.subtitles) || []).filter((x) => x && /^https?:/.test(x.url || '') && x.lang).map((x) => ({ url: x.url, lang: String(x.lang).toLowerCase() }));
      }
    } catch (e) { out = []; }
    subCache.set(item.id, out);
    return out;
  }
  /** SubRip text -> WebVTT, the one text format a <video> shows. */
  function toVtt(txt) {
    const t = String(txt).replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n');
    if (/^\s*WEBVTT/.test(t)) return t;
    return 'WEBVTT\n\n' + t.replace(/(\d\d:\d\d:\d\d),(\d{3})/g, '$1.$2').replace(/\{\\an?\d\}/g, '');
  }

  // ------------------------------------------------------------------ the player in this window (a <video>)
  function videoEngine(vid, on) {
    const cueStyle = document.getElementById('cueStyle') || Object.assign(document.head.appendChild(document.createElement('style')), { id: 'cueStyle' });
    const tt = () => (vid.textTracks ? [...vid.textTracks].filter((t) => t.kind === 'subtitles' || t.kind === 'captions') : []);
    const at = () => (vid.audioTracks ? [...vid.audioTracks] : []);
    const name = (t, i) => [langName(t.language), t.label && t.label !== langName(t.language) ? t.label : ''].filter(Boolean).join(' · ') || 'Track ' + (i + 1);
    const eng = {
      name: 'video', kind: 'video',
      load(url, from) {
        vid.querySelectorAll('track').forEach((t) => { URL.revokeObjectURL(t.src); t.remove(); });
        vid.src = url;
        vid.load();
        vid.onloadedmetadata = () => {
          if (from > 0 && from < vid.duration - 10) vid.currentTime = from;
          vid.play().catch(() => {});
          eng.applyStyle();
          on.start();
          setTimeout(on.tracks, 300);
        };
        vid.onerror = () => on.error("That version doesn't play here.");
      },
      started: () => vid.readyState >= 1,
      closed: () => false,
      time: () => vid.currentTime || 0,
      dur: () => (isFinite(vid.duration) ? vid.duration : 0),
      playing: () => !vid.paused && !vid.ended,
      stop() { vid.pause(); vid.removeAttribute('src'); vid.load(); },
      wire() {
        vid.ontimeupdate = on.time; vid.onpause = on.pause; vid.onplay = on.pause; vid.onended = on.end;
        vid.onwaiting = () => on.buffering && on.buffering(true); vid.onplaying = () => on.buffering && on.buffering(false);
        if (vid.textTracks) vid.textTracks.onaddtrack = on.tracks;
      },
      seek(t) { vid.currentTime = Math.max(0, t); },
      toggle() { if (vid.paused) vid.play().catch(() => {}); else vid.pause(); },
      volume: () => (vid.muted ? 0 : vid.volume),
      setVolume(v) { vid.muted = false; vid.volume = Math.max(0, Math.min(1, v)); },
      tracks() {
        return {
          subs: tt().map((t, i) => ({ id: i, lang: t.language, forced: false, label: name(t, i), on: t.mode === 'showing' })),
          audio: at().map((t, i) => ({ id: i, lang: t.language, label: name(t, i), on: !!t.enabled })),
        };
      },
      setSub(id) { tt().forEach((t, i) => { t.mode = i === id ? 'showing' : 'disabled'; }); },
      /** A subtitle file from the internet (text) added to this video and switched on. */
      async addSub(url, lang, label) {
        const r = await ext(url);
        if (!r || !r.ok) throw new Error('subtitle download failed');
        const blob = URL.createObjectURL(new Blob([toVtt(await r.text())], { type: 'text/vtt' }));
        const tr = document.createElement('track');
        tr.kind = 'subtitles'; tr.label = label; tr.srclang = (LANGS.find((x) => x[2].includes(lang)) || [lang])[0]; tr.src = blob;
        vid.appendChild(tr);
        tt().forEach((t) => { t.mode = 'disabled'; });
        tr.track.mode = 'showing';
        return true;
      },
      setAudio(id) { at().forEach((t, i) => { t.enabled = i === id; }); },
      applyStyle() { cueStyle.textContent = cueCss(); },
      delay: null,
      stats() {
        const out = [];
        if (vid.videoWidth) out.push(['Picture', `${vid.videoWidth} × ${vid.videoHeight}`]);
        const qlt = vid.getVideoPlaybackQuality && vid.getVideoPlaybackQuality();
        if (qlt) out.push(['Frames dropped', `${qlt.droppedVideoFrames} of ${qlt.totalVideoFrames}`]);
        if (vid.buffered && vid.buffered.length) out.push(['Buffered', clock(vid.buffered.end(vid.buffered.length - 1)) + ' in']);
        return out;
      },
    };
    return eng;
  }

  // ------------------------------------------------------------------ playing
  async function play(item, chosen = null, o = {}) {
    if (!hasSources()) return needTorBox();
    closePlayer(o.keep);
    clearInterval(upNextTimer);
    await progress.load();
    const saved = progress.get(item.id);
    const startAt = !item.fromStart && saved && !saved.watched && saved.pos > 30 ? saved.pos : 0;
    const mpv = playerChoice() === 'mpv';
    const root = document.documentElement;
    if (mpv && !(await ensurePlayer(item.label, () => play(item, chosen)))) { root.classList.remove('embedplay'); return; }
    // The Mac app can play inside its own window (beta): the video is drawn under the page, which is see-through.
    const embed = mpv && !!(await window.AxonDesktop.canEmbed());
    if (!embed) root.classList.remove('embedplay');

    // ---- the layer
    const el = q('pl');
    el.hidden = false;
    el.className = 'pl ' + (embed ? 'embed' : mpv ? 'remote' : 'video');
    document.body.classList.add(mpv && !embed ? 'remotebar' : 'playing');
    if (embed) root.classList.add('embedplay');
    let fsWin = false;
    el.innerHTML = `
      <div class="pl-stage" id="plStage">${mpv ? '<div id="vid"></div>' : '<video id="vid" playsinline preload="auto"></video>'}</div>
      <div class="pl-top"><button class="plbtn" id="plBack" aria-label="Close the player">${icon.back}</button>
        <div class="pl-title"><b>${esc(item.label)}</b>${item.epName ? `<span>${esc(item.epName)}</span>` : ''}<span class="pl-now" id="now"></span><span class="pl-state" id="plState"></span></div></div>
      <div class="pl-msg" id="plMsg"><div class="spin"></div></div>
      <button class="pl-skip" id="plSkip" hidden></button>
      <div class="pl-up" id="plUp" hidden></div>
      <div class="pl-bottom">
        <div class="pl-seek"><span id="plT">0:00</span><input type="range" id="plRange" min="0" max="1000" value="0" step="1" aria-label="Seek"><span id="plD"></span></div>
        <div class="pl-btns">
          <button class="plbtn" id="plRew" aria-label="Back 10 seconds">${icon.rew}</button>
          <button class="plbtn big" id="plPlay" aria-label="Play or pause">${icon.pause}</button>
          <button class="plbtn" id="plFwd" aria-label="Forward 10 seconds">${icon.fwd}</button>
          <button class="plbtn" id="plNext" aria-label="Next episode" hidden>${icon.next}</button>
          <span class="grow"></span>
          <button class="plbtn" id="plSubs" aria-label="Subtitles">${icon.subs}</button>
          <button class="plbtn" id="plAudio" aria-label="Sound">${icon.audio}</button>
          <button class="plbtn" id="plVers" aria-label="Other versions">${icon.list}</button>
          <button class="plbtn" id="plInfo" aria-label="Stream info">${icon.info}</button>
          <button class="plbtn" id="plFull" aria-label="Full screen"${embed || document.fullscreenEnabled ? '' : ' hidden'}>${icon.full}</button>
        </div></div>
      <div class="pl-panel" id="plPanel" hidden></div>`;
    const vid = q('vid');
    let closed = false, idx = -1, watchdog = 0, lastSave = 0, startedAt = 0, counted = false, shown = 12, starting = false;
    let panel = null, panelTimer = 0, idleT = 0, seeking = false, seekTo = 0, applied = false;
    let nextItem = null, upTimer = 0, upShown = false, upDismissed = false, endShown = false, seg = null;
    let online = [], onlineDone = false, wantOnline = false, subLangMenu = null;
    const addedSubs = new Set();
    const skipped = new Set();
    const failed = new Set();
    const notThere = [];
    let list = [], rk = null;
    const current = () => list[idx];
    const say = (html) => { const m = q('plMsg'); if (m) { m.innerHTML = html; m.hidden = !html; } };

    // ---- the engine and what it tells us
    const on = {
      closed() { if (starting) return; save(false); paint(); },
      start() {
        clearTimeout(watchdog); starting = false; applied = false;
        say(''); paint();
        const s = current();
        addedSubs.clear(); wantOnline = false;
        if (!counted && s) { counted = true; noteSource(s, 'ok', Date.now() - startedAt); setLastSource(item, s); }
        if (eng.applyStyle) eng.applyStyle();
        showControls();
        setTimeout(on.tracks, 400);
      },
      error(why) { const s = current(); if (s) noteSource(s, 'fail'); next(why); },
      // Playing inside the window couldn't start on this Mac (mac.js has turned it off): start again in the player's own window.
      embedFailed(why) { toast("Playing inside the window didn't work here, so Axon is using the player window instead. (Settings, Axon for Mac, says why.)"); closeNow(); play(item, chosen); },
      time() { paint(); tick(); if (el.classList.contains('idle')) hideCursor(); if (Date.now() - lastSave > 15000 && eng.playing()) { lastSave = Date.now(); save(false); } },
      pause() { paint(); showControls(); save(false); },
      end() { save(false); paint(); finish(); },
      buffering(b) { say(b ? '<div class="spin"></div>' : ''); },
      tracks() { chooseTracks(); if (panel === 'subs' || panel === 'audio') drawPanel(); },
    };
    if (mpv && window.AxonDesktop.ready) await window.AxonDesktop.ready;
    if (closed) return;
    const eng = mpv ? window.AxonDesktop.engine(on, { embed }) : videoEngine(vid, on);
    if (eng.limited) el.classList.add('limited');
    const save = (leaving) => { const s = current(); if (s && eng.dur()) progress.save(item, eng.time(), eng.dur(), s.release, leaving); };

    // ---- tracks: the preferred language of subtitles and sound, once they are known
    function chooseTracks() {
      const t = eng.tracks();
      if (applied || (mpv && !t.subs.length && !t.audio.length)) return;
      applied = true;
      const wantA = pref('audioLang');
      if (wantA) { const a = t.audio.find((x) => langIs(x.lang, wantA)); if (a && !a.on) eng.setAudio(a.id); }
      if (pref('subs') !== false) {
        const wantS = pref('subLang') || 'en';
        const cands = t.subs.filter((x) => langIs(x.lang, wantS));
        const full = cands.filter((x) => !x.forced);
        const s = full[0] || cands[0];
        if (s) { if (!s.on) eng.setSub(s.id); } else { eng.setSub(null); wantOnline = true; tryOnline(); }
      } else eng.setSub(null);
    }
    /** Nothing inside the file in your language: use the first online subtitle in it, if any. */
    function tryOnline() {
      if (!wantOnline || !onlineDone) return;
      wantOnline = false;
      const want = pref('subLang') || 'en';
      const c = online.find((x) => langIs(x.lang, want));
      if (c) addOnline(c, true);
    }
    async function addOnline(c, quiet) {
      if (!eng.addSub || addedSubs.has(c.url)) return;
      try {
        const n = online.filter((x) => x.lang === c.lang).indexOf(c) + 1;
        await eng.addSub(c.url, c.lang, `online ${n}`);
        addedSubs.add(c.url);
        if (panel === 'subs') setTimeout(drawPanel, 150);
      } catch (e) { if (!quiet) toast("Couldn't load that subtitle."); }
    }

    // ---- what is on the controls
    const paint = () => {
      if (closed) return;
      const t = eng.time(), d = eng.dur();
      const range = q('plRange'); if (!range) return;
      if (!seeking) { range.value = d ? Math.round((t / d) * 1000) : 0; range.style.setProperty('--p', (d ? (t / d) * 100 : 0) + '%'); }
      q('plT').textContent = clock(seeking ? seekTo : t);
      q('plD').textContent = d ? clock(d) : '';
      q('plPlay').innerHTML = eng.playing() ? icon.pause : icon.play;
      if (mpv && !embed) {
        const st = q('plState');
        if (st) st.textContent = eng.closed() ? 'The player window was closed' : !eng.started() ? 'Starting the player…' : (eng.playing() ? 'Playing' : 'Paused') + ' in the Axon player window' + (eng.limited ? ' · update the Mac app (Settings) for more controls here' : '');
        if (eng.closed() && !starting) { say('<div>The player window was closed.</div><button class="btn" id="mpvAgain">Play again</button>'); const a = q('mpvAgain'); if (a) a.onclick = () => start(idx, eng.time()); }
      }
    };
    // The controls (and the mouse pointer) go a few seconds after the last press or mouse move. Always being
    // counted down to, and asked again if it can't be yet (paused, loading, a panel open), so nothing that happens
    // in between can leave them up for the rest of the film.
    const showControls = () => {
      el.classList.remove('idle');
      clearTimeout(idleT);
      if (!mpv || embed) idleT = setTimeout(goIdle, 3200);
    };
    const goIdle = () => {
      clearTimeout(idleT);
      if (closed) return;
      if (!eng.playing() || panel || seeking) { idleT = setTimeout(goIdle, 1000); return; }
      el.classList.add('idle');
      hideCursor(true);
    };
    let cursorAt = 0, mouseHere = false;
    /** The Mac app hides the pointer itself: again now and then, as macOS can bring it back without a move. */
    const hideCursor = (now) => {
      if (!mouseHere || !window.AxonDesktop || !window.AxonDesktop.hideCursor || !document.hasFocus()) return;
      if (!now && Date.now() - cursorAt < 2000) return;
      cursorAt = Date.now();
      window.AxonDesktop.hideCursor();
    };
    let wasIdle = false, mx = -1, my = -1;
    el.onpointermove = (e) => {
      mouseHere = e.pointerType !== 'touch';
      // Safari's engine sends a "move" with the pointer standing still whenever the page changes under it (the
      // controls fading out, say), which brought them straight back.
      if (e.clientX === mx && e.clientY === my) return;
      mx = e.clientX; my = e.clientY;
      showControls();
    };
    el.onpointerleave = () => { mouseHere = false; };
    el.onpointerdown = () => { wasIdle = el.classList.contains('idle'); showControls(); };

    // ---- intro, recap, credits and what comes next
    const tick = () => {
      if (closed) return;
      const t = eng.time(), d = eng.dur();
      let hit = null, which = '';
      if (seg) for (const k of ['intro', 'recap']) { const s = seg[k]; if (s && t >= s.s - 0.5 && t < s.e - 1) { hit = s; which = k; } }
      const how = which ? pref(which === 'intro' ? 'skipIntro' : 'skipRecap') : 'off';
      const btn = q('plSkip');
      if (hit && how === 'auto' && !skipped.has(which)) { skipped.add(which); eng.seek(hit.e); toast(which === 'intro' ? 'Skipped the intro' : 'Skipped the recap'); }
      else if (hit && how !== 'off') { btn.hidden = false; btn.textContent = which === 'intro' ? 'Skip intro' : 'Skip recap'; btn.onclick = () => { eng.seek(hit.e); btn.hidden = true; }; }
      else btn.hidden = true;
      // The credits: the next episode is offered while they roll (when the timings are known).
      const out = seg && seg.outro;
      if (nextItem && out && d && out.s > d * 0.5 && t >= out.s && !upShown && !upDismissed) offerNext(true);
      if (upShown && out && t < out.s - 3) hideNext();
    };
    function hideNext() { clearInterval(upTimer); upShown = false; const u = q('plUp'); if (u) u.hidden = true; }
    function offerNext(counting) {
      if (!nextItem || upShown) return;
      upShown = true;
      const auto = counting && pref('nextep') !== false;
      let left = 10;
      const u = q('plUp');
      const code = epCode(nextItem.season, nextItem.episode);
      u.hidden = false;
      u.innerHTML = `<div class="faint small">Up next</div><div class="unt">${esc(code)} · ${esc(nextItem.epName || 'Episode ' + nextItem.episode)}</div>
        <div class="btns"><button class="btn primary" id="unGo">${icon.play} Play now${auto ? ` · <span id="unN">${left}</span>` : ''}</button><button class="btn" id="unNo">Cancel</button></div>`;
      if (mpv && window.AxonDesktop.osd) window.AxonDesktop.osd(`Up next · ${code} · ${nextItem.epName || 'Episode ' + nextItem.episode}`);
      const go2 = () => { clearInterval(upTimer); play({ ...nextItem, fromStart: true }, null, { keep: true }); };
      q('unGo').onclick = go2;
      q('unNo').onclick = () => { upDismissed = true; hideNext(); };
      if (auto) {
        upTimer = setInterval(() => { left--; const n = q('unN'); if (n) n.textContent = left; if (left <= 0) go2(); }, 1000);
        upNextTimer = upTimer;
      }
    }
    /** The file ended: the next episode, or something else to watch. */
    async function finish() {
      if (item.type === 'series' && nextItem) { if (!upDismissed && !upShown) offerNext(true); return; }
      if (pref('suggest') === false || endShown) return;
      endShown = true;
      const m = await meta(item.type === 'series' ? 'series' : 'movie', item.metaId);
      const g = m && (m.genres || [])[0];
      let more = g ? await catalog(item.type === 'series' ? 'series' : 'movie', 'top', `genre=${encodeURIComponent(g)}`) : [];
      more = more.filter((x) => x.id !== item.metaId && kidsOk(x)).slice(0, 6);
      if (closed || !more.length) return;
      setPanel('end');
    }
    if (item.type === 'series') meta('series', item.metaId).then((m) => { const n = m && nextEpisode(m, item.season, item.episode); if (n) { nextItem = episodeItem(m, n); const b = q('plNext'); if (b) { b.hidden = false; b.onclick = () => play({ ...nextItem, fromStart: true }, null, { keep: true }); } } });
    segmentsFor(item).then((s) => { seg = s; tick(); });
    onlineSubs(item).then((l) => { online = l; onlineDone = true; if (!closed) { tryOnline(); if (panel === 'subs') drawPanel(); } });

    // ---- the side panel: subtitles, sound, versions, stream info
    const row = (label, sub, on2, attr) => `<button class="plrow${on2 ? ' on' : ''}" ${attr}><span class="chk">${on2 ? icon.check : ''}</span><span class="lbl">${esc(label)}${sub ? `<small>${esc(sub)}</small>` : ''}</span></button>`;
    function setPanel(name) {
      if (panel === name) name = null;
      panel = name;
      clearInterval(panelTimer);
      const p = q('plPanel');
      p.hidden = !name;
      el.classList.toggle('paneled', !!name);
      for (const [id, n] of [['plSubs', 'subs'], ['plAudio', 'audio'], ['plVers', 'vers'], ['plInfo', 'info']]) q(id).classList.toggle('on', panel === n);
      if (name) { drawPanel(); if (name === 'info') panelTimer = setInterval(drawPanel, 1000); }
      showControls();
    }
    function drawPanel() {
      const p = q('plPanel'); if (!p || !panel) return;
      const head = (t) => `<div class="pl-ph"><b>${t}</b><button class="plbtn" id="plClose" aria-label="Close">${icon.x}</button></div>`;
      if (panel === 'subs') {
        const t = eng.tracks();
        const langs = [...new Set(online.map((x) => x.lang))];
        const wantL = subLangMenu || (langs.find((l) => langIs(l, pref('subLang') || 'en')) || langs[0]);
        const here = online.filter((x) => x.lang === wantL && !addedSubs.has(x.url)).slice(0, 8);
        p.innerHTML = head('Subtitles') + `<div class="plrows">${row('Off', '', !t.subs.some((x) => x.on), 'data-sub="-1"')}${t.subs.map((x) => row(x.label, '', x.on, `data-sub="${x.id}"`)).join('')}</div>
          ${!onlineDone ? '<p class="faint small" style="margin:6px 4px 12px">Looking for subtitles online…</p>' : online.length ? `<div class="field" style="margin-top:10px"><label for="plSubLang">More subtitles, online</label><select id="plSubLang">${langs.map((l) => `<option value="${l}"${l === wantL ? ' selected' : ''}>${esc(langName(l))}</option>`).join('')}</select></div>
          <div class="plrows">${here.map((x, i) => row(`${langName(x.lang)} · online ${online.filter((y) => y.lang === x.lang).indexOf(x) + 1}`, '', false, `data-ext="${online.indexOf(x)}"`)).join('')}</div>`
          : (t.subs.length ? '' : `<p class="faint small" style="margin:6px 4px 12px">${mpv ? 'No subtitles found for this one.' : 'No subtitles found for this one, and the file has none this window can show.'}</p>`)}
          ${eng.delay ? `<div class="pl-delay"><span>Timing</span><button class="btn small" id="sdM">−0.1 s</button><span id="sdV">${(eng.delay() || 0).toFixed(1)} s</span><button class="btn small" id="sdP">+0.1 s</button></div>` : ''}
          <details class="pl-style"><summary>Style</summary>${styleFields('ps')}<p class="faint small">Text subtitles. Ones that carry their own look (some anime) keep it.</p></details>`;
        p.querySelectorAll('[data-sub]').forEach((b) => b.onclick = () => { const i = Number(b.dataset.sub); eng.setSub(i < 0 ? null : i); setTimeout(drawPanel, 150); });
        p.querySelectorAll('[data-ext]').forEach((b) => b.onclick = () => addOnline(online[Number(b.dataset.ext)], false));
        const sl = q('plSubLang'); if (sl) sl.onchange = () => { subLangMenu = sl.value; drawPanel(); };
        wireStyle('ps', () => eng.applyStyle && eng.applyStyle());
        if (eng.delay) { q('sdM').onclick = () => { eng.addDelay(-0.1); setTimeout(drawPanel, 150); }; q('sdP').onclick = () => { eng.addDelay(0.1); setTimeout(drawPanel, 150); }; }
      } else if (panel === 'audio') {
        const t = eng.tracks();
        p.innerHTML = head('Sound') + (t.audio.length
          ? `<div class="plrows">${t.audio.map((x) => row(x.label, '', x.on, `data-aud="${x.id}"`)).join('')}</div>`
          : `<p class="faint small" style="margin:6px 4px">${mpv ? 'This version has one sound track.' : 'This window can only switch sound where the browser allows it (Safari does). The Axon player in the Mac app lists them all.'}</p>`)
          + (eng.setVolume ? `<div class="pl-delay"><span>Volume</span><input type="range" id="plVol" min="0" max="100" value="${Math.round((eng.volume() || 0) * 100)}"></div>` : '');
        p.querySelectorAll('[data-aud]').forEach((b) => b.onclick = () => { eng.setAudio(Number(b.dataset.aud)); setTimeout(drawPanel, 150); });
        const v = q('plVol'); if (v) v.oninput = () => eng.setVolume(Number(v.value) / 100);
      } else if (panel === 'vers') {
        p.innerHTML = head(`Versions <span class="faint small">${list.length}</span>`) + `<div class="faint small" style="margin:0 4px 8px">No sound or stuck? Pick another one.</div><div class="srclist" id="vers"></div>`;
        drawList();
      } else if (panel === 'info') {
        const s = current() || {};
        const rows = [['Playing in', mpv ? 'The Axon player' : 'This window'], ['Quality', s.res ? qLabel(s.res) : ''], ['Size', s.gb ? fmtSize(s.gb) : ''], ['From', s.source || ''], ['Release', s.release || ''], ...(eng.stats ? eng.stats() : [])].filter((r) => r[1]);
        p.innerHTML = head('Stream info') + `<div class="plinfo">${rows.map(([a, b]) => `<div><span>${esc(a)}</span><b>${esc(String(b))}</b></div>`).join('')}</div>`;
      } else if (panel === 'end') {
        p.innerHTML = head('Watch next') + '<div class="plmore" id="plMore"><div class="spin"></div></div>';
        suggestions();
      }
      const c = q('plClose'); if (c) c.onclick = () => setPanel(null);
    }
    async function suggestions() {
      const m = await meta(item.type === 'series' ? 'series' : 'movie', item.metaId);
      const g = m && (m.genres || [])[0];
      const more = (g ? await catalog(item.type === 'series' ? 'series' : 'movie', 'top', `genre=${encodeURIComponent(g)}`) : []).filter((x) => x.id !== item.metaId && kidsOk(x)).slice(0, 6);
      const box = q('plMore'); if (!box) return;
      box.innerHTML = more.length ? more.map(posterHtml).join('') : '<p class="faint small">Nothing to suggest.</p>';
    }

    // ---- the list of versions, and moving between them
    function drawList() {
      const box = q('vers'); if (!box) return;
      box.innerHTML = list.slice(0, shown).map((s, i) => srcRow(s, i, { playing: i === idx && !failed.has(i), failed: failed.has(i), noDl: true })).join('')
        + (list.length > shown ? `<button class="btn block" id="verMore" style="margin-top:2px">Show all ${list.length}</button>` : '');
      box.querySelectorAll('.src').forEach((b) => b.onclick = () => {
        const i = Number(b.dataset.i);
        if (failed.has(i) || i === idx) return;
        const cur = current();
        // Switching away soon after it started counts against that source.
        if (cur && counted && Date.now() - startedAt < 90000) noteSource(cur, 'sw');
        start(i, eng.time() || startAt);
      });
      const more = q('verMore'); if (more) more.onclick = () => { shown = list.length; drawList(); };
    }
    const next = (why) => {
      failed.add(idx);
      const at = eng.time() || startAt;
      const n = list.findIndex((x, i) => i > idx && !failed.has(i) && enginePlay(x) > 0);
      if (n < 0) {
        starting = false;
        say(`<div class="msg err">No version played here.${notThere.length ? " TorBox didn't have them yet." : mpv ? '' : ' Use Download and VLC instead.'}</div>${notThere.length ? '<button class="btn primary" id="fetchBest">Fetch one with TorBox</button>' : ''}<button class="btn" id="plOther">See the versions</button>`);
        const fb = q('fetchBest'); if (fb) fb.onclick = () => { closePlayer(); offerFetch(item, notThere[0]); };
        const ot = q('plOther'); if (ot) ot.onclick = () => setPanel('vers');
        el.classList.remove('idle');
        drawList(); return;
      }
      toast(why + ' Trying another version…');
      start(n, at);
    };
    const start = async (i, at) => {
      clearTimeout(watchdog);
      idx = i; counted = false; startedAt = Date.now(); starting = true;
      const s = current();
      q('now').textContent = `${s.res ? qLabel(s.res) : ''} · ${fmtSize(s.gb)} · ${s.release}`;
      say(mpv ? '<div>Starting the player…</div><div class="spin"></div>' : '<div class="spin"></div>');
      if (i >= shown) shown = i + 1;
      drawList();
      try { await urlOf(s, item); } catch (e) { if (e.notReady) notThere.push(s); next(e.friendly ? e.message : "That version couldn't be opened."); return; }
      if (closed || idx !== i) return;
      startedAt = Date.now();
      eng.load(s.url, at, { item, source: s });
      watchdog = setTimeout(() => { if (!eng.started()) { noteSource(s, 'fail'); next('That version is taking too long.'); } }, mpv ? 45000 : 20000);
    };

    // ---- the buttons and keys
    const closeNow = (keep) => {
      if (closed) return;
      closed = true;
      clearTimeout(watchdog); clearTimeout(idleT); clearInterval(upTimer); clearInterval(panelTimer); clearInterval(upNextTimer);
      save(false);
      if (!(keep === true && mpv)) { try { eng.stop(); } catch (e) {} }
      document.removeEventListener('keydown', onKey, true);
      document.body.classList.remove('playing', 'remotebar');
      // On to the next episode inside the window: the picture stays up (play() takes the page's see-through back if it doesn't).
      if (!(embed && keep === true)) root.classList.remove('embedplay');
      try { if (document.fullscreenElement) document.exitFullscreen(); } catch (e) {}
      if (fsWin && !(embed && keep === true)) { fsWin = false; window.AxonDesktop.fullscreen(false); }
      el.hidden = true; el.innerHTML = ''; el.className = 'pl';
      saveNow = null;
      if (P && P.close === closeNow) P = null;
    };
    const seekBy = (d) => { const t = eng.time(), len = eng.dur(); eng.seek(Math.max(0, len ? Math.min(len - 1, t + d) : t + d)); showControls(); };
    const onKey = (e) => {
      if (closed || e.target.closest && e.target.closest('input[type=text],input[type=search],input[type=password],textarea')) return;
      const k = e.key;
      const handled = () => { e.preventDefault(); e.stopPropagation(); showControls(); };
      if (k === 'Escape') { handled(); if (document.fullscreenElement) document.exitFullscreen(); else if (fsWin) toggleFull(); else if (panel) setPanel(null); else closeNow(); }
      else if (k === ' ' || k === 'k') { handled(); eng.toggle(); }
      else if (k === 'ArrowLeft') { handled(); seekBy(e.shiftKey ? -30 : -10); }
      else if (k === 'ArrowRight') { handled(); seekBy(e.shiftKey ? 30 : 10); }
      else if (k === 'ArrowUp' && eng.setVolume) { handled(); eng.setVolume(Math.min(1, (eng.volume() || 0) + 0.1)); }
      else if (k === 'ArrowDown' && eng.setVolume) { handled(); eng.setVolume(Math.max(0, (eng.volume() || 0) - 0.1)); }
      else if (k === 'f' && (embed || document.fullscreenEnabled)) { handled(); toggleFull(); }
      else if (k === 'c') { handled(); setPanel('subs'); }
      else if (k === 'n' && nextItem) { handled(); play({ ...nextItem, fromStart: true }, null, { keep: true }); }
    };
    // Inside the Mac app's window the whole window goes full screen (the video is under the page, so the page's own full screen would hide it).
    const toggleFull = () => {
      if (embed) { window.AxonDesktop.fullscreen().then((on) => { fsWin = !!on; }); return; }
      try { if (document.fullscreenElement) document.exitFullscreen(); else el.requestFullscreen(); } catch (e) {}
    };
    document.addEventListener('keydown', onKey, true);
    q('plBack').onclick = () => closeNow();
    q('plPlay').onclick = () => { eng.toggle(); showControls(); };
    q('plRew').onclick = () => seekBy(-10);
    q('plFwd').onclick = () => seekBy(10);
    q('plSubs').onclick = () => setPanel('subs');
    q('plAudio').onclick = () => setPanel('audio');
    q('plVers').onclick = () => setPanel('vers');
    q('plInfo').onclick = () => setPanel('info');
    q('plFull').onclick = toggleFull;
    const range = q('plRange');
    range.oninput = () => { seeking = true; seekTo = (Number(range.value) / 1000) * (eng.dur() || 0); range.style.setProperty('--p', range.value / 10 + '%'); q('plT').textContent = clock(seekTo); };
    range.onchange = () => { eng.seek(seekTo); seeking = false; setTimeout(paint, 200); };
    // Let go where it started: nothing changed, so there's no "change", but the drag is over.
    range.onpointerup = range.onpointercancel = () => setTimeout(() => { seeking = false; }, 60);
    // Tapping the picture: show or hide the controls (a click on a computer pauses).
    q('plStage').onclick = () => {
      if (panel) { setPanel(null); return; }
      if (matchMedia('(pointer: fine)').matches && (!mpv || embed)) { eng.toggle(); showControls(); }
      else if (!wasIdle && (!mpv || embed)) el.classList.add('idle');
    };
    q('plStage').ondblclick = () => { if ((embed || document.fullscreenEnabled) && (!mpv || embed)) toggleFull(); };

    P = { close: closeNow };
    eng.wire();
    saveNow = save;
    // Leaving mid-way (another page opened under it): same as pressing Back.

    // ---- which versions, and the first one
    try {
      rk = await rankedFor(item);
      if (closed) return;
      // What this player can play comes first and is all that's tried automatically; the rest stay in the list for you to pick.
      list = [...rk.ready.filter((s) => enginePlay(s) > 0), ...rk.ready.filter((s) => enginePlay(s) === 0)];
      const here = list.filter((x) => enginePlay(x) > 0);
      const resumed = startAt > 0 && saved.release ? here.find((x) => x.release === saved.release) : null;
      const first = chosen ? null : resumed || AxonSources.choose(here, pref('same') !== false ? lastSource(item.metaId) : null, item.id);
      if (first) list = [first, ...list.filter((x) => x !== first)];
      if (chosen) list = [{ ...chosen }, ...list.filter((x) => x.hash !== chosen.hash)];
    } catch (e) {
      if (closed) return;
      say(`<div class="msg err">${esc(e && e.friendly ? e.message : "Couldn't get sources right now. Check your connection (and VPN) and try again.")}</div><button class="btn" id="again">Try again</button>`);
      q('again').onclick = () => play(item, chosen);
      return;
    }
    if (!list.length || (enginePlay(list[0]) === 0 && !chosen)) {
      const hiding = pref('maxq') || pref('picture') !== 'auto' ? ' Your quality or picture settings (Settings, Playback) may be hiding some.' : '';
      if (rk.ready.length) {
        say(`<div class="msg err">None of the ready versions of this play in ${caps.apple ? "an iPhone's" : 'this'} browser (they're MKV files or have cinema sound).</div><p class="faint small">Download it instead and open it in VLC.</p><button class="btn primary" id="todl">Download</button>`);
        q('todl').onclick = () => { closeNow(); downloads(item); };
      } else if (rk.later.length) {
        say(`<div class="msg err">Nothing is ready on TorBox yet. ${rk.later.length} could be fetched first.${hiding}</div><button class="btn primary" id="seeAll">See the sources</button>`);
        q('seeAll').onclick = () => { closeNow(); sourcesSheet(item); };
      } else {
        say(`<div class="msg err">No sources found for this one.${hiding}</div><button class="btn" id="again">Try again</button>`);
        q('again').onclick = () => { streamCache.delete(item.id); play(item, chosen); };
      }
      return;
    }
    start(0, startAt);
  }

  function closePlayer(keep) { if (P) P.close(keep); }
  window.play = play;
  window.AxonPlayer = { close: closePlayer, open: () => !!P, styleFields, wireStyle, langOptions, previewCss, SUB, mpvStyle, cueCss, langName };
})();
