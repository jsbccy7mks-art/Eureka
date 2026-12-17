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

  T.event.listen('axon-mpv', (e) => {
    let m; try { m = JSON.parse(e.payload); } catch (x) { return; }
    if (m.t === 'install' || m.t === 'update') { progressFns.forEach((f) => f(m)); return; }
    if (!on) return;
    if (m.t === 'loaded') { st.started = true; st.closed = false; on.start(); }
    else if (m.t === 'pos') {
      const was = st.paused;
      st.time = m.time; st.dur = m.dur; st.paused = m.paused; st.started = true; st.closed = false;
      if (m.paused !== was) on.pause(); else on.time();
    }
    else if (m.t === 'eof') { on.end(); }
    else if (m.t === 'error') { on.error(m.msg ? `That version didn't play (${m.msg}).` : "That version didn't play."); }
    else if (m.t === 'closed') { st.closed = true; if (on.closed) on.closed(); }
  });

  const parse = (s) => { try { return JSON.parse(s); } catch (e) { return null; } };
  const why = (e) => (e && e.message) || String(e || 'Something went wrong');

  window.AxonDesktop = {
    player: true,
    /** { installed, version, build } */
    async status() { return parse(await invoke('mpv_status').catch(() => null)) || { installed: false, version: '', build: 0 }; },
    /** Downloads the player (about 45 MB). [progress] gets the megabytes so far. */
    async install(progress) {
      const f = (m) => m.t === 'install' && progress && progress(m.mb);
      progressFns.add(f);
      try { await invoke('mpv_install'); } catch (e) { throw new Error(why(e)); } finally { progressFns.delete(f); }
    },
    /** The player for play() in app.js: the same few calls as the browser's own, see videoEngine. */
    engine(handlers) {
      on = handlers;
      st = { time: 0, dur: 0, paused: false, started: false, closed: false };
      return {
        name: 'mpv',
        load(url, at, ctx) {
          st.started = false; st.closed = false; st.paused = false; st.time = at || 0;
          const item = (ctx && ctx.item) || {};
          const title = (item.label || 'Axon') + (item.epName ? ' · ' + item.epName : '');
          invoke('mpv_play', { url, title, start: at || 0 }).catch((e) => handlers.error(why(e)));
        },
        started: () => st.started,
        closed: () => st.closed,
        time: () => st.time,
        dur: () => st.dur,
        playing: () => st.started && !st.paused && !st.closed,
        stop() { on = null; invoke('mpv_stop').catch(() => {}); },
        wire() {},
      };
    },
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
      try { await invoke('update_install'); } catch (e) { throw new Error(why(e)); } finally { progressFns.delete(f); }
    },
  };
})();
