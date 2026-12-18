'use strict';
// Opening an Axon backup: the file the TV app makes under Settings, Backup. It is built so a browser
// can read it: "AXONBAK1", a 16-byte salt, a 12-byte nonce, then the gzipped JSON sealed with AES-256-GCM
// under a key made from the passphrase (PBKDF2-HMAC-SHA256, 120 000 rounds). The magic text is also
// the authenticated header, so a changed header fails to open.
//
// This file only reads and sorts a backup; app.js saves what it finds. Nothing here touches the network
// except fetching a link the person typed, and nothing is logged.
(function (root) {
  const MAGIC = 'AXONBAK1';
  const ITERATIONS = 120000;
  const MAX_BYTES = 32 * 1024 * 1024;

  const text = (s) => new TextEncoder().encode(s);

  /** Decrypts and unpacks a backup file. Throws a message fit to show. */
  async function openBackup(buffer, passphrase) {
    const bytes = new Uint8Array(buffer);
    const head = MAGIC.length;
    const magic = text(MAGIC);
    if (bytes.length < head + 28 + 16 || !magic.every((b, i) => bytes[i] === b)) throw new Error("That isn't an Axon backup.");
    const salt = bytes.slice(head, head + 16);
    const iv = bytes.slice(head + 16, head + 28);
    const base = await crypto.subtle.importKey('raw', text(passphrase), 'PBKDF2', false, ['deriveKey']);
    const key = await crypto.subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: ITERATIONS }, base, { name: 'AES-GCM', length: 256 }, false, ['decrypt']);
    let plain;
    try { plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv, additionalData: magic, tagLength: 128 }, key, bytes.slice(head + 28)); }
    catch (e) { throw new Error("That passphrase doesn't open this backup (or the file is damaged)."); }
    let json;
    try {
      const packed = await new Response(new Blob([plain]).stream().pipeThrough(new DecompressionStream('gzip'))).text();
      json = JSON.parse(packed);
    } catch (e) { throw new Error("That isn't an Axon backup."); }
    if (!json || json.format !== 'axon-backup') throw new Error("That isn't an Axon backup.");
    if (json.version > 1) throw new Error('This backup is from a newer Axon. Update the web version first.');
    return json;
  }

  /** The addresses to try for a link, best first: Drive and Dropbox share links become direct downloads. Null if it isn't a link. */
  function backupLinks(link) {
    let t = String(link || '').trim();
    if (!t || /\s/.test(t)) return null;
    if (!/^https?:\/\//i.test(t)) t = 'https://' + t;
    let u;
    try { u = new URL(t); } catch (e) { return null; }
    const host = u.hostname.toLowerCase().replace(/^www\./, '');
    if (host === 'drive.google.com' || host === 'docs.google.com') {
      const parts = u.pathname.split('/').filter(Boolean);
      const d = parts.indexOf('d');
      const id = (d >= 0 && d + 1 < parts.length ? parts[d + 1] : u.searchParams.get('id')) || '';
      if (!/^[A-Za-z0-9_-]{10,}$/.test(id)) return null;
      return [`https://drive.usercontent.google.com/download?id=${id}&export=download&confirm=t`, `https://drive.google.com/uc?export=download&id=${id}&confirm=t`];
    }
    if (host === 'dropbox.com') { u.searchParams.set('dl', '1'); return [u.toString()]; }
    return [u.toString()];
  }

  /** Downloads the file a link points to. [doFetch] is fetch, or the desktop app's own (which isn't held back by web page rules). */
  async function fetchBackup(link, doFetch) {
    const urls = backupLinks(link);
    if (!urls) throw new Error("That doesn't look like a link to a file. In Drive, open the file, tap Share and copy the link.");
    let problem = null;
    for (const url of urls) {
      try {
        const r = await doFetch(url);
        if (!r.ok) throw new Error(`The link answered ${r.status}. Check it's shared with anyone who has the link.`);
        const bytes = new Uint8Array(await r.arrayBuffer());
        if (bytes.length > MAX_BYTES) throw new Error('That file is too big to be a backup.');
        if (new TextDecoder('latin1').decode(bytes.slice(0, MAGIC.length)) !== MAGIC) {
          const start = new TextDecoder('latin1').decode(bytes.slice(0, 200)).trimStart();
          throw new Error(start.startsWith('<') ? 'That link opens a web page, not the backup file. Share the file with Anyone with the link.' : "That link isn't an Axon backup file.");
        }
        return bytes.buffer;
      } catch (e) {
        problem = e instanceof TypeError
          ? new Error("This browser can't download that link (the site doesn't allow it). Save the file from the link, then choose it above.")
          : e;
      }
    }
    throw problem || new Error("That link didn't work.");
  }

  // ---------------------------------------------------------------- sorting what's inside

  /** A stored value: plain, or { x: ... } when the TV had it encrypted. */
  const val = (v) => (v && typeof v === 'object' && 'x' in v ? v.x : v);
  const pref = (json, file, key) => { const e = json.prefs && json.prefs[file] && json.prefs[file][key]; return e ? val(e.v) : undefined; };
  const rows = (json, table) => (json.tables && Array.isArray(json.tables[table]) ? json.tables[table] : []);
  const isId = (id) => /^tt\d+$/.test(String(id || ''));
  const stremioBase = (url) => String(url || '').trim().replace(/^stremio:\/\//i, 'https://').split('#')[0].replace(/\/manifest\.json.*$/i, '').replace(/\/+$/, '');

  /**
   * What the web app can use from a backup. [helpers] are the web app's own add-on checks
   * (resourceNames, looksAdult) and [cinemeta] the catalogue address it already has built in.
   * Things the web app has no place for (IPTV playlists, music, other debrid keys) aren't listed.
   */
  function plan(json, helpers, cinemeta) {
    const out = { made: json.createdAt || 0, shared: !!json.shared, torbox: '', tmdb: '', mdblist: '', addons: [], addonsOff: 0, profiles: [], library: [], progress: [], skipped: 0 };
    const tb = pref(json, 'zapp', 'tbKey');
    if (typeof tb === 'string') out.torbox = tb.trim();
    const tm = pref(json, 'zapp', 'tmdbKey'), md = pref(json, 'zapp', 'mdblistKey');
    if (typeof tm === 'string') out.tmdb = tm.trim();
    if (typeof md === 'string') out.mdblist = md.trim();

    const seen = new Set();
    for (const r of rows(json, 'addons').slice().sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0))) {
      if (!r.enabled) { out.addonsOff++; continue; }
      const base = stremioBase(val(r.manifestUrl));
      if (!/^https?:\/\//i.test(base) || seen.has(base) || (cinemeta && base.replace(/^https?:\/\//, '') === cinemeta.replace(/^https?:\/\//, ''))) continue;
      seen.add(base);
      let m = null;
      try { m = JSON.parse(r.manifestJson); } catch (e) {}
      m = m && typeof m === 'object' ? m : {};
      const res = helpers.resourceNames(m);
      let host = '';
      try { host = new URL(base).host; } catch (e) { continue; }
      out.addons.push({
        name: r.name || m.name || 'Add-on', base, host,
        // An add-on whose manifest didn't come across is still kept, as a source (the web app asks it for streams).
        hasStreams: m.resources ? res.includes('stream') : true,
        hasCatalogs: res.includes('catalog') && (m.catalogs || []).length > 0,
        adult: helpers.looksAdult(m),
      });
    }

    for (const r of rows(json, 'profiles')) {
      const pin = val(r.pin);
      out.profiles.push({ androidId: Number(r.id), name: String(r.name || 'Profile').slice(0, 18), color: Number(r.color) || 0, kids: !!Number(r.kids), pin: /^\d{4,6}$/.test(String(pin || '')) ? String(pin) : null, order: Number(r.sortOrder) || 0 });
    }
    out.profiles.sort((a, b) => a.order - b.order || a.androidId - b.androidId);

    for (const r of rows(json, 'library')) {
      if (!isId(r.metaId) || !r.name) { out.skipped++; continue; }
      out.library.push({ androidId: Number(r.profileId) || 1, metaId: r.metaId, type: r.type === 'series' ? 'series' : 'movie', name: r.name, poster: r.poster || '', at: Number(r.addedAt) || 0 });
    }

    for (const r of rows(json, 'watch_progress')) {
      if (!isId(r.metaId) || !r.name || String(r.videoId || '').startsWith('catchup:')) { out.skipped++; continue; }
      const watched = !!Number(r.watched);
      if (Number(r.hidden) && !watched) continue;
      const m = /^(tt\d+):(\d+):(\d+)$/.exec(String(r.videoId || ''));
      const series = r.type === 'series' || !!m;
      if (series && !m) { out.skipped++; continue; }
      let pos = Math.floor((Number(r.position) || 0) / 1000);
      let dur = Math.floor((Number(r.duration) || 0) / 1000);
      if (dur <= 0) { if (!watched) { out.skipped++; continue; } dur = 1; }
      if (watched) pos = dur;
      const label = String(r.episodeLabel || '');
      out.progress.push({
        androidId: Number(r.profileId) || 1, id: series ? r.videoId : r.metaId, type: series ? 'series' : 'movie', metaId: r.metaId,
        name: r.name, poster: r.poster || '', background: r.background || '',
        season: m ? Number(m[2]) : null, episode: m ? Number(m[3]) : null, epName: label.includes(' · ') ? label.split(' · ').slice(1).join(' · ') : '',
        pos, dur, watched, at: Number(r.updatedAt) || 0,
      });
    }
    out.progress.sort((a, b) => a.at - b.at);
    return out;
  }

  root.AxonBackup = { openBackup, backupLinks, fetchBackup, plan };
  if (typeof module !== 'undefined' && module.exports) module.exports = root.AxonBackup;
})(typeof window !== 'undefined' ? window : globalThis);
