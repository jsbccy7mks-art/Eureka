/* Two-way sync with a Nuvio account, so Continue watching, watched and the Watchlist follow you between
 * Axon here, Nuvio, and the TV (the TV app syncs with the same account, the same way).
 *
 * It's a port of the TV's NuvioSync: the server is found through its public discovery document
 * (/.well-known/nuvio), the email and password are used once and never kept, and only the session is
 * kept, encrypted in your Axon account like the TorBox key. Each Axon profile links to one Nuvio profile.
 *
 * First connection: Nuvio's progress, watched list and library are merged in (the newest wins, nothing
 * is removed), then what Axon has goes up. After that only changes move: Nuvio's change feeds (removals
 * too) come down, and Axon's go up through a queue that survives being offline.
 * Only films and episodes with IMDb ids are synced as progress.
 *
 * It uses what app.js defines (rest, session, profile, progress, library, saveSecret, meta...).
 */
(function () {
  'use strict';
  const DEFAULT_SERVER = 'https://api.nuvio.tv';
  const PAGE = 1000, CHUNK = 100;
  const web = (u, i) => (window.__TAURI__ && window.__TAURI__.http && window.__TAURI__.http.fetch ? window.__TAURI__.http.fetch(u, i) : fetch(u, i));
  class NuvioError extends Error {}
  const fail = (m) => { throw new NuvioError(m); };

  // ------------------------------------------------------------------ what's kept
  // The session (tokens, which server, which Nuvio profile) is an encrypted secret in the account.
  // Where this device got to (cursors, the queue of changes to send) stays on this device.
  const sk = (id) => 'axon.nuvio.' + id;
  const state = (id) => { try { return JSON.parse(localStorage.getItem(sk(id)) || '{}'); } catch (e) { return {}; } };
  const setState = (id, patch) => { const s = { ...state(id), ...patch }; try { localStorage.setItem(sk(id), JSON.stringify(s)); } catch (e) {} return s; };
  const origin = () => { let o = ''; try { o = localStorage.getItem('axon.nuvio.origin') || ''; if (!o) { o = 'axon-web-' + (crypto.randomUUID ? crypto.randomUUID() : Math.random().toString(36).slice(2)); localStorage.setItem('axon.nuvio.origin', o); } } catch (e) { o = 'axon-web'; } return o; };
  const sess = (id) => nuvioSessions[id] || null;
  async function saveSession(id, s) {
    if (s) nuvioSessions[id] = s; else delete nuvioSessions[id];
    await saveSecret('nuvio:' + id, s ? JSON.stringify(s) : '');
  }
  /** What another device may have saved since (it refreshes the tokens too). */
  async function reloadSession(id) {
    try {
      const rows = await rest('GET', `sync_items?kind=eq.secret&key=eq.${encodeURIComponent('nuvio:' + id)}&deleted=eq.false&select=key,data`);
      const r = rows && rows[0]; if (!r || !r.data || !r.data.ct) return null;
      const stored = await idbGet('vault:' + session.user.id); if (!stored) return null;
      const plain = new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(r.data.iv) }, stored.key, unb64(r.data.ct)));
      const s = plain ? JSON.parse(plain) : null;
      if (s) nuvioSessions[id] = s;
      return s;
    } catch (e) { return null; }
  }

  // ------------------------------------------------------------------ server and session
  const normalise = (input) => {
    let s = String(input || '').trim().replace(/\/+$/, '');
    if (!s) return DEFAULT_SERVER;
    if (!/^https?:\/\//i.test(s)) s = 'https://' + s;
    return s;
  };
  async function discover(base) {
    let o;
    try {
      const r = await web(base + '/.well-known/nuvio');
      if (!r.ok) fail(`That isn't a Nuvio server (it answered ${r.status}).`);
      o = await r.json();
    } catch (e) {
      if (e instanceof NuvioError) throw e;
      fail("Couldn't reach the Nuvio server. Check the address and your connection. (Some browsers block this; the Mac app and the TV don't.)");
    }
    if (!o || o.service !== 'nuvio') fail("That isn't a Nuvio server.");
    if (!o.publishable_key) fail("The Nuvio server didn't give a client key.");
    if (o.capabilities && 'email_password_auth' in o.capabilities && !o.capabilities.email_password_auth) fail("This Nuvio server doesn't allow email sign-in.");
    return { server: /^https?:/.test(o.backend_url || '') ? o.backend_url.replace(/\/+$/, '') : base, key: o.publishable_key };
  }
  async function authCall(server, key, grant, body, id) {
    let r;
    try { r = await web(`${server}/auth/v1/token?grant_type=${grant}`, { method: 'POST', headers: { apikey: key, 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); }
    catch (e) { fail("Couldn't reach Nuvio. Check your connection."); }
    const text = await r.text(); let o = {}; try { o = JSON.parse(text); } catch (e) {}
    if (!r.ok) {
      if (grant === 'refresh_token' && r.status >= 400 && r.status < 500) {
        // Maybe another device already renewed the tokens: use theirs once.
        const other = id && await reloadSession(id);
        if (other && other.refresh !== body.refresh_token) return authCall(server, key, 'refresh_token', { refresh_token: other.refresh }, null);
        if (id) await saveSession(id, null).catch(() => {});
        fail('Nuvio signed Axon out. Connect Nuvio again.');
      }
      fail(r.status === 400 || r.status === 401 ? "Nuvio didn't accept that email and password." : r.status === 429 ? 'Nuvio is busy. Try again in a minute.' : `Nuvio couldn't sign in (${r.status}).`);
    }
    if (!o.access_token || !o.refresh_token) fail("Nuvio didn't sign in.");
    return { access: o.access_token, refresh: o.refresh_token, expires: Date.now() + (Number(o.expires_in) || 3600) * 1000 };
  }
  async function accessToken(id, force) {
    const s = sess(id); if (!s) fail('Connect Nuvio first.');
    if (!force && s.access && Date.now() < s.expires - 60000) return s.access;
    const t = await authCall(s.server, s.key, 'refresh_token', { refresh_token: s.refresh }, id);
    const now = { ...(sess(id) || s), ...t };
    nuvioSessions[id] = now;
    saveSession(id, now).catch(() => {});
    return t.access;
  }
  /** One of Nuvio's sync functions; the raw reply text. */
  async function rpc(id, fn, params, retried) {
    const s = sess(id); if (!s) fail('Connect Nuvio first.');
    const token = await accessToken(id, !!retried);
    let r;
    try { r = await web(`${s.server}/rest/v1/rpc/${fn}`, { method: 'POST', headers: { apikey: s.key, Authorization: 'Bearer ' + token, Accept: 'application/json', 'Content-Type': 'application/json' }, body: JSON.stringify(params) }); }
    catch (e) { fail("Couldn't reach Nuvio. Changes will be sent when it's back."); }
    if (r.status === 401 && !retried) return rpc(id, fn, params, true);
    const text = await r.text();
    if (!r.ok) {
      let code = ''; try { code = JSON.parse(text).code || ''; } catch (e) {}
      if (r.status === 401 || code === '28000') { await saveSession(id, null).catch(() => {}); fail('Nuvio signed Axon out. Connect Nuvio again.'); }
      fail(r.status === 429 ? 'Nuvio is busy. Axon will try again shortly.' : r.status >= 500 ? `Nuvio's server had a problem (${r.status}). Axon will try again.` : `Nuvio refused a sync request (${r.status}).`);
    }
    return text;
  }
  const rpcArray = async (id, fn, p) => { const t = (await rpc(id, fn, p)).trim(); try { return t.startsWith('[') ? JSON.parse(t) : []; } catch (e) { return []; } };
  const rpcLong = async (id, fn, p) => Number((await rpc(id, fn, p)).trim().replace(/"/g, '')) || 0;

  // ------------------------------------------------------------------ connecting
  /** Signs in (the password is used once and not kept). Returns the Nuvio profiles; one is linked straight away. */
  async function signIn(serverInput, email, password) {
    const id = profile.id;
    const d = await discover(normalise(serverInput));
    const t = await authCall(d.server, d.key, 'password', { email: String(email).trim(), password }, null);
    await saveSession(id, { server: d.server, key: d.key, user: String(email).trim(), profileIndex: 0, profileName: '', ...t });
    setState(id, { seeded: 0, cp: 0, cw: 0, cl: 0, last: 0, queue: {} });
    const list = await profiles();
    if (list.length === 1) await link(list[0]);
    return list;
  }
  async function profiles() {
    const a = await rpcArray(profile.id, 'sync_pull_profiles', {});
    const out = a.map((o) => ({ index: Number(o.profile_index), name: o.name || 'Profile ' + o.profile_index })).filter((p) => p.index >= 1 && p.index <= 6);
    if (!out.length) out.push({ index: 1, name: 'Main profile' });
    return out.sort((a, b) => a.index - b.index);
  }
  async function link(p) {
    const id = profile.id, s = sess(id); if (!s) fail('Connect Nuvio first.');
    if (s.profileIndex === p.index) return;
    await saveSession(id, { ...s, profileIndex: p.index, profileName: p.name });
    setState(id, { seeded: 0, cp: 0, cw: 0, cl: 0, last: 0, queue: {} });
  }
  async function signOut() {
    const id = profile.id, s = sess(id);
    if (s && s.access) { try { await web(`${s.server}/auth/v1/logout?scope=local`, { method: 'POST', headers: { apikey: s.key, Authorization: 'Bearer ' + s.access } }); } catch (e) {} }
    await saveSession(id, null);
    try { localStorage.removeItem(sk(id)); } catch (e) {}
  }
  function status() {
    const id = profile && profile.id, s = id && sess(id), st = id ? state(id) : {};
    return { connected: !!s, user: s ? s.user : '', profileIndex: s ? s.profileIndex : 0, profileName: s ? s.profileName : '', last: st.last || 0, pending: Object.keys(st.queue || {}).length };
  }

  // ------------------------------------------------------------------ ids
  const num = (v) => (v == null || v === '' ? null : Number(v));
  /** Axon's row to Nuvio's ids; null for anything that isn't an IMDb film or episode. */
  function idsOf(videoId, d) {
    const metaId = d.metaId || '';
    if (!/^tt\d+$/.test(metaId) || d.aid) return null;
    if (d.type === 'movie') return { contentId: metaId, type: 'movie', videoId: metaId, season: null, episode: null, key: metaId };
    if (d.type !== 'series') return null;
    const p = String(videoId).split(':');
    if (p.length < 3 || p[0] !== metaId) return null;
    const s = Number(p[p.length - 2]), e = Number(p[p.length - 1]);
    if (!Number.isInteger(s) || !Number.isInteger(e)) return null;
    return { contentId: metaId, type: 'series', videoId: `${metaId}:${s}:${e}`, season: s, episode: e, key: `${metaId}_s${s}e${e}` };
  }
  const tmdbMatch = new Map();
  /** An IMDb id for Nuvio's content id ("tt…" as it is; "tmdb:123" or "123" looked up with a TMDB key). */
  async function canonical(contentId, type) {
    const raw = String(contentId || '').trim();
    if (raw.startsWith('tt')) return raw.split(':')[0];
    const m = /^(?:tmdb:)?(\d+)$/.exec(raw);
    if (!m || !window.AxonTmdb || !AxonTmdb.enabled) return null;
    const k = type + '|' + m[1];
    if (tmdbMatch.has(k)) return tmdbMatch.get(k) || null;
    const imdb = await AxonTmdb.imdbOf(type === 'series' ? 'tv' : 'movie', m[1]).catch(() => null);
    tmdbMatch.set(k, imdb || '');
    return imdb;
  }
  async function idsFrom(contentId, rawType, season, episode, whole) {
    const type = rawType === 'show' || rawType === 'tv' ? 'series' : rawType;
    const c = await canonical(contentId, type); if (!c) return null;
    if (season != null && episode != null) return { contentId: c, type: 'series', videoId: `${c}:${season}:${episode}`, season, episode };
    if (type === 'series') return whole ? { contentId: c, type: 'series', videoId: c, season: null, episode: null } : null;
    return { contentId: c, type: 'movie', videoId: c, season: null, episode: null };
  }

  // ------------------------------------------------------------------ the queue of changes to send
  function enqueue(id, qk, op) {
    if (!sess(id) || !sess(id).profileIndex) return;
    const st = state(id), q = st.queue || {};
    q[qk] = { ...op, t: Date.now() + Math.random() };
    setState(id, { queue: q });
  }
  const progressEntry = (ids, posMs, durMs, at) => ({ content_id: ids.contentId, content_type: ids.type, video_id: ids.videoId, season: ids.season, episode: ids.episode, position: Math.round(posMs), duration: Math.round(durMs), last_watched: at, progress_key: ids.key });
  let flushTimer = 0;
  // One send a little after the first change (not pushed back by later ones, so playback still gets through).
  const flushSoon = (ms = 15000) => { if (flushTimer) return; flushTimer = setTimeout(() => { flushTimer = 0; flush().catch(() => {}); }, ms); };

  /** Where you got to in a film or episode (seconds). Past the end, it counts as watched instead. */
  function queueProgress(item, pos, dur, watched) {
    if (!profile || !sess(profile.id)) return;
    const ids = idsOf(item.id, { metaId: item.metaId, type: item.type, aid: item.aid });
    if (!ids || !(dur > 0)) return;
    if (watched) { queueWatched([item], true); enqueue(profile.id, 'p:' + ids.key, { op: 'progressDelete', key: ids.key }); }
    else enqueue(profile.id, 'p:' + ids.key, { op: 'progress', entry: progressEntry(ids, pos * 1000, dur * 1000, Date.now()) });
    flushSoon();
  }
  /** Films or episodes marked, or unmarked, as watched by hand. */
  function queueWatched(items, on) {
    if (!profile || !sess(profile.id)) return;
    for (const item of items) {
      const ids = idsOf(item.id, { metaId: item.metaId, type: item.type, aid: item.aid }); if (!ids) continue;
      const key = { content_id: ids.contentId, season: ids.season, episode: ids.episode };
      enqueue(profile.id, 'w:' + ids.key, on ? { op: 'watched', item: { ...key, content_type: ids.type, title: item.name || '', watched_at: Date.now() } } : { op: 'watchedDelete', key });
    }
    flushSoon();
  }
  function queueLibrary(m, inLib) {
    if (!profile || !sess(profile.id) || !m.id || (m.type !== 'movie' && m.type !== 'series')) return;
    enqueue(profile.id, `l:${m.type}:${m.id}`, inLib
      ? { op: 'libraryAdd', item: { content_id: m.id, content_type: m.type, name: m.name || '', poster: /^http/.test(m.poster || '') ? m.poster : null, poster_shape: 'POSTER', added_at: Date.now() } }
      : { op: 'libraryDelete', key: { content_id: m.id, content_type: m.type } });
    flushSoon();
  }
  /** Taken out of Continue watching: its unfinished progress goes from Nuvio too. */
  function queueRemoval(metaId) {
    if (!profile || !sess(profile.id) || !progress.rows) return;
    for (const [vid, d] of progress.rows) {
      if (d.metaId !== metaId || d.watched) continue;
      const ids = idsOf(vid, d); if (ids) enqueue(profile.id, 'p:' + ids.key, { op: 'progressDelete', key: ids.key });
    }
    flushSoon();
  }

  async function flushNow(id, st0) {
    const s = sess(id); if (!s || !s.profileIndex) return 0;
    const snap = (st0 || state(id)).queue || {};
    const keys = Object.keys(snap);
    if (!keys.length) return 0;
    const g = { progress: [], pDel: [], libAdd: [], libDel: [], wAdd: [], wDel: [] };
    for (const k of keys) {
      const o = snap[k];
      if (o.op === 'progress') g.progress.push(o.entry); else if (o.op === 'progressDelete') g.pDel.push(o.key);
      else if (o.op === 'libraryAdd') g.libAdd.push(o.item); else if (o.op === 'libraryDelete') g.libDel.push(o.key);
      else if (o.op === 'watched') g.wAdd.push(o.item); else if (o.op === 'watchedDelete') g.wDel.push(o.key);
    }
    const base = () => ({ p_profile_id: s.profileIndex });
    const org = origin();
    if (g.progress.length) await rpc(id, 'sync_push_watch_progress', { ...base(), p_entries: g.progress, p_origin_client_id: org });
    if (g.pDel.length) await rpc(id, 'sync_delete_watch_progress', { ...base(), p_keys: g.pDel, p_origin_client_id: org });
    if (g.libAdd.length) await rpc(id, 'sync_push_library_items', { ...base(), p_items: g.libAdd, p_origin_client_id: org });
    if (g.wAdd.length) await rpc(id, 'sync_push_watched_items', { ...base(), p_items: g.wAdd, p_origin_client_id: org });
    if (g.wDel.length) await rpc(id, 'sync_delete_watched_items', { ...base(), p_keys: g.wDel, p_origin_client_id: org });
    if (g.libDel.length) await rpc(id, 'sync_delete_library_items', { ...base(), p_keys: g.libDel, p_origin_client_id: org });
    // Drop only what was sent and hasn't changed since.
    const q = state(id).queue || {};
    for (const k of keys) if (q[k] && q[k].t === snap[k].t) delete q[k];
    setState(id, { queue: q });
    return keys.length;
  }

  // ------------------------------------------------------------------ Axon's rows
  async function allRows(p, kind) {
    const mineQ = p.id === 'main' ? 'key=not.like.*%7C*' : `key=like.${encodeURIComponent(p.id)}%7C*`;
    const out = new Map();
    for (let off = 0; ; off += 1000) {
      const list = (await rest('GET', `sync_items?kind=eq.${kind}&deleted=eq.false&${mineQ}&select=key,data,updated_at&order=updated_at.desc&limit=1000&offset=${off}`)) || [];
      for (const r of list) { const d = r.data || {}; out.set(r.key.includes('|') ? r.key.slice(r.key.indexOf('|') + 1) : r.key, { ...d, at: d.lw || Date.parse(r.updated_at) }); }
      if (list.length < 1000) break;
    }
    return out;
  }
  const rowKey = (p, k) => (p.id === 'main' ? k : `${p.id}|${k}`);
  async function writeRows(p, kind, list) {
    const rows = list.map(([k, data]) => ({ user_id: session.user.id, kind, key: rowKey(p, k), device: 'web', deleted: false, data }));
    for (let i = 0; i < rows.length; i += 150) await rest('POST', 'sync_items?on_conflict=user_id,kind,key', rows.slice(i, i + 150), 'resolution=merge-duplicates,return=minimal');
  }
  async function deleteRows(p, kind, keys) {
    for (let i = 0; i < keys.length; i += 40) {
      const list = keys.slice(i, i + 40).map((k) => '"' + rowKey(p, k).replace(/"/g, '') + '"').join(',');
      await rest('PATCH', `sync_items?kind=eq.${kind}&key=in.(${encodeURIComponent(list)})`, { deleted: true }, 'return=minimal');
    }
  }

  // ------------------------------------------------------------------ one sync
  let running = null;
  /** Sends queued changes, then brings Nuvio's in (a full merge the first time). Resolves with what moved. */
  function sync(force) {
    if (running) return running;
    running = (async () => {
      const p = profile, id = p.id, s = sess(id);
      if (!s) fail('Connect Nuvio first.');
      if (!s.profileIndex) fail('Choose which Nuvio profile to sync with.');
      const c = { progress: 0, watched: 0, library: 0, removed: 0, sent: 0 };
      const ctx = { p, id, idx: s.profileIndex, prog: await allRows(p, 'progress'), lib: await allRows(p, 'library'), up: { progress: [], library: [] }, del: { progress: [], library: [] }, fromNuvio: new Set(), c };
      let st = state(id);
      if (force === 'again') { st = setState(id, { seeded: 0 }); }
      if (!st.seeded) await firstMerge(ctx); else { c.sent = await flushNow(id); await pullDeltas(ctx); }
      await commit(ctx);
      setState(id, { last: Date.now() });
      await hydrate(ctx).catch(() => {});
      return c;
    })().finally(() => { running = null; });
    return running;
  }
  const flush = () => (running ? running : (async () => { if (!profile || !sess(profile.id)) return 0; return flushNow(profile.id); })());

  /** Writes what the sync gathered into Axon's own rows. */
  async function commit(ctx) {
    if (ctx.up.progress.length) await writeRows(ctx.p, 'progress', ctx.up.progress);
    if (ctx.up.library.length) await writeRows(ctx.p, 'library', ctx.up.library);
    if (ctx.del.progress.length) await deleteRows(ctx.p, 'progress', ctx.del.progress);
    if (ctx.del.library.length) await deleteRows(ctx.p, 'library', ctx.del.library);
    if (progress.rows && (ctx.up.progress.length || ctx.del.progress.length)) progress.rows = null;
    if (library.rows && (ctx.up.library.length || ctx.del.library.length)) library.rows = null;
  }

  const intOrNull = (o, k) => (o[k] == null ? null : Number(o[k]));
  async function applyProgress(ctx, o) {
    const ids = await idsFrom(o.content_id, o.content_type, intOrNull(o, 'season'), intOrNull(o, 'episode')); if (!ids) return false;
    const at = Number(o.last_watched) || 0, pos = Number(o.position) || 0, dur = Number(o.duration) || 0;
    const local = ctx.prog.get(ids.videoId);
    if (local && local.at >= at) return false;
    const sib = local || [...ctx.prog.values()].filter((r) => r.metaId === ids.contentId).sort((a, b) => b.at - a.at)[0] || {};
    const data = { type: ids.type, metaId: ids.contentId, aid: null, name: sib.name || '', poster: sib.poster || '', background: (local && local.background) || sib.background || '', season: ids.season, episode: ids.episode, videoId: null, epName: (local && local.epName) || '', pos: Math.floor(pos / 1000), dur: Math.floor(dur / 1000), release: (local && local.release) || '', watched: dur > 0 && pos >= dur * (typeof WATCHED_AT === 'number' ? WATCHED_AT : 0.9), lw: at };
    ctx.prog.set(ids.videoId, { ...data, at });
    ctx.fromNuvio.add(ids.videoId);
    ctx.up.progress = ctx.up.progress.filter(([k]) => k !== ids.videoId); ctx.up.progress.push([ids.videoId, data]);
    return true;
  }
  async function removeProgress(ctx, o) {
    const ids = await idsFrom(o.content_id, o.content_type, intOrNull(o, 'season'), intOrNull(o, 'episode')); if (!ids) return false;
    const local = ctx.prog.get(ids.videoId);
    if (!local || local.watched || local.at > (Number(o.last_watched) || 0) + 1000) return false;
    ctx.prog.delete(ids.videoId); ctx.del.progress.push(ids.videoId);
    return true;
  }
  async function applyWatched(ctx, o) {
    const ids = await idsFrom(o.content_id, o.content_type, intOrNull(o, 'season'), intOrNull(o, 'episode'), true); if (!ids) return false;
    const at = Number(o.watched_at) > 0 ? Number(o.watched_at) : Date.now();
    const local = ctx.prog.get(ids.videoId);
    let data;
    if (local) {
      if (local.watched || local.at > at) return false;
      const { at: _a, ...rest0 } = local;
      data = { ...rest0, watched: true, lw: at };
    } else {
      const sib = [...ctx.prog.values()].filter((r) => r.metaId === ids.contentId).sort((a, b) => b.at - a.at)[0] || {};
      data = { type: ids.type, metaId: ids.contentId, aid: null, name: o.title || sib.name || '', poster: sib.poster || '', background: sib.background || '', season: ids.season, episode: ids.episode, videoId: null, epName: '', pos: 0, dur: 0, release: '', watched: true, lw: at };
    }
    ctx.prog.set(ids.videoId, { ...data, at });
    ctx.fromNuvio.add(ids.videoId);
    ctx.up.progress = ctx.up.progress.filter(([k]) => k !== ids.videoId); ctx.up.progress.push([ids.videoId, data]);
    return true;
  }
  async function removeWatched(ctx, o) {
    const ids = await idsFrom(o.content_id, o.content_type, intOrNull(o, 'season'), intOrNull(o, 'episode'), true); if (!ids) return false;
    const local = ctx.prog.get(ids.videoId);
    if (!local || !local.watched || local.at > (Number(o.watched_at) || 0) + 1000) return false;
    ctx.prog.delete(ids.videoId); ctx.del.progress.push(ids.videoId);
    return true;
  }
  async function applyLibrary(ctx, o) {
    const type = o.content_type === 'show' || o.content_type === 'tv' ? 'series' : o.content_type;
    if (type !== 'movie' && type !== 'series') return false;
    const cid = await canonical(o.content_id, type); if (!cid || ctx.lib.has(cid)) return false;
    const data = { type, name: o.name || '', poster: /^http/.test(o.poster || '') ? o.poster : '', background: '', aid: null, lw: Number(o.added_at) || Date.now() };
    ctx.lib.set(cid, { ...data, at: data.lw });
    ctx.up.library.push([cid, data]);
    return true;
  }
  async function removeLibrary(ctx, o) {
    const type = o.content_type === 'show' || o.content_type === 'tv' ? 'series' : o.content_type;
    const cid = await canonical(o.content_id, type); if (!cid || !ctx.lib.has(cid)) return false;
    ctx.lib.delete(cid); ctx.del.library.push(cid);
    return true;
  }

  async function firstMerge(ctx) {
    const { id, idx, c } = ctx;
    const pr = () => ({ p_profile_id: idx });
    // Cursors first, so nothing that changes during the snapshot is missed.
    const cp = await rpcLong(id, 'sync_get_watch_progress_delta_cursor', pr());
    const cw = await rpcLong(id, 'sync_get_watched_items_delta_cursor', pr());
    const cl = await rpcLong(id, 'sync_get_library_delta_cursor', pr());
    for (const o of await rpcArray(id, 'sync_pull_watch_progress', pr())) if (await applyProgress(ctx, o)) c.progress++;
    for (let page = 1; ; page++) {
      const a = await rpcArray(id, 'sync_pull_watched_items', { ...pr(), p_page: page, p_page_size: PAGE });
      for (const o of a) if (await applyWatched(ctx, o)) c.watched++;
      if (a.length < PAGE) break;
    }
    const remoteLib = new Set();
    for (let off = 0; ; off += 500) {
      const a = await rpcArray(id, 'sync_pull_library', { ...pr(), p_limit: 500, p_offset: off });
      for (const o of a) { remoteLib.add(`${o.content_type}:${o.content_id}`); if (await applyLibrary(ctx, o)) c.library++; }
      if (a.length < 500) break;
    }
    // Then what Axon has that Nuvio doesn't. Nuvio keeps whichever is newer.
    const entries = [], watched = [];
    for (const [vid, d] of ctx.prog) {
      if (ctx.fromNuvio.has(vid)) continue; // it just came from Nuvio
      const ids = idsOf(vid, d); if (!ids) continue;
      if (d.watched) watched.push({ content_id: ids.contentId, content_type: ids.type, title: d.name || '', season: ids.season, episode: ids.episode, watched_at: d.at });
      else if (d.dur > 0 && d.pos > 30) entries.push(progressEntry(ids, d.pos * 1000, d.dur * 1000, d.at));
    }
    const org = origin();
    for (let i = 0; i < entries.length; i += CHUNK) { await rpc(id, 'sync_push_watch_progress', { ...pr(), p_entries: entries.slice(i, i + CHUNK), p_origin_client_id: org }); c.sent += Math.min(CHUNK, entries.length - i); }
    for (let i = 0; i < watched.length; i += CHUNK) { await rpc(id, 'sync_push_watched_items', { ...pr(), p_items: watched.slice(i, i + CHUNK), p_origin_client_id: org }); c.sent += Math.min(CHUNK, watched.length - i); }
    const libOut = [...ctx.lib].filter(([cid, d]) => (d.type === 'movie' || d.type === 'series') && /^tt/.test(cid) && !remoteLib.has(`${d.type}:${cid}`))
      .map(([cid, d]) => ({ content_id: cid, content_type: d.type, name: d.name || '', poster: /^http/.test(d.poster || '') ? d.poster : null, poster_shape: 'POSTER', added_at: d.at }));
    for (let i = 0; i < libOut.length; i += CHUNK) { await rpc(id, 'sync_push_library_items', { ...pr(), p_items: libOut.slice(i, i + CHUNK), p_origin_client_id: org }); c.sent += Math.min(CHUNK, libOut.length - i); }
    // Anything queued before the merge is covered by it.
    setState(id, { queue: {}, cp, cw, cl, seeded: 1 });
  }

  async function feed(ctx, fn, cursorKey, apply, remove) {
    const { id, idx, c } = ctx;
    let cursor = state(id)[cursorKey] || 0;
    for (;;) {
      const a = await rpcArray(id, fn, { p_profile_id: idx, p_since_event_id: cursor, p_limit: PAGE });
      for (const o of a) {
        if (String(o.operation || '').toLowerCase() === 'delete') { if (await remove(ctx, o)) c.removed++; }
        else if (await apply(ctx, o)) c[cursorKey === 'cp' ? 'progress' : cursorKey === 'cw' ? 'watched' : 'library']++;
        cursor = Math.max(cursor, Number(o.event_id) || 0);
      }
      setState(id, { [cursorKey]: cursor });
      if (a.length < PAGE) break;
    }
  }
  async function pullDeltas(ctx) {
    await feed(ctx, 'sync_pull_watch_progress_delta', 'cp', applyProgress, removeProgress);
    await feed(ctx, 'sync_pull_watched_items_delta', 'cw', applyWatched, removeWatched);
    await feed(ctx, 'sync_pull_library_delta', 'cl', applyLibrary, removeLibrary);
  }

  /** Titles that came from Nuvio have no name or picture yet: look them up (the newest row of each title only). */
  async function hydrate(ctx) {
    const todo = new Map(), named = new Set();
    for (const d of ctx.prog.values()) if (d.name && d.metaId) named.add(d.metaId);
    for (const [vid, d] of [...ctx.prog].sort((a, b) => b[1].at - a[1].at)) if (!d.name && d.metaId && !named.has(d.metaId) && !todo.has('p:' + d.metaId)) todo.set('p:' + d.metaId, ['progress', vid, d]);
    for (const [cid, d] of ctx.lib) if (!d.name) todo.set('l:' + cid, ['library', cid, d]);
    const list = [...todo.values()].slice(0, 120);
    const out = { progress: [], library: [] };
    let i = 0;
    const work = async () => {
      while (i < list.length) {
        const [kind, key, d] = list[i++];
        const metaId = kind === 'library' ? key : d.metaId;
        const m = await meta(d.type === 'series' ? 'series' : 'movie', metaId).catch(() => null);
        if (!m || !m.name) continue;
        const { at, ...data } = d;
        const nd = { ...data, name: m.name, poster: m.poster || '', background: m.background || '' };
        if (kind === 'progress' && d.type === 'series' && d.season != null) { const v = (m.videos || []).find((x) => x.season === d.season && x.episode === d.episode); if (v) nd.epName = v.name || v.title || ''; }
        out[kind].push([key, nd]);
      }
    };
    await Promise.all([work(), work(), work(), work()]);
    if (out.progress.length) await writeRows(ctx.p, 'progress', out.progress);
    if (out.library.length) await writeRows(ctx.p, 'library', out.library);
    if (out.progress.length || out.library.length) { if (progress.rows) progress.rows = null; if (library.rows) library.rows = null; }
  }

  // ------------------------------------------------------------------ when it runs by itself
  /** On opening, switching profile and coming back to the app: a sync, if it's been a few minutes. */
  async function auto() {
    if (!profile || !session) return;
    const s = sess(profile.id); if (!s || !s.profileIndex) return;
    if (Date.now() - (state(profile.id).last || 0) < 3 * 60 * 1000) return;
    try {
      const c = await sync();
      if (c.progress || c.watched || c.library || c.removed) {
        progress.rows = null; library.rows = null;
        const here = location.hash.replace(/^#\/?/, '').split('/')[0];
        if (here === '' || here === 'library') route();
      }
    } catch (e) { /* it will try again later */ }
  }
  document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') auto(); });

  window.AxonNuvio = { signIn, profiles, link, signOut, status, sync, flush, auto, queueProgress, queueWatched, queueLibrary, queueRemoval, NuvioError };
})();
