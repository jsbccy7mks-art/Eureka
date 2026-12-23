/* Axon for Mac: what the app window can do that a browser can't (the video player and updating the app).
 * It only does anything inside the Mac app; in a browser window.AxonDesktop stays undefined.
 * The commands it calls are in desktop/src-tauri/src/main.rs. */
(function () {
  'use strict';
  const T = window.__TAURI__;
  if (!T || !T.core || !T.core.invoke || !T.event || !T.event.listen) return;
  const invoke = (cmd, args) => T.core.invoke(cmd, args || {});
  let on = null;                 // the play() session listening to the player
  let st = { time: 0, dur: 0, paused: false, started: false, closed: false };
  const progressFns = new Set(); // install and update progress listeners
  let props = {};                // what mpv has told us about the file (tracks, picture, decoder…)
  const cmd = (...args) => invoke('mpv_cmd', { args }).catch(() => {});
  const CODEC = { subrip: 'SRT', srt: 'SRT', ass: 'ASS', ssa: 'ASS', webvtt: 'WebVTT', mov_text: 'Text', hdmv_pgs_subtitle: 'PGS', dvd_subtitle: 'VobSub', dvb_subtitle: 'DVB',
    eac3: 'DD+', ac3: 'DD', dts: 'DTS', truehd: 'TrueHD', aac: 'AAC', flac: 'FLAC', opus: 'Opus', mp3: 'MP3', vorbis: 'Vorbis', pcm_s16le: 'PCM', pcm_s24le: 'PCM' };
  const named = (code) => (window.AxonPlayer ? window.AxonPlayer.langName(code) : code) || '';
  function trackLabel(t, kind) {
    const lang = named(t.lang);
    const title = t.title && t.title.toLowerCase() !== lang.toLowerCase() ? t.title : '';
    const chan = kind === 'audio' && t['demux-channels'] ? String(t['demux-channels']).replace('unknown', '') : '';
    return [lang || 'Track ' + t.id, title, CODEC[t.codec] || (t.codec || '').toUpperCase(), chan, t.forced ? 'forced' : '', t.external ? 'added' : ''].filter(Boolean).join(' · ');
  }

  // While something plays, the Mac's screensaver and display sleep are held off (paused: they may come as usual).
  let awake = false;
  function syncAwake() {
    const want = !!on && st.started && !st.paused && !st.closed && !st.ended;
    if (want === awake) return;
    awake = want;
    invoke('keep_awake', { on: want }).catch(() => {});   // an older build of the app can't
  }

  T.event.listen('axon-mpv', (e) => {
    let m; try { m = JSON.parse(e.payload); } catch (x) { return; }
    if (m.t === 'install' || m.t === 'update') { progressFns.forEach((f) => f(m)); return; }
    if (!on) return;
    if (m.t === 'loaded') { st.started = true; st.closed = false; st.ended = false; on.start(); }
    else if (m.t === 'pos') {
      const was = st.paused;
      st.time = m.time; st.dur = m.dur; st.paused = m.paused; st.started = true; st.closed = false;
      if (m.paused !== was) on.pause(); else on.time();
    }
    else if (m.t === 'eof') { st.ended = true; on.end(); }
    else if (m.t === 'error') { on.error(m.msg ? `That version didn't play (${m.msg}).` : "That version didn't play."); }
    else if (m.t === 'closed') { st.closed = true; if (on.closed) on.closed(); }
    else if (m.t === 'mpv' && m.e && m.e.event === 'property-change') {
      props[m.e.name] = m.e.data;
      if (on.tracks && (m.e.name === 'track-list' || m.e.name === 'aid' || m.e.name === 'sid')) on.tracks();
      if (m.e.name === 'pause') { const was = st.paused; st.paused = !!m.e.data; if (was !== st.paused) on.pause(); }
    }
    syncAwake();
  });

  const parse = (s) => { try { return JSON.parse(s); } catch (e) { return null; } };
  const why = (e) => (e && e.message) || String(e || 'Something went wrong');
  // An older build of the app has no way to send mpv a command, so the player's own controls can't work there yet.
  let appInfo = null;
  const ready = invoke('app_info').then((s) => { appInfo = parse(s); }).catch(() => {});

  // Playing inside the Axon window (beta): a choice kept on this Mac, and why it was turned off if it failed.
  const EMBED = 'axon.mac.embed', EMBED_ERR = 'axon.mac.embed.err';
  const keep = (k, v) => { try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) {} };
  const kept = (k) => { try { return localStorage.getItem(k) || ''; } catch (e) { return ''; } };
  let fsOn = false;

  window.AxonDesktop = {
    player: true,
    ready,
    /** This app build can play inside its own window. */
    supportsEmbed: () => !!(appInfo && appInfo.embed),
    embedWanted: () => kept(EMBED) === '1',
    setEmbedWanted(on) { keep(EMBED, on ? '1' : '0'); if (on) keep(EMBED_ERR, null); },
    embedError: () => kept(EMBED_ERR),
    /** Playing inside the window is on, this app can, and its library is downloaded. */
    async canEmbed() {
      if (!(appInfo && appInfo.embed) || kept(EMBED) !== '1') return false;
      const st = await this.status();
      return !!st.lib;
    },
    /** Downloads the library for playing inside the window (about 45 MB). */
    async installLib(progress) {
      const f = (m) => m.t === 'install' && progress && progress(m.mb);
      progressFns.add(f);
      try { await invoke('lib_install'); } catch (e) { throw new Error(why(e)); } finally { progressFns.delete(f); }
    },
    /** The whole window full screen, or back (the video inside it follows). Resolves to whether it is full screen now. */
    async fullscreen(on) {
      try {
        const w = T.window && T.window.getCurrentWindow && T.window.getCurrentWindow();
        if (!w) return false;
        const now = await w.isFullscreen();
        const want = on == null ? !now : !!on;
        if (want !== now) await w.setFullscreen(want);
        fsOn = want;
        return want;
      } catch (e) { return fsOn; }
    },
    /** { installed, version, build } */
    async status() { return parse(await invoke('mpv_status').catch(() => null)) || { installed: false, version: '', build: 0 }; },
    /** Downloads the player (about 45 MB). [progress] gets the megabytes so far. */
    async install(progress) {
      const f = (m) => m.t === 'install' && progress && progress(m.mb);
      progressFns.add(f);
      try { await invoke('mpv_install'); } catch (e) { throw new Error(why(e)); } finally { progressFns.delete(f); }
    },
    /** The player for play() in app.js: the same few calls as the browser's own, see videoEngine. */
    engine(handlers, opts) {
      on = handlers;
      const inside = !!(opts && opts.embed);
      st = { time: 0, dur: 0, paused: false, started: false, closed: false };
      props = {};
      return {
        name: 'mpv', kind: 'mpv', inside,
        get limited() { return !(appInfo && appInfo.cmd); },
        load(url, at, ctx) {
          st.started = false; st.closed = false; st.paused = false; st.time = at || 0;
          const item = (ctx && ctx.item) || {};
          const title = (item.label || 'Axon') + (item.epName ? ' · ' + item.epName : '');
          const args = { url, title, start: at || 0 };
          if (inside) args.embed = true;
          invoke('mpv_play', args).catch((e) => {
            if (inside) {
              // Playing inside the window can't start here: remember why, turn it off, and let the player
              // start again with the separate window.
              const m = why(e);
              keep(EMBED, '0'); keep(EMBED_ERR, m);
              if (handlers.embedFailed) { handlers.embedFailed(m); return; }
            }
            handlers.error(why(e));
          });
        },
        started: () => st.started,
        closed: () => st.closed,
        time: () => st.time,
        dur: () => st.dur,
        playing: () => st.started && !st.paused && !st.closed,
        stop() { on = null; syncAwake(); invoke('mpv_stop').catch(() => {}); },
        wire() {},
        seek(t) { st.ended = false; st.time = Math.max(0, t); cmd('seek', Math.max(0, t), 'absolute'); },
        toggle() { cmd('cycle', 'pause'); },
        tracks() {
          const list = Array.isArray(props['track-list']) ? props['track-list'] : [];
          return {
            subs: list.filter((t) => t.type === 'sub').map((t) => ({ id: t.id, lang: t.lang, forced: !!t.forced, label: trackLabel(t, 'sub'), on: !!t.selected })),
            audio: list.filter((t) => t.type === 'audio').map((t) => ({ id: t.id, lang: t.lang, forced: false, label: trackLabel(t, 'audio'), on: !!t.selected })),
          };
        },
        setSub(id) { cmd('set_property', 'sid', id == null ? 'no' : id); },
        setAudio(id) { cmd('set_property', 'aid', id); },
        async addSub(url, lang, label) { await cmd('sub-add', url, 'select', label, lang); return true; },
        delay: () => Number(props['sub-delay'] || 0),
        addDelay(d) { props['sub-delay'] = Number(props['sub-delay'] || 0) + d; cmd('add', 'sub-delay', d); },
        applyStyle() { const sty = window.AxonPlayer ? window.AxonPlayer.mpvStyle() : {}; for (const k of Object.keys(sty)) cmd('set_property', k, sty[k]); },
        stats() {
          const out = [], vp = props['video-params'] || {};
          if (vp.w) out.push(['Picture', `${vp.w} × ${vp.h}${props['estimated-vf-fps'] ? ' · ' + Math.round(props['estimated-vf-fps'] * 100) / 100 + ' fps' : ''}`]);
          if (vp.gamma) out.push(['Colour', `${vp.primaries || ''} ${vp.gamma === 'pq' ? 'HDR (PQ)' : vp.gamma === 'hlg' ? 'HDR (HLG)' : 'SDR'}`.trim()]);
          if (props['video-codec']) out.push(['Video', String(props['video-codec']).replace(/\s*\(.*$/, '')]);
          if (props['hwdec-current']) out.push(['Decoder', props['hwdec-current'] === 'no' ? 'Software' : props['hwdec-current']]);
          if (props['audio-codec-name']) out.push(['Sound', `${CODEC[props['audio-codec-name']] || props['audio-codec-name']}${props['audio-params'] && props['audio-params'].channels ? ' · ' + props['audio-params'].channels : ''}`]);
          const br = (Number(props['video-bitrate']) || 0) + (Number(props['audio-bitrate']) || 0);
          if (br) out.push(['Bitrate', (br / 1e6).toFixed(1) + ' Mb/s']);
          const dropped = (Number(props['frame-drop-count']) || 0) + (Number(props['decoder-frame-drop-count']) || 0);
          if (props['frame-drop-count'] != null) out.push(['Frames dropped', String(dropped)]);
          if (props['demuxer-cache-duration'] != null) out.push(['Buffered', Math.round(props['demuxer-cache-duration']) + ' s ahead']);
          return out;
        },
      };
    },
    /** The mouse pointer goes until it's next moved (a page alone can't do this reliably on a Mac). */
    hideCursor() { invoke('cursor_hide').catch(() => {}); },
    /** A line of text on the picture. */
    osd(text) { return invoke('mpv_osd', { text }).catch(() => {}); },
    /** { build, version } of this app. */
    async info() { return parse(await invoke('app_info').catch(() => null)) || { build: 0, version: '' }; },
    /** { available, build, current } */
    async updateCheck() {
      const latest = parse(await invoke('update_check'));
      const me = await this.info();
      const build = latest && Number(latest.build) || 0;
      return { available: me.build > 0 && build > me.build, build, current: me.build };
    },
    /** Downloads the new app and restarts into it. Does not return when it works (the window closes). */
    async updateInstall(progress) {
      const f = (m) => m.t === 'update' && progress && progress(m.mb);
      progressFns.add(f);
      // Let a sign-in renewal that's under way finish and reach the disk before the app quits.
      try { if (window.axonSettle) await window.axonSettle(); } catch (e) { /* carry on */ }
      try { await invoke('update_install'); } catch (e) { throw new Error(why(e)); } finally { progressFns.delete(f); }
    },
  };
})();
