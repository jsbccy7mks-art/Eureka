'use strict';
// The project's public address and publishable key: safe to be here (every account only reaches its
// own rows, enforced by the database). Never the secret key.
const SUPABASE_URL = 'https://zgjunbsqwiuxtwqxsuns.supabase.co';
const SUPABASE_KEY = 'sb_publishable_1Bm5koJzPN5QtKRipoDMyA_fC5JjhvX';
const CINEMETA = 'https://v3-cinemeta.strem.io';
const TORRENTIO = 'https://torrentio.strem.fun';


// ------------------------------------------------------------------ account (Supabase, plain HTTPS)
// The sign-in session lives in this browser's storage, like any website's login; tokens are never
// shown or logged. Signing out clears it.
const SESSION_KEY = 'axon.session';
function keepSession(d) {
  session = { access_token: d.access_token, refresh_token: d.refresh_token, expires_at: d.expires_at || Math.floor(Date.now() / 1000) + (d.expires_in || 3600), user: { id: d.user.id, email: d.user.email } };
  try { localStorage.setItem(SESSION_KEY, JSON.stringify(session)); localStorage.removeItem(WHY_KEY); } catch (e) {}
  nativeSession(session);
  return session;
}
function dropSession(why) {
  session = null;
  try { localStorage.removeItem(SESSION_KEY); } catch (e) {}
  nativeSession(null);
  try { if (why) localStorage.setItem(WHY_KEY, why + ' (' + new Date().toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }) + ')'); else localStorage.removeItem(WHY_KEY); } catch (e) {}
}
/** Axon for Mac also keeps the sign-in in a file of its own, written to disk at once: the app quits for an update
 *  right after renewing it sometimes, and the page's storage may not have reached the disk yet. */
const WHY_KEY = 'axon.signedOutWhy';
const nativeCall = (cmd, args) => { const T = window.__TAURI__; return T && T.core && T.core.invoke ? T.core.invoke(cmd, args || {}) : null; };
function nativeSession(s) {
  try { const p = nativeCall('session_save', { json: s ? JSON.stringify(s) : '' }); if (p && p.catch) p.catch(() => {}); } catch (e) {}
}
/** At start: whichever copy of the sign-in is newer (the page's storage or the file) is the one to use. */
async function restoreNativeSession() {
  try {
    const p = nativeCall('session_load');
    if (!p) return;
    const raw = await p;
    if (!raw) return;
    const f = JSON.parse(raw);
    if (!f || !f.refresh_token || !f.user || !f.user.id) return;
    if (!session || (f.expires_at || 0) > (session.expires_at || 0)) {
      session = f;
      try { localStorage.setItem(SESSION_KEY, raw); } catch (e) {}
    }
  } catch (e) { /* the page's own copy is used */ }
}
/** Only a plain "that sign-in is finished" from Axon ends it; busy, offline and odd replies leave it to try again. */
function signInIsDead(e) {
  if (!e || !e.status || e.status < 400 || e.status > 403) return false;
  const code = String(e.code || '').toLowerCase(), msg = String(e.message || '').toLowerCase();
  return ['refresh_token_not_found', 'refresh_token_already_used', 'session_not_found', 'session_expired', 'invalid_grant', 'user_not_found', 'user_banned'].includes(code) ||
    msg.includes('refresh token') || msg.includes('session');
}
function whyDead(e) {
  const code = String(e.code || '').toLowerCase(), msg = String(e.message || '').toLowerCase();
  if (code === 'refresh_token_already_used' || msg.includes('already used')) return "Axon said this sign-in's key had already been used (usually the app was closed while it was renewing, or another copy renewed it)";
  if (code === 'refresh_token_not_found' || msg.includes('not found')) return "Axon didn't recognise the saved sign-in (it was signed out from the account, or it ran out)";
  return 'Axon said the sign-in had ended (' + (e.status || '') + ' ' + (e.code || e.message || '').toString().slice(0, 60) + ')';
}
async function authCall(path, body, token) {
  const headers = { apikey: SUPABASE_KEY, 'Content-Type': 'application/json' };
  if (token) headers.Authorization = 'Bearer ' + token;
  const r = await fetch(`${SUPABASE_URL}/auth/v1/${path}`, { method: 'POST', headers, body: JSON.stringify(body || {}) });
  const d = await r.json().catch(() => ({}));
  if (!r.ok) { const e = new Error(d.msg || d.error_description || d.message || d.error || 'Error ' + r.status); e.status = r.status; e.code = d.error_code || d.code; throw e; }
  return d;
}
const auth = {
  signUp: (email, password, invite) => authCall('signup', { email, password, data: { invite } }),
  signIn: (email, password) => authCall('token?grant_type=password', { email, password }),
  refresh: (refresh_token) => authCall('token?grant_type=refresh_token', { refresh_token }),
  signOut: (token) => authCall('logout', {}, token),
};
/** A current access token, renewing it when it's about to run out. One renewal at a time: a second one with the
 *  same refresh token (the page reloading itself for an update, or Axon open twice) would be refused, and that
 *  used to sign you out. */
let refreshing = null;
async function token() {
  if (!session) throw new Error('signed out');
  if (session.expires_at - 60 < Date.now() / 1000) {
    if (!refreshing) {
      refreshing = (async () => {
        const used = session.refresh_token;
        try { keepSession(await auth.refresh(used)); }
        catch (e) {
          // Another copy of Axon may have renewed it already: take its session instead of giving up.
          let other = null;
          try { other = JSON.parse(localStorage.getItem(SESSION_KEY) || 'null'); } catch (x) { /* none */ }
          if (other && other.refresh_token && other.refresh_token !== used) {
            session = other;
            if (other.expires_at - 60 >= Date.now() / 1000) return;
            try { keepSession(await auth.refresh(other.refresh_token)); return; } catch (e2) { e = e2; }
          }
          if (signInIsDead(e)) { dropSession(whyDead(e)); authView('in'); }
          throw e;
        }
      })().finally(() => { refreshing = null; });
    }
    await refreshing;
    if (!session) throw new Error('signed out');
  }
  return session.access_token;
}
window.axonSettle = async () => { if (refreshing) { try { await refreshing; } catch (e) { /* it's over either way */ } } await new Promise((r) => setTimeout(r, 400)); };
async function rest(method, path, body, prefer) {
  const headers = { apikey: SUPABASE_KEY, Authorization: 'Bearer ' + await token() };
  if (body) headers['Content-Type'] = 'application/json';
  if (prefer) headers.Prefer = prefer;
  const r = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, { method, headers, body: body ? JSON.stringify(body) : undefined });
  if (!r.ok) { const d = await r.json().catch(() => ({})); throw new Error(d.message || 'Error ' + r.status); }
  return r.status === 204 || r.status === 201 ? null : r.json();
}
const $ = (id) => document.getElementById(id);
const view = $('view');
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

let session = null;
let tmdbKey = '', mdbKey = ''; // TMDB and MDBList keys (optional extras), kept encrypted in the account like the TorBox key
let nuvioSessions = {};   // Nuvio sign-ins by Axon profile id (kept encrypted in the account)
let tbKey = null;          // TorBox key, only ever in memory (the account holds it encrypted)
let password = null;       // only between signing in/up and finishing setup, then forgotten

function toast(text) {
  const t = $('toast'); t.textContent = text; t.classList.add('show');
  clearTimeout(toast.h); toast.h = setTimeout(() => t.classList.remove('show'), 2600);
}
function msg(el, kind, text) { el.className = 'msg ' + kind; el.textContent = text; }

// ------------------------------------------------------------------ the key vault
// The TorBox key is encrypted with a key made from your account password (PBKDF2-SHA256, 120 000
// rounds, AES-256-GCM) before it's saved, so the database only holds scrambled bytes. This browser
// keeps that password-made key in IndexedDB as a non-exportable key: it can decrypt, but can't be read out.
const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

async function deriveKey(pass, salt) {
  const base = await crypto.subtle.importKey('raw', new TextEncoder().encode(pass), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: 120000 }, base, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
}
function idb() {
  return new Promise((res, rej) => {
    const r = indexedDB.open('axon', 1);
    r.onupgradeneeded = () => r.result.createObjectStore('kv');
    r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
  });
}
async function idbGet(k) { try { const db = await idb(); return await new Promise((res) => { const q = db.transaction('kv').objectStore('kv').get(k); q.onsuccess = () => res(q.result); q.onerror = () => res(undefined); }); } catch (e) { return undefined; } }
async function idbSet(k, v) { try { const db = await idb(); await new Promise((res) => { const t = db.transaction('kv', 'readwrite'); t.objectStore('kv').put(v, k); t.oncomplete = res; t.onerror = res; }); } catch (e) {} }
async function idbClear() { try { const db = await idb(); await new Promise((res) => { const t = db.transaction('kv', 'readwrite'); t.objectStore('kv').clear(); t.oncomplete = res; t.onerror = res; }); } catch (e) {} }

let userAddons = [];       // your own Stremio add-ons (their links hold your keys): kept encrypted like the TorBox key
const hasSources = () => !!tbKey || userAddons.length > 0;

async function secretRows() {
  const rows = await rest('GET', 'sync_items?kind=eq.secret&deleted=eq.false&select=key,data');
  return (rows || []).filter((r) => r.data && r.data.ct);
}
/** Unlocks with the key this browser keeps, or with [pass] (making and keeping that key). */
let vaultLoaded = false;   // the account's keys and add-ons have been read in this page
async function unlock(pass) {
  const rows = await secretRows();
  vaultLoaded = true;
  const base = rows.find((r) => r.key === 'torbox') || rows[0];
  let stored = await idbGet('vault:' + session.user.id);
  if (pass) {
    const salt = base ? unb64(base.data.salt) : crypto.getRandomValues(new Uint8Array(16));
    stored = { key: await deriveKey(pass, salt), salt: b64(salt) };
    await idbSet('vault:' + session.user.id, stored);
  }
  if (!base) return stored ? 'empty' : 'locked';
  if (!stored || stored.salt !== base.data.salt) return 'locked';
  let opened = false;
  for (const r of rows) {
    try {
      const plain = new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(r.data.iv) }, stored.key, unb64(r.data.ct)));
      if (r.key === 'torbox') tbKey = plain;
      if (r.key === 'addons') userAddons = JSON.parse(plain);
      if (r.key === 'tmdb') tmdbKey = plain;
      if (r.key === 'mdblist') mdbKey = plain;
      if (r.key === 'posters') tvPosters = JSON.parse(plain);
      if (r.key.startsWith('nuvio:') && plain) nuvioSessions[r.key.slice(6)] = JSON.parse(plain);
      opened = true;
    } catch (e) {}
  }
  if (window.AxonTmdb) AxonTmdb.setKeys(tmdbKey, mdbKey);
  return opened ? (tbKey || userAddons.length ? 'open' : 'empty') : 'locked';
}
async function saveSecret(name, value) {
  const stored = await idbGet('vault:' + session.user.id);
  if (!stored) throw new Error('locked');
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, stored.key, new TextEncoder().encode(value));
  await rest('POST', 'sync_items?on_conflict=user_id,kind,key',
    { user_id: session.user.id, kind: 'secret', key: name, device: 'web', deleted: false, data: { v: 1, salt: stored.salt, iv: b64(iv), ct: b64(ct) } },
    'resolution=merge-duplicates,return=minimal');
}
async function saveTorBox(key) { await saveSecret('torbox', key); tbKey = key; }
async function saveExtraKeys(t, m) {
  if (t != null) { await saveSecret('tmdb', t); tmdbKey = t; }
  if (m != null) { await saveSecret('mdblist', m); mdbKey = m; }
  AxonTmdb.setKeys(tmdbKey, mdbKey);
}
async function saveAddons(list) { await saveSecret('addons', JSON.stringify(list)); userAddons = list; }

/** Asks TorBox whether the key works. null: couldn't ask (offline, or the browser was blocked). */
async function checkTorBox(key) {
  try {
    const r = await fetch('https://api.torbox.app/v1/api/user/me', { headers: { Authorization: 'Bearer ' + key } });
    if (r.status === 401 || r.status === 403) return false;
    const d = await r.json();
    return !!d.success;
  } catch (e) { return null; }
}

// ------------------------------------------------------------------ screens: account
function authView(mode = 'in') {
  chrome(false);
  view.innerHTML = `
  <div class="center">
    <div class="logo" style="font-size:34px;text-align:center;margin-bottom:6px">Axon</div>
    <p class="dim" style="text-align:center;margin:0 0 22px">Films and series, ready to watch or download.</p>
    <div class="card">
      <div class="tabs"><button data-m="in" aria-pressed="${mode === 'in'}">Sign in</button><button data-m="up" aria-pressed="${mode === 'up'}">Create account</button></div>
      <form id="authForm" autocomplete="on">
        <div class="field"><label for="email">Email</label><input id="email" type="email" autocomplete="email" required></div>
        <div class="field"><label for="pass">Password${mode === 'up' ? ' (at least 8 characters)' : ''}</label><input id="pass" type="password" autocomplete="${mode === 'up' ? 'new-password' : 'current-password'}" required minlength="${mode === 'up' ? 8 : 1}"></div>
        ${mode === 'up' ? `<div class="field"><label for="invite">Invite code</label><input id="invite" autocapitalize="characters" autocomplete="off" required></div>` : ''}
        <button class="btn primary block" id="go">${mode === 'up' ? 'Create account' : 'Sign in'}</button>
        <div class="msg" id="authMsg"></div>
      </form>
      ${(() => { let w = ''; try { w = localStorage.getItem(WHY_KEY) || ''; } catch (e) {} return w ? `<p class="faint small" style="margin:12px 0 0">You were signed out: ${esc(w)}.</p>` : ''; })()}
    </div>
    ${mode === 'up' ? '<p class="faint small" style="text-align:center;margin-top:14px">Your password also locks your TorBox key, so keep it safe: if you lose it, you\'ll just need to add the key again.</p>' : ''}
  </div>`;
  view.querySelectorAll('.tabs button').forEach((b) => b.onclick = () => authView(b.dataset.m));
  $('authForm').onsubmit = async (e) => {
    e.preventDefault();
    const email = $('email').value.trim(), pass = $('pass').value, m = $('authMsg');
    $('go').disabled = true;
    msg(m, 'work', mode === 'up' ? 'Creating your account…' : 'Signing in…');
    try {
      if (mode === 'up') {
        const invite = $('invite').value.trim().toUpperCase();
        let d;
        try { d = await auth.signUp(email, pass, invite); }
        catch (error) {
          if (/database error|invite/i.test(error.message)) throw new Error("That invite code isn't right. Check it and try again.");
          if (/registered|exists/i.test(error.message) || error.code === 'user_already_exists') throw new Error('There is already an account with that email. Sign in instead.');
          if (/weak|password/i.test(error.message)) throw new Error('Pick a longer password (at least 8 characters).');
          throw error;
        }
        if (!d.access_token) throw new Error('Account made, but email confirmation is still switched on in Supabase. Turn off "Confirm email", then sign in.');
        keepSession(d);
      } else {
        try { keepSession(await auth.signIn(email, pass)); }
        catch (error) { throw new Error(/invalid/i.test(error.message) ? "That email and password don't match." : error.message); }
      }
      password = pass;
      const state = await unlock(pass);
      password = null;
      if (state === 'open') { toast('Signed in'); start(); } else setupView();
    } catch (err) {
      msg(m, 'err', err.message || "That didn't work. Try again.");
    } finally {
      const g = $('go'); if (g) g.disabled = false;
    }
  };
}

function unlockView() {
  chrome(false);
  view.innerHTML = `
  <div class="center"><div class="card">
    <h1 style="font-size:22px">Unlock</h1>
    <p class="dim small">Enter your password once on this device to unlock your TorBox key.</p>
    <form id="uf">
      <div class="field"><label for="pass">Password</label><input id="pass" type="password" autocomplete="current-password" required></div>
      <button class="btn primary block" id="go">Unlock</button>
      <div class="msg" id="um"></div>
    </form>
    <button class="btn block" style="margin-top:10px" id="out">Sign out</button>
  </div></div>`;
  $('out').onclick = signOut;
  $('uf').onsubmit = async (e) => {
    e.preventDefault();
    $('go').disabled = true;
    msg($('um'), 'work', 'Unlocking…');
    try {
      try { keepSession(await auth.signIn(session.user.email, $('pass').value)); }
      catch (error) { throw new Error("That password isn't right."); }
      const state = await unlock($('pass').value);
      if (state === 'open') start();
      else if (state === 'empty') setupView();
      else throw new Error("That password doesn't open the saved key. Add your TorBox key again in Settings.");
    } catch (err) { msg($('um'), 'err', err.message); }
    finally { const g = $('go'); if (g) g.disabled = false; }
  };
}

function setupView(fromSettings = false) {
  chrome(fromSettings);
  view.innerHTML = `
  <div class="center" style="margin-top:${fromSettings ? '3vh' : '8vh'}"><div class="card">
    <h1 style="font-size:22px">${fromSettings ? 'TorBox key' : 'Link TorBox'}</h1>
    <p class="dim small">Paste your API key from <a href="https://torbox.app/settings" target="_blank" rel="noopener">torbox.app/settings</a> (the "API key" box). It's encrypted before it's saved to your account.</p>
    <form id="sf">
      <div class="field"><label for="tb">TorBox API key</label><input id="tb" autocomplete="off" autocapitalize="off" spellcheck="false" required></div>
      <button class="btn primary block" id="go">${fromSettings ? 'Save' : 'Link TorBox'}</button>
      <div class="msg" id="sm"></div>
    </form>
    ${fromSettings ? '' : '<button class="btn block" style="margin-top:10px" id="useAddon">Use my Stremio add-on instead (like Debridio)</button><button class="btn block" style="margin-top:10px" id="restore">Restore from an Axon backup</button><button class="btn block" style="margin-top:10px" id="skip">Later</button>'}
  </div></div>`;
  const skip = $('skip'); if (skip) skip.onclick = () => start();
  const ua = $('useAddon'); if (ua) ua.onclick = () => addonSheet(() => start());
  const rs = $('restore'); if (rs) rs.onclick = () => restoreSheet(() => start());
  $('sf').onsubmit = async (e) => {
    e.preventDefault();
    const key = $('tb').value.trim().replace(/\s+/g, '');
    $('go').disabled = true;
    msg($('sm'), 'work', 'Checking the key with TorBox…');
    try {
      const ok = await checkTorBox(key);
      if (ok === false) throw new Error("TorBox didn't accept that key. Copy it again from torbox.app/settings.");
      const stored = await idbGet('vault:' + session.user.id);
      if (!stored) { unlockView(); return; }
      await saveTorBox(key);
      toast(ok === null ? 'Saved (TorBox could not be reached to check it)' : 'TorBox linked');
      start();
    } catch (err) { msg($('sm'), 'err', err.message || "That didn't save. Try again."); }
    finally { const g = $('go'); if (g) g.disabled = false; }
  };
}

async function signOut() {
  if (session) await auth.signOut(session.access_token).catch(() => {});
  await idbClear();
  dropSession(); tbKey = null; tmdbKey = ''; mdbKey = ''; nuvioSessions = {}; if (window.AxonTmdb) AxonTmdb.setKeys('', ''); password = null;
  profile = null; profiles = []; progress.rows = null; library.rows = null;
  applyTheme('aurora');
  authView('in');
}

// ------------------------------------------------------------------ the app frame
/** Shows or hides the header and tab bar (hidden on the sign-in screens). */
function chrome(on) {
  if (on) privateGesture();
  $('top').hidden = !on;
  $('tabs').hidden = !on;
  document.body.classList.toggle('framed', on);
}
function setTab(name) {
  document.querySelectorAll('#tabs a').forEach((a) => a.classList.toggle('on', a.dataset.tab === name));
}
window.addEventListener('scroll', () => $('top').classList.toggle('solid', window.scrollY > 40), { passive: true });

// ------------------------------------------------------------------ themes (the TV app's)
const THEMES = [
  { id: 'aurora', name: 'Aurora', bg: '#0A0A14', panel: '#15152A', a: '#4D7CFF', b: '#FF5FA2' },
  { id: 'ocean', name: 'Ocean', bg: '#0A0E1A', panel: '#121A2C', a: '#7A5CFF', b: '#2FD3F0' },
  { id: 'sunset', name: 'Sunset', bg: '#120A0E', panel: '#22141B', a: '#FF8A3D', b: '#FF4F8B' },
  { id: 'emerald', name: 'Emerald', bg: '#07110E', panel: '#10201B', a: '#22C58B', b: '#2E9BF0' },
  { id: 'mono', name: 'Monochrome', bg: '#000000', panel: '#0D0D0D', a: '#5E5E5E', b: '#E6E6E6' },
];
function mix(hex, toward, t) {
  const p = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const [a, b] = [p(hex), p(toward)];
  return '#' + a.map((v, i) => Math.round(v + (b[i] - v) * t).toString(16).padStart(2, '0')).join('');
}
function applyTheme(id) {
  const t = THEMES.find((x) => x.id === id) || THEMES[0];
  const r = document.documentElement.style;
  r.setProperty('--bg', t.bg); r.setProperty('--panel', t.panel); r.setProperty('--panel2', mix(t.panel, '#ffffff', 0.05));
  r.setProperty('--a', t.a); r.setProperty('--b', t.b);
  document.querySelector('meta[name="theme-color"]').content = t.bg;
  return t;
}

// ------------------------------------------------------------------ profiles (like the TV's)
// Each profile keeps its own Continue watching, Watchlist and theme. The first profile ("main") uses
// plain keys, so what was saved before profiles existed stays with it; others prefix theirs.
const AVATARS = [['#4D7CFF', '#FF5FA2'], ['#FF8A3D', '#FF4F8B'], ['#22C58B', '#2E9BF0'], ['#7A5CFF', '#2FD3F0'], ['#FFC94A', '#FF7A45'], ['#B45CFF', '#FF6FD8'], ['#3DDBD9', '#4D7CFF'], ['#8A8F9C', '#E6E6E6']];
let profiles = [];
let profile = null;
const pk = (k) => (!profile || profile.id === 'main') ? k : `${profile.id}|${k}`;
const unpk = (k) => k.includes('|') ? k.slice(k.indexOf('|') + 1) : k;
const mine = () => (!profile || profile.id === 'main') ? 'key=not.like.*%7C*' : `key=like.${encodeURIComponent(profile.id)}%7C*`;

function avatar(p, size = 40) {
  const [a, b] = AVATARS[(p.color || 0) % AVATARS.length];
  return `<div class="avatar" style="width:${size}px;height:${size}px;font-size:${Math.round(size * 0.42)}px;background:linear-gradient(135deg,${a},${b})">${esc((p.name || '?').trim().charAt(0).toUpperCase())}${p.kids ? '<span class="kidtag">KIDS</span>' : ''}</div>`;
}
async function pinHash(pin, salt) {
  const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${salt}:${pin}`));
  return [...new Uint8Array(d)].map((x) => x.toString(16).padStart(2, '0')).join('');
}
const profilesStore = {
  async load() {
    let rows = [];
    try { rows = await rest('GET', 'sync_items?kind=eq.profile&deleted=eq.false&select=key,data') || []; } catch (e) {}
    profiles = rows.filter((r) => r.data && r.data.name).map((r) => ({ ...r.data, id: r.key })).sort((a, b) => (a.order || 0) - (b.order || 0));
    if (!profiles.some((p) => p.id === 'main')) {
      const name = (session.user.email || 'Me').split('@')[0].replace(/[._-]+/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase()).slice(0, 18) || 'Me';
      profiles.unshift({ id: 'main', name, color: 0, kids: false, pin: null, order: 0, implicit: true });
    }
    return profiles;
  },
  async save(p) {
    const { id, implicit, ...data } = p;
    await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'profile', key: id, device: 'web', deleted: false, data }, 'resolution=merge-duplicates,return=minimal');
    delete p.implicit;
  },
  async remove(p) {
    await rest('PATCH', `sync_items?kind=eq.profile&key=eq.${encodeURIComponent(p.id)}`, { deleted: true }, 'return=minimal');
    // Their Continue watching, Watchlist and settings go too.
    await rest('PATCH', `sync_items?key=like.${encodeURIComponent(p.id)}%7C*`, { deleted: true }, 'return=minimal').catch(() => {});
  },
};
const lastProfileKey = () => 'axon.profile.' + (session ? session.user.id : '');

/** Uses [p] from now on: its theme, its lists. */
async function useProfile(p) {
  profile = p;
  try { localStorage.setItem(lastProfileKey(), p.id); } catch (e) {}
  progress.rows = null; library.rows = null;
  if (window.AxonNuvio) setTimeout(() => AxonNuvio.auto(), 1500);
  let theme = null;
  try { theme = localStorage.getItem('axon.theme.' + p.id); } catch (e) {}
  applyTheme(theme || 'aurora');
  $('me').innerHTML = avatar(p, 32);
  // This profile's settings, from the account, in one request.
  rest('GET', `sync_items?kind=eq.setting&deleted=eq.false&${mine()}&select=key,data`).then((rows) => {
    if (profile !== p) return;
    for (const r of rows || []) {
      const n = unpk(r.key), v = r.data && r.data.value;
      if (v == null) continue;
      try {
        if (n === 'player') localStorage.setItem('axon.player.' + p.id, v);
        else if (n === 'allSources') localStorage.setItem('axon.allsrc.' + p.id, v ? '1' : '0');
        else if (n === 'theme') { if (v !== theme) { applyTheme(v); localStorage.setItem('axon.theme.' + p.id, v); } }
        else if (n in PREFS) localStorage.setItem(`axon.pref.${p.id}.${n}`, JSON.stringify(v));
      } catch (e) {}
    }
  }).catch(() => {});
}

/** After signing in: who's watching (when there's a choice), then Home. */
async function start() {
  await profilesStore.load();
  setTimeout(checkExternal, 400);
  if (window.AxonDesktop) setTimeout(macNotice, 8000);
  setTimeout(() => announceFetches().catch(() => {}), 2500);
  let last = null;
  try { last = localStorage.getItem(lastProfileKey()); } catch (e) {}
  const p = profiles.find((x) => x.id === last) || (profiles.length === 1 ? profiles[0] : null);
  const want = location.hash && location.hash !== '#/profiles' && location.hash !== '#/torbox' ? location.hash : '#/';
  if (p && !(p !== profiles.find((x) => x.id === last) && p.pin)) { await useProfile(p); go(want); return; }
  go('#/profiles');
}

function whoView() {
  chrome(false);
  view.innerHTML = `<div class="who"><h1>Who's watching?</h1><div class="whogrid">
    ${profiles.map((p, i) => `<button class="whop" data-i="${i}">${avatar(p, 92)}<span>${esc(p.name)}</span>${p.pin ? '<small>PIN</small>' : ''}</button>`).join('')}
    </div><button class="btn" id="manage" style="margin-top:28px">Manage profiles</button></div>`;
  view.querySelectorAll('.whop').forEach((b) => b.onclick = () => enterProfile(profiles[Number(b.dataset.i)]));
  $('manage').onclick = async () => { if (!profile) await useProfile(profiles[0]); go('#/settings'); };
}

/** Opens [p], asking for its PIN first if it has one. */
function enterProfile(p, then = '#/') {
  if (!p.pin) { useProfile(p).then(() => go(then)); return; }
  openSheet(`<div style="text-align:center">${avatar(p, 72)}<h2 style="margin:12px 0 4px">${esc(p.name)}</h2><p class="dim small">Enter the PIN</p>
    <input id="pin" class="pinbox" type="password" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="off">
    <div class="msg" id="pinmsg"></div></div>`);
  const box = $('pin');
  setTimeout(() => box.focus(), 250);
  box.oninput = async () => {
    if (box.value.length < 4) return;
    if (await pinHash(box.value, p.pin.salt) === p.pin.hash) { closeSheet(); await useProfile(p); go(then); }
    else if (box.value.length >= 6 || box.value.length === (p.pin.len || 4)) { msg($('pinmsg'), 'err', "That's not the PIN."); box.value = ''; }
  };
}

function profileEditor(p) {
  const editing = !!p;
  const d = p ? { ...p } : { id: 'p' + Date.now().toString(36), name: '', color: profiles.length % AVATARS.length, kids: false, pin: null, order: profiles.length };
  openSheet(`<h2 style="margin-top:0">${editing ? 'Edit profile' : 'Add a profile'}</h2>
    <div style="display:flex;justify-content:center;margin-bottom:14px" id="pv">${avatar(d, 76)}</div>
    <div class="field"><label for="pname">Name</label><input id="pname" maxlength="18" value="${esc(d.name)}"></div>
    <div class="field"><label>Colour</label><div class="swatches">${AVATARS.map(([a, b], i) => `<button class="sw${i === d.color ? ' on' : ''}" data-c="${i}" style="background:linear-gradient(135deg,${a},${b})" aria-label="Colour ${i + 1}"></button>`).join('')}</div></div>
    <label class="toggle"><input type="checkbox" id="pkids" ${d.kids ? 'checked' : ''}><span>Kids profile<small>Only family and animated films and series.</small></span></label>
    <div class="field" style="margin-top:14px"><label for="ppin">PIN (4 to 6 numbers)${d.pin ? ', leave empty to keep it' : ', optional'}</label><input id="ppin" type="password" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="off"></div>
    ${d.pin ? '<label class="toggle"><input type="checkbox" id="pnopin"><span>Remove the PIN</span></label>' : ''}
    <button class="btn primary block" id="psave" style="margin-top:16px">Save</button>
    ${editing && d.id !== 'main' ? '<button class="btn block danger" id="pdel" style="margin-top:10px">Delete profile</button>' : ''}
    <div class="msg" id="pmsg"></div>`);
  const redraw = () => { $('pv').innerHTML = avatar({ ...d, name: $('pname').value || '?', kids: $('pkids').checked }, 76); };
  $('pname').oninput = redraw; $('pkids').onchange = redraw;
  $('sheetBody').querySelectorAll('.sw').forEach((b) => b.onclick = () => {
    d.color = Number(b.dataset.c);
    $('sheetBody').querySelectorAll('.sw').forEach((x) => x.classList.toggle('on', x === b)); redraw();
  });
  $('psave').onclick = async () => {
    const name = $('pname').value.trim();
    if (!name) { msg($('pmsg'), 'err', 'Give the profile a name.'); return; }
    const pin = $('ppin').value.trim();
    if (pin && !/^\d{4,6}$/.test(pin)) { msg($('pmsg'), 'err', 'A PIN is 4 to 6 numbers.'); return; }
    d.name = name; d.kids = $('pkids').checked;
    if (pin) { const salt = b64(crypto.getRandomValues(new Uint8Array(8))); d.pin = { salt, hash: await pinHash(pin, salt), len: pin.length }; }
    if ($('pnopin') && $('pnopin').checked) d.pin = null;
    $('psave').disabled = true;
    try {
      // Saving any profile saves the first one too, so it isn't only implied any more.
      const first = profiles.find((x) => x.id === 'main');
      if (first && first.implicit && d.id !== 'main') await profilesStore.save(first);
      await profilesStore.save(d);
      await profilesStore.load();
      if (profile && profile.id === d.id) await useProfile(profiles.find((x) => x.id === d.id) || profile);
      closeSheet(); toast('Saved'); route();
    } catch (e) { msg($('pmsg'), 'err', "That didn't save. Try again."); $('psave').disabled = false; }
  };
  const del = $('pdel');
  if (del) del.onclick = async () => {
    if (!confirm(`Delete ${d.name}? Their Continue watching and Watchlist go too.`)) return;
    try {
      await profilesStore.remove(d); await profilesStore.load();
      if (profile && profile.id === d.id) await useProfile(profiles[0]);
      closeSheet(); toast('Deleted'); route();
    } catch (e) { msg($('pmsg'), 'err', "That didn't work. Try again."); }
  };
}

// ------------------------------------------------------------------ per-profile settings and the watchlist
const setting = {
  async get(name) {
    try { const r = await rest('GET', `sync_items?kind=eq.setting&key=eq.${encodeURIComponent(pk(name))}&deleted=eq.false&select=data`); return r && r[0] ? r[0].data.value : null; }
    catch (e) { return null; }
  },
  async set(name, value) {
    try { await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'setting', key: pk(name), device: 'web', deleted: false, data: { value } }, 'resolution=merge-duplicates,return=minimal'); } catch (e) {}
  },
};
const library = {
  rows: null,
  async load(force = false) {
    if (this.rows && !force) return this.rows;
    try {
      const list = await rest('GET', `sync_items?kind=eq.library&deleted=eq.false&${mine()}&select=key,data,updated_at&order=updated_at.desc&limit=300`);
      this.rows = new Map((list || []).map((r) => [unpk(r.key), { ...r.data, at: (r.data && r.data.lw) || Date.parse(r.updated_at) }]));
    } catch (e) { this.rows = this.rows || new Map(); }
    return this.rows;
  },
  has(id) { return !!(this.rows && this.rows.has(id)); },
  async toggle(m) {
    await this.load();
    const on = !this.has(m.id);
    const data = { type: m.type, name: m.name, poster: m.poster || '', background: m.background || '', aid: m.aid || null };
    if (on) this.rows.set(m.id, { ...data, at: Date.now() }); else this.rows.delete(m.id);
    if (window.AxonNuvio) AxonNuvio.queueLibrary(m, on);
    try { await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'library', key: pk(m.id), device: 'web', deleted: !on, data }, 'resolution=merge-duplicates,return=minimal'); }
    catch (e) { toast("Couldn't save that. Try again."); }
    toast(on ? 'Added to your Watchlist' : 'Removed from your Watchlist');
    return on;
  },
};

// ------------------------------------------------------------------ continue watching (saved to the account)
// One row per film or episode: kind 'progress', key = the video id (tt123, or tt123:1:2 for an episode),
// prefixed by the profile for profiles other than the first.
const WATCHED_AT = 0.92;
const keyFor = (profileId, k) => profileId === 'main' ? k : `${profileId}|${k}`;
const progress = {
  rows: null,
  async load(force = false) {
    if (this.rows && !force) return this.rows;
    try {
      const list = await rest('GET', `sync_items?kind=eq.progress&deleted=eq.false&${mine()}&select=key,data,updated_at&order=updated_at.desc&limit=300`);
      this.rows = new Map((list || []).map((r) => [unpk(r.key), { ...r.data, at: (r.data && r.data.lw) || Date.parse(r.updated_at) }]));
    } catch (e) { this.rows = this.rows || new Map(); }
    return this.rows;
  },
  get(id) { return this.rows && this.rows.get(id); },
  body(item, pos, dur, release, profileId) {
    const watched = dur > 0 && pos / dur >= WATCHED_AT;
    return { user_id: session.user.id, kind: 'progress', key: profileId ? keyFor(profileId, item.id) : pk(item.id), device: 'web', deleted: false,
      data: { type: item.type, metaId: item.metaId, aid: item.aid || null, name: item.name, poster: item.poster || '', background: item.background || '',
        season: item.season ?? null, episode: item.episode ?? null, videoId: item.aid ? item.id : null, epName: item.epName || '', pos: Math.floor(pos), dur: Math.floor(dur), release: release || '', watched } };
  },
  async save(item, pos, dur, release, leaving = false) {
    if (!session || !profile || !(dur > 0) || pos < 5) return;
    const b = this.body(item, pos, dur, release);
    if (this.rows) this.rows.set(item.id, { ...b.data, at: Date.now() });
    if (window.AxonNuvio) AxonNuvio.queueProgress(item, pos, dur, b.data.watched);
    const url = `${SUPABASE_URL}/rest/v1/sync_items?on_conflict=user_id,kind,key`;
    if (leaving) {
      // The page is closing: no time to renew the sign-in, so send with what we have and let it go.
      try {
        fetch(url, { method: 'POST', keepalive: true, headers: { apikey: SUPABASE_KEY, Authorization: 'Bearer ' + session.access_token, 'Content-Type': 'application/json', Prefer: 'resolution=merge-duplicates,return=minimal' }, body: JSON.stringify(b) });
      } catch (e) {}
      return;
    }
    try { await rest('POST', 'sync_items?on_conflict=user_id,kind,key', b, 'resolution=merge-duplicates,return=minimal'); } catch (e) {}
  },
  /** Marks films or episodes (movieItem / episodeItem objects) as watched, or as not watched. */
  async mark(items, on, secs = 0) {
    if (!session || !profile || !items.length) return;
    await this.load();
    if (on) {
      const sorted = [...items].sort((a, b) => (a.season || 0) - (b.season || 0) || (a.episode || 0) - (b.episode || 0));
      const bodies = sorted.map((it) => { const d = secs || (it.type === 'series' ? 2700 : 5400); const b = this.body(it, d, d); b.data.watched = true; return b; });
      // The later episode counts as the more recent one.
      bodies.forEach((b, i) => this.rows.set(unpk(b.key), { ...b.data, at: Date.now() + i }));
      if (window.AxonNuvio) AxonNuvio.queueWatched(sorted, true);
      try { await rest('POST', 'sync_items?on_conflict=user_id,kind,key', bodies, 'resolution=merge-duplicates,return=minimal'); } catch (e) {}
      return;
    }
    for (const it of items) this.rows.delete(it.id);
    if (window.AxonNuvio) AxonNuvio.queueWatched(items, false);
    await Promise.all(items.map((it) => rest('PATCH', `sync_items?kind=eq.progress&key=eq.${encodeURIComponent(pk(it.id))}`, { deleted: true }, 'return=minimal').catch(() => {})));
  },
  async remove(metaId) {
    if (window.AxonNuvio) AxonNuvio.queueRemoval(metaId);
    if (this.rows) for (const [k, v] of this.rows) if (v.metaId === metaId) this.rows.delete(k);
    const id = encodeURIComponent(pk(metaId));
    try { await rest('PATCH', `sync_items?kind=eq.progress&or=(key.eq.${id},key.like.${id}:*)`, { deleted: true }, 'return=minimal'); } catch (e) {}
  },
};
const clock = (s) => { s = Math.max(0, Math.floor(s)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, ss = String(s % 60).padStart(2, '0'); return h ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`; };
const minsLeft = (s) => { const m = Math.round(Math.max(0, s) / 60); return m >= 60 ? `${Math.floor(m / 60)}h ${m % 60}m left` : m < 1 ? 'almost done' : `${m}m left`; };
const epCode = (s, e) => `S${s}E${e}`;

/** The episode after [s]x[e] that has aired, from the series' episode list. */
function nextEpisode(meta, s, e) {
  const now = Date.now();
  const eps = (meta.videos || []).filter((v) => v.season > 0 && v.episode != null).sort((a, b) => a.season - b.season || a.episode - b.episode);
  return eps.find((v) => (v.season > s || (v.season === s && v.episode > e)) && (!v.released || Date.parse(v.released) <= now)) || null;
}
function episodeItem(meta, v) {
  return { type: 'series', id: v.id && !/^tt\d+:\d+:\d+$/.test(v.id) && meta.aid ? v.id : `${meta.id}:${v.season}:${v.episode}`, metaId: meta.id, aid: meta.aid || null, name: meta.name, poster: meta.poster, background: meta.background,
    season: v.season, episode: v.episode, epName: v.name || v.title || '', label: `${meta.name} · ${epCode(v.season, v.episode)}`, episodeFile: true };
}
const movieItem = (meta) => ({ type: meta.type || 'movie', id: meta.id, metaId: meta.id, aid: meta.aid || null, name: meta.name, poster: meta.poster, background: meta.background, label: meta.name });

/** For a series: the episode you're part-way through, else the one after the last you finished, else the first. */
function upNextFor(m) {
  const eps = (m.videos || []).filter((v) => v.season != null && v.episode != null);
  const mineRows = [...(progress.rows || new Map()).values()].filter((r) => r.metaId === m.id).sort((a, b) => b.at - a.at);
  const last = mineRows[0];
  if (last && !last.watched) { const v = eps.find((x) => x.season === last.season && x.episode === last.episode); if (v) return { v, resume: last.pos, started: true }; }
  if (last) {
    // After the last one you finished: the next episode you haven't watched.
    let v = nextEpisode(m, last.season, last.episode);
    while (v) { const p = progress.get(episodeItem(m, v).id); if (!p || !p.watched) break; v = nextEpisode(m, v.season, v.episode); }
    if (v) return { v, resume: 0, started: true };
  }
  const v = eps.filter((x) => x.season > 0).sort((a, b) => a.season - b.season || a.episode - b.episode)[0];
  return v ? { v, resume: 0, started: false } : null;
}

/** Plays a title straight from a card or the big header: films start, series carry on where you are. */
async function playTitle(type, id) {
  if (!hasSources()) return needTorBox();
  const m = await meta(type, id);
  if (!m) { toast("Couldn't load that title."); return; }
  if (!kidsOk(m)) { toast('That one isn\'t in Kids.'); return; }
  await progress.load();
  if (type === 'movie') return startPlay(movieItem(m));
  const u = upNextFor(m);
  if (u) startPlay(episodeItem(m, u.v)); else go(`#/title/series/${encodeURIComponent(id)}`);
}

/** What the Continue watching row shows: the latest thing per title, or the next episode once one is finished. */
async function continueItems() {
  const rows = await progress.load(true);
  const seen = new Set(), out = [];
  for (const [, r] of [...rows.entries()].sort((a, b) => b[1].at - a[1].at)) {
    if (!r.metaId || seen.has(r.metaId) || !adultOk(r)) continue;
    seen.add(r.metaId);
    if (!r.watched) {
      out.push({ item: r.type === 'series'
        ? { type: 'series', id: r.videoId || `${r.metaId}:${r.season}:${r.episode}`, metaId: r.metaId, aid: r.aid || null, name: r.name, poster: r.poster, background: r.background, season: r.season, episode: r.episode, epName: r.epName, label: `${r.name} · ${epCode(r.season, r.episode)}`, episodeFile: true }
        : { type: r.type || 'movie', id: r.metaId, metaId: r.metaId, aid: r.aid || null, name: r.name, poster: r.poster, background: r.background, label: r.name }, r });
    } else if (r.type === 'series') {
      try {
        const m = await meta('series', r.metaId);
        const n = m && nextEpisode(m, r.season, r.episode);
        if (n && !(rows.get(`${r.metaId}:${n.season}:${n.episode}`) || {}).watched) out.push({ item: episodeItem(m, n), r: null, next: true, fresh: !!n.released && Date.now() - Date.parse(n.released) < 8 * 864e5 });
      } catch (e) {}
    }
    if (out.length >= 15) break;
  }
  return out;
}

// ------------------------------------------------------------------ catalogues (Cinemeta) and artwork
const cache = new Map();
async function getJson(url) {
  if (cache.has(url)) return cache.get(url);
  // An add-on that doesn't let web pages read it: the Mac app can ask it directly.
  const direct = window.__TAURI__ && window.__TAURI__.http && window.__TAURI__.http.fetch;
  const ask = fetch(url).catch((e) => { if (direct) return direct(url); throw e; });
  const p = ask.then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); });
  cache.set(url, p);
  p.catch(() => cache.delete(url));
  return p;
}
async function meta(type, id) {
  try { return (await getJson(`${CINEMETA}/meta/${type}/${encodeURIComponent(id)}.json`)).meta || null; } catch (e) { return null; }
}
async function catalog(type, cat, extra) {
  try {
    const d = await getJson(`${CINEMETA}/catalog/${type}/${cat}${extra ? '/' + extra : ''}.json`);
    return (d.metas || []).filter((m) => m.id && m.id.startsWith('tt')).map((m) => ({ ...m, type: m.type || type }));
  } catch (e) { return []; }
}
const art = {
  poster: (m) => m.poster || `https://images.metahub.space/poster/medium/${m.id}/img`,
  bg: (m) => m.background || `https://images.metahub.space/background/medium/${m.id}/img`,
  logo: (m) => m.logo || `https://images.metahub.space/logo/medium/${m.id}/img`,
};
// ---- posters, as on the TV: from a link with the IMDb number in it (Better Posters unless you change it), or plain
// ones with no ratings printed on them, or the add-on's own.
const POSTER_LINK = 'https://btttr.cc/poster-n/imdb/poster-default/{imdb_id}.jpg?tag=none';
const posterLinkOk = (p) => /^https?:\/\/\S+$/.test(p) && (p.includes('{imdb_id}') || p.includes('{id}'));
/** What the TV uses ({ link, on, clean }), from the account's locked vault; null when it hasn't sent any. */
let tvPosters = null;
/** Your own link, if you've set one here. It stays on this device: some people's have a key of theirs in it. */
function myPosterLink() { let v = ''; try { v = localStorage.getItem('axon.posterLink') || ''; } catch (e) {} return posterLinkOk(v) ? v : ''; }
const prefMine = (n) => { try { return localStorage.getItem(`axon.pref.${profile && profile.id}.${n}`) != null; } catch (e) { return false; } };
const posterClean = () => (prefMine('cleanPosters') || !tvPosters ? pref('cleanPosters') !== false : tvPosters.clean !== false);
const posterOn = () => (prefMine('posterUrl') || !tvPosters ? pref('posterUrl') !== false : tvPosters.on !== false);
const posterLink = () => myPosterLink() || (tvPosters && posterLinkOk(tvPosters.link || '') ? tvPosters.link : POSTER_LINK);
const posterSite = () => { try { return new URL(posterLink()).host; } catch (e) { return 'your link'; } };
/** Something about posters was chosen here, rather than coming from the TV. */
const posterMine = () => prefMine('cleanPosters') || prefMine('posterUrl') || !!myPosterLink();
function posterReset() {
  for (const n of ['cleanPosters', 'posterUrl']) { try { localStorage.removeItem(`axon.pref.${profile.id}.${n}`); } catch (e) {} setting.set(n, null); }
  try { localStorage.removeItem('axon.posterLink'); } catch (e) {}
}
/** The TV's posters may have changed since Axon opened: looked at again when you come back to it. */
let postersAt = Date.now();
async function refreshPosters() {
  if (!session || !vaultLoaded || Date.now() - postersAt < 60000) return;
  postersAt = Date.now();
  try {
    const stored = await idbGet('vault:' + session.user.id); if (!stored) return;
    const r = (await rest('GET', 'sync_items?kind=eq.secret&key=eq.posters&deleted=eq.false&select=data'))[0];
    if (!r || !r.data || !r.data.ct) return;
    const now = new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(r.data.iv) }, stored.key, unb64(r.data.ct)));
    if (JSON.stringify(JSON.parse(now)) === JSON.stringify(tvPosters)) return;
    tvPosters = JSON.parse(now);
    if (/^(#\/?)?$/.test(location.hash) && !(window.AxonPlayer && AxonPlayer.open())) route();
  } catch (e) { /* next time */ }
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') refreshPosters(); });
/** The pictures to try for a poster, best first. */
function posterPics(m) {
  const id = String(m.id || '').split(':')[0], tt = /^tt\d{5,12}$/.test(id);
  const plain = tt ? `https://images.metahub.space/poster/medium/${id}/img` : '';
  const own = m.poster || '';
  if (m.posterShape === 'landscape') return [own, plain].filter(Boolean);
  const custom = tt && posterOn() ? posterLink().split('{imdb_id}').join(id).split('{id}').join(id) : '';
  const l = posterClean() ? [custom, plain, own] : [custom, own, plain];
  return [...new Set(l.filter(Boolean))];
}
/** A poster that wouldn't load: the next one to try, or none. */
window.nextPoster = (im) => {
  let l = []; try { l = JSON.parse(im.dataset.alt || '[]'); } catch (e) {}
  if (!l.length) { im.remove(); return; }
  im.dataset.alt = JSON.stringify(l.slice(1)); im.src = l[0];
};
function posterPic(m) {
  const [first, ...rest] = posterPics(m);
  return first ? `<img class="fade" src="${esc(first)}" data-alt="${esc(JSON.stringify(rest))}" alt="${esc(m.name)}" loading="lazy" decoding="async" onload="this.classList.add('in')" onerror="nextPoster(this)">` : '';
}
/** An image that fades in once loaded, and quietly disappears if there isn't one. */
const pic = (src, cls = '', alt = '') => src ? `<img class="fade ${cls}" src="${esc(src)}" alt="${esc(alt)}" loading="lazy" decoding="async" onload="this.classList.add('in')" onerror="this.remove()">` : '';
/** A title's logo art; its name in poster lettering where there's no logo. */
function logoHtml(m, cls = 'logo') {
  return `<div class="${cls}"><img src="${esc(art.logo(m))}" alt="${esc(m.name)}" onload="this.parentNode.classList.add('has')" onerror="this.parentNode.classList.add('none');this.remove()"><span class="logotext">${esc(m.name)}</span></div>`;
}

// Kids profiles: only family and animated titles.
const KIDS_GENRES = ['Animation', 'Family', 'Kids', 'Children'];
const kidsOk = (m) => !profile || !profile.kids || (m.genres || []).some((g) => KIDS_GENRES.includes(g));

const titleLink = (m) => m.aid ? `#/item/${m.aid}/${m.type}/${encodeURIComponent(m.id)}` : `#/title/${m.type}/${encodeURIComponent(m.id)}`;
const posterHtml = (m) => `<a class="poster" href="${titleLink(m)}"><div class="ph">${posterPic(m)}</div><div class="t">${esc(m.name)}</div></a>`;
/** A poster in a Top 10 row: its place as a small white number in the corner. */
const posterRank = (m, n) => `<a class="poster" href="${titleLink(m)}"><div class="ph">${posterPic(m)}<span class="rk">${n}</span></div><div class="t">${esc(m.name)}</div></a>`;
const skeletonRow = (n = 6, wide = false) => Array.from({ length: n }, () => `<div class="${wide ? 'cw' : 'poster'}"><div class="${wide ? 'img' : 'ph'} sk"></div><div class="t sk-line"></div></div>`).join('');

function rowSection(title, loader, opts = {}) {
  const id = 'row' + Math.random().toString(36).slice(2, 8);
  // The row is put on the page by whoever called this, which can be a moment later: look again for a few seconds.
  const arm = (tries) => {
    const el = $(id);
    if (!el) { if (tries < 60) setTimeout(() => arm(tries + 1), 100); return; }
    const io = new IntersectionObserver(async (es) => {
      if (!es.some((e) => e.isIntersecting)) return;
      io.disconnect();
      const items = (await loader()).filter(kidsOk).filter((m) => !opts.skip || m.id !== opts.skip).slice(0, opts.rank ? 10 : 24);
      const box = $(id); if (!box) return;
      if (!items.length) { box.closest('section').remove(); return; }
      box.innerHTML = items.map((m, i) => opts.rank ? posterRank(m, i + 1) : posterHtml(m)).join('');
    }, { rootMargin: '400px 0px' });
    io.observe(el);
    if (opts.logo) { const l = el.closest('section').querySelector('.svclogo'); if (l) fillServiceLogo(l, opts.logo); }
  };
  setTimeout(() => arm(0));
  return `<section><h2 class="rowhead"><span>${esc(title)}${opts.logo ? '<img class="svclogo" alt="" hidden>' : ''}</span>${opts.see ? `<a class="seeall" href="${opts.see}">See all</a>` : ''}</h2><div class="row" id="${id}">${skeletonRow()}</div></section>`;
}
const seeLink = (src, type, cat, extra, title) => `#/see/${src}/${type}/${encodeURIComponent(cat)}/${encodeURIComponent(extra || '-')}/${encodeURIComponent(title)}`;
const cine = (title, type, cat, extra) => rowSection(title, () => catalog(type, cat, extra), { see: seeLink('c', type, cat, extra, title) });

/** A whole catalogue as a grid, loading more as you scroll. */
async function seeAllView(src, type, cat, extra, title) {
  setTab(null);
  const a = src === 'c' ? null : addonById(src);
  if (src !== 'c' && (!a || !catalogsShownTo(a))) { go('#/'); return; }
  view.innerHTML = `<div class="page"><h1 class="pagetitle">${esc(title)}</h1><div class="grid" id="sall"></div><div id="sallEnd" class="spin"></div></div>`;
  const seen = new Set();
  let skip = 0, done = false, busy = false;
  const more = async () => {
    if (done || busy) return;
    busy = true;
    const ex = [extra, skip ? `skip=${skip}` : ''].filter(Boolean).join('&');
    const page = a ? await addonCatalog(a, type, cat, ex) : await catalog(type, cat, ex);
    const fresh = page.filter((m) => !seen.has(m.id) && seen.add(m.id));
    skip += page.length;
    const grid = $('sall'); if (!grid) return;
    grid.insertAdjacentHTML('beforeend', fresh.filter(kidsOk).map(posterHtml).join(''));
    if (!page.length || !fresh.length) { done = true; const end = $('sallEnd'); if (end) end.remove(); if (!grid.children.length) grid.innerHTML = '<p class="faint empty">Nothing here.</p>'; }
    busy = false;
    // Short page on a tall screen: keep going until the screen's filled.
    const end = $('sallEnd');
    if (!done && end && end.getBoundingClientRect().top < innerHeight + 600) more();
  };
  const io = new IntersectionObserver((es) => { if (es.some((e) => e.isIntersecting)) more(); }, { rootMargin: '800px 0px' });
  io.observe($('sallEnd'));
  more();
}

// ------------------------------------------------------------------ catalogues from your own add-ons
const addonId = (base) => { let h = 5381; for (const ch of base) h = ((h * 33) ^ ch.charCodeAt(0)) >>> 0; return h.toString(36); };
const addonById = (aid) => userAddons.find((a) => addonId(a.base) === aid);
const resourceNames = (m) => (m.resources || []).map((r) => typeof r === 'string' ? r : r.name);
const looksAdult = (m) => !!((m.behaviorHints && m.behaviorHints.adult) || /\b(porn\w*|adult|nsfw|xxx|18\+)/i.test(`${m.name || ''} ${m.description || ''} ${m.id || ''}`));
async function manifestOf(a) { try { return await getJson(a.base + '/manifest.json'); } catch (e) { return null; } }
/** Whether this profile sees [a]'s catalogues: never kids; adult add-ons only where you've switched them on. */
/** Whether this profile may see [a]'s catalogues at all (the per-profile switches). */
function catalogsAllowed(a, p = profile) {
  if (!p || p.kids) return false;
  if (!a.catalogsFor || a.catalogsFor === 'all') return true;
  return a.catalogsFor.includes(p.id);
}
/** …and whether they show right now: adult ones only while unlocked with the adult PIN. */
function catalogsShownTo(a, p = profile) { return catalogsAllowed(a, p) && (!a.adult || adultUnlocked()); }

// ------------------------------------------------------------------ the adult lock
// Adult catalogues, titles and fetches stay hidden until the adult PIN is entered; closing the app locks
// them again (the unlock lives only as long as this open page). The PIN is one for the whole account.
const ADULT_KEY = 'adultPin';
function adultUnlocked() { try { return sessionStorage.getItem('axon.adult') === '1'; } catch (e) { return false; } }
function setAdultUnlocked(on) { try { if (on) sessionStorage.setItem('axon.adult', '1'); else sessionStorage.removeItem('axon.adult'); } catch (e) {} }
const hasAdultAddons = () => userAddons.some((a) => a.adult && catalogsAllowed(a));
const isAdultAid = (aid) => { const a = aid && addonById(aid); return !!(a && a.adult); };
/** Hide things from adult add-ons while locked. */
const adultOk = (x) => !x || !isAdultAid(x.aid) || adultUnlocked();
async function adultPin() {
  try { const r = await rest('GET', `sync_items?kind=eq.setting&key=eq.${ADULT_KEY}&deleted=eq.false&select=data`); return r && r[0] ? r[0].data.value : null; } catch (e) { return null; }
}
async function saveAdultPin(pin) {
  const salt = b64(crypto.getRandomValues(new Uint8Array(8)));
  const value = pin ? { salt, hash: await pinHash(pin, salt), len: pin.length } : null;
  await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'setting', key: ADULT_KEY, device: 'web', deleted: !pin, data: { value } }, 'resolution=merge-duplicates,return=minimal');
}
/** Asks for the adult PIN (or to choose one, the first time); then [then]. */
async function unlockAdult(then) {
  const pin = await adultPin();
  if (!pin) {
    openSheet(`<h2 style="margin-top:0">Choose a PIN</h2><p class="dim small">Private catalogues and everything from them stay hidden until this PIN is entered. Closing Axon hides them again.</p>
      <div style="text-align:center"><input id="apin" class="pinbox" type="password" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="off"></div><p class="faint small" style="text-align:center;margin:-2px 0 12px">4 to 6 numbers</p>
      <button class="btn primary block" id="aset">Set PIN and unlock</button><div class="msg" id="amsg"></div>`);
    setTimeout(() => $('apin') && $('apin').focus(), 250);
    $('aset').onclick = async () => {
      const v = $('apin').value.trim();
      if (!/^\d{4,6}$/.test(v)) { msg($('amsg'), 'err', 'Use 4 to 6 numbers.'); return; }
      try { await saveAdultPin(v); setAdultUnlocked(true); closeSheet(); toast('Unlocked'); then && then(); }
      catch (e) { msg($('amsg'), 'err', "Couldn't save the PIN. Try again."); }
    };
    return;
  }
  openSheet(`<div style="text-align:center"><h2 style="margin:0 0 4px">Enter PIN</h2><p class="dim small">&nbsp;</p>
    <input id="apin" class="pinbox" type="password" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="off"><div class="msg" id="amsg"></div></div>`);
  const box = $('apin');
  setTimeout(() => box.focus(), 250);
  box.oninput = async () => {
    if (box.value.length < 4) return;
    if (await pinHash(box.value, pin.salt) === pin.hash) { setAdultUnlocked(true); closeSheet(); toast('Unlocked'); then && then(); }
    else if (box.value.length >= (pin.len || 4)) { msg($('amsg'), 'err', "That's not the PIN."); box.value = ''; }
  };
}
function lockAdult() { setAdultUnlocked(false); if (homeFilter === 'adult') homeFilter = 'all'; toast('Hidden'); route(); }
/** The hidden way in: hold the Axon logo for a second, or tap it three times quickly. */
function privateGesture() {
  const logo = document.querySelector('.brand');
  if (!logo || logo.dataset.wired) return;
  logo.dataset.wired = '1';
  let held = 0, taps = [];
  const open = () => {
    if (!profile || profile.kids || !hasAdultAddons()) return;
    const show = () => { homeFilter = 'adult'; if (location.hash === '#/' || !location.hash) route(); else go('#/'); };
    if (adultUnlocked()) show(); else unlockAdult(show);
  };
  logo.addEventListener('touchstart', () => { clearTimeout(held); held = setTimeout(() => { held = -1; open(); }, 900); }, { passive: true });
  logo.addEventListener('touchend', () => { if (held !== -1) clearTimeout(held); });
  logo.addEventListener('touchmove', () => clearTimeout(held), { passive: true });
  logo.addEventListener('contextmenu', (e) => e.preventDefault());
  logo.addEventListener('click', (e) => {
    if (held === -1) { e.preventDefault(); held = 0; return; }
    const now = Date.now();
    taps = [...taps.filter((t) => now - t < 700), now];
    if (taps.length >= 3) { e.preventDefault(); taps = []; open(); }
  });
}
const addonMetaCache = new Map();
async function addonCatalog(a, type, id, extra) {
  try {
    const d = await getJson(`${a.base}/catalog/${type}/${encodeURIComponent(id)}${extra ? '/' + extra : ''}.json`);
    const aid = addonId(a.base);
    return (d.metas || []).filter((m) => m.id && m.name).map((m) => {
      const x = { ...m, type: m.type || type, aid };
      addonMetaCache.set(aid + '|' + x.id, x);
      return x;
    });
  } catch (e) { return []; }
}
/** Catalogues that list without anything typed: one row each on Home. */
async function addonRowsHtml(filter = 'all') {
  const out = [];
  // Adult catalogues only under the 18+ chip; everything else under All, Films and Series.
  for (const a of userAddons.filter((x) => catalogsShownTo(x) && (filter === 'adult' ? x.adult : !x.adult))) {
    const m = await manifestOf(a);
    if (!m) continue;
    for (const c of m.catalogs || []) {
      if ((filter === 'movie' || filter === 'series') && c.type !== filter) continue;
      const required = (c.extra || []).some((e) => e.isRequired) || (c.extraRequired || []).length;
      if (required) continue;
      const t = `${c.name || (c.type === 'series' ? 'Series' : 'Films')} · ${a.name}`;
      out.push(rowSection(t, () => addonCatalog(a, c.type, c.id), { see: seeLink(addonId(a.base), c.type, c.id, '', t) }));
      if (out.length >= (filter === 'adult' ? 40 : 12)) return out.join('');
    }
  }
  return out.join('');
}
/** Searchable catalogues of your add-ons. */
async function addonSearch(text) {
  const tasks = [];
  for (const a of userAddons.filter((x) => catalogsShownTo(x))) {
    const m = await manifestOf(a);
    for (const c of (m && m.catalogs) || []) {
      const can = (c.extra || []).some((e) => e.name === 'search') || (c.extraSupported || []).includes('search');
      if (can) tasks.push(addonCatalog(a, c.type, c.id, 'search=' + encodeURIComponent(text)).then((list) => ({ a, list })));
    }
  }
  const res = await Promise.all(tasks);
  const by = new Map();
  for (const { a, list } of res) by.set(a.name, [...(by.get(a.name) || []), ...list]);
  return [...by.entries()].filter(([, l]) => l.length);
}

// ------------------------------------------------------------------ Home as the TV has it (its row order, hidden rows and Top 10 charts)
const layoutCache = new Map();   // profile id -> { at, v }
/** The TV's Home layout for this profile, from the account (null when the TV hasn't sent one). */
async function homeLayoutFor(p) {
  const hit = layoutCache.get(p.id);
  if (hit && Date.now() - hit.at < 60000) return hit.v;
  let v = null;
  try { const raw = await setting.get('homeLayout'); if (raw && Array.isArray(raw.rows) && raw.rows.length) v = raw; } catch (e) { /* the default Home */ }
  layoutCache.set(p.id, { at: Date.now(), v });
  return v;
}
const layoutOn = (layout, id) => { const r = layout.rows.find((x) => x.id === id); return r ? !!r.on : true; };

let top10Idx = null;
async function top10Index() {
  if (!top10Idx) { try { top10Idx = await (await fetch('top10_index.json?v=' + VERSION)).json(); } catch (e) { top10Idx = { countries: [], services: [] }; } }
  return top10Idx;
}
const TOP10_PREFIX = 'catalog:axon.top10:';
/** The title of a Top 10 row: "Top 10 films on Netflix", with the country when it isn't the UK. */
async function top10Title(country, service, type) {
  const ix = await top10Index();
  const s = (ix.services || []).find((x) => x.id === service);
  const c = (ix.countries || []).find((x) => x.id === country);
  return `Top 10 ${type === 'series' ? 'series' : 'films'} on ${s ? s.name : service}` + (country === 'united-kingdom' || !c ? '' : ' · ' + c.name);
}
const top10Docs = new Map();
const norm = (s) => String(s || '').toLowerCase().replace(/&/g, 'and').replace(/[^a-z0-9]/g, '');
/** One chart entry as a title with its IMDb id (null when it can't be matched for sure). */
async function top10Match(e, type) {
  const tv = type === 'series';
  let imdb = null;
  if (e.tmdb && window.AxonTmdb && AxonTmdb.enabled) { try { imdb = await AxonTmdb.imdbOf(tv ? 'tv' : 'movie', e.tmdb); } catch (x) { /* by name */ } }
  let cm = null;
  try {
    if (imdb) cm = (await getJson(`${CINEMETA}/meta/${type}/${imdb}.json`)).meta || null;
    else {
      const d = await getJson(`${CINEMETA}/catalog/${type}/top/search=${encodeURIComponent(e.title).replace(/\+/g, '%20')}.json`);
      const all = (d.metas || []).filter((m) => norm(m.name) === norm(e.title));
      cm = all.length === 1 ? all[0] : e.year ? all.find((m) => String(m.releaseInfo || '').slice(0, 4) === e.year) || null : null;
    }
  } catch (x) { /* left out */ }
  const id = imdb || (cm && /^tt\d+/.test(cm.id || '') ? cm.id : null);
  return id ? { id, type, name: (cm && cm.name) || e.title } : null;
}
/** A Top 10 row's ten titles, from the daily copy of the charts the TV uses (fp-crawler on GitHub). */
async function top10Chart(country, service, type) {
  let doc = top10Docs.get(country);
  if (!doc || Date.now() - doc.at > 3600000) {
    try {
      const r = await fetch(`https://raw.githubusercontent.com/0xConstant1/fp-crawler/main/catalogs/${encodeURIComponent(country)}.json`);
      doc = r.ok ? { at: Date.now(), v: await r.json() } : null;
    } catch (e) { doc = null; }
    if (doc) top10Docs.set(country, doc);
  }
  if (!doc) return [];
  const wanted = `${service}.${type === 'series' ? 'series' : 'movies'}`;
  const chart = (doc.v.charts || []).find((c) => c.catalog_id === wanted);
  if (!chart) return [];
  const day = String(chart.date || doc.v.date || '').slice(0, 10);
  const t = Date.parse(day);
  if (t && Date.now() - t > 7 * 86400000) return [];   // too old to be called this week's
  const kind = type === 'series' ? 'tv' : 'movie';
  const entries = (chart.entries || []).map((e) => {
    const tm = e.tmdb && e.tmdb.media_type === kind ? e.tmdb : null;
    return { rank: Number(e.rank), title: String(e.title || '').trim(), year: tm && tm.release_date ? String(tm.release_date).slice(0, 4) : '', tmdb: tm && tm.id > 0 ? tm.id : 0 };
  }).filter((e) => e.rank >= 1 && e.rank <= 10 && e.title).sort((a, b) => a.rank - b.rank).slice(0, 10);
  const out = await Promise.all(entries.map((e) => top10Match(e, type).catch(() => null)));
  const seen = new Set();
  return out.filter((m) => m && !seen.has(m.id) && seen.add(m.id));
}
/** TMDB's network ids for the services, and the names that must match so a wrong id shows nothing instead of another logo. */
const SERVICE_NETWORKS = {
  netflix: [213, ['netflix']], 'amazon-prime': [1024, ['prime video', 'amazon']], disney: [2739, ['disney']], 'apple-tv': [2552, ['apple tv']],
  paramount: [4330, ['paramount']], 'hbo-max': [3186, ['hbo max', 'max']], hulu: [453, ['hulu']], peacock: [3353, ['peacock']],
  crunchyroll: [1112, ['crunchyroll']], starz: [318, ['starz']],
};
const logoUrls = new Map();
async function serviceLogoUrl(service) {
  if (service === 'hbo-max') return 'logo_hbo_max.png';   // TMDB's is mostly black: this one comes with Axon
  const net = SERVICE_NETWORKS[service];
  if (!net || !window.AxonTmdb || !AxonTmdb.enabled) return '';
  if (!logoUrls.has(service)) logoUrls.set(service, AxonTmdb.networkLogo(net[0], net[1]).catch(() => ''));
  return logoUrls.get(service);
}
/** True when the logo is too dark to be seen on the dark page (it's then drawn white, like on the TV). */
function logoIsDark(im) {
  const c = document.createElement('canvas'); const w = c.width = 64; const h = c.height = Math.max(8, Math.round(64 * (im.naturalHeight || 1) / (im.naturalWidth || 1)));
  const g = c.getContext('2d'); g.drawImage(im, 0, 0, w, h);
  const d = g.getImageData(0, 0, w, h).data;
  const lin = (v) => { const x = v / 255; return x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4); };
  let lum = 0, wt = 0;
  for (let i = 0; i < d.length; i += 4) { const a = d[i + 3] / 255; if (a < 0.2) continue; lum += a * (0.2126 * lin(d[i]) + 0.7152 * lin(d[i + 1]) + 0.0722 * lin(d[i + 2])); wt += a; }
  return wt > 0 && lum / wt < 0.06;
}
async function fillServiceLogo(imgEl, service) {
  const url = await serviceLogoUrl(service);
  if (!url || !imgEl.isConnected) return;
  const probe = new Image(); probe.crossOrigin = 'anonymous';
  probe.onload = () => {
    let dark = false;
    try { dark = logoIsDark(probe); } catch (e) { /* can't read it: leave it as it is */ }
    if (dark) imgEl.classList.add('inv');
    imgEl.src = url; imgEl.hidden = false;
  };
  probe.src = url;
}
/** The titles the TV sent along with a row (what it last showed there). */
const keptItems = (r) => (Array.isArray(r.items) ? r.items : []).filter((m) => m && /^tt\d+$/.test(m.id || '') && (m.type === 'movie' || m.type === 'series') && m.name);
/** A row's own titles, or the ones the TV sent if they can't be had here right now. */
const orKept = (r, load) => async () => { const l = await load(); return l.length ? l : keptItems(r); };
/** The rows of the TV's Home, in its order, with the ones it hides left out. Collections and Teams, which aren't lists of titles, are only on the TV. */
async function layoutRowsHtml(layout, filter) {
  const manifests = [];
  await Promise.all(userAddons.filter((x) => catalogsShownTo(x) && !x.adult).map(async (a) => { const m = await manifestOf(a); if (m && m.id) manifests.push({ a, m }); }));
  manifests.sort((x, y) => y.m.id.length - x.m.id.length);
  const hiddenIds = (await Promise.all(userAddons.filter((x) => x.adult || !catalogsShownTo(x)).map(manifestOf))).filter((m) => m && m.id).map((m) => m.id);
  await top10Index();
  const wantType = (t) => filter === 'all' || t === filter;
  const out = [];
  for (const r of layout.rows) {
    if (!r.on || !r.id) continue;
    if (r.id === 'continue' || r.id === 'newEpisodes' || r.id === 'library') continue;   // the top of the page has these
    if (r.id === 'because') { if (filter === 'all') out.push('<div id="because"></div>'); continue; }
    if (r.id.startsWith(TOP10_PREFIX)) {
      const m = /^(movie|series):([^|]+)\|(.+)$/.exec(r.id.slice(TOP10_PREFIX.length));
      if (!m || !wantType(m[1])) continue;
      out.push(rowSection(await top10Title(m[2], m[3], m[1]), () => top10Chart(m[2], m[3], m[1]), { rank: true, logo: m[3] }));
      continue;
    }
    if (!r.id.startsWith('catalog:')) {
      // Rows the TV works out itself (For you, your tastes, the season's, public lists): the titles it last sent.
      const kept = keptItems(r).filter((m) => wantType(m.type));
      if (kept.length) out.push(rowSection(r.title || 'For you', async () => kept));
      continue;
    }
    const rest = r.id.slice('catalog:'.length);
    const title = r.title || 'Catalogue';
    // [type, catalogue, genre]: the catalogue's own id can have colons in it.
    const partsOf = (s) => {
      const g = s.lastIndexOf(':genre='); const genre = g < 0 ? '' : s.slice(g + 7); const x = g < 0 ? s : s.slice(0, g); const c = x.indexOf(':');
      return c < 0 ? [x, '', genre] : [x.slice(0, c), x.slice(c + 1), genre];
    };
    if (rest.startsWith('com.linvo.cinemeta:')) {
      const [type, cat, genre] = partsOf(rest.slice('com.linvo.cinemeta:'.length));
      if (!cat || !wantType(type)) continue;
      out.push(rowSection(title, orKept(r, () => catalog(type, cat, genre ? 'genre=' + encodeURIComponent(genre) : '')), { see: seeLink('c', type, cat, genre ? 'genre=' + genre : '', title), rank: !!r.top10 }));
      continue;
    }
    // The same add-on can be there twice, set up differently: the one that has this catalogue.
    const mine = manifests.filter((x) => rest.startsWith(x.m.id + ':'));
    const has = (x) => { const [t, c] = partsOf(rest.slice(x.m.id.length + 1)); return (x.m.catalogs || []).some((k) => k.type === t && k.id === c); };
    const hit = mine.find(has) || mine[0];
    if (!hit) {
      // An add-on this account doesn't have: what the TV last showed there. Never one that's private or off for this profile.
      const kept = keptItems(r);
      if (kept.length && !hiddenIds.some((id) => rest.startsWith(id + ':')) && wantType(kept[0].type)) out.push(rowSection(title, async () => keptItems(r), { rank: !!r.top10 }));
      continue;
    }
    const [type, cid, genre] = partsOf(rest.slice(hit.m.id.length + 1));
    if (!cid || !wantType(type)) continue;
    const extra = genre ? 'genre=' + encodeURIComponent(genre) : '';
    out.push(rowSection(title, orKept(r, () => addonCatalog(hit.a, type, cid, extra)), { see: seeLink(addonId(hit.a.base), type, cid, genre ? 'genre=' + genre : '', title), rank: !!r.top10 }));
  }
  return out.join('');
}

// ------------------------------------------------------------------ home
let heroTimer = 0;
async function homeView() {
  setTab('home');
  const kids = profile && profile.kids;
  const year = new Date().getFullYear();
  const rows = kids ? [
    cine('Animated films', 'movie', 'top', 'genre=Animation'),
    cine('Family films', 'movie', 'top', 'genre=Family'),
    cine('Animated series', 'series', 'top', 'genre=Animation'),
    cine('Family series', 'series', 'top', 'genre=Family'),
    cine('Top rated family films', 'movie', 'imdbRating', 'genre=Family'),
  ] : [
    cine('Popular films', 'movie', 'top'),
    cine('Popular series', 'series', 'top'),
    '<div id="addonRows"></div>',

    rowSection(`New in ${year}`, async () => { const a = await catalog('movie', 'year', `genre=${year}`); return a.length ? a : catalog('movie', 'year', `genre=${year - 1}`); }, { see: seeLink('c', 'movie', 'year', `genre=${year}`, `New in ${year}`) }),
    '<div id="because"></div>',
    cine('Top rated films', 'movie', 'imdbRating'),
    cine('Top rated series', 'series', 'imdbRating'),
    cine('Action', 'movie', 'top', 'genre=Action'),
    cine('Comedy', 'movie', 'top', 'genre=Comedy'),
    cine('Sci-fi', 'movie', 'top', 'genre=Sci-Fi'),
    cine('Thrillers', 'movie', 'top', 'genre=Thriller'),
    cine('Horror', 'movie', 'top', 'genre=Horror'),
    cine('Animation', 'movie', 'top', 'genre=Animation'),
    cine('Documentaries', 'movie', 'top', 'genre=Documentary'),
  ];
  // The chips: everything, films only, series only, or (with the adult PIN) your adult catalogues.
  if (homeFilter === 'adult' && !adultUnlocked()) homeFilter = 'all';
  const layout = kids || homeFilter === 'adult' ? null : await homeLayoutFor(profile);
  const adultChip = !kids && hasAdultAddons();
  const chips = kids ? '' : `<div class="homechips">${[['all', 'All'], ['movie', 'Films'], ['series', 'Series']].map(([k, n]) => `<button data-hf="${k}" class="${homeFilter === k ? 'on' : ''}">${n}</button>`).join('')}
    ${adultChip && adultUnlocked() ? `<button data-hf="adult" class="${homeFilter === 'adult' ? 'on' : ''}">Private</button><button data-hf="lock" class="lockchip">Hide</button>` : ''}</div>`;
  const pick = (html) => homeFilter === 'all' || (homeFilter !== 'adult' && html.includes(`/see/c/${homeFilter}/`));
  const defaultRows = () => rows.filter((r) => r.includes('addonRows') || pick(r));
  const shown = kids ? rows : homeFilter === 'adult' ? ['<div id="addonRows"></div>'] : layout ? ['<div id="layoutRows"></div>'] : defaultRows();
  view.innerHTML = `
    ${homeFilter === 'adult' ? '' : '<section class="hero" id="hero"><div class="slides" id="slides"><div class="slide sk"></div></div><div class="dots" id="dots"></div></section>'}
    <div class="page${homeFilter === 'adult' ? ' nohero' : ''}">
      ${chips}
      ${homeFilter === 'adult' ? '' : `<section id="cw" hidden><h2>Continue watching</h2><div class="row" id="r0">${skeletonRow(3, true)}</div></section>
      <section id="un" hidden><h2>Up next</h2><div class="row" id="r1"></div></section>
      ${kids || (layout && !layoutOn(layout, 'library')) ? '' : `<section id="hwl" hidden><h2 class="rowhead"><span>Watch later</span><a class="seeall" href="#/library">See all</a></h2><div class="row" id="hwlRow"></div></section>`}`}
      ${kids || homeFilter !== 'all' ? '' : moodsHtml()}
      ${shown.join('')}
    </div>`;
  view.querySelectorAll('[data-hf]').forEach((b) => b.onclick = () => {
    const k = b.dataset.hf;
    if (k === 'lock') { homeFilter = 'all'; lockAdult(); return; }
    if (k === 'adult' && !adultUnlocked()) { unlockAdult(() => { homeFilter = 'adult'; route(); }); return; }
    homeFilter = k; route();
  });
  if (homeFilter !== 'adult') {
    drawHero(kids);
    const ci = continueItems().catch(() => []);
    drawContinue('r0', 'cw', 'progress', ci);
    drawContinue('r1', 'un', 'next', ci);
    if (!kids && !(layout && !layoutOn(layout, 'library'))) drawWatchLater();
  }
  view.querySelectorAll('[data-mood]').forEach((b) => b.onclick = () => go('#/discover/mood/' + b.dataset.mood));
  const fillAddonRows = () => addonRowsHtml(homeFilter).then((h) => { const box = $('addonRows'); if (box) box.outerHTML = h || (homeFilter === 'adult' ? '<p class="faint" style="margin-top:20px">No adult catalogues to show on this profile.</p>' : ''); });
  if (layout) {
    // Your TV's Home: its rows in its order. If none of them can be shown here, the usual Home instead.
    layoutRowsHtml(layout, homeFilter).then((h) => {
      const box = $('layoutRows'); if (!box) return;
      if (h) { box.outerHTML = h; if (homeFilter === 'all' && layoutOn(layout, 'because')) drawBecause(); return; }
      box.outerHTML = defaultRows().join('');
      fillAddonRows();
      if (homeFilter === 'all') drawBecause();
    }).catch(() => { const box = $('layoutRows'); if (box) { box.outerHTML = defaultRows().join(''); fillAddonRows(); } });
  } else {
    if (!kids) fillAddonRows();
    if (!kids && homeFilter === 'all') drawBecause();
  }
}
let homeFilter = 'all';

async function drawHero(kids) {
  const [a, b] = kids
    ? await Promise.all([catalog('movie', 'top', 'genre=Animation'), catalog('series', 'top', 'genre=Animation')])
    : await Promise.all([catalog('movie', 'top'), catalog('series', 'top')]);
  const picks = [];
  for (let i = 0; i < 6; i++) { if (a[i]) picks.push(a[i]); if (i < 4 && b[i]) picks.push(b[i]); }
  const full = (await Promise.all(picks.map((m) => meta(m.type, m.id)))).map((m, i) => m ? { ...picks[i], ...m, type: picks[i].type } : picks[i]).filter(kidsOk);
  const box = $('slides'); if (!box || !full.length) return;
  await library.load();
  box.innerHTML = full.map((m, i) => `<div class="slide" data-i="${i}">
      ${pic(art.bg(m), 'bg')}<div class="shade"></div>
      <div class="info">
        ${logoHtml(m)}
        <div class="meta">${[m.type === 'series' ? 'Series' : 'Film', (m.releaseInfo || m.year || '').toString().slice(0, 9), (m.genres || []).slice(0, 2).join(' · '), m.imdbRating ? '★ ' + m.imdbRating : ''].filter(Boolean).map((x) => `<span>${esc(x)}</span>`).join('')}</div>
        <p class="blurb">${esc(m.description || '')}</p>
        <div class="btns">
          <button class="btn primary" data-play="${i}">${icon.play} Play</button>
          <a class="btn glass" href="#/title/${m.type}/${encodeURIComponent(m.id)}">More info</a>
          <button class="iconbtn glass" data-add="${i}" aria-label="Watchlist">${library.has(m.id) ? icon.check : icon.plus}</button>
        </div>
      </div></div>`).join('');
  $('dots').innerHTML = full.map((_, i) => `<i class="${i ? '' : 'on'}"></i>`).join('');
  box.querySelectorAll('[data-play]').forEach((el) => el.onclick = () => { const m = full[Number(el.dataset.play)]; playTitle(m.type, m.id); });
  box.querySelectorAll('[data-add]').forEach((el) => el.onclick = async () => { const on = await library.toggle(full[Number(el.dataset.add)]); el.innerHTML = on ? icon.check : icon.plus; });
  // Slides move on by themselves every 7 seconds, and pause while you're touching them.
  let touched = 0;
  box.addEventListener('touchstart', () => { touched = Date.now(); }, { passive: true });
  box.addEventListener('scroll', () => {
    const i = Math.round(box.scrollLeft / box.clientWidth);
    $('dots').querySelectorAll('i').forEach((d, j) => d.classList.toggle('on', j === i));
  }, { passive: true });
  clearInterval(heroTimer);
  heroTimer = setInterval(() => {
    const el = $('slides'); if (!el) { clearInterval(heroTimer); return; }
    if (Date.now() - touched < 9000 || document.hidden) return;
    const i = Math.round(el.scrollLeft / el.clientWidth);
    el.scrollTo({ left: ((i + 1) % full.length) * el.clientWidth, behavior: 'smooth' });
  }, 7000);
}

function wideCard(c, i) {
  const r = c.r, pct = r && r.dur ? Math.min(100, Math.round((r.pos / r.dur) * 100)) : 0;
  const sub = c.item.type === 'series' ? (c.next ? (c.fresh ? 'New · ' : 'Next · ') : '') + epCode(c.item.season, c.item.episode) + (c.item.epName ? ' · ' + c.item.epName : '') : (r ? minsLeft(r.dur - r.pos) : '');
  const m = { id: c.item.metaId, background: c.item.background, poster: c.item.poster, name: c.item.name };
  return `<div class="cw" data-i="${i}"><div class="img">${pic(c.item.aid ? (m.background || m.poster) : art.bg(m), 'bg')}<div class="cwshade"></div>${c.item.aid ? `<div class="cwlogo logo none"><span class="logotext">${esc(m.name)}</span></div>` : logoHtml(m, 'cwlogo')}
    <button class="x" data-x="${i}" aria-label="Remove">×</button>${pct ? `<div class="bar"><i style="width:${pct}%"></i></div>` : ''}</div>
    <div class="t">${esc(c.item.name)}</div><div class="s">${esc(sub)}</div></div>`;
}
/** What Up next hides on this device: an episode you don't want to be reminded of. */
const hiddenNext = () => { try { return new Set(JSON.parse(localStorage.getItem('axon.hidenext.' + (profile && profile.id)) || '[]')); } catch (e) { return new Set(); } };
/** [mode] 'all' (the Library's row), 'progress' (what you're part-way through) or 'next' (the next episode of shows you follow). */
async function drawContinue(rowId = 'r0', boxId = 'cw', mode = 'all', pre = null) {
  const gone = hiddenNext();
  const items = (await (pre || continueItems()).catch(() => [])).filter((c) => mode === 'all' || (mode === 'next' ? c.next && !gone.has(c.item.id) : !c.next));
  const row = $(rowId); if (!row) return;
  $(boxId).hidden = !items.length;
  row.innerHTML = items.map(wideCard).join('');
  row.querySelectorAll('.cw').forEach((el) => el.onclick = (ev) => {
    const c = items[Number(el.dataset.i)];
    if (ev.target.closest('.x')) {
      ev.stopPropagation();
      if (mode === 'next') { gone.add(c.item.id); try { localStorage.setItem('axon.hidenext.' + profile.id, JSON.stringify([...gone].slice(-200))); } catch (e) {} }
      else progress.remove(c.item.metaId);
      el.remove(); if (!row.children.length) $(boxId).hidden = true; return;
    }
    openDetails(c.item);
  });
}
/** A Continue watching card opens the title's page; Resume (or the episode up next) is its main button. */
function openDetails(item) { go(titleLink({ aid: item.aid, type: item.type, id: item.metaId })); }

/** Saved to the Watchlist and never started. */
async function drawWatchLater() {
  const [lib, rows] = await Promise.all([library.load(), progress.load()]);
  const started = new Set([...rows.values()].map((r) => r.metaId));
  const list = [...lib.entries()].map(([id, d]) => ({ id, ...d })).filter((m) => adultOk(m) && !started.has(m.id)).sort((a, b) => b.at - a.at).slice(0, 24);
  const box = $('hwl'); if (!box) return;
  if (!list.length) { box.remove(); return; }
  $('hwlRow').innerHTML = list.map(posterHtml).join('');
  box.hidden = false;
}

async function drawBecause() {
  const rows = await progress.load();
  const last = [...rows.values()].sort((a, b) => b.at - a.at)[0];
  if (!last || !last.metaId) return;
  const m = await meta(last.type, last.metaId);
  const g = m && (m.genres || [])[0];
  const box = $('because'); if (!g || !box) return;
  box.outerHTML = rowSection(`Because you watched ${m.name}`, () => catalog(last.type, 'top', `genre=${encodeURIComponent(g)}`), { skip: m.id, see: seeLink('c', last.type, 'top', `genre=${encodeURIComponent(g)}`, `More ${g}`) });
}

// ------------------------------------------------------------------ search
function recentSearches() { try { return JSON.parse(localStorage.getItem('axon.searches.' + (profile && profile.id)) || '[]'); } catch (e) { return []; } }
function rememberSearch(q) {
  const list = [q, ...recentSearches().filter((x) => x.toLowerCase() !== q.toLowerCase())].slice(0, 8);
  try { localStorage.setItem('axon.searches.' + (profile && profile.id), JSON.stringify(list)); } catch (e) {}
}
function searchView(q = '') {
  setTab('search');
  view.innerHTML = `<div class="page"><div class="bigsearch">${icon.search}<input id="q" type="search" placeholder="Films and series" autocomplete="off" enterkeyhint="search" value="${esc(q)}"></div><div id="res"></div></div>`;
  const input = $('q');
  let timer;
  const run = async (text) => {
    const box = $('res'); if (!box) return;
    if (text.length < 2) {
      const recent = recentSearches();
      box.innerHTML = recent.length ? `<h2>Recent</h2><div class="chips wrap">${recent.map((r) => `<button data-q="${esc(r)}">${esc(r)}</button>`).join('')}</div>` : '';
      box.querySelectorAll('[data-q]').forEach((b) => b.onclick = () => { input.value = b.dataset.q; run(b.dataset.q); });
      return;
    }
    box.innerHTML = `<div class="grid">${Array.from({ length: 9 }, () => '<div class="poster"><div class="ph sk"></div></div>').join('')}</div>`;
    const enc = encodeURIComponent(text);
    const [a, b] = await Promise.all([catalog('movie', 'top', `search=${enc}`), catalog('series', 'top', `search=${enc}`)]);
    if (input.value.trim() !== text) return;
    let all = [...a, ...b];
    if (profile && profile.kids) {
      // Search results don't always list genres: look them up.
      const metas = await Promise.all(all.slice(0, 30).map((m) => m.genres ? m : meta(m.type, m.id).then((x) => x ? { ...m, genres: x.genres } : m)));
      all = metas.filter(kidsOk);
    }
    history.replaceState(null, '', '#/search/' + enc);
    const extra = profile && profile.kids ? [] : await addonSearch(text).catch(() => []);
    if (input.value.trim() !== text) return;
    const html = (all.length ? `<div class="grid">${all.map(posterHtml).join('')}</div>` : '')
      + extra.map(([n, l]) => `<h2>From ${esc(n)}</h2><div class="grid">${l.slice(0, 30).map(posterHtml).join('')}</div>`).join('');
    $('res').innerHTML = html || '<p class="faint" style="text-align:center;margin-top:30px">Nothing found.</p>';
    $('res').querySelectorAll('a.poster').forEach((el) => el.addEventListener('click', () => rememberSearch(text)));
  };
  input.oninput = () => { clearTimeout(timer); timer = setTimeout(() => run(input.value.trim()), 350); };
  input.onkeydown = (e) => { if (e.key === 'Enter') { e.preventDefault(); input.blur(); if (input.value.trim()) rememberSearch(input.value.trim()); } };
  run(q);
  if (!q) setTimeout(() => input.focus(), 50);
}

// ------------------------------------------------------------------ library
async function libraryView() {
  setTab('library');
  view.innerHTML = `<div class="page"><h1 class="pagetitle">Library</h1>
    ${hasAdultAddons() && adultUnlocked() ? '<div class="homechips" style="margin-top:6px"><button id="libLock" class="lockchip">Hide private</button></div>' : ''}
    <div data-fetches="" data-running="1"></div>
    <section id="fdbox" hidden><h2>Fetched</h2><div class="grid" id="fd"></div></section>
    <section id="lcw" hidden><h2>Continue watching</h2><div class="row" id="lr0">${skeletonRow(3, true)}</div></section>
    <section><h2>Watchlist</h2>
      <div class="homechips" id="libTabs" style="margin-top:2px">${[['all', 'All'], ['movie', 'Films'], ['series', 'Series']].map(([k, n]) => `<button data-lt="${k}">${n}</button>`).join('')}<button id="libOnly">Unwatched</button></div>
      <div class="field" style="margin:12px 0 14px;max-width:260px"><label for="libSort">Sort</label><select id="libSort">${[['added', 'Recently added'], ['title', 'A to Z'], ['watched', 'Last watched']].map(([k, n]) => `<option value="${k}">${n}</option>`).join('')}</select></div>
      <div class="grid" id="wl">${skeletonRow(6)}</div></section>
    <section id="wdbox"><h2>Watched</h2><div class="grid" id="wd"></div></section></div>`;
  drawContinue('lr0', 'lcw');
  drawFetches();
  drawFetched();
  const lu = $('libUnlock'); if (lu) lu.onclick = () => unlockAdult(() => route());
  const ll = $('libLock'); if (ll) ll.onclick = lockAdult;
  const [lib, rows] = await Promise.all([library.load(true), progress.load(true)]);
  const wl = [...lib.entries()].map(([id, d]) => ({ id, ...d })).filter(adultOk);
  const lastAt = new Map();
  for (const r of rows.values()) if (r.metaId && (lastAt.get(r.metaId) || 0) < r.at) lastAt.set(r.metaId, r.at);
  let lt = 'all', only = true, sort = 'added';
  try { sort = localStorage.getItem('axon.libsort.' + profile.id) || 'added'; } catch (e) {}
  $('libSort').value = sort;
  const drawWl = () => {
    $('libTabs').querySelectorAll('[data-lt]').forEach((b) => b.classList.toggle('on', b.dataset.lt === lt));
    $('libOnly').classList.toggle('on', only);
    let list = wl.filter((m) => (lt === 'all' || m.type === lt) && (!only || !lastAt.has(m.id)));
    const nm = (m) => String(m.name || '').toLowerCase().replace(/^the /, '');
    list = list.slice().sort(sort === 'title' ? (a, b) => nm(a).localeCompare(nm(b)) : sort === 'watched' ? (a, b) => (lastAt.get(b.id) || 0) - (lastAt.get(a.id) || 0) : (a, b) => b.at - a.at);
    $('wl').innerHTML = list.length ? list.map(posterHtml).join('')
      : `<p class="faint small empty">${!wl.length ? 'Tap + on any film or series to save it here.' : only ? 'Nothing unwatched here. Switch off Unwatched to see everything.' : 'Nothing saved in this list yet.'}</p>`;
  };
  if ($('wl')) {
    $('libTabs').querySelectorAll('[data-lt]').forEach((b) => b.onclick = () => { lt = b.dataset.lt; drawWl(); });
    $('libOnly').onclick = () => { only = !only; drawWl(); };
    $('libSort').onchange = () => { sort = $('libSort').value; try { localStorage.setItem('axon.libsort.' + profile.id, sort); } catch (e) {} drawWl(); };
    drawWl();
  }
  const done = new Map();
  for (const r of [...rows.values()].sort((a, b) => b.at - a.at)) if (r.watched && adultOk(r) && !done.has(r.metaId)) done.set(r.metaId, { id: r.metaId, type: r.type, name: r.name, poster: r.poster, aid: r.aid });
  if ($('wd')) { if (done.size) $('wd').innerHTML = [...done.values()].map(posterHtml).join(''); else $('wdbox').remove(); }
}

// ------------------------------------------------------------------ Discover and moods
// [name, TMDB film genre, TMDB series genre (0: none), Cinemeta's name]
const D_GENRES = [
  ['Action', 28, 10759, 'Action'], ['Adventure', 12, 10759, 'Adventure'], ['Animation', 16, 16, 'Animation'], ['Comedy', 35, 35, 'Comedy'],
  ['Crime', 80, 80, 'Crime'], ['Documentary', 99, 99, 'Documentary'], ['Drama', 18, 18, 'Drama'], ['Family', 10751, 10751, 'Family'],
  ['Fantasy', 14, 10765, 'Fantasy'], ['History', 36, 10768, 'History'], ['Horror', 27, 0, 'Horror'], ['Mystery', 9648, 9648, 'Mystery'],
  ['Romance', 10749, 0, 'Romance'], ['Science fiction', 878, 10765, 'Sci-Fi'], ['Thriller', 53, 0, 'Thriller'], ['War', 10752, 10768, 'War'], ['Western', 37, 37, 'Western'],
];
const D_SERVICES = [[8, 'Netflix'], [9, 'Prime Video'], [337, 'Disney+'], [1899, 'HBO Max'], [350, 'Apple TV+'], [531, 'Paramount+'], [39, 'NOW'], [38, 'BBC iPlayer'], [41, 'ITVX'], [103, 'Channel 4']];
// The TV's moods: genres to lean towards, genres to keep out, and the one catalogue to use without a TMDB key.
const MOODS = [
  { id: 'feelgood', name: 'Feel-good', any: [35, 10751, 10402, 16, 10749], none: [27, 53, 80, 10752], cine: 'Comedy' },
  { id: 'thrilling', name: 'Edge of your seat', any: [53, 28, 80], none: [], cine: 'Thriller' },
  { id: 'mind', name: 'Mind-bending', any: [878, 9648], none: [], cine: 'Sci-Fi' },
  { id: 'funny', name: 'Funny', any: [35], none: [27], cine: 'Comedy' },
  { id: 'romantic', name: 'Romantic', any: [10749], none: [], cine: 'Romance' },
  { id: 'dark', name: 'Dark', any: [80, 27], none: [35, 10751, 16], cine: 'Crime' },
  { id: 'epic', name: 'Epic', any: [12, 14, 36, 10752], none: [], cine: 'Adventure' },
  { id: 'scary', name: 'Scary', any: [27], none: [], cine: 'Horror' },
  { id: 'true', name: 'True stories', any: [99, 36], none: [], cine: 'Documentary' },
  { id: 'family', name: 'Family night', any: [10751, 16], none: [27, 53, 80], cine: 'Family' },
];
const TV_OF = { 28: 10759, 12: 10759, 14: 10765, 878: 10765, 10752: 10768 };
const moodsHtml = () => `<section><h2>Browse by mood</h2><div class="homechips moods" style="margin-top:0">${MOODS.map((m) => `<button data-mood="${m.id}">${esc(m.name)}</button>`).join('')}</div></section>`;
const D_FRESH = { type: 'movie', genre: '', decade: '', service: '', rating: '', length: '', sort: 'popular', year: '', mood: '' };
let dState = { ...D_FRESH };

/** TMDB's names for the filters chosen. */
function dParams() {
  const d = dState, tv = d.type === 'tv';
  const date = tv ? 'first_air_date' : 'primary_release_date';
  const today = new Date().toISOString().slice(0, 10);
  const p = { sort_by: 'popularity.desc' };
  if (d.sort === 'top') { p.sort_by = 'vote_average.desc'; p['vote_count.gte'] = '500'; }
  if (d.sort === 'new') { p.sort_by = date + '.desc'; p[date + '.lte'] = today; p['vote_count.gte'] = '30'; }
  if (d.decade) { p[date + '.gte'] = `${d.decade}-01-01`; const end = `${Number(d.decade) + 9}-12-31`; p[date + '.lte'] = end < today ? end : today; }
  const mood = MOODS.find((m) => m.id === d.mood);
  const ids = (a) => [...new Set(a.map((g) => (tv ? TV_OF[g] || (g === 35 || g === 16 || g === 18 || g === 80 || g === 99 || g === 9648 || g === 10751 || g === 37 ? g : 0) : g)).filter(Boolean))];
  if (mood) {
    const any = ids(mood.any), none = ids(mood.none);
    if (any.length) p.with_genres = any.join('|');
    if (none.length) p.without_genres = none.join(',');
  } else if (d.genre) {
    const g = D_GENRES.find((x) => x[0] === d.genre);
    if (g) p.with_genres = String(tv ? g[2] : g[1]);
  }
  if (d.service) { p.with_watch_providers = d.service; p.with_watch_monetization_types = 'flatrate'; }
  if (d.rating) { p['vote_average.gte'] = d.rating; p['vote_count.gte'] = String(Math.max(100, Number(p['vote_count.gte'] || 0))); }
  if (d.length && !tv) { const [a, b] = { short: [0, 90], mid: [90, 120], long: [120, 400] }[d.length]; p['with_runtime.gte'] = String(a); p['with_runtime.lte'] = String(b); }
  return p;
}

async function discoverView(moodId) {
  setTab('discover');
  // A mood in the address starts fresh with that mood; the plain Discover page keeps your filters but not a mood.
  if (moodId && MOODS.some((m) => m.id === moodId)) dState = { ...D_FRESH, type: dState.type, mood: moodId }; else dState.mood = '';
  const tm = AxonTmdb.enabled;
  const sel = (id, label, opts, cur) => `<div class="field"><label for="${id}">${label}</label><select id="${id}">${opts.map(([k, n]) => `<option value="${k}"${String(cur) === String(k) ? ' selected' : ''}>${esc(n)}</option>`).join('')}</select></div>`;
  const years = []; for (let y = new Date().getFullYear(); y >= 1980; y--) years.push([String(y), String(y)]);
  const draw = () => {
    const d = dState, tv = d.type === 'tv';
    const genres = D_GENRES.filter((g) => !tm || !tv || g[2]);
    if (d.genre && !genres.some((g) => g[0] === d.genre)) d.genre = '';
    const mood = MOODS.find((m) => m.id === d.mood);
    $('dFilters').innerHTML = (mood ? `<div class="field"><label>Mood</label><button class="btn block" id="dMood" style="text-align:left">${esc(mood.name)} ✕</button></div>` : sel('dGenre', 'Genre', [['', 'Any genre'], ...genres.map((g) => [g[0], g[0]])], d.genre))
      + (tm ? sel('dDecade', 'Decade', [['', 'Any time'], ...[2020, 2010, 2000, 1990, 1980, 1970].map((y) => [String(y), y + 's'])], d.decade)
        + sel('dService', 'Streaming on', [['', 'Anywhere'], ...D_SERVICES.map(([k, n]) => [String(k), n])], d.service)
        + sel('dRating', 'Rating', [['', 'Any rating'], ['6', '6 and up'], ['7', '7 and up'], ['8', '8 and up']], d.rating)
        + (tv ? '' : sel('dLength', 'Length', [['', 'Any length'], ['short', 'Under 90 minutes'], ['mid', '90 minutes to 2 hours'], ['long', 'Over 2 hours']], d.length))
        : (mood ? '' : sel('dYear', 'Year', [['', 'Any year'], ...years], d.year)))
      + sel('dSort', 'Sort', [['popular', 'Popular'], ['top', 'Top rated'], ['new', 'Newest']], d.sort);
    $('dType').querySelectorAll('[data-dt]').forEach((b) => b.classList.toggle('on', b.dataset.dt === d.type));
    const set = (id, k) => { const el = $(id); if (el) el.onchange = () => { d[k] = el.value; if (k === 'year' && el.value) d.genre = ''; if (k === 'genre' && el.value) d.year = ''; load(true); draw(); }; };
    set('dGenre', 'genre'); set('dDecade', 'decade'); set('dService', 'service'); set('dRating', 'rating'); set('dLength', 'length'); set('dSort', 'sort'); set('dYear', 'year');
    const dm = $('dMood'); if (dm) dm.onclick = () => { d.mood = ''; history.replaceState(null, '', '#/discover'); load(true); draw(); };
  };
  view.innerHTML = `<div class="page"><h1 class="pagetitle">Discover</h1>
    <div class="homechips" id="dType" style="margin-top:6px"><button data-dt="movie">Films</button><button data-dt="tv">Series</button></div>
    <div class="dfilters" id="dFilters"></div>
    ${tm ? '' : '<p class="faint small" style="margin-top:12px">Add a free TMDB key under Settings, Accounts, to filter by streaming service, decade, rating and length.</p>'}
    <div class="grid" id="dgrid" style="margin-top:14px"></div><div id="dEnd" class="spin"></div></div>`;
  let gen = 0, page = 1, done = false, busy = false, seen = new Set();
  const card = (m) => `<a class="poster" href="#/tmdb/${m.kind}/${m.tmdbId}" title="${esc(m.name)}${m.year ? ' (' + m.year + ')' : ''}"><div class="ph">${pic(m.poster, '', m.name)}</div><div class="t">${esc(m.name)}</div></a>`;
  async function more() {
    if (done || busy) return;
    busy = true; const my = gen;
    let html = '', got = 0, fresh = 0;
    const kind = dState.type;
    if (tm) {
      const items = await AxonTmdb.discover(kind, dParams(), page);
      page++; got = items.length;
      const add = items.filter((m) => !seen.has(m.tmdbId) && seen.add(m.tmdbId));
      fresh = add.length; html = add.map(card).join('');
    } else {
      const type = kind === 'tv' ? 'series' : 'movie';
      const d = dState, mood = MOODS.find((m) => m.id === d.mood);
      const g = mood ? mood.cine : (D_GENRES.find((x) => x[0] === d.genre) || [])[3];
      const skip = (page - 1) * 100;
      const [cat, extra] = d.year ? ['year', `genre=${d.year}`] : [d.sort === 'top' ? 'imdbRating' : 'top', g ? `genre=${encodeURIComponent(g)}` : ''];
      let items = await catalog(type, cat, [extra, skip ? `skip=${skip}` : ''].filter(Boolean).join('&'));
      page++; got = items.length;
      if (d.sort === 'new') items = items.slice().sort((a, b) => (parseInt(b.releaseInfo || b.year) || 0) - (parseInt(a.releaseInfo || a.year) || 0));
      const add = items.filter((m) => !seen.has(m.id) && seen.add(m.id));
      fresh = add.length; html = add.filter(kidsOk).map(posterHtml).join('');
    }
    if (my !== gen || !$('dgrid')) return;
    $('dgrid').insertAdjacentHTML('beforeend', html);
    if (!got || !fresh) { done = true; const e = $('dEnd'); if (e) e.remove(); if (!$('dgrid').children.length) $('dgrid').innerHTML = '<p class="faint empty">Nothing matches. Try fewer filters.</p>'; }
    busy = false;
    const end = $('dEnd');
    if (!done && end && end.getBoundingClientRect().top < innerHeight + 600) more();
  }
  function load() { gen++; page = 1; done = false; busy = false; seen = new Set(); $('dgrid').innerHTML = ''; if (!$('dEnd')) $('dgrid').insertAdjacentHTML('afterend', '<div id="dEnd" class="spin"></div>'); more(); }
  $('dType').querySelectorAll('[data-dt]').forEach((b) => b.onclick = () => { dState.type = b.dataset.dt; load(); draw(); });
  draw();
  const io = new IntersectionObserver((es) => { if (es.some((e) => e.isIntersecting)) more(); }, { rootMargin: '800px 0px' });
  io.observe($('dEnd'));
  more();
}

/** A title found through TMDB: find its IMDb id (that's what sources and Cinemeta go by), then open it. */
async function tmdbOpen(kind, id) {
  setTab(null);
  view.innerHTML = '<div class="spin" style="margin-top:40vh"></div>';
  const imdb = await AxonTmdb.imdbOf(kind === 'tv' ? 'tv' : 'movie', id);
  if (!imdb) { toast("Couldn't open that one."); history.back(); return; }
  history.replaceState(null, '', `#/title/${kind === 'tv' ? 'series' : 'movie'}/${imdb}`);
  route();
}

// ------------------------------------------------------------------ settings
// Settings: the sections on the left and the one you're in on the right (on a phone, a list you tap into).
const SET_ICONS = {
  profiles: '<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20c.6-3.6 3-5.5 6.5-5.5s5.9 1.9 6.5 5.5"/><circle cx="17.5" cy="9" r="2.5"/><path d="M17.5 14.500c2.3 0 3.7 1.3 4 3.5"/>',
  appearance: '<circle cx="12" cy="12" r="9"/><path d="M12 3a9 9 0 0 1 0 18z" fill="currentColor" stroke="none"/>',
  playback: '<path d="M7 4.500v15l12-7.500z"/>',
  episodes: '<rect x="3" y="8" width="18" height="12" rx="2"/><path d="M6 4.500h12"/>',
  subs: '<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M7 14.500h5M15 14.500h2M7 11h2M12 11h5"/>',
  addons: '<rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><path d="M16.5 13.500v6M13.5 16.500h6"/>',
  accounts: '<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l3 3"/>',
  app: '<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>',
};
const setSections = () => (profile && profile.kids ? [['profiles', 'Profiles', 'Switch profile']] : [
  ['profiles', 'Profiles', 'Switch, add and edit'],
  ['appearance', 'Appearance', 'Theme and posters'],
  ['playback', 'Playback', 'Player, sources and quality'],
  ['episodes', 'Episodes', 'Intros, recaps and what plays next'],
  ['subs', 'Subtitles and sound', 'Languages and style'],
  ['addons', 'Add-ons', 'Where films and series come from'],
  ['accounts', 'Accounts', 'Axon, TorBox, Nuvio and keys'],
  window.AxonDesktop ? ['app', 'Axon for Mac', 'Updates, the player and backup'] : ['app', 'Backup', "Bring over your TV's setup"],
]);
/** One setting: its name and what it does, with [ctl] on the right. */
const setRow = (name, desc, ctl, id = '') => `<div class="srow"><${id ? `label for="${id}"` : 'div'} class="st"><b>${name}</b>${desc ? `<small>${desc}</small>` : ''}</${id ? 'label' : 'div'}>${ctl}</div>`;
const setSwitch = (id, name, desc, on) => setRow(name, desc, `<input type="checkbox" class="switch" id="${id}" ${on ? 'checked' : ''}>`, id);
const setPick = (id, name, desc, list, cur) => setRow(name, desc, `<select id="${id}">${list.map(([k, n]) => `<option value="${k}"${String(cur) === String(k) ? ' selected' : ''}>${n}</option>`).join('')}</select>`, id);
const setGroup = (title, html, foot = '') => `<section class="sgroup">${title ? `<h2>${title}</h2>` : ''}<div class="card srows">${html}</div>${foot ? `<p class="faint small sfoot">${foot}</p>` : ''}</section>`;

function posterRows() {
  const mine = posterMine();
  const state = mine ? setRow('Set on this device', tvPosters ? 'Different from your TV.' : 'Not the usual ones.', `<button class="btn small" id="posterTv">${tvPosters ? 'Same as TV' : 'Reset'}</button>`)
    : tvPosters ? setRow('Same as your TV', 'Change them on the TV and they change here. Or choose something else below, just for here.', '<span class="badge ready">Copied</span>') : '';
  const from = tvPosters && !mine ? `From your TV: ${posterSite()}` : 'Better Posters (btttr.cc)';
  return state
    + setSwitch('cleanPosters', 'Clean posters', "Every title uses its plain poster, so they all match. Off shows the add-on's own, some with ratings on them.", posterClean())
    + setSwitch('posterUrl', 'Posters from a link', "Titles with an IMDb number get their poster from the link below. One that won't load uses the normal poster.", posterOn())
    + `<div class="srow col"><label for="posterLink" class="st"><b>Poster link</b><small>Put {imdb_id} where the number goes.</small></label><input id="posterLink" class="txt" type="text" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="${esc(from)}" value="${esc(myPosterLink())}"><div class="msg" id="posterMsg"></div></div>`;
}
function setPane(sec) {
  const kids = profile && profile.kids;
  if (sec === 'profiles') {
    return `<section class="sgroup"><div class="card list">${profiles.map((p, i) => `<div class="li">${avatar(p, 40)}<div class="grow"><b>${esc(p.name)}</b><small>${[p.id === profile.id ? 'Watching now' : '', p.kids ? 'Kids' : '', p.pin ? 'PIN' : ''].filter(Boolean).join(' · ')}</small></div>
      ${p.id !== profile.id ? `<button class="btn small" data-sw="${i}">Switch</button>` : ''}${kids ? '' : `<button class="iconbtn" data-ed="${i}" aria-label="Edit ${esc(p.name)}">${icon.edit}</button>`}</div>`).join('')}
      ${kids ? '' : `<button class="li add" id="addp">${icon.plus}<span>Add a profile</span></button>`}</div></section>`;
  }
  if (sec === 'appearance') {
    return `<section class="sgroup"><h2>Theme</h2><div class="themes">${THEMES.map((t) => `<button class="theme" data-t="${t.id}" style="background:${t.bg}"><i style="background:linear-gradient(135deg,${t.a},${t.b})"></i><span>${t.name}</span></button>`).join('')}</div></section>
      <div id="posterBox">${setGroup('Posters', posterRows())}</div>`;
  }
  if (sec === 'playback') {
    const mac = !!window.AxonDesktop;
    return setGroup('Player', `<div class="srow"><div class="st"><b>Play with</b><small>${mac ? "The Axon player plays every version: 4K, HDR, cinema sound, subtitles. This window's own player only plays some." : 'Lenna plays every version (4K, HDR, cinema sound). The browser only plays some.'} Axon saves where you stopped either way.</small></div>
        <div class="seg" id="seg">${(mac ? [['mpv', 'Axon player'], ['browser', 'This window']] : [['lenna', 'Lenna'], ['browser', 'Browser']]).map(([k, n]) => `<button data-pl="${k}" class="${playerChoice() === k ? 'on' : ''}">${n}</button>`).join('')}</div></div>`
        + setSwitch('autoplay', 'Autoplay the best source', 'Play starts the best source straight away, trying the next if one fails. Off opens the list to choose from.', pref('autoplay') !== false))
      + setGroup('Quality', setPick('pic', 'Picture', '', AxonSources.PICTURE, pref('picture')) + setPick('maxq', 'Highest quality', '', [[0, 'Best available'], [1080, '1080p'], [720, '720p']], Number(pref('maxq'))))
      + setGroup('Choosing sources', setSwitch('allsrc', 'List sources on title pages', "Every ready source under Play, with its quality and size. On a series, press an episode to see that episode's.", showAllSources())
        + setSwitch('same', 'Same source for the next episode', 'Starts with the add-on and quality that played last, so a series keeps its look.', pref('same') !== false)
        + setSwitch('trusted', 'Prefer trusted release groups', "Good releases go up and known low-quality ones down, using TRaSH Guides' lists.", pref('trusted') !== false)
        + setRow('What Axon has learned', 'Which add-ons and release groups start well on this device.', '<button class="btn small" id="statsReset">Forget</button>'));
  }
  if (sec === 'episodes') {
    const how = [['off', 'Off'], ['button', 'Show a button'], ['auto', 'Skip by itself']];
    return setGroup('Skipping', setPick('skipIntro', 'Skip intros', '', how, pref('skipIntro')) + setPick('skipRecap', 'Skip recaps', '', how, pref('skipRecap')), 'Timings come from IntroDB, a community list. Not every episode is in it.')
      + setGroup('What plays next', setSwitch('nextep', 'Autoplay next episode', 'Starts after a 10 second countdown when the credits begin. Cancel stops it.', pref('nextep') !== false)
        + setSwitch('suggest', 'Suggestions at the end', 'More to watch when a film or the last episode ends.', pref('suggest') !== false))
      + setGroup('Spoilers', setSwitch('spoiler', 'Spoiler shield', "Blurs the pictures of episodes you haven't started and hides their stories until you press Show story.", pref('spoiler') === true));
  }
  if (sec === 'subs') {
    return setGroup('Languages', setSwitch('subs', 'Subtitles on by themselves', 'For films and series, when there are some in your language.', pref('subs') !== false)
        + setRow('Subtitle language', '', `<select id="subLang">${AxonPlayer.langOptions(pref('subLang') || 'en')}</select>`, 'subLang')
        + setRow('Sound language', '', `<select id="audioLang">${AxonPlayer.langOptions(pref('audioLang') || '', 'As the file starts')}</select>`, 'audioLang'))
      + setGroup('Subtitle style', `<div class="subprev"><span id="subPrev" style="${AxonPlayer.previewCss()}">This is how subtitles look.</span></div>${AxonPlayer.styleFields('st')}`, 'For text subtitles. Ones that carry their own look (some anime) keep it.');
  }
  if (sec === 'addons') {
    return `<section class="sgroup"><div class="card list">${userAddons.map((a, i) => `<button class="li" data-ma="${i}"><div class="grow"><b>${esc(a.name)}${a.adult ? ' <span class="badge wait">Private</span>' : ''}</b><small>${esc([a.hasStreams !== false ? 'Sources' : '', a.hasCatalogs ? (catalogsAllowed(a) ? 'Catalogues on' : 'Catalogues off') + ' for this profile' : ''].filter(Boolean).join(' · '))}</small></div>${icon.edit}</button>`).join('')}
      ${userAddons.length ? '' : `<div class="li"><div class="grow"><b>Torrentio</b><small>${tbKey ? 'Built in, with your TorBox key. Add your own add-on to use that instead.' : 'Needs your TorBox key, or add your own add-on.'}</small></div></div>`}
      <button class="li add" id="adda">${icon.plus}<span>Add a Stremio add-on</span></button></div></section>
      ${hasAdultAddons() ? `<section class="sgroup"><h2>Private</h2><div class="card list"><button class="li" id="apinset"><div class="grow"><b>Private catalogues</b><small>${adultUnlocked() ? 'Showing until you close Axon' : 'Hidden. Hold the Axon logo (or tap it 3 times) to show them'}</small></div>${icon.edit}</button></div></section>` : ''}`;
  }
  if (sec === 'accounts') {
    return setGroup('Axon account', setRow('Signed in', `<span style="word-break:break-all">${esc(session.user.email)}</span>`, '<button class="btn small" id="out">Sign out</button>'), 'Signing out clears everything this device keeps. Your account, profiles and keys stay saved for next time.')
      + setGroup('TorBox', setRow(tbKey ? 'Linked' : 'Not linked', 'Streams and downloads come from your TorBox account.', `<a class="btn small" href="#/torbox">${tbKey ? 'Change key' : 'Link TorBox'}</a>`))
      + '<section class="sgroup"><h2>Nuvio</h2><div class="card" id="nuvioCard"></div></section>'
      + `<section class="sgroup"><h2>TMDB and MDBList</h2><div class="card" id="extrasCard"><div class="faint small" style="margin-bottom:12px">Two free keys add cast photos, reviews, certificates and scores to title pages, and filters to Discover. They're kept encrypted in your account.</div>
        <div class="field"><label for="tmdbKey">TMDB key ${tmdbKey ? '<span class="badge ready">Saved</span>' : ''}</label><input id="tmdbKey" type="password" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="${tmdbKey ? 'Paste a new one to change it' : 'Free at themoviedb.org, under API settings'}"></div>
        <div class="field"><label for="mdbKey">MDBList key ${mdbKey ? '<span class="badge ready">Saved</span>' : ''}</label><input id="mdbKey" type="password" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="${mdbKey ? 'Paste a new one to change it' : 'Free at mdblist.com, for IMDb and Rotten Tomatoes scores'}"></div>
        <div class="sbtns"><button class="btn" id="keysSave">Save keys</button>${tmdbKey || mdbKey ? '<button class="btn" id="keysClear">Remove both</button>' : ''}</div><div class="msg" id="keysMsg"></div></div></section>`;
  }
  return (window.AxonDesktop ? '<section class="sgroup"><h2>App and player</h2><div class="card srows" id="macCard"><div class="faint small">Checking…</div></div></section>' : '')
    + setGroup('Backup', setRow('Restore from an Axon backup', 'Brings over what you set up on the TV: add-ons, your TorBox key, profiles, Watch later and Continue watching.', '<button class="btn small" id="bkrestore">Restore</button>'));
}
function settingsView() {
  setTab('settings');
  const list = setSections();
  const want = (/^#\/settings\/([a-z]+)/.exec(location.hash) || [])[1];
  const picked = list.find((x) => x[0] === want);
  const [sec, title] = picked || list[0];
  const ic = (k) => `<svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${SET_ICONS[k]}</svg>`;
  view.innerHTML = `<div class="page setpage${picked ? ' in' : ''}"><h1 class="pagetitle setmain">Settings</h1>
    <div class="setwrap"><nav class="setnav" aria-label="Settings sections">${list.map(([k, n, d]) => `<a href="#/settings/${k}" class="${k === sec ? 'on' : ''}"${k === sec ? ' aria-current="page"' : ''}>${ic(k)}<span>${n}<small>${d}</small></span></a>`).join('')}</nav>
    <div class="setpane"><a class="setback" href="#/settings">‹ Settings</a><h1 class="settitle">${title}</h1>${setPane(sec)}</div></div></div>`;
  let current = null;
  try { current = localStorage.getItem('axon.theme.' + profile.id) || 'aurora'; } catch (e) { current = 'aurora'; }
  view.querySelectorAll('.theme').forEach((b) => {
    b.classList.toggle('on', b.dataset.t === current);
    b.onclick = () => {
      applyTheme(b.dataset.t);
      try { localStorage.setItem('axon.theme.' + profile.id, b.dataset.t); } catch (e) {}
      setting.set('theme', b.dataset.t);
      view.querySelectorAll('.theme').forEach((x) => x.classList.toggle('on', x === b));
    };
  });
  view.querySelectorAll('[data-sw]').forEach((b) => b.onclick = () => enterProfile(profiles[Number(b.dataset.sw)], '#/'));
  view.querySelectorAll('[data-ed]').forEach((b) => b.onclick = () => profileEditor(profiles[Number(b.dataset.ed)]));
  const add = $('addp'); if (add) add.onclick = () => profileEditor(null);
  const out = $('out'); if (out) out.onclick = signOut;
  const bkr = $('bkrestore'); if (bkr) bkr.onclick = () => restoreSheet(() => route());
  const adda = $('adda'); if (adda) adda.onclick = () => addonSheet(() => route());
  const aps = $('apinset'); if (aps) aps.onclick = () => adultLockSheet();
  view.querySelectorAll('[data-ma]').forEach((b) => b.onclick = () => addonManage(userAddons[Number(b.dataset.ma)]));
  const as = $('allsrc'); if (as) as.onchange = () => setShowAllSources(as.checked);
  for (const n of ['autoplay', 'same', 'trusted', 'spoiler', 'nextep', 'suggest', 'subs']) { const el = $(n); if (el) el.onchange = () => setPref(n, el.checked); }
  for (const n of ['skipIntro', 'skipRecap', 'subLang', 'audioLang']) { const el = $(n); if (el) el.onchange = () => setPref(n, el.value); }
  if ($('stSize')) AxonPlayer.wireStyle('st', () => { $('subPrev').style.cssText = AxonPlayer.previewCss(); });
  wirePosters();
  const pic = $('pic'); if (pic) pic.onchange = () => setPref('picture', pic.value);
  const mq = $('maxq'); if (mq) mq.onchange = () => setPref('maxq', Number(mq.value));
  const ks = $('keysSave');
  if (ks) ks.onclick = async () => {
    const t = $('tmdbKey').value.trim(), m = $('mdbKey').value.trim();
    if (!t && !m) { msg($('keysMsg'), 'err', 'Paste a key first.'); return; }
    ks.disabled = true; msg($('keysMsg'), 'work', 'Checking…');
    try {
      if (t) { AxonTmdb.setKeys(t, mdbKey); const ok = await AxonTmdb.check(); AxonTmdb.setKeys(tmdbKey, mdbKey); if (!ok) throw new Error("TMDB didn't accept that key."); }
      if (m) { AxonTmdb.setKeys(tmdbKey, m); const ok = await AxonTmdb.checkMdb(); AxonTmdb.setKeys(tmdbKey, mdbKey); if (ok === false) throw new Error("MDBList didn't accept that key."); }
      await saveExtraKeys(t || null, m || null);
      toast('Saved'); settingsView();
    } catch (e) { msg($('keysMsg'), 'err', e.message === 'locked' ? 'Unlock Axon first.' : e.message || "Couldn't save."); ks.disabled = false; }
  };
  const kc = $('keysClear'); if (kc) kc.onclick = async () => { try { await saveExtraKeys('', ''); toast('Removed'); settingsView(); } catch (e) { toast("Couldn't remove them."); } };
  const sr = $('statsReset'); if (sr) sr.onclick = () => { resetStats(); toast('Forgotten'); };
  if (window.AxonDesktop) macCard();
  nuvioCard();
  view.querySelectorAll('[data-pl]').forEach((b) => b.onclick = () => {
    setPlayerChoice(b.dataset.pl);
    view.querySelectorAll('[data-pl]').forEach((x) => x.classList.toggle('on', x === b));
  });
}

// ------------------------------------------------------------------ Nuvio sync (Settings)
function nuvioAgo(t) {
  if (!t) return 'not yet';
  const s = Math.round((Date.now() - t) / 1000);
  return s < 60 ? 'just now' : s < 3600 ? Math.round(s / 60) + ' min ago' : s < 86400 ? Math.round(s / 3600) + ' h ago' : new Date(t).toLocaleDateString();
}
function nuvioCard() {
  const box = $('nuvioCard'); if (!box || !window.AxonNuvio) return;
  const st = AxonNuvio.status();
  if (!st.connected) {
    box.innerHTML = `<div class="faint small" style="margin-bottom:12px">Sign in to your Nuvio account and Continue watching, watched episodes and your Watchlist stay the same here, in Nuvio and on the TV. Films and episodes only. Your password is used once and not kept.</div>
      <button class="btn block" id="nvConnect">Connect Nuvio</button>`;
    $('nvConnect').onclick = () => nuvioSheet();
    return;
  }
  if (!st.profileIndex) {
    box.innerHTML = `<div><b>Connected</b><div class="faint small">${esc(st.user)}</div></div><div class="faint small" style="margin:12px 0">Choose which Nuvio profile this profile syncs with.</div><button class="btn primary block" id="nvPick">Choose Nuvio profile</button>`;
    $('nvPick').onclick = () => nuvioPick();
    return;
  }
  box.innerHTML = `<div style="display:flex;align-items:center;justify-content:space-between;gap:10px"><div><b>Syncing with ${esc(st.profileName || 'Nuvio profile ' + st.profileIndex)}</b><div class="faint small">${esc(st.user)}</div></div><span class="badge ready">On</span></div>
    <div class="faint small" style="margin:10px 0 14px">Last synced ${nuvioAgo(st.last)}${st.pending ? ` · ${st.pending} change${st.pending === 1 ? '' : 's'} waiting to send` : ''}</div>
    <button class="btn block" id="nvNow">Sync now</button>
    <button class="btn block" id="nvProf" style="margin-top:8px">Change Nuvio profile</button>
    <button class="btn block" id="nvOff" style="margin-top:8px">Disconnect</button><div class="msg" id="nvMsg"></div>`;
  $('nvNow').onclick = async () => {
    $('nvNow').disabled = true; msg($('nvMsg'), 'work', 'Syncing…');
    try { const c = await AxonNuvio.sync(); progress.rows = null; library.rows = null; toast(nuvioSummary(c)); nuvioCard(); }
    catch (e) { msg($('nvMsg'), 'err', e.message === 'locked' ? 'Unlock Axon first.' : e.message || "Couldn't sync."); $('nvNow').disabled = false; }
  };
  $('nvProf').onclick = () => nuvioPick();
  $('nvOff').onclick = async () => {
    $('nvOff').disabled = true;
    try { await AxonNuvio.signOut(); toast('Disconnected from Nuvio'); } catch (e) { toast("Couldn't disconnect."); }
    nuvioCard();
  };
}
function nuvioSummary(c) {
  const bits = [];
  const got = (c.progress || 0) + (c.watched || 0) + (c.library || 0);
  if (got) bits.push(`${got} from Nuvio`);
  if (c.sent) bits.push(`${c.sent} sent`);
  if (c.removed) bits.push(`${c.removed} removed`);
  return bits.length ? 'Synced: ' + bits.join(', ') : 'Nuvio is up to date';
}
/** Runs the first sync after connecting, with a message in [el]. */
async function nuvioFirstSync(el) {
  msg(el, 'work', 'Syncing with Nuvio. The first time can take a minute…');
  const c = await AxonNuvio.sync();
  progress.rows = null; library.rows = null;
  closeSheet(); toast(nuvioSummary(c)); settingsView();
}
async function nuvioSheet() {
  if (!(await idbGet('vault:' + session.user.id))) { unlockView(); return; }
  openSheet(`<h2 style="margin-top:0">Connect Nuvio</h2>
    <p class="dim small">Use the email and password of your Nuvio account. They're used once to sign in and not kept.</p>
    <div class="field"><label for="nvEmail">Email</label><input id="nvEmail" type="email" autocomplete="email" autocapitalize="off" spellcheck="false"></div>
    <div class="field"><label for="nvPass">Password</label><input id="nvPass" type="password" autocomplete="current-password"></div>
    <div class="field"><label for="nvServer">Server (only if you host your own)</label><input id="nvServer" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="api.nuvio.tv"></div>
    <button class="btn primary block" id="nvGo">Connect</button><div class="msg" id="nvSheetMsg"></div>`);
  $('nvGo').onclick = async () => {
    const email = $('nvEmail').value.trim(), pass = $('nvPass').value, server = $('nvServer').value.trim();
    if (!email || !pass) { msg($('nvSheetMsg'), 'err', 'Type your Nuvio email and password.'); return; }
    $('nvGo').disabled = true; msg($('nvSheetMsg'), 'work', 'Signing in…');
    try {
      const list = await AxonNuvio.signIn(server, email, pass);
      if (AxonNuvio.status().profileIndex) await nuvioFirstSync($('nvSheetMsg')); else nuvioPick(list);
    } catch (e) { msg($('nvSheetMsg'), 'err', e.message === 'locked' ? 'Unlock Axon first.' : e.message || "Couldn't connect."); $('nvGo').disabled = false; }
  };
}
async function nuvioPick(list) {
  try { if (!list) { toast('Loading Nuvio profiles…'); list = await AxonNuvio.profiles(); } }
  catch (e) { toast(e.message || "Couldn't load Nuvio profiles."); return; }
  const cur = AxonNuvio.status().profileIndex;
  openSheet(`<h2 style="margin-top:0">Which Nuvio profile?</h2>
    <p class="dim small">${esc(profile.name)} here syncs with this Nuvio profile.</p>
    <div class="field"><label for="nvProfile">Nuvio profile</label><select id="nvProfile">${list.map((p) => `<option value="${p.index}"${p.index === cur ? ' selected' : ''}>${esc(p.name)}</option>`).join('')}</select></div>
    <button class="btn primary block" id="nvUse">Use this profile</button><div class="msg" id="nvPickMsg"></div>`);
  $('nvUse').onclick = async () => {
    const p = list.find((x) => String(x.index) === $('nvProfile').value); if (!p) return;
    $('nvUse').disabled = true;
    try { await AxonNuvio.link(p); await nuvioFirstSync($('nvPickMsg')); }
    catch (e) { msg($('nvPickMsg'), 'err', e.message || "Couldn't sync."); $('nvUse').disabled = false; }
  };
}

function adultLockSheet() {
  const go2 = () => {
    openSheet(`<h2 style="margin-top:0">Private catalogues</h2>
      <p class="dim small">Private catalogues, their titles, Continue watching entries and fetches stay hidden. To show them, hold the Axon logo at the top for a second (or tap it three times) and enter this PIN. Closing Axon hides them again.</p>
      <div class="field"><label for="anew">New PIN (4 to 6 numbers)</label><input id="anew" type="password" inputmode="numeric" pattern="[0-9]*" maxlength="6" autocomplete="off"></div>
      <button class="btn primary block" id="asave">Change PIN</button>
      ${adultUnlocked() ? '<button class="btn block" id="alock" style="margin-top:8px">Hide now</button>' : ''}<div class="msg" id="amsg"></div>`);
    $('asave').onclick = async () => {
      const v = $('anew').value.trim();
      if (!/^\d{4,6}$/.test(v)) { msg($('amsg'), 'err', 'Use 4 to 6 numbers.'); return; }
      try { await saveAdultPin(v); closeSheet(); toast('PIN changed'); } catch (e) { msg($('amsg'), 'err', "Couldn't save. Try again."); }
    };
    const l = $('alock'); if (l) l.onclick = () => { closeSheet(); lockAdult(); };
  };
  // Changing the PIN needs the current one.
  if (adultUnlocked()) go2(); else unlockAdult(go2);
}

/** One add-on: which profiles see its catalogues, or remove it. */
function addonManage(a) {
  const grown = profiles.filter((p) => !p.kids);
  const on = (p) => catalogsAllowed(a, p);
  const at = userAddons.indexOf(a);
  openSheet(`<h2 style="margin-top:0">${esc(a.name)}</h2>
    <p class="dim small" style="margin-top:-4px">${esc(a.host)} · ${esc([a.hasStreams !== false ? 'sources to play' : '', a.hasCatalogs ? 'catalogues' : ''].filter(Boolean).join(' and '))}</p>
    <label class="toggle"><input type="checkbox" id="mpriv" ${a.adult ? 'checked' : ''}><span>Private<small>Its catalogues, titles and history stay hidden until you hold the Axon logo and enter your PIN.</small></span></label>
    ${a.hasCatalogs ? `<h2 style="font-size:15px">Show its catalogues to</h2>
      ${grown.map((p) => `<label class="toggle"><input type="checkbox" data-pp="${esc(p.id)}" ${on(p) ? 'checked' : ''}><span>${esc(p.name)}</span></label>`).join('')}
      ${profiles.some((p) => p.kids) ? '<p class="faint small">Kids profiles never see add-on catalogues.</p>' : ''}` : ''}
    ${userAddons.length > 1 ? `<h2 style="font-size:15px">Order</h2><p class="faint small" style="margin-top:-6px">Its rows show in this order on Home.</p>
      <div class="btns2"><button class="btn" id="mup" ${at === 0 ? 'disabled' : ''}>↑ Move up</button><button class="btn" id="mdown" ${at === userAddons.length - 1 ? 'disabled' : ''}>↓ Move down</button></div>` : ''}
    <button class="btn primary block" id="msave" style="margin-top:14px">Save</button>
    <button class="btn block danger" id="mrm" style="margin-top:10px">Remove add-on</button><div class="msg" id="mm"></div>`);
  const move = async (d) => {
    const list = [...userAddons], k = list.indexOf(a), t = k + d;
    if (t < 0 || t >= list.length) return;
    [list[k], list[t]] = [list[t], list[k]];
    try { await saveAddons(list); addonManage(a); toast(d < 0 ? 'Moved up' : 'Moved down'); } catch (e) { msg($('mm'), 'err', "Couldn't save. Try again."); }
  };
  const up = $('mup'); if (up) up.onclick = () => move(-1);
  const dn = $('mdown'); if (dn) dn.onclick = () => move(1);
  $('msave').onclick = async () => {
    const priv = $('mpriv').checked;
    const boxes = [...$('sheetBody').querySelectorAll('[data-pp]')];
    const ids = boxes.length ? boxes.filter((x) => x.checked).map((x) => x.dataset.pp) : (a.catalogsFor || 'all');
    try {
      await saveAddons(userAddons.map((x) => x === a ? { ...x, adult: priv, catalogsFor: ids } : x));
      closeSheet();
      if (priv && !(await adultPin())) { toast('Saved. Now choose the PIN that shows private catalogues'); unlockAdult(() => route()); return; }
      toast(priv ? 'Saved: now private' : 'Saved'); route();
    } catch (e) { msg($('mm'), 'err', "Couldn't save. Try again."); }
  };
  $('mrm').onclick = async () => {
    if (!confirm(`Remove ${a.name}?`)) return;
    try { await saveAddons(userAddons.filter((x) => x !== a)); closeSheet(); toast('Removed'); route(); } catch (e) { msg($('mm'), 'err', "Couldn't save. Try again."); }
  };
}

/** Adding your own Stremio add-on: paste its link (from its "Configure" page), we check it has sources. */
function addonSheet(done) {
  openSheet(`<h2 style="margin-top:0">Add a Stremio add-on</h2>
    <p class="dim small">Paste the add-on's install link: on its configure or install page, copy the link instead of installing it. Add-ons can give sources to play (like Debridio), catalogues to browse, or both. Links can hold your keys, so they're encrypted before they're saved to your account.</p>
    <div class="field"><label for="aurl">Add-on link</label><input id="aurl" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="https://…/manifest.json"></div>
    <button class="btn primary block" id="ago">Add</button><div class="msg" id="amsg"></div>`);
  setTimeout(() => $('aurl') && $('aurl').focus(), 250);
  $('ago').onclick = async () => {
    let link = $('aurl').value.trim().replace(/^stremio:\/\//i, 'https://');
    if (!/^https?:\/\//i.test(link)) { msg($('amsg'), 'err', 'That doesn\'t look like a link. It starts with https:// or stremio://'); return; }
    // Accept the install link, or a configure page link of the same add-on.
    const base = link.split('#')[0].replace(/\/manifest\.json.*$/i, '').replace(/\/configure\/?$/i, '').replace(/\/+$/, '');
    $('ago').disabled = true;
    msg($('amsg'), 'work', 'Checking the add-on…');
    try {
      const m = await fetch(base + '/manifest.json').then(async (r) => {
        const text = await r.text();
        let j = null;
        try { j = JSON.parse(text); } catch (e) {}
        if (!j || typeof j !== 'object' || !j.id) throw new Error("That's a web page, not an add-on link. On the add-on's page, use its install or copy link: the one that ends in manifest.json (or starts with stremio://).");
        return j;
      });
      const res = resourceNames(m);
      const hasStreams = res.includes('stream'), hasCatalogs = res.includes('catalog') && (m.catalogs || []).length > 0;
      if (!hasStreams && !hasCatalogs) throw new Error("That add-on doesn't give sources or catalogues.");
      if (!(await idbGet('vault:' + session.user.id))) { closeSheet(); unlockView(); return; }
      if (userAddons.some((a) => a.base === base)) throw new Error("That add-on's already added.");
      const adult = looksAdult(m);
      // Adult catalogues start on just this profile; anything else on every grown-up profile.
      await saveAddons([...userAddons, { name: m.name || 'Add-on', base, host: new URL(base).host, hasStreams, hasCatalogs, adult, catalogsFor: adult ? (profile.kids ? [] : [profile.id]) : 'all' }]);
      closeSheet();
      toast(`${m.name || 'Add-on'} added` + (hasCatalogs ? (adult ? ': private. Hold the Axon logo to show it' : ': its catalogues are on Home') : ': Axon gets sources from it now'));
      if (done) done();
    } catch (e) {
      msg($('amsg'), 'err', /Failed to fetch|NetworkError|Load failed|expected pattern|^\d+$/.test(e.message) ? "Couldn't reach that add-on. Check it's the install link (ending in manifest.json) and that your VPN is on if you need it." : e.message);
      $('ago').disabled = false;
    }
  };
}

// ------------------------------------------------------------------ restoring a backup made by the TV app
// Settings, Backup on the TV makes a passphrase-locked file (restore.js reads it). What the web app can
// use is added to this account: add-ons, the TorBox key, profiles, Watchlist, Continue watching and
// watched. Nothing already here is removed. IPTV playlists, music and other debrid keys stay in the file.
const netFetch = (url) => (window.__TAURI__ && window.__TAURI__.http && window.__TAURI__.http.fetch ? window.__TAURI__.http.fetch(url) : fetch(url));

async function restoreSheet(done) {
  if (!window.AxonBackup) { toast("The restore code didn't load. Reload the page."); return; }
  // The add-ons and key are saved encrypted, which needs this device unlocked.
  if (!(await idbGet('vault:' + session.user.id))) { closeSheet(); unlockView(); return; }
  openSheet(`<h2 style="margin-top:0">Restore from an Axon backup</h2>
    <p class="dim small">Open a backup made on your TV (Settings, Backup). What's in it is added to this account; nothing here is deleted.</p>
    <div class="field"><label for="bkfile">Backup file</label><input id="bkfile" type="file"></div>
    <div class="field"><label for="bklink">Or a link to it</label><input id="bklink" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="Google Drive or Dropbox, shared with anyone who has the link"></div>
    <div class="field"><label for="bkpass">Passphrase</label><input id="bkpass" type="password" autocomplete="off"></div>
    <button class="btn primary block" id="bkopen">Open backup</button><div class="msg" id="bkmsg"></div>`);
  $('bkopen').onclick = async () => {
    const file = $('bkfile').files[0], link = $('bklink').value.trim(), pass = $('bkpass').value;
    if (!file && !link) { msg($('bkmsg'), 'err', 'Choose the backup file, or paste a link to it.'); return; }
    if (!pass) { msg($('bkmsg'), 'err', 'Type the passphrase you chose when you made the backup.'); return; }
    $('bkopen').disabled = true;
    try {
      msg($('bkmsg'), 'work', file ? 'Opening…' : 'Downloading…');
      const buf = file ? await file.arrayBuffer() : await AxonBackup.fetchBackup(link, netFetch);
      msg($('bkmsg'), 'work', 'Unlocking…');
      const json = await AxonBackup.openBackup(buf, pass);
      restoreChoose(AxonBackup.plan(json, { resourceNames, looksAdult }, CINEMETA), done);
    } catch (e) { msg($('bkmsg'), 'err', e.message || "That didn't open."); $('bkopen').disabled = false; }
  };
}

function restoreChoose(plan, done) {
  const n = (k, one, many) => `${k} ${k === 1 ? one : many}`;
  const watchedN = plan.progress.filter((x) => x.watched).length;
  const parts = [
    ['addons', plan.addons.length || plan.torbox || plan.tmdb || plan.mdblist, 'Add-ons and keys', [plan.addons.length ? n(plan.addons.length, 'add-on', 'add-ons') : '', plan.torbox ? 'TorBox key' : '', plan.tmdb ? 'TMDB key' : '', plan.mdblist ? 'MDBList key' : ''].filter(Boolean).join(', ')],
    ['profiles', plan.profiles.length, 'Profiles', n(plan.profiles.length, 'profile', 'profiles')],
    ['library', plan.library.length, 'Watchlist', n(plan.library.length, 'title', 'titles')],
    ['progress', plan.progress.length, 'Continue watching and watched', `${n(plan.progress.length - watchedN, 'in progress', 'in progress')}, ${watchedN} watched`],
  ].filter((p) => p[1]);
  const made = plan.made ? new Date(plan.made).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : '';
  if (!parts.length) { msg($('bkmsg'), 'err', 'That backup has nothing the web version uses (it keeps IPTV playlists and music on the TV).'); $('bkopen').disabled = false; return; }
  openSheet(`<h2 style="margin-top:0">${made ? 'Backup from ' + esc(made) : 'Backup opened'}</h2>
    <p class="dim small">Choose what to bring across. It's added to this account.</p>
    ${parts.map(([k, , name, what]) => `<label class="toggle"><input type="checkbox" data-want="${k}" checked><span>${name}<small>${esc(what)}</small></span></label>`).join('')}
    ${plan.addonsOff ? `<p class="faint small">${n(plan.addonsOff, 'add-on that was switched off on the TV is', 'add-ons that were switched off on the TV are')} left out.</p>` : ''}
    <button class="btn primary block" id="bkgo" style="margin-top:14px">Restore</button><div class="msg" id="bkmsg"></div>`);
  $('bkgo').onclick = async () => {
    const want = {}; $('sheetBody').querySelectorAll('[data-want]').forEach((b) => { want[b.dataset.want] = b.checked; });
    $('bkgo').disabled = true;
    try {
      const said = await restoreApply(plan, want, (t) => msg($('bkmsg'), 'work', t));
      closeSheet(); toast(said.length ? 'Restored: ' + said.join(', ') : 'Nothing new to add');
      library.rows = null; progress.rows = null;
      if (done) done(); else route();
    } catch (e) { msg($('bkmsg'), 'err', e.message || "That didn't finish. Try again."); $('bkgo').disabled = false; }
  };
}

async function restoreApply(plan, want, say) {
  const said = [];
  if (!profiles.length) await profilesStore.load();
  const upsert = (list) => rest('POST', 'sync_items?on_conflict=user_id,kind,key', list, 'resolution=merge-duplicates,return=minimal');
  const item = (kind, key, data) => ({ user_id: session.user.id, kind, key, device: 'web', deleted: false, data });

  // Which web profile each TV profile belongs to: the first is the main one; the others by name, or new.
  const target = new Map([[1, 'main']]);
  const sameName = (name) => profiles.find((p) => p.name.trim().toLowerCase() === name.trim().toLowerCase());
  if (want.profiles) {
    say('Profiles…');
    const first = profiles.find((p) => p.id === 'main');
    const mainP = plan.profiles.find((p) => p.androidId === 1) || plan.profiles[0];
    for (const p of plan.profiles) {
      const make = async () => {
        const d = { name: p.name, color: p.color % AVATARS.length, kids: p.kids, pin: null, order: p.order };
        if (p.pin) { const salt = b64(crypto.getRandomValues(new Uint8Array(8))); d.pin = { salt, hash: await pinHash(p.pin, salt), len: p.pin.length }; }
        return d;
      };
      if (p === mainP) {
        target.set(p.androidId, 'main');
        // The first profile is only renamed while it is still the one made from the email address.
        if (first && first.implicit) { await profilesStore.save({ id: 'main', ...(await make()), order: 0 }); first.implicit = false; said.push('profiles'); }
        continue;
      }
      const have = sameName(p.name);
      if (have) { target.set(p.androidId, have.id); continue; }
      if (first && first.implicit) { await profilesStore.save(first); }
      const id = 'r' + Date.now().toString(36) + p.androidId;
      await profilesStore.save({ id, ...(await make()) });
      target.set(p.androidId, id);
      await profilesStore.load();
    }
    await profilesStore.load();
    if (!said.includes('profiles') && plan.profiles.length) said.push('profiles');
  }
  const where = (androidId) => target.get(androidId) || (sameName(plan.profiles.find((p) => p.androidId === androidId)?.name || '') || {}).id || 'main';

  if (want.addons) {
    say('Add-ons and key…');
    const have = new Set(userAddons.map((a) => a.base));
    const fresh = plan.addons.filter((a) => !have.has(a.base)).map((a) => ({ name: a.name, base: a.base, host: a.host, hasStreams: a.hasStreams, hasCatalogs: a.hasCatalogs, adult: a.adult, catalogsFor: a.adult ? (profile && !profile.kids ? [profile.id] : []) : 'all' }));
    if (fresh.length) { await saveAddons([...userAddons, ...fresh]); said.push(fresh.length === 1 ? '1 add-on' : fresh.length + ' add-ons'); }
    if (plan.tmdb && plan.tmdb !== tmdbKey) { await saveExtraKeys(plan.tmdb, null); said.push('TMDB key'); }
    if (plan.mdblist && plan.mdblist !== mdbKey) { await saveExtraKeys(null, plan.mdblist); said.push('MDBList key'); }
    if (plan.torbox && plan.torbox !== tbKey) {
      const ok = await checkTorBox(plan.torbox);
      if (ok === false) throw new Error("TorBox didn't accept the key in this backup. Link TorBox again from Settings. Nothing else was restored.");
      await saveTorBox(plan.torbox); said.push('TorBox key');
    }
  }

  if (want.library && plan.library.length) {
    say('Watchlist…');
    const list = plan.library.map((l) => ({ ...item('library', keyFor(where(l.androidId), l.metaId), { type: l.type, name: l.name, poster: l.poster, background: '', aid: null }) }));
    for (let i = 0; i < list.length; i += 150) await upsert(list.slice(i, i + 150));
    said.push(list.length + ' in Watchlist');
  }

  if (want.progress && plan.progress.length) {
    const body = (x) => item('progress', keyFor(where(x.androidId), x.id), { type: x.type, metaId: x.metaId, aid: null, name: x.name, poster: x.poster, background: x.background, season: x.season, episode: x.episode, videoId: null, epName: x.epName, pos: x.pos, dur: x.dur, release: '', watched: x.watched });
    // Watched titles in bulk; the ones part-way through one by one (oldest first), so Continue watching keeps its order.
    const unfinished = plan.progress.filter((x) => !x.watched).slice(-30);
    const bulk = plan.progress.filter((x) => !unfinished.includes(x)).map(body);
    for (let i = 0; i < bulk.length; i += 150) { say(`Watched… ${Math.min(i + 150, bulk.length)} of ${bulk.length}`); await upsert(bulk.slice(i, i + 150)); }
    for (let i = 0; i < unfinished.length; i++) { say(`Continue watching… ${i + 1} of ${unfinished.length}`); await upsert([body(unfinished[i])]); }
    said.push(plan.progress.length + ' watched or in progress');
  }
  return said;
}

// ------------------------------------------------------------------ title pages
async function titleView(type, id) {
  setTab(null);
  view.innerHTML = `<div class="dhero sk"></div><div class="page"><div class="sk-line" style="width:60%;height:22px;margin:16px 0"></div></div>`;
  const m = await meta(type, id);
  if (!m) { view.innerHTML = '<p class="dim" style="margin-top:30vh;text-align:center">Couldn\'t load this title.</p>'; return; }
  m.type = type;
  return drawTitle(m, type, id);
}

/** With a TMDB and/or MDBList key: scores, certificate, tagline, cast and crew with photos, and reviews. */
async function drawExtras(m, type) {
  if (!(AxonTmdb.enabled || AxonTmdb.mdbEnabled) || !/^tt\d+$/.test(m.id || '')) return;
  const [d, sc] = await Promise.all([AxonTmdb.enabled ? AxonTmdb.details(m.id, type).catch(() => null) : null, AxonTmdb.mdbEnabled ? AxonTmdb.scores(m.id, type).catch(() => []) : []]);
  const box = $('scores'); if (!box || !document.body.contains(box)) return;
  const chips = [];
  if (d && d.certification) chips.push(`<span class="cert">${esc(d.certification)}</span>`);
  if (d && d.voteAverage && d.voteCount > 20) chips.push(`<span class="score"><b>${d.voteAverage.toFixed(1)}</b> TMDB</span>`);
  for (const x of sc) chips.push(`<span class="score${x.good === false ? ' bad' : ''}"><b>${esc(x.value)}</b> ${esc(x.name)}</span>`);
  if (d && d.network) chips.push(`<span class="faint small">${type === 'series' ? 'On' : 'From'} ${esc(d.network)}</span>`);
  box.innerHTML = chips.join('');
  if (!d) return;
  if (d.tagline) { const desc = $('desc'); if (desc) desc.insertAdjacentHTML('beforebegin', `<p class="tagline">${esc(d.tagline)}</p>`); }
  const person = (p) => `<button class="person" data-c="${esc(p.name)}"><span class="av">${p.photo ? `<img src="${esc(p.photo)}" alt="" loading="lazy" onerror="this.remove()">` : esc((p.name || '?')[0])}</span><b>${esc(p.name)}</b><small>${esc(p.role)}</small></button>`;
  const cb = $('castBox');
  if (cb && (d.cast.length || d.crew.length)) {
    cb.innerHTML = `${d.crew.length ? `<h2>Behind the camera</h2><div class="prow">${d.crew.map(person).join('')}</div>` : ''}${d.cast.length ? `<h2>Cast</h2><div class="prow">${d.cast.map(person).join('')}</div>` : ''}`;
    cb.querySelectorAll('[data-c]').forEach((b) => b.onclick = () => go('#/search/' + encodeURIComponent(b.dataset.c)));
  }
  const rb = $('reviewBox');
  if (rb && d.reviews.length) {
    rb.innerHTML = `<h2>Reviews</h2>${d.reviews.slice(0, 4).map((r) => `<div class="review"><div class="faint small"><b>${esc(r.author)}</b>${r.rating != null ? ` · ${esc(String(r.rating))}/10` : ''}</div><p class="clamp">${esc(r.text)}</p></div>`).join('')}`;
    rb.querySelectorAll('.review p').forEach((p) => p.onclick = () => p.classList.toggle('clamp'));
  }
}

/** A title from one of your add-ons: its own details where it has them, else what its catalogue said. */
async function itemView(aid, type, id) {
  setTab(null);
  const a = addonById(aid);
  if (a && catalogsAllowed(a) && a.adult && !adultUnlocked()) {
    view.innerHTML = `<div class="page" style="text-align:center;margin-top:28vh"><h1>Not available</h1><p class="dim">This isn't available right now.</p><a class="btn" href="#/">Back home</a></div>`;
    return;
  }
  if (!a || !catalogsShownTo(a)) { view.innerHTML = `<div class="page" style="text-align:center;margin-top:28vh"><h1>Not available</h1><p class="dim">This add-on isn't shown on this profile.</p><a class="btn" href="#/">Back home</a></div>`; return; }
  view.innerHTML = `<div class="dhero sk"></div>`;
  let m = addonMetaCache.get(aid + '|' + id) || null;
  const man = await manifestOf(a);
  const hasMeta = man && (man.resources || []).some((r) => (typeof r === 'string' ? r === 'meta' : r.name === 'meta' && (!r.types || r.types.includes(type))));
  if (hasMeta) { try { const d = await getJson(`${a.base}/meta/${type}/${encodeURIComponent(id)}.json`); if (d && d.meta) m = { ...m, ...d.meta }; } catch (e) {} }
  if (!m) { view.innerHTML = '<p class="dim" style="margin-top:30vh;text-align:center">Couldn\'t load this title.</p>'; return; }
  m = { ...m, id, type, aid, background: m.background || m.poster };
  // Some add-ons put the links in the details themselves.
  const vids = m.videos || [];
  for (const v of vids) if (v.streams && v.streams.length) inlineStreams.set(type !== 'series' && vids.length === 1 ? id : v.id, v.streams.map((x) => [x, a.name]));
  if (m.streams && m.streams.length) inlineStreams.set(id, m.streams.map((x) => [x, a.name]));
  return drawTitle(m, type, id);
}

async function drawTitle(m, type, id) {
  if (!kidsOk(m)) {
    view.innerHTML = `<div class="page" style="text-align:center;margin-top:28vh"><h1>Not in Kids</h1><p class="dim">This one isn't for the Kids profile.</p><a class="btn" href="#/">Back home</a></div>`;
    return;
  }
  await Promise.all([progress.load(), library.load()]);
  const year = (m.releaseInfo || m.year || '').toString();
  const trailer = (m.trailerStreams && m.trailerStreams[0] && m.trailerStreams[0].ytId) || (m.trailers && m.trailers[0] && m.trailers[0].source) || null;
  const cast = (m.cast || []).slice(0, 12);
  const director = (m.director || []).slice(0, 2);
  view.innerHTML = `
    <div class="dhero">${pic(m.aid ? m.background : art.bg(m), 'bg')}<div class="shade"></div>
      <div class="dinfo">${m.aid ? (m.logo ? logoHtml(m) : `<div class="logo none"><span class="logotext">${esc(m.name)}</span></div>`) : logoHtml(m)}
        <div class="meta">${[year, m.runtime, (m.genres || []).slice(0, 3).join(' · '), m.imdbRating ? '★ ' + m.imdbRating : ''].filter(Boolean).map((x) => `<span>${esc(x)}</span>`).join('')}</div></div></div>
    <div class="page">
      <div class="dact"><button class="btn primary big" id="play">${icon.play} Play</button>
        <button class="iconbtn lg" id="dl" aria-label="Download">${icon.download}</button>
        <button class="iconbtn lg" id="add" aria-label="Watchlist">${library.has(m.id) ? icon.check : icon.plus}</button>
        ${type === 'series' ? '' : `<button class="iconbtn lg" id="seen" aria-label="Mark as watched">${icon.eye}</button>`}</div>
      <div id="resumeNote" class="faint small"></div><button class="linkbtn" id="fromStart" hidden>Watch from the start</button>
      <div data-fetches="${esc(m.id)}"></div>
      ${showAllSources() ? '<div id="srcs"></div>' : ''}
      <div class="scores" id="scores"></div>
      <p class="desc clamp" id="desc">${esc(m.description || '')}</p>
      ${director.length || cast.length ? `<div class="people">${director.length ? `<div><span class="faint">Director</span> ${esc(director.join(', '))}</div>` : ''}${cast.length ? `<div><span class="faint">Starring</span> ${esc(cast.slice(0, 5).join(', '))}</div>` : ''}</div>` : ''}
      ${type === 'series' ? `<div class="h2row"><h2>Episodes</h2><button class="moreb" id="seasonMore" aria-label="Season options">${icon.more}</button></div><div class="chips" id="seasons"></div><div id="eps"></div>` : ''}
      ${trailer ? `<h2>Trailer</h2><div class="trailer" id="trailer" data-yt="${esc(trailer)}"><img src="https://i.ytimg.com/vi/${esc(trailer)}/hqdefault.jpg" alt="" loading="lazy"><span class="playmark big">${icon.play}</span></div>` : ''}
      <div id="castBox">${cast.length ? `<h2>Cast</h2><div class="chips">${cast.map((c) => `<button data-c="${esc(c)}">${esc(c)}</button>`).join('')}</div>` : ''}</div>
      <div id="reviewBox"></div>
      <div id="more"></div>
    </div>`;
  $('desc').onclick = () => $('desc').classList.toggle('clamp');
  drawFetches();
  $('add').onclick = async () => { const on = await library.toggle(m); $('add').innerHTML = on ? icon.check : icon.plus; };
  const t = $('trailer');
  if (t) t.onclick = () => { t.innerHTML = `<iframe src="https://www.youtube-nocookie.com/embed/${encodeURIComponent(t.dataset.yt)}?autoplay=1&playsinline=1&rel=0" allow="autoplay; encrypted-media; picture-in-picture; fullscreen" allowfullscreen title="Trailer"></iframe>`; };
  view.querySelectorAll('[data-c]').forEach((b) => b.onclick = () => go('#/search/' + encodeURIComponent(b.dataset.c)));
  drawExtras(m, type);
  const g = (m.genres || [])[0];
  if (g && !m.aid) $('more').outerHTML = rowSection('More like this', () => catalog(type, 'top', `genre=${encodeURIComponent(g)}`), { skip: m.id, see: seeLink('c', type, 'top', `genre=${encodeURIComponent(g)}`, `More ${g}`) });

  if (type !== 'series') {
    const item = movieItem(m);
    const paintFilm = () => {
      const p = progress.get(id), resume = p && !p.watched && p.pos > 30;
      $('play').innerHTML = `${icon.play} ${resume ? 'Resume' : 'Play'}`;
      $('resumeNote').textContent = resume ? `Stopped at ${clock(p.pos)} · ${minsLeft(p.dur - p.pos)}` : p && p.watched ? 'Watched' : '';
      $('fromStart').hidden = !resume;
      const seen = $('seen'); if (seen) { const done = !!(p && p.watched); seen.classList.toggle('on', done); seen.setAttribute('aria-label', done ? 'Mark as unwatched' : 'Mark as watched'); seen.title = done ? 'Watched: tap to undo' : 'Mark as watched'; }
    };
    paintFilm();
    $('play').onclick = () => startPlay(item);
    $('fromStart').onclick = () => startPlay({ ...item, fromStart: true });
    const seen = $('seen');
    if (seen) seen.onclick = async () => { const on = !(progress.get(id) || {}).watched; await progress.mark([item], on, runtimeSecs(m.runtime)); paintFilm(); toast(on ? 'Marked as watched' : 'Marked as unwatched'); };
    $('dl').onclick = () => downloads(item);
    if (showAllSources()) sourcesList(item);
    return;
  }
  const eps = (m.videos || []).filter((v) => v.season != null && v.episode != null);
  const seasons = [...new Set(eps.map((v) => v.season))].sort((a, b) => (a || 99) - (b || 99));
  let u = upNextFor(m);
  const eid = (v) => episodeItem(m, v).id;
  const stateOf = (v) => progress.get(eid(v));
  // Spoiler shield: the picture and story of an episode you haven't started stay hidden until you ask.
  const revealed = new Set();
  const shielded = (v) => { if (pref('spoiler') !== true || revealed.has(eid(v))) return false; const p = stateOf(v); return !p || (!p.watched && p.pos < 60); };
  // The episode the Play button and the sources list are about (the one up next, or the one you picked).
  let sel = u ? u.v : null;
  const showSel = (v, scroll) => {
    sel = v;
    const p = stateOf(v);
    const resume = p && !p.watched && p.pos > 30 ? p.pos : 0;
    const isNext = u && v === u.v;
    $('play').innerHTML = `${icon.play} ${resume ? 'Resume' : isNext && u.started ? 'Next' : 'Play'} ${epCode(v.season, v.episode)}`;
    $('resumeNote').textContent = (v.name || v.title || '') + (resume ? ` · stopped at ${clock(resume)}` : '');
    $('fromStart').hidden = !resume;
    $('fromStart').onclick = () => startPlay({ ...episodeItem(m, v), fromStart: true });
    $('play').onclick = () => startPlay(episodeItem(m, v));
    $('dl').onclick = () => downloads(episodeItem(m, v));
    if (showAllSources()) sourcesList(episodeItem(m, v));
    if (scroll) { window.scrollTo({ top: 0, behavior: 'smooth' }); drawSeason(); }
  };
  if (u) showSel(u.v, false); else { $('play').disabled = true; $('dl').disabled = true; }
  let pick = (u && u.v.season) ?? seasons.find((s) => s > 0) ?? seasons[0];
  /** After watched marks change: what is up next now, and the list again. */
  const refresh = (say) => { u = upNextFor(m); if (u) showSel(u.v, false); drawSeason(); if (say) toast(say); };
  const markEps = async (list, on, say) => { closeSheet(); await progress.mark(list.map((v) => episodeItem(m, v)), on); refresh(say); };
  const before = (v) => eps.filter((e) => e.season > 0 && (e.season < v.season || (e.season === v.season && e.episode < v.episode)));
  const episodeMenu = (v) => {
    const item = episodeItem(m, v), p = stateOf(v), done = !!(p && p.watched), resume = p && !p.watched && p.pos > 30;
    openSheet(`<h2 style="margin-top:0">${esc(epCode(v.season, v.episode))} · ${esc(v.name || v.title || 'Episode ' + v.episode)}</h2><div class="menu">
      <button class="btn primary block" data-a="play">${icon.play} ${resume ? 'Resume' : 'Play'}</button>
      ${resume ? '<button class="btn block" data-a="start">Watch from the start</button>' : ''}
      <button class="btn block" data-a="src">Sources</button>
      <button class="btn block" data-a="dl">Download</button>
      <button class="btn block" data-a="seen">${done ? 'Mark as unwatched' : 'Mark as watched'}</button>
      ${before(v).length ? '<button class="btn block" data-a="prev">Mark all previous as watched</button>' : ''}</div>`);
    const act = {
      play: () => { closeSheet(); startPlay(item); },
      start: () => { closeSheet(); startPlay({ ...item, fromStart: true }); },
      src: () => { closeSheet(); sourcesSheet(item); },
      dl: () => { closeSheet(); downloads(item); },
      seen: () => markEps([v], !done, done ? 'Marked as unwatched' : 'Marked as watched'),
      prev: () => markEps(before(v), true, 'Marked all previous as watched'),
    };
    $('sheetBody').querySelectorAll('[data-a]').forEach((b) => b.onclick = act[b.dataset.a]);
  };
  const seasonMenu = () => {
    const list = eps.filter((v) => v.season === pick && (!v.released || new Date(v.released).getTime() <= Date.now()));
    const all = list.length && list.every((v) => (stateOf(v) || {}).watched);
    openSheet(`<h2 style="margin-top:0">${pick === 0 ? 'Specials' : 'Season ' + pick}</h2><div class="menu">
      <button class="btn block" data-a="on"${all ? ' disabled' : ''}>Mark season as watched</button>
      <button class="btn block" data-a="off">Mark season as unwatched</button>
      <button class="btn block" data-a="shield">${pref('spoiler') === true ? 'Spoiler shield: on' : 'Spoiler shield: off'}</button></div>`);
    const act = {
      on: () => markEps(list, true, 'Season marked as watched'),
      off: () => markEps(eps.filter((v) => v.season === pick), false, 'Season marked as unwatched'),
      shield: () => { setPref('spoiler', pref('spoiler') !== true); closeSheet(); refresh(pref('spoiler') === true ? 'Spoiler shield on' : 'Spoiler shield off'); },
    };
    $('sheetBody').querySelectorAll('[data-a]').forEach((b) => b.onclick = act[b.dataset.a]);
  };
  function drawSeason() {
    $('seasons').innerHTML = seasons.map((s) => `<button data-s="${s}" aria-pressed="${s === pick}">${s === 0 ? 'Specials' : 'Season ' + s}</button>`).join('');
    $('seasons').querySelectorAll('button[data-s]').forEach((b) => b.onclick = () => { pick = Number(b.dataset.s); drawSeason(); });
    $('seasonMore').onclick = seasonMenu;
    const list = eps.filter((v) => v.season === pick).sort((a, b) => a.episode - b.episode);
    const now = Date.now();
    $('eps').innerHTML = list.map((v) => {
      const aired = !v.released || new Date(v.released).getTime() <= now;
      const p = stateOf(v), hide = shielded(v);
      const bar = p ? `<div class="bar"><i style="width:${p.watched ? 100 : Math.min(100, Math.round((p.pos / (p.dur || 1)) * 100))}%"></i></div>` : '';
      const about = v.overview || v.description || '';
      const flag = sel === v ? (u && u.v === v ? (u.started ? (p && !p.watched && p.pos > 30 ? 'Resume' : 'Up next') : 'Start here') : 'Selected') : '';
      return `<div class="ep${aired ? ' tap' : ''}${sel === v ? ' cur' : ''}${sel && sel === v && showAllSources() ? ' sel' : ''}" data-e="${v.episode}">
        <div class="eprow"><div class="thumb${hide ? ' hidden' : ''}">${pic(v.thumbnail)}${bar}${aired ? `<span class="playmark">${icon.play}</span>` : ''}</div>
        <div class="info"><div class="name">${v.episode}. ${esc(v.name || v.title || 'Episode ' + v.episode)}${p && p.watched ? ' <span class="badge ready">✓</span>' : ''}${flag ? ` <span class="badge cur">${flag}</span>` : ''}</div>
          <div class="when">${v.released ? new Date(v.released).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : ''}${aired ? '' : ' · not out yet'}${p && !p.watched && p.pos > 30 ? ' · stopped at ' + clock(p.pos) : ''}</div></div>
        ${aired ? `<button class="iconbtn esrc" aria-label="Sources for episode ${v.episode}" title="Sources">${icon.list}</button><button class="iconbtn emore" aria-label="More for episode ${v.episode}" title="More">${icon.more}</button>` : ''}</div>
        ${about ? (hide ? `<button class="linkbtn reveal">Show story</button>` : `<p class="epdesc">${esc(about)}</p>`) : ''}
      </div>`;
    }).join('') || '<p class="faint">No episodes listed.</p>';
    const byNum = (n) => list.find((v) => v.episode === n);
    $('eps').querySelectorAll('.ep.tap').forEach((row) => row.onclick = (ev) => {
      const v = byNum(Number(row.dataset.e));
      if (ev.target.closest('.reveal')) { ev.stopPropagation(); revealed.add(eid(v)); drawSeason(); }
      else if (ev.target.closest('.emore')) episodeMenu(v);
      else if (ev.target.closest('.esrc')) sourcesSheet(episodeItem(m, v));
      // With the sources list on the page, tapping an episode shows that episode's sources (and Play follows it).
      else if (showAllSources() && $('srcs')) showSel(v, true);
      else startPlay(episodeItem(m, v));
    });
  }
  if (seasons.length) drawSeason(); else $('eps').innerHTML = '<p class="faint">No episodes listed.</p>';
}

// ------------------------------------------------------------------ every ready source, on the title page
// ---- how sources are chosen (the TV's way: sources.js), and the settings that steer it
const PREFS = { autoplay: true, picture: 'auto', maxq: 0, same: true, trusted: true, spoiler: false,
  skipIntro: 'button', skipRecap: 'button', nextep: true, suggest: true,
  cleanPosters: true, posterUrl: true,
  subs: true, subLang: 'en', audioLang: 'en', subSize: 1, subColor: 'white', subStyle: 'outline', subFont: 'sans', subPos: 'bottom' };
function pref(name) {
  try { const v = localStorage.getItem(`axon.pref.${profile && profile.id}.${name}`); if (v != null) return JSON.parse(v); } catch (e) {}
  return PREFS[name];
}
function setPref(name, v) {
  try { localStorage.setItem(`axon.pref.${profile.id}.${name}`, JSON.stringify(v)); } catch (e) {}
  setting.set(name, v);
}
// Which versions did well on this device (kept here only, never sent anywhere).
let srcStats = null;
function getStats() {
  if (!srcStats) { try { srcStats = JSON.parse(localStorage.getItem('axon.srcstats') || '{}'); } catch (e) { srcStats = {}; } }
  return srcStats;
}
function noteSource(s, what, ms) {
  srcStats = AxonSources.record(getStats(), s, what, ms);
  try { localStorage.setItem('axon.srcstats', JSON.stringify(srcStats)); } catch (e) {}
}
function resetStats() { srcStats = {}; try { localStorage.removeItem('axon.srcstats'); } catch (e) {} }
// What played last for a title, so the next episode starts with the same kind of source.
const lastKey = (metaId) => `axon.last.${profile && profile.id}.${metaId}`;
function lastSource(metaId) { try { return JSON.parse(localStorage.getItem(lastKey(metaId)) || 'null'); } catch (e) { return null; } }
function setLastSource(item, s) {
  try { localStorage.setItem(lastKey(item.metaId), JSON.stringify({ key: s.hash, addon: s.source, res: s.res, binge: s.binge, videoId: item.id })); } catch (e) {}
}
// The release group tiers (TRaSH Guides), read once; sorting works without them until they arrive.
fetch('release_groups.json?v=29').then((r) => r.json()).then((j) => AxonSources.loadGroups(j)).catch(() => {});
/** Whether this screen shows HDR (a MacBook's built-in display does). */
const screenCaps = () => { let hdr = false; try { hdr = matchMedia('(dynamic-range: high)').matches; } catch (e) {} return { hdr, dv: false }; };
/** 2 plays, 1 might, 0 won't: the browser is picky; Lenna and the Mac player play everything. */
const enginePlay = (s) => { const c = playerChoice(); return c === 'lenna' || c === 'mpv' ? 2 : playable(s); };
const rankOpts = () => ({ picture: pref('picture'), maxQuality: Number(pref('maxq')) || 0, trusted: pref('trusted') !== false, stats: getStats(), screen: screenCaps(), canPlay: enginePlay });
/** Every source for [item] in the TV's order: { ready, later, all }. */
async function rankedFor(item) { return AxonSources.rank(await fetchStreams(item), rankOpts()); }
/** The tap on Play, an episode or a title card: the best source at once, or the list to choose from. */
function startPlay(item) {
  if (pref('autoplay') !== false) return playAny(item);
  const inline = $('srcs');
  if (inline && inline.dataset.for === item.id) { inline.scrollIntoView({ behavior: 'smooth', block: 'center' }); return; }
  sourcesSheet(item);
}

function showAllSources() { try { return localStorage.getItem('axon.allsrc.' + (profile && profile.id)) === '1'; } catch (e) { return false; } }
function setShowAllSources(on) {
  try { localStorage.setItem('axon.allsrc.' + profile.id, on ? '1' : '0'); } catch (e) {}
  setting.set('allSources', on);
}
const qLabel = (r) => r === 2160 ? '4K' : r ? r + 'p' : 'SD';
const codecLabel = (s) => [s.video === 'hevc' ? 'HEVC' : s.video === 'h264' ? 'H.264' : s.video === 'av1' ? 'AV1' : '', /\bdv\b|dolby.?vision/i.test(s.release) ? 'DV' : /hdr/i.test(s.release) ? 'HDR' : '',
  ({ truehd: 'TrueHD', dts: 'DTS', eac3: 'DD+', ac3: 'DD', aac: 'AAC', flac: 'FLAC', opus: 'Opus', mp3: 'MP3' })[s.audio] || ''].filter(Boolean).join(' · ');
/** The small labels under a source: who made it, how it has done here, and whether it plays here. */
function srcTags(x) {
  const t = [], g = AxonSources.groupLabel(x), n = AxonSources.statNote(getStats(), x);
  if (g) t.push([g, g === 'Low quality release' ? 'bad' : 'good']);
  if (n) t.push([n, n === 'Reliable' ? 'good' : 'bad']);
  if (x.remux) t.push(['Remux', '']);
  if (x.cached && enginePlay(x) === 0) t.push(["Won't play in this browser", 'bad']);
  return t.length ? `<div class="tags">${t.map(([a, c]) => `<span class="tag ${c}">${a}</span>`).join('')}</div>` : '';
}
/** One row of a list of sources. [o]: playing (on now), failed (didn't play), recs (what TorBox has). */
function srcRow(x, i, o = {}) {
  return `<div class="src${o.playing ? ' on' : ''}${o.failed ? ' failed' : ''}" data-i="${i}">
    <span class="q q${x.res || 0}">${qLabel(x.res)}</span>
    <div class="sinfo"><div class="l1">${!x.cached ? `<span class="ico wait">${icon.wait}</span>` : x.readyKnown ? `<span class="ico ready">${icon.bolt}</span>` : ''}${x.gb ? `<b>${fmtSize(x.gb)}</b>` : ''}${codecLabel(x) ? `<span>${esc(codecLabel(x))}</span>` : ''}${o.playing ? '<span class="nowp">Playing</span>' : ''}${o.failed ? '<span class="nowp bad">Didn\'t play</span>' : ''}</div>
      <div class="rel">${x.source ? `<b>${esc(x.source)}</b> · ` : ''}${esc(x.release)}</div>${srcTags(x)}</div>
    ${o.noDl ? '' : x.cached ? `<button class="iconbtn sdl" aria-label="Download this one">${icon.download}</button>` : (o.recs && o.recs.has(x.torrent.hash)) ? '<span class="pill">In TorBox ↑</span>' : `<button class="pill go sfetch">Fetch${x.seeds ? ` · ${x.seeds} 👤` : ''}</button>`}</div>`;
}

/** Every source for [item], best first, in [boxId] (under the Play button, or in the sources sheet). */
async function sourcesList(item, boxId = 'srcs', o = {}) {
  const box = $(boxId); if (!box) return;
  box.dataset.for = item.id;
  const head = (extra = '') => o.noHead ? '' : `<h2>Sources${item.episodeFile ? ' · ' + esc(epCode(item.season, item.episode)) : ''} ${extra}</h2>`;
  box.innerHTML = `${head()}<div class="srclist">${Array.from({ length: 4 }, () => '<div class="src sk" style="height:58px"></div>').join('')}</div>`;
  let rk;
  try { rk = await rankedFor(item); }
  catch (e) { if ($(boxId)) $(boxId).innerHTML = `${head()}<p class="faint small">${esc(e && e.friendly ? e.message : "Couldn't get sources right now.")}</p>`; return; }
  if (box.dataset.for !== item.id) return;   // another episode was picked while this loaded
  const recs = await fetches.load();
  const { ready, later, all: list } = rk;
  const el = $(boxId); if (!el) return;
  if (!list.length) { el.innerHTML = `${head()}<p class="faint small">Nothing ready right now. ${pref('maxq') || pref('picture') !== 'auto' ? 'Your quality or picture settings (Settings, Playback) may be hiding some.' : ''}</p>`; return; }
  const LIMIT = o.limit || 15;
  const draw = (n) => {
    el.innerHTML = `${head(`<span class="faint small">${ready.length} ready${later.length ? ` · ${later.length} to fetch` : ''}</span>`)}
      <div class="srclist">${list.slice(0, n).map((x, i) => srcRow(x, i, { recs })).join('')}</div>
      ${list.length > n ? `<button class="btn block" id="srcMore" style="margin-top:8px">Show all ${list.length}</button>` : ''}`;
    el.querySelectorAll('.src').forEach((row) => row.onclick = (ev) => {
      const x = list[Number(row.dataset.i)];
      if (!x.cached) { if (!recs.has(x.torrent.hash)) startFetch(item, x).then(() => sourcesList(item, boxId, o)); return; }
      if (ev.target.closest('.sdl')) return downloadOne(item, x);
      playChosen(item, x);
    });
    const more = el.querySelector('#srcMore'); if (more) more.onclick = () => draw(list.length);
  };
  draw(LIMIT);
}
/** The full ranked list for one film or episode in a sheet, with a button for the best one. */
async function sourcesSheet(item) {
  if (!hasSources()) return needTorBox();
  openSheet(`<h2 style="margin-top:0">${esc(item.label)}</h2>${item.epName ? `<div class="dim small" style="margin:-6px 0 10px">${esc(item.epName)}</div>` : ''}
    <button class="btn primary block" id="shBest" style="margin-bottom:14px">${icon.play} Play the best one</button><div id="shSrcs"></div>`);
  $('shBest').onclick = () => playAny(item);
  await sourcesList(item, 'shSrcs', { noHead: false, limit: 40 });
}
async function playChosen(item, x) {
  if (playerChoice() === 'lenna') {
    await progress.load();
    const saved = progress.get(item.id);
    return launchLenna(item, x, saved && !saved.watched && saved.pos > 30 ? saved.pos : 0);
  }
  play(item, x);
}
async function downloadOne(item, x) {
  if (x.url) { const a = document.createElement('a'); a.href = x.url; a.target = '_blank'; a.rel = 'noopener noreferrer'; document.body.append(a); a.click(); a.remove(); toast('Download starting…'); return; }
  const w = window.open('', '_blank');
  toast('Getting the link from TorBox…');
  try { await urlOf(x, item); if (w) w.location.href = x.url; else location.href = x.url; }
  catch (e) { if (w) w.close(); if (e.notReady) return offerFetch(item, x); toast(e.friendly ? e.message : "Couldn't open that one. Try another."); }
}

// ------------------------------------------------------------------ icons
const svg = (d, w = 20) => `<svg width="${w}" height="${w}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;
const icon = {
  play: '<svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M7 4.5v15a1 1 0 0 0 1.5.86l12.5-7.5a1 1 0 0 0 0-1.72L8.5 3.64A1 1 0 0 0 7 4.5z"/></svg>',
  plus: svg('<path d="M12 5v14M5 12h14"/>'),
  check: svg('<path d="M5 12.5l4.5 4.5L19 7.5"/>'),
  download: svg('<path d="M12 4v11M7 11l5 5 5-5M5 20h14"/>'),
  search: svg('<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>', 18),
  edit: svg('<path d="M4 20h4L19 9l-4-4L4 16z"/>', 18),
  bolt: '<svg width="14" height="14" viewBox="0 0 24 24" fill="currentColor" aria-label="Ready"><path d="M13 2 4 14h7l-1 8 9-12h-7z"/></svg>',
  wait: svg('<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>', 14),
  list: svg('<path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01"/>', 18),
  phone: svg('<rect x="7" y="3" width="10" height="18" rx="2"/><path d="M11 18h2"/>', 13),
  more: '<svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><circle cx="5" cy="12" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="19" cy="12" r="1.8"/></svg>',
  eye: svg('<path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>', 20),
  back: svg('<path d="M15 5l-7 7 7 7"/>', 22),
  pause: '<svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="6" y="4.5" width="4" height="15" rx="1"/><rect x="14" y="4.5" width="4" height="15" rx="1"/></svg>',
  fwd: svg('<path d="M20 5v5h-5"/><path d="M20 10a8 8 0 1 0 1 5"/>', 22),
  rew: svg('<path d="M4 5v5h5"/><path d="M4 10a8 8 0 1 1-1 5"/>', 22),
  subs: svg('<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 12h3M13 12h4M7 15.5h6M16 15.5h1"/>', 22),
  audio: svg('<path d="M4 10v4h4l5 4V6L8 10H4z"/><path d="M16.5 8.5a5 5 0 0 1 0 7"/>', 22),
  info: svg('<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5h.01"/>', 22),
  full: svg('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>', 22),
  next: svg('<path d="M6 5l9 7-9 7zM19 5v14"/>', 22),
  x: svg('<path d="M6 6l12 12M18 6L6 18"/>', 20),
};

// ------------------------------------------------------------------ sources (TorBox via Torrentio)
/** One source, from what add-ons put in its name and description (Torrentio, Debridio, Comet and the like). */
function parseStream(s, source = '') {
  const name = s.name || '', title = s.title || s.description || '';
  const hints = s.behaviorHints || {};
  const filename = hints.filename || '';
  const tag = (name.split('\n').slice(1).join(' ') || name).toLowerCase();
  const lines = title.split('\n').map((l) => l.trim()).filter(Boolean);
  const stats = /👤|💾|⚙️|📦|🔗|💿|⏱|seeders|size:/i;
  const text = [filename, ...lines.filter((l) => !stats.test(l))].join(' ');
  const all = (name + ' ' + title + ' ' + filename).toLowerCase();
  const low = (tag + ' ' + text).toLowerCase();
  let res = 0;
  if (/2160|4k|uhd/.test(tag)) res = 2160; else if (/1080/.test(tag)) res = 1080; else if (/720/.test(tag)) res = 720; else if (/480|576|360|\bsd\b/.test(tag)) res = 480;
  if (!res) { if (/2160p|\b4k\b|\buhd\b/.test(all)) res = 2160; else if (/1080p|\b1080\b/.test(all)) res = 1080; else if (/720p|\b720\b/.test(all)) res = 720; else if (/480p|576p/.test(all)) res = 480; }
  let gb = 0;
  if (typeof hints.videoSize === 'number' && hints.videoSize > 0) gb = hints.videoSize / 1073741824;
  else {
    const sz = (title + ' ' + name).match(/(?:💾\s*)?(\d+(?:[.,]\d+)?)\s?(TB|TiB|GB|GiB|MB|MiB)\b/i);
    if (sz) gb = parseFloat(sz[1].replace(',', '.')) * ({ t: 1024, g: 1, m: 1 / 1024 })[sz[2][0].toLowerCase()];
  }
  const seeds = parseInt((title.match(/👤\s*(\d+)/) || [])[1] || '0', 10);
  const release = filename || lines.find((l) => !stats.test(l)) || name.replace(/\n/g, ' ');
  const junk = /\b(cam|hdcam|camrip|ts|hdts|telesync|tc|telecine|scr|screener)\b/i.test(tag + ' ' + release);
  // Ready on the debrid service? Add-ons mark it: "[TB+]" or ⚡ for ready, "download" or ⏳ for not yet.
  const mark = name + ' ' + title, lm = mark.toLowerCase();
  const ready = /download\]|⏳|uncached|not cached/.test(lm) ? false : (/\+\]|⚡|instant|cached/.test(lm) ? true : null);
  const exts = text.match(/\.(mkv|mp4|m4v|mov|avi|webm|wmv|ts|m2ts|iso)\b/gi);
  const ext = exts ? exts[exts.length - 1].slice(1).toLowerCase() : null;
  const video = /x\.?265|h\.?265|hevc/.test(low) ? 'hevc' : /\bav1\b/.test(low) ? 'av1' : /x\.?264|h\.?264|\bavc\b/.test(low) ? 'h264' : null;
  const audio = /truehd/.test(low) ? 'truehd' : /\bdts/.test(low) ? 'dts' : /ddp|dd\+|e-?ac-?3/.test(low) ? 'eac3'
    : /\bdd[ .]?[25]|\bac-?3\b|\bdd\b|dolby ?digital/.test(low) ? 'ac3' : /\baac/.test(low) ? 'aac' : /\bopus\b/.test(low) ? 'opus' : /\bflac\b/.test(low) ? 'flac' : /\bmp3\b/.test(low) ? 'mp3' : null;
  const trackers = (s.sources || []).filter((x) => typeof x === 'string' && x.startsWith('tracker:')).map((x) => x.slice(8)).slice(0, 20);
  const torrent = !s.url && s.infoHash ? { hash: s.infoHash.toLowerCase(), fileIdx: s.fileIdx ?? null, trackers, name: (filename || '').slice(0, 120) } : null;
  return { url: s.url || null, torrent, cached: ready !== false, readyKnown: ready !== null, res, gb, seeds, release, junk, hash: s.infoHash ? s.infoHash + ':' + (s.fileIdx ?? '') : s.url,
    ext, video, audio, remux: /remux|bdmv|full.?disc/.test(low), tenbit: /10.?bit|hi10/.test(low), source,
    raw: name + '\n' + title + '\n' + filename, binge: hints.bingeGroup || null };
}

/** What this browser can play, asked of the browser itself. */
const caps = (() => {
  const v = document.createElement('video'), c = (t) => { try { return !!v.canPlayType(t); } catch (e) { return false; } };
  const ua = navigator.userAgent;
  const apple = /iPhone|iPad|iPod/.test(ua) || (/Macintosh/.test(ua) && /Safari/.test(ua) && !/Chrome|Chromium|Edg|Firefox/.test(ua));
  return {
    apple,
    mkv: !apple && (c('video/x-matroska') || /Chrome|Chromium|Edg/.test(ua)),
    webm: c('video/webm'),
    hevc: c('video/mp4; codecs="hvc1.1.6.L93.B0"'),
    av1: c('video/mp4; codecs="av01.0.05M.08"'),
    ac3: c('audio/mp4; codecs="ac-3"'),
    eac3: c('audio/mp4; codecs="ec-3"'),
    flac: c('audio/mp4; codecs="flac"'),
    opus: c('audio/mp4; codecs="opus"') || c('audio/webm; codecs="opus"'),
  };
})();

/** 2: should play; 1: might (the name doesn't say enough); 0: won't play in this browser. */
function playable(s) {
  if (!(s.url || s.torrent) || !s.cached || s.junk || s.remux) return 0;
  let sure = 2;
  const e = s.ext;
  if (['avi', 'wmv', 'ts', 'm2ts', 'iso'].includes(e)) return 0;
  if (e === 'mkv' && !caps.mkv) return 0;
  if (e === 'webm' && !caps.webm) return 0;
  if (!e) { if (!caps.mkv) sure = 1; }
  if (s.video === 'hevc' && !caps.hevc) return 0;
  if (s.video === 'av1' && !caps.av1) return 0;
  if (s.video === 'h264' && s.tenbit) return 0;
  if (!s.video) sure = Math.min(sure, 1);
  const a = s.audio;
  if (a === 'truehd' || a === 'dts') return 0;
  if ((a === 'eac3' && !caps.eac3) || (a === 'ac3' && !caps.ac3) || (a === 'flac' && !caps.flac) || (a === 'opus' && !caps.opus)) return 0;
  if (!a) sure = Math.min(sure, 1);
  return sure;
}

/** Whether an add-on's manifest says it gives links for this kind of title and id. */
function servesStreams(m, type, id) {
  const r = (m.resources || []).find((x) => (typeof x === 'string' ? x : x.name) === 'stream');
  if (!r) return false;
  const types = (typeof r === 'object' && r.types) || m.types || [];
  const prefixes = (typeof r === 'object' && r.idPrefixes) || m.idPrefixes || null;
  if (types.length && !types.includes(type)) return false;
  if (prefixes && prefixes.length && !prefixes.some((p) => id.startsWith(p))) return false;
  return true;
}
// Links some add-ons put straight into a title's details (instead of answering stream requests).
const inlineStreams = new Map();

/** Sources for [item]: from your add-ons that handle it, else Torrentio with your TorBox key (films and series). */
const streamCache = new Map();
async function fetchStreams(item) {
  const c = streamCache.get(item.id);
  if (c && Date.now() - c.at < 120000) return c.list;
  const list = await fetchStreamsFresh(item);
  streamCache.set(item.id, { at: Date.now(), list });
  return list;
}
async function fetchStreamsFresh(item) {
  const givers = [];
  const film = /^tt\d/.test(item.id);
  for (const a of userAddons.filter((x) => x.hasStreams !== false)) {
    const m = await manifestOf(a);
    if (m && !servesStreams(m, item.type, item.id)) continue;
    // Adult add-ons only for their own titles: for ordinary films they'd just say nothing.
    if (film && a.adult && !((m && m.idPrefixes) || []).includes('tt')) continue;
    givers.push(a);
  }
  // Ordinary films and series always get Torrentio too, unless one of your add-ons already covers them.
  const torrentio = { name: 'Torrentio', base: `${TORRENTIO}/torbox=${encodeURIComponent(tbKey)}` };
  if (film && tbKey && !givers.some((a) => !a.adult)) givers.push(torrentio);
  const inline = inlineStreams.get(item.id) || [];
  if (!givers.length && !inline.length) {
    const e = new Error(item.aid ? "This add-on only lists titles; none of your add-ons give links for them. Add one that does (Settings, Add-ons)." : 'Add a source first: your TorBox key or a Stremio add-on (Settings, Add-ons).');
    e.friendly = true; throw e;
  }
  const results = await Promise.allSettled(givers.map((a) =>
    fetch(`${a.base}/stream/${item.type}/${encodeURIComponent(item.id)}.json`)
      .then((r) => { if (!r.ok) throw new Error(r.status); return r.json(); })
      .then((d) => (d.streams || []).map((x) => parseStream(x, a.name)))));
  let ok = results.filter((r) => r.status === 'fulfilled');
  if (film && tbKey && !givers.includes(torrentio) && !ok.some((r) => r.value.length)) {
    const extra = await fetch(`${torrentio.base}/stream/${item.type}/${encodeURIComponent(item.id)}.json`).then((r) => r.ok ? r.json() : { streams: [] }).catch(() => ({ streams: [] }));
    ok = [...ok, { status: 'fulfilled', value: (extra.streams || []).map((x) => parseStream(x, 'Torrentio')) }];
  }
  if (!ok.length && !inline.length) throw new Error('no sources');
  const seen = new Set();
  const all = [...inline.map(([x, n]) => parseStream(x, n)), ...ok.flatMap((r) => r.value)]
    .filter((x) => { const k = x.url || x.hash; return (x.url || x.torrent) && !seen.has(k) && seen.add(k); });
  await markTorrentsReady(all);
  return all;
}

// ------------------------------------------------------------------ torrent links, through TorBox
// Some add-ons only give a torrent (no link). TorBox can turn one it already has into a link: we ask
// which are ready, and when you pick one, add it (only if cached) and get its file's link.
const TB = 'https://api.torbox.app/v1/api';
/** TorBox's answer in words: its error code where we know it, and its own detail. */
function tbReason(d, status) {
  const code = String(d.error || '').toUpperCase();
  const known = {
    ACTIVE_LIMIT: "you've hit your plan's limit of downloads running at once. Remove one in TorBox or Library, or wait for one to finish",
    MONTHLY_LIMIT: "you've used this month's download allowance on your TorBox plan",
    COOLDOWN_LIMIT: 'TorBox asks you to wait a little before adding another',
    DOWNLOAD_TOO_LARGE: "it's bigger than your TorBox plan allows",
    PLAN_RESTRICTED_FEATURE: "your TorBox plan doesn't include this",
    BOZO_TORRENT: 'TorBox flagged this torrent as fake or spam. Try another version',
    DOWNLOAD_SERVER_ERROR: 'TorBox had a problem on its side. Try again in a minute',
    DATABASE_ERROR: 'TorBox had a problem on its side. Try again in a minute',
    INVALID_OPTION: "TorBox didn't accept the request",
    NO_AUTH: "TorBox didn't accept your key", BAD_TOKEN: "TorBox didn't accept your key", AUTH_ERROR: "TorBox didn't accept your key",
  };
  const words = known[code] || d.detail || d.message || (status ? `TorBox answered ${status}` : 'TorBox refused that');
  return words + (code && !known[code] ? ` (${code})` : '') + (code && known[code] && d.detail ? ` (${d.detail})` : '');
}
// Browsers can't call TorBox directly, so requests go through the "torbox" function on our Supabase
// project (supabase/functions/torbox), which passes them on. Until it's set up, try TorBox directly.
let tbViaProxy = true;
const TB_FUNCTION = 'bright-handler';   // the function's name on Supabase
async function tbFetch(path, opts) {
  if (tbViaProxy) {
    try {
      const r = await fetch(`${SUPABASE_URL}/functions/v1/${TB_FUNCTION}/torbox${path}`, { ...opts, headers: { apikey: SUPABASE_KEY, Authorization: 'Bearer ' + await token(), 'x-torbox-key': tbKey, ...(opts.headers || {}) } });
      if (r.status !== 404 || (r.headers.get('content-type') || '').includes('json') && (await r.clone().json().catch(() => ({}))).error) return r;
      tbViaProxy = false;   // not set up yet
    } catch (e) { /* fall through */ }
  }
  return fetch(TB + path, { ...opts, headers: { Authorization: 'Bearer ' + tbKey, ...(opts.headers || {}) } });
}
async function tb(path, opts = {}) {
  const r = await tbFetch(path, opts);
  const d = await r.json().catch(() => ({}));
  if (r.status === 401 || r.status === 403) throw Object.assign(new Error("TorBox didn't accept your key. Add it again in Settings."), { friendly: true });
  if (!r.ok || d.success === false) throw Object.assign(new Error(tbReason(d, r.status)), { status: r.status, body: d, code: d.error || null });
  return d.data;
}
async function markTorrentsReady(list) {
  const t = list.filter((x) => x.torrent && !x.readyKnown);
  if (!t.length || !tbKey) return;
  const hashes = [...new Set(t.map((x) => x.torrent.hash))].slice(0, 100);
  try {
    const data = await tb(`/torrents/checkcached?hash=${hashes.join(',')}&format=list&list_files=false`);
    const have = new Set((Array.isArray(data) ? data : Object.values(data || {})).map((x) => (x.hash || '').toLowerCase()));
    for (const x of t) { x.cached = have.has(x.torrent.hash); x.readyKnown = true; }
  } catch (e) { /* can't ask: leave them unknown */ }
}
// Well-known public trackers, for torrents whose add-on didn't list any.
const TRACKERS = ['udp://tracker.opentrackr.org:1337/announce', 'udp://open.stealth.si:80/announce', 'udp://tracker.torrent.eu.org:451/announce', 'udp://exodus.desync.com:6969/announce', 'udp://tracker.openbittorrent.com:6969/announce', 'udp://open.demonii.com:1337/announce'];
function magnetOf(t) {
  const trs = (t.trackers && t.trackers.length ? t.trackers : TRACKERS);
  return `magnet:?xt=urn:btih:${t.hash}${t.name ? '&dn=' + encodeURIComponent(t.name) : ''}${trs.map((x) => '&tr=' + encodeURIComponent(x)).join('')}`;
}
const isVideo = (n) => /\.(mkv|mp4|m4v|mov|avi|webm|ts|m2ts|wmv)$/i.test(n || '');
/** A playable link for [s]: its own, or for a torrent, TorBox's link to the right file. */
async function urlOf(s, item) {
  if (s.url) return s.url;
  if (!s.torrent) throw new Error('No link');
  if (!tbKey) throw Object.assign(new Error('These are torrents: add your TorBox key in Settings to play them.'), { friendly: true });
  const mine = await fetches.load().then((m) => m.get(s.torrent.hash)).catch(() => null);
  if (mine && mine.torrentId) { try { return await linkFromTorrent(mine.torrentId, s, item); } catch (e) { if (e.friendly) throw e; } }
  const form = new FormData();
  form.append('magnet', magnetOf(s.torrent));
  form.append('add_only_if_cached', 'true');
  form.append('allow_zip', 'false');
  let created;
  try { created = await tb('/torrents/createtorrent', { method: 'POST', body: form }); }
  catch (e) { if (e.friendly) throw e; throw Object.assign(new Error("TorBox doesn't have this one yet."), { friendly: true, notReady: true }); }
  const id = created && created.torrent_id;
  if (!id) throw Object.assign(new Error("TorBox doesn't have this one yet."), { friendly: true, notReady: true });
  return linkFromTorrent(id, s, item);
}
/** The link to the right video file in a torrent that's in your TorBox account. */
async function linkFromTorrent(id, s, item) {
  let files = [];
  for (let i = 0; i < 8; i++) {
    const d = await tb(`/torrents/mylist?id=${id}&bypass_cache=true`).catch(() => null);
    files = (d && d.files) || [];
    if (d && (d.download_finished || d.cached) && files.length) break;
    if (d && !d.download_finished && !d.cached && i >= 2) throw Object.assign(new Error('TorBox is still fetching this one.'), { friendly: true });
    await new Promise((r) => setTimeout(r, 700));
  }
  const vids = files.filter((f) => isVideo(f.name || f.short_name));
  if (!vids.length) throw Object.assign(new Error('TorBox found no video in this one.'), { friendly: true });
  let f = null;
  if (item && item.season != null) {
    const re = new RegExp(`s0*${item.season}[ ._-]*e0*${item.episode}(?!\\d)|\\b${item.season}x0*${item.episode}\\b`, 'i');
    f = vids.find((x) => re.test(x.name || x.short_name));
  }
  if (!f && s.torrent.fileIdx != null && files[s.torrent.fileIdx] && isVideo(files[s.torrent.fileIdx].name)) f = files[s.torrent.fileIdx];
  if (!f) f = vids.sort((a, b) => (b.size || 0) - (a.size || 0))[0];
  // TorBox sends this link on to the file itself, so it works in the player, Lenna and downloads.
  s.url = `${TB}/torrents/requestdl?token=${encodeURIComponent(tbKey)}&torrent_id=${id}&file_id=${f.id}&redirect=true`;
  if (!s.gb && f.size) s.gb = f.size / 1073741824;
  return s.url;
}

// ------------------------------------------------------------------ fetching with TorBox
// A torrent TorBox doesn't have yet can be fetched into your account: we keep a note of it (per
// profile, on the account) and show its progress until it's ready to play.
const fetches = {
  rows: null,
  async load(force = false) {
    if (this.rows && !force) return this.rows;
    try {
      const list = await rest('GET', `sync_items?kind=eq.fetch&deleted=eq.false&${mine()}&select=key,data,updated_at&order=updated_at.desc&limit=100`);
      this.rows = new Map((list || []).map((r) => [unpk(r.key), r.data]));
    } catch (e) { this.rows = this.rows || new Map(); }
    return this.rows;
  },
  async save(rec) {
    (await this.load()).set(rec.hash, rec);
    await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'fetch', key: pk(rec.hash), device: 'web', deleted: false, data: rec }, 'resolution=merge-duplicates,return=minimal');
  },
  async forget(hash) {
    if (this.rows) this.rows.delete(hash);
    await rest('PATCH', `sync_items?kind=eq.fetch&key=eq.${encodeURIComponent(pk(hash))}`, { deleted: true }, 'return=minimal').catch(() => {});
  },
};
let tbStatus = new Map(), tbStatusAt = 0;
/** Your TorBox torrents' progress, by id (asked at most every few seconds). */
let tbStatusError = null;
async function torboxStatus(force = false) {
  if (!tbKey) return tbStatus;
  if (!force && Date.now() - tbStatusAt < 4000) return tbStatus;
  try {
    const list = await tb('/torrents/mylist?bypass_cache=true&limit=1000');
    const all = Array.isArray(list) ? list : [];
    tbStatus = new Map();
    for (const t of all) { tbStatus.set(String(t.id), t); if (t.hash) tbStatus.set('h:' + String(t.hash).toLowerCase(), t); }
    tbStatusError = null;
    tbStatusAt = Date.now();
  } catch (e) { tbStatusError = e.status === undefined ? "Couldn't reach TorBox for progress. Check your connection and VPN." : (e.message || 'TorBox refused that.'); }
  return tbStatus;
}
/** This fetch's torrent in your TorBox: by id, or by its hash once a queued one has started. */
const statusOf = (rec, st) => (rec.torrentId && st.get(String(rec.torrentId))) || st.get('h:' + rec.hash) || null;
const itemFor = (rec) => ({ ...rec.item });
const sourceFor = (rec) => ({ url: null, torrent: { hash: rec.hash, fileIdx: rec.fileIdx ?? null }, cached: true, readyKnown: true, res: rec.res || 0, gb: rec.gb || 0, seeds: 0, release: rec.release, source: rec.source, hash: rec.hash + ':', ext: null, video: null, audio: null });

/** Sends a torrent to TorBox to fetch. Returns null when it's on its way, or what went wrong. */
async function startFetch(item, s, { quiet = false } = {}) {
  const fail = (m) => { if (!quiet) toast(m); return m; };
  if (!tbKey) return fail('Add your TorBox key in Settings to fetch torrents.');
  const have = (await fetches.load()).get(s.torrent.hash);
  if (have) { if (!quiet) toast('Already fetching. Its progress is on the title page and in Library.'); drawFetches(); return null; }
  const form = new FormData();
  form.append('magnet', magnetOf(s.torrent));
  form.append('allow_zip', 'false');
  let created;
  try { created = await tb('/torrents/createtorrent', { method: 'POST', body: form }); }
  catch (e) {
    if (e.friendly) return fail(e.message);
    if (e.status === undefined) return fail("Couldn't reach TorBox. Check your connection and VPN.");
    return fail(`TorBox wouldn't fetch it: ${e.message}.`);
  }
  const id = created && (created.torrent_id || created.id) || null;
  const queuedId = created && created.queued_id || null;
  if (!id && !queuedId) return fail("TorBox didn't take it. Try another version.");
  const it = { type: item.type, id: item.id, metaId: item.metaId, aid: item.aid || null, name: item.name, poster: item.poster || '', background: item.background || '', season: item.season ?? null, episode: item.episode ?? null, epName: item.epName || '', label: item.label, episodeFile: !!item.episodeFile };
  await fetches.save({ hash: s.torrent.hash, torrentId: id, queuedId, fileIdx: s.torrent.fileIdx, release: s.release, source: s.source, res: s.res, gb: s.gb, item: it, startedAt: Date.now(), notified: false }).catch(() => {});
  if (!quiet) toast(queuedId ? 'Queued on TorBox: it starts when another of your downloads finishes.' : 'TorBox is fetching it. Progress shows on this page and in Library.');
  tbStatusAt = 0;
  drawFetches();
  return null;
}

const speed = (b) => !b ? '' : b > 1048576 ? (b / 1048576).toFixed(1) + ' MB/s' : Math.round(b / 1024) + ' KB/s';
const etaText = (s) => !s || s > 864000 ? '' : s >= 3600 ? `${Math.floor(s / 3600)}h ${Math.round((s % 3600) / 60)}m left` : s >= 60 ? `${Math.round(s / 60)} min left` : 'under a minute left';
function fetchState(rec, st) {
  if (!st) {
    if (tbStatusError) return { done: false, gone: false, waiting: true, text: tbStatusError };
    if (rec.queuedId) return { done: false, gone: false, waiting: true, text: 'Queued on TorBox: it starts when another of your downloads finishes' };
    if (Date.now() - (rec.startedAt || 0) < 15 * 60000) return { done: false, gone: false, waiting: true, text: 'Starting on TorBox…' };
    return { done: false, gone: true, text: 'Not in your TorBox any more' };
  }
  const done = !!(st.download_finished || st.download_present) && (st.progress == null || st.progress >= 0.999);
  const pct = Math.round((st.progress || 0) * 100);
  const state = String(st.download_state || '').toLowerCase();
  const stalled = /stalled|no seeds|error|failed/.test(state);
  const text = done ? 'Ready' : stalled ? `Stuck at ${pct}%: hardly anyone is sharing it` : /meta/.test(state) ? 'Finding the files…' : [`${pct}%`, speed(st.download_speed), etaText(st.eta)].filter(Boolean).join(' · ');
  return { done, pct: done ? 100 : pct, stalled, text, gone: false };
}
function fetchCard(rec, st) {
  const f = fetchState(rec, st);
  return `<div class="fetch${f.done ? ' done' : ''}" data-h="${esc(rec.hash)}">
    <div class="fhead"><div class="grow"><b>${esc(rec.item.label || rec.item.name)}</b><div class="rel">${rec.source ? `<b>${esc(rec.source)}</b> · ` : ''}${esc(rec.release || '')}</div></div>
      <span class="ico ${f.done ? 'ready' : 'wait'}">${f.done ? icon.bolt : icon.wait}</span></div>
    ${f.done || f.gone ? '' : f.waiting ? '<div class="fbar busy"><i></i></div>' : `<div class="fbar"><i style="width:${f.pct}%"></i></div>`}
    <div class="fstate ${f.stalled ? 'warn' : ''}">${esc(f.text)}</div>
    <div class="btns">${f.done ? `<button class="btn primary" data-fa="play">${icon.play} Play</button><button class="btn" data-fa="dl">${icon.download}</button>` : ''}<button class="btn" data-fa="rm">${f.done || f.gone ? 'Remove' : 'Cancel'}</button></div>
  </div>`;
}
let fetchTimer = 0;
/** Fills any "fetching" boxes on the page (title page: this title's; Library: all), and keeps them current. */
async function drawFetches() {
  const boxes = [...document.querySelectorAll('[data-fetches]')];
  clearTimeout(fetchTimer);
  if (!boxes.length || !tbKey) return;
  const recs = [...(await fetches.load()).values()];
  const st = await torboxStatus();
  let running = false;
  for (const box of boxes) {
    const only = box.dataset.fetches;
    const mineRecs = recs.filter((r) => (!only || r.item.metaId === only) && adultOk(r.item) && !(box.dataset.running && r.done));
    if (!mineRecs.length) { box.innerHTML = ''; continue; }
    for (const r of mineRecs) {
      const t = statusOf(r, st);
      if (t && !r.torrentId) { r.torrentId = t.id; fetches.save(r).catch(() => {}); }
      if (t && !r.done && fetchState(r, t).done) { r.done = true; fetches.save(r).catch(() => {}); setTimeout(drawFetched, 50); }
    }
    box.innerHTML = `<h2>Fetching on TorBox</h2>${mineRecs.map((r) => fetchCard(r, statusOf(r, st))).join('')}`;
    for (const r of mineRecs) if (!fetchState(r, statusOf(r, st)).done) running = true;
    box.querySelectorAll('.fetch').forEach((el) => el.querySelectorAll('[data-fa]').forEach((b) => b.onclick = async () => {
      const rec = recs.find((r) => r.hash === el.dataset.h); if (!rec) return;
      const what = b.dataset.fa;
      if (what === 'play') return playChosen(itemFor(rec), sourceFor(rec));
      if (what === 'dl') return downloadOne(itemFor(rec), sourceFor(rec));
      if (what === 'rm') {
        if (!confirm('Remove it from your TorBox?')) return;
        try {
          if (rec.torrentId) await tb('/torrents/controltorrent', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ torrent_id: rec.torrentId, operation: 'delete' }) });
          else if (rec.queuedId) await tb('/queued/controlqueued', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ queued_id: rec.queuedId, operation: 'delete' }) });
        } catch (e) {}
        await fetches.forget(rec.hash);
        streamCache.clear();
        drawFetches();
      }
    }));
  }
  if (running) fetchTimer = setTimeout(() => { if (!document.hidden) { tbStatusAt = 0; drawFetches(); } }, 5000);
}
/** Library's Fetched shelf: everything TorBox has finished for you, until you remove it. */
async function drawFetched() {
  const grid = $('fd'); if (!grid) return;
  const recs = [...(await fetches.load()).values()].filter((r) => adultOk(r.item));
  // Older notes didn't record finishing: ask TorBox once.
  if (recs.some((r) => !r.done) && tbKey) {
    const st = await torboxStatus();
    for (const r of recs) if (!r.done && fetchState(r, statusOf(r, st)).done) { r.done = true; fetches.save(r).catch(() => {}); }
  }
  const done = recs.filter((r) => r.done).sort((a, b) => (b.startedAt || 0) - (a.startedAt || 0));
  const box = $('fdbox'); if (!box) return;
  box.hidden = !done.length;
  grid.innerHTML = done.map((r, i) => `<a class="poster" href="javascript:void 0" data-fr="${i}"><div class="ph">${posterPic({ id: r.item.metaId, poster: r.item.poster, name: r.item.name })}<span class="qtag">${esc(qLabel(r.res))}</span></div>
    <div class="t">${esc(r.item.episodeFile ? epCode(r.item.season, r.item.episode) + ' · ' + r.item.name : r.item.name)}</div></a>`).join('');
  grid.querySelectorAll('[data-fr]').forEach((el) => el.onclick = (ev) => { ev.preventDefault(); fetchedSheet(done[Number(el.dataset.fr)]); });
}
function fetchedSheet(rec) {
  const it = itemFor(rec);
  openSheet(`<h2 style="margin-top:0">${esc(it.label || it.name)}</h2>
    <p class="dim small" style="margin-top:-4px">${rec.source ? `<b>${esc(rec.source)}</b> · ` : ''}${esc(rec.release || '')}${rec.gb ? ' · ' + fmtSize(rec.gb) : ''}</p>
    <button class="btn primary block" id="fp">${icon.play} Play</button>
    <button class="btn block" id="fdl" style="margin-top:8px">${icon.download} Download</button>
    <a class="btn block" id="fopen" style="margin-top:8px" href="${titleLink({ id: it.metaId, type: it.type, aid: it.aid })}">Open its page</a>
    <button class="btn block danger" id="frm" style="margin-top:8px">Remove from TorBox</button>`);
  $('fp').onclick = () => { closeSheet(); playChosen(it, sourceFor(rec)); };
  $('fdl').onclick = () => downloadOne(it, sourceFor(rec));
  $('fopen').onclick = closeSheet;
  $('frm').onclick = async () => {
    if (!confirm('Remove it from your TorBox?')) return;
    try { if (rec.torrentId) await tb('/torrents/controltorrent', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ torrent_id: rec.torrentId, operation: 'delete' }) }); } catch (e) {}
    await fetches.forget(rec.hash); streamCache.clear(); closeSheet(); toast('Removed'); route();
  };
}

/** When Axon opens: say which fetches finished while you were away. */
async function announceFetches() {
  if (!tbKey) return;
  const recs = [...(await fetches.load(true)).values()].filter((r) => !r.notified);
  if (!recs.length) return;
  const st = await torboxStatus(true);
  const done = recs.filter((r) => fetchState(r, statusOf(r, st)).done && adultOk(r.item));
  if (!done.length) return;
  toast(done.length === 1 ? `Ready to watch: ${done[0].item.label || done[0].item.name}` : `${done.length} fetched videos are ready (Library)`);
  for (const r of done) fetches.save({ ...r, notified: true }).catch(() => {});
}

/** A torrent TorBox doesn't have: say so, and offer to fetch it. */
function offerFetch(item, s) {
  s.cached = false; s.readyKnown = true; streamCache.delete(item.id);
  openSheet(`<h2 style="margin-top:0">TorBox doesn't have this one yet</h2>
    <p class="dim small">${s.source ? `<b>${esc(s.source)}</b> · ` : ''}${esc(s.release || '')}${s.gb ? ' · ' + fmtSize(s.gb) : ''}</p>
    <p class="dim small">TorBox can fetch it into your account. That can take a few minutes, or much longer if few people share it. You'll see the progress on the title page and in Library.</p>
    <button class="btn primary block" id="doFetch">Fetch it with TorBox</button><button class="btn block" style="margin-top:8px" id="noFetch">Not now</button>`);
  $('doFetch').onclick = async () => {
    $('doFetch').disabled = true;
    const err = await startFetch(item, s, { quiet: true });
    if (err) { $('doFetch').disabled = false; $('sheetBody').insertAdjacentHTML('beforeend', `<div class="msg err">${esc(err)}</div>`); return; }
    closeSheet();
    toast('TorBox is fetching it. The progress is on this page.');
    const here = location.hash;
    const page = item.aid ? `#/item/${item.aid}/${item.type}/${encodeURIComponent(item.metaId)}` : `#/title/${item.type}/${encodeURIComponent(item.metaId)}`;
    if (here === page) { route(); setTimeout(() => { const b = document.querySelector('[data-fetches]'); if (b) b.scrollIntoView({ behavior: 'smooth', block: 'center' }); }, 900); } else go(page);
  };
  $('noFetch').onclick = closeSheet;
}

// ------------------------------------------------------------------ the bottom sheet
const fmtSize = (gb) => gb >= 1 ? gb.toFixed(gb >= 10 ? 0 : 1) + ' GB' : Math.round(gb * 1024) + ' MB';
let onSheetClose = null;
function openSheet(html) {
  $('sheetBody').innerHTML = html;
  $('sheetBg').style.display = 'block';
  requestAnimationFrame(() => $('sheet').classList.add('open'));
}
function closeSheet() {
  if (onSheetClose) { const f = onSheetClose; onSheetClose = null; f(); }
  $('sheet').classList.remove('open');
  $('sheetBg').style.display = 'none';
  const v = $('sheetBody').querySelector('video'); if (v) { v.pause(); v.removeAttribute('src'); v.load(); }
}
$('sheetBg').onclick = closeSheet;
$('sheetClose').onclick = closeSheet;

function needTorBox() {
  openSheet(`<h2 style="margin-top:0">Add a source first</h2><p class="dim small">Watching and downloads come from your Stremio add-on (like Debridio) or your TorBox account.</p>
    <button class="btn primary block" id="lka">Add your add-on</button><a class="btn block" style="margin-top:8px" href="#/torbox" id="lk">Link TorBox</a>`);
  $('lk').onclick = closeSheet;
  $('lka').onclick = () => addonSheet();
}

// ------------------------------------------------------------------ playing in the browser
// ------------------------------------------------------------------ the Mac app: its player and its updates (mac.js)
/** In the Mac app: makes sure the video player is there (a one-time download), asking in the sheet. True when it is. */
async function ensurePlayer(label, retry) {
  const st = await window.AxonDesktop.status();
  if (st.installed) return true;
  $('sheetBody').innerHTML = `<h2 style="margin-top:0">${esc(label)}</h2>
    <p class="dim small">Axon plays video in its own player (mpv), which plays every kind of file: 4K, HDR, Dolby and DTS sound, subtitles. It needs to be downloaded once, about 45 MB.</p>
    <button class="btn primary block" id="getPlayer">Download the player</button><div class="msg" id="gpmsg"></div>`;
  return new Promise((resolve) => {
    onSheetClose = () => resolve(false);
    $('getPlayer').onclick = async () => {
      $('getPlayer').disabled = true;
      msg($('gpmsg'), 'work', 'Downloading… 0 MB');
      try {
        await window.AxonDesktop.install((mb) => msg($('gpmsg'), 'work', `Downloading… ${mb} MB`));
        onSheetClose = null;
        resolve(false);   // this play() stops here; the one below carries on
        retry();
      } catch (e) {
        $('getPlayer').disabled = false;
        msg($('gpmsg'), 'err', e.message || "Couldn't get the player. Check your connection and try again.");
      }
    };
  });
}
/** Settings, Axon for Mac: the player, and this app's own updates. */
/** The poster settings: what's chosen here, or the TV's again. */
function wirePosters() {
  const again = () => { const b = $('posterBox'); if (b) { b.innerHTML = setGroup('Posters', posterRows()); wirePosters(); } };
  for (const n of ['cleanPosters', 'posterUrl']) { const el = $(n); if (el) el.onchange = () => { setPref(n, el.checked); again(); }; }
  const same = $('posterTv'); if (same) same.onclick = () => { posterReset(); again(); toast(tvPosters ? 'Same as your TV' : 'Back to the usual posters'); };
  const pl = $('posterLink'); if (pl) pl.onchange = () => {
    const v = pl.value.trim();
    if (v && !posterLinkOk(v)) { msg($('posterMsg'), 'err', 'That link needs to start with https:// and have {imdb_id} in it.'); return; }
    try { if (v) localStorage.setItem('axon.posterLink', v); else localStorage.removeItem('axon.posterLink'); } catch (e) {}
    again(); toast('Saved');
  };
}

async function macCard() {
  const box = $('macCard'); if (!box) return;
  const [st, me] = await Promise.all([window.AxonDesktop.status(), window.AxonDesktop.info()]);
  if (!$('macCard')) return;
  // Playing inside the Axon window (beta): needs this app build to support it, and a library of about 45 MB.
  const D = window.AxonDesktop, err = D.embedError();
  const embedRow = D.supportsEmbed()
    ? setSwitch('macEmbed', 'Play inside the Axon window (beta)', `Instead of in a separate window. ${st.lib ? '' : 'Turning it on downloads about 45 MB, once. '}If it can't work on your Mac, Axon goes back to the player window by itself.${err ? ' It last failed with: ' + esc(err) : ''}`, D.embedWanted() && st.lib)
    : setRow('Play inside the Axon window (beta)', 'Needs the newest Axon for Mac: choose Check for updates.', '');
  box.innerHTML = setRow('Updates', me.build ? 'You have build ' + me.build + '.' : 'Built by hand', '<button class="btn small" id="macCheck">Check for updates</button>')
    + setRow('Video player', st.installed ? esc(st.version || 'Installed') : 'Not downloaded yet', st.installed ? '<span class="badge ready">Ready</span>' : '<button class="btn small" id="macGet">Download</button>')
    + embedRow + '<div class="msg" id="macMsg"></div>';
  const em = $('macEmbed');
  if (em) em.onchange = async () => {
    if (!em.checked) { D.setEmbedWanted(false); await macCard(); return; }
    em.disabled = true;
    try {
      const now = await D.status();
      if (!now.lib) {
        msg($('macMsg'), 'work', 'Downloading the in-window player… 0 MB');
        await D.installLib((mb) => msg($('macMsg'), 'work', `Downloading the in-window player… ${mb} MB`));
      }
      D.setEmbedWanted(true);
      await macCard();
      msg($('macMsg'), 'ok', 'On. The next video plays inside this window.');
    } catch (e) {
      em.checked = false; em.disabled = false;
      msg($('macMsg'), 'err', e.message || "Couldn't get it. Check your connection and try again.");
    }
  };
  const get = $('macGet');
  if (get) get.onclick = async () => {
    get.disabled = true; msg($('macMsg'), 'work', 'Downloading the player… 0 MB');
    try { await window.AxonDesktop.install((mb) => msg($('macMsg'), 'work', `Downloading the player… ${mb} MB`)); macCard(); }
    catch (e) { get.disabled = false; msg($('macMsg'), 'err', e.message || "Couldn't get the player."); }
  };
  $('macCheck').onclick = async () => {
    const b = $('macCheck'); b.disabled = true; msg($('macMsg'), 'work', 'Checking…');
    try {
      const u = await window.AxonDesktop.updateCheck();
      b.disabled = false;
      if (!u.current) { msg($('macMsg'), 'ok', "This copy was built by hand, so it can't tell if it is out of date."); return; }
      if (!u.available) { msg($('macMsg'), 'ok', `Up to date (build ${u.current}).`); return; }
      $('macMsg').className = 'msg work';
      $('macMsg').innerHTML = `Build ${u.build} is ready.<button class="btn primary block" id="macDo" style="margin-top:10px">Update and restart Axon</button>`;
      $('macDo').onclick = async () => {
        $('macDo').disabled = true;
        try { await window.AxonDesktop.updateInstall((mb) => { const m = $('macMsg'); if (m) m.textContent = `Downloading the update… ${mb} MB`; }); }
        catch (e) { msg($('macMsg'), 'err', e.message || "Couldn't update. Try again."); }
      };
    } catch (e) { b.disabled = false; msg($('macMsg'), 'err', e.message || "Couldn't check for updates."); }
  };
}
/** A little while after opening: say if a new Mac app build is out. */
async function macNotice() {
  try { const u = await window.AxonDesktop.updateCheck(); if (u.available) toast('A new version of Axon for Mac is ready (Settings, Axon for Mac).'); } catch (e) {}
}

/** The Mac app's player (mpv); mac.js provides it. */
// The player itself (the full-screen layer, its controls and menus) is player.js: play(item) starts it.
let saveNow = null;
// Leaving the page or switching apps: keep the place.
window.addEventListener('pagehide', () => { if (saveNow) saveNow(true); });
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden' && saveNow) saveNow(true); });
let upNextTimer = 0;

// ------------------------------------------------------------------ playing in Lenna (an iPhone player app)
// Each play is a session saved to the account: who's watching, what, from where, and when. Axon opens
// Lenna through its x-callback-url link with the stream, the start position and two return links.
// When playback closes, Lenna opens the success link with position and duration (seconds) added, and
// Axon saves them to that profile's Continue watching. The session is on the account, not just in this
// browser, because Lenna opens the return link in Safari, which may not be where you started (a
// home-screen app keeps its own storage). If nothing comes back, Axon asks where you got to.
const PENDING = 'axon.lenna.pending';
function playerChoice() {
  let v = null;
  try { v = localStorage.getItem('axon.player.' + (profile && profile.id)); } catch (e) {}
  // In the Mac app the choice is its own player (mpv) or the window's; elsewhere Lenna or the browser.
  if (window.AxonDesktop) return v === 'browser' ? 'browser' : 'mpv';
  if (v === 'mpv') v = null;
  return v || (caps.apple ? 'lenna' : 'browser');
}
function setPlayerChoice(v) {
  try { localStorage.setItem('axon.player.' + profile.id, v); } catch (e) {}
  setting.set('player', v);
}
const playAny = (item) => playerChoice() === 'lenna' ? playExternal(item) : play(item);

/** "1h 52min", "112 min", "45m" → seconds (0 when unknown). */
function runtimeSecs(r) {
  if (!r) return 0;
  const h = /(\d+)\s*h/i.exec(r), m = /(\d+)\s*m/i.exec(r);
  return ((h ? +h[1] : 0) * 60 + (m ? +m[1] : 0)) * 60;
}

async function playExternal(item) {
  if (!hasSources()) return needTorBox();
  if (window.AxonPlayer) window.AxonPlayer.close();
  clearInterval(upNextTimer);
  await progress.load();
  const saved = progress.get(item.id);
  let startAt = saved && !saved.watched && saved.pos > 30 ? saved.pos : 0;
  openSheet(`<h2 style="margin-top:0">Play in Lenna · ${esc(item.label)}</h2><div class="spin"></div>`);
  let streams = [];
  try { streams = await fetchStreams(item); }
  catch (e) {
    $('sheetBody').innerHTML = `<h2 style="margin-top:0">${esc(item.label)}</h2><div class="msg err">${esc(e && e.friendly ? e.message : "Couldn't get sources right now. Check your connection (and VPN) and try again.")}</div><button class="btn block" style="margin-top:12px" id="again">Try again</button>`;
    $('again').onclick = () => playExternal(item);
    return;
  }
  const tiers = pickTiers(streams.filter((s) => s.cached), !!item.episodeFile);
  const card = (t, i) => {
    if (!t.best) return `<div class="empty"><b>${t.q}</b> · nothing ready</div>`;
    const b = t.best, k = t.backup;
    return `<div class="tier"><div class="head"><div class="q">${t.q}</div><div class="size">${fmtSize(b.gb)}</div></div>
      <div class="rel">${b.source ? `<b>${esc(b.source)}</b> · ` : ''}${esc(b.release)}</div>
      <div class="btns"><button class="btn primary" data-t="${i}" data-w="best">${icon.play} Play</button>
        ${k ? `<button class="btn" data-t="${i}" data-w="backup">Backup · ${fmtSize(k.gb)}</button>` : '<button class="btn" disabled>No backup</button>'}</div></div>`;
  };
  // The version you were watching goes first, so resuming picks up the same file.
  const same = saved && saved.release && streams.find((s) => s.cached && s.release === saved.release);
  $('sheetBody').innerHTML = `<h2 style="margin-top:0">Play in Lenna · ${esc(item.label)}</h2>
    ${startAt ? `<label class="toggle" style="margin:-4px 0 12px"><input type="checkbox" id="fromStart"><span>Start from the beginning<small>Otherwise it carries on from ${clock(startAt)}.</small></span></label>` : ''}
    ${same ? `<div class="tier"><div class="head"><div class="q">Carry on</div><div class="size">${fmtSize(same.gb)}</div></div><div class="rel">${esc(same.release)}</div>
      <div class="btns"><button class="btn primary" id="same">${icon.play} Play the same version</button></div></div>` : ''}
    ${tiers.map(card).join('')}
    ${streams.some((x) => !x.cached && x.torrent) ? `<p class="faint small">${streams.filter((x) => !x.cached && x.torrent).length} more aren't ready on TorBox yet: fetch them from Sources on the title page, or from Download.</p>` : ''}
    <button class="btn block" id="inBrowser" style="margin-top:4px">Play in the browser instead</button>
    <p class="faint small">Axon saves where you stop when you close the video in Lenna.</p>`;
  const from = () => ($('fromStart') && $('fromStart').checked) ? 0 : startAt;
  if (same) $('same').onclick = () => launchLenna(item, same, from());
  $('sheetBody').querySelectorAll('button[data-t]').forEach((btn) => btn.onclick = () => {
    const t = tiers[Number(btn.dataset.t)];
    const s = btn.dataset.w === 'best' ? t.best : t.backup;
    if (s) launchLenna(item, s, from());
  });
  $('inBrowser').onclick = () => play(item);
}

async function launchLenna(item, s, startAt) {
  if (!s.url) {
    toast('Getting the link from TorBox…');
    try { await urlOf(s, item); } catch (e) { if (e.notReady) return offerFetch(item, s); toast(e.friendly ? e.message : "Couldn't open that version. Try another."); return; }
  }
  const sid = Array.from(crypto.getRandomValues(new Uint8Array(12)), (x) => x.toString(16).padStart(2, '0')).join('');
  const m = await meta(item.type, item.metaId);
  const sess = { profileId: profile.id, item: { ...item }, release: s.release, startPos: Math.floor(startAt || 0), launchedAt: Date.now(), knownDur: runtimeSecs(m && m.runtime) };
  try {
    await rest('POST', 'sync_items?on_conflict=user_id,kind,key', { user_id: session.user.id, kind: 'session', key: sid, device: 'web', deleted: false, data: sess }, 'resolution=merge-duplicates,return=minimal');
  } catch (e) { toast("Couldn't reach your account: Axon will ask where you got to when you're back."); }
  try { localStorage.setItem(PENDING, JSON.stringify({ sid, ...sess })); } catch (e) {}
  const back = location.origin + location.pathname;
  const q = new URLSearchParams();
  q.set('url', s.url);
  if (sess.startPos > 0) q.set('position', String(sess.startPos));
  q.set('x-success', `${back}?ext=${sid}&o=ok`);
  q.set('x-error', `${back}?ext=${sid}&o=err`);
  closeSheet();
  const left = Date.now();
  location.href = 'lenna://x-callback-url/play?' + q.toString();
  // Still here a few seconds later, with the page in view: Lenna didn't open.
  setTimeout(() => { if (!document.hidden && Date.now() - left < 4000) toast("Lenna didn't open. Is it installed? You can switch to the browser player in Settings."); }, 2500);
}

/** A return from Lenna in the address (…?ext=<session>&o=ok&position=…&duration=…): kept until we're signed in. */
function captureReturn() {
  const href = location.href;
  const sid = (/[?&]ext=([0-9a-f]{8,64})/.exec(href) || [])[1];
  if (!sid) return;
  // Read the numbers from anywhere in the address, however they were added.
  const num = (k) => { const m = new RegExp(`[?&#]${k}=([-0-9.]+)`).exec(href); return m ? parseFloat(m[1]) : null; };
  const r = { sid, outcome: /[?&]o=err/.test(href) ? 'error' : 'ok', position: num('position'), duration: num('duration'), progress: num('progress'), at: Date.now() };
  try { sessionStorage.setItem('axon.lenna.return', JSON.stringify(r)); } catch (e) {}
  history.replaceState(null, '', location.pathname + (location.hash || '#/'));
}

async function sessionRow(sid) {
  const rows = await rest('GET', `sync_items?kind=eq.session&key=eq.${encodeURIComponent(sid)}&select=data,deleted`);
  return rows && rows[0] ? rows[0] : null;
}
async function closeSession(sid) {
  try { await rest('PATCH', `sync_items?kind=eq.session&key=eq.${encodeURIComponent(sid)}`, { deleted: true }, 'return=minimal'); } catch (e) {}
  try { const p = JSON.parse(localStorage.getItem(PENDING) || 'null'); if (p && p.sid === sid) localStorage.removeItem(PENDING); } catch (e) {}
}

/** Saves [pos] of [dur] for the session's profile, unless something newer was saved there meanwhile. */
async function saveSessionProgress(sess, pos, dur) {
  const key = keyFor(sess.profileId, sess.item.id);
  try {
    const cur = await rest('GET', `sync_items?kind=eq.progress&key=eq.${encodeURIComponent(key)}&select=updated_at,deleted`);
    if (cur && cur[0] && !cur[0].deleted && Date.parse(cur[0].updated_at) > sess.launchedAt + 1000) return 'older';
  } catch (e) {}
  const b = progress.body(sess.item, pos, dur, sess.release, sess.profileId);
  await rest('POST', 'sync_items?on_conflict=user_id,kind,key', b, 'resolution=merge-duplicates,return=minimal');
  if (profile && profile.id === sess.profileId && progress.rows) progress.rows.set(sess.item.id, { ...b.data, at: Date.now() });
  return b.data.watched ? 'watched' : 'saved';
}

/** Valid numbers from Lenna, or null. A fraction works when the length is known. */
function readReport(r, sess) {
  const ok = (x) => typeof x === 'number' && isFinite(x) && x >= 0;
  let dur = ok(r.duration) && r.duration > 30 && r.duration < 12 * 3600 ? r.duration : (sess.knownDur || 0);
  let pos = ok(r.position) ? r.position : null;
  if (pos === null && ok(r.progress) && dur) pos = (r.progress > 1 ? r.progress / 100 : r.progress) * dur;
  if (pos === null || !dur || pos > dur * 1.05) return null;
  return { pos: Math.min(pos, dur), dur };
}

/** Runs after signing in: a return from Lenna, or a play that never came back. */
async function checkExternal() {
  let r = null;
  try { r = JSON.parse(sessionStorage.getItem('axon.lenna.return') || 'null'); sessionStorage.removeItem('axon.lenna.return'); } catch (e) {}
  if (r) return handleReturn(r);
  let p = null;
  try { p = JSON.parse(localStorage.getItem(PENDING) || 'null'); } catch (e) {}
  if (!p) return;
  if (Date.now() - p.launchedAt > 24 * 3600 * 1000) { try { localStorage.removeItem(PENDING); } catch (e) {} return; }
  if (Date.now() - p.launchedAt < 60 * 1000) return;
  // Already handled by the return link (perhaps in another tab)?
  try { const row = await sessionRow(p.sid); if (!row || row.deleted) { try { localStorage.removeItem(PENDING); } catch (e) {} progress.rows = null; return; } } catch (e) {}
  manualProgress(p.sid, p);
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && session && profile) setTimeout(checkExternal, 600); });

async function handleReturn(r) {
  let sess = null;
  try {
    const row = await sessionRow(r.sid);
    if (row && row.deleted) { toast('Already saved'); return; }
    sess = row && row.data;
  } catch (e) {}
  if (!sess) { try { const p = JSON.parse(localStorage.getItem(PENDING) || 'null'); if (p && p.sid === r.sid) sess = p; } catch (e) {} }
  if (!sess) { toast("Couldn't find that playback, so nothing was saved."); return; }
  if (r.outcome === 'error') {
    await closeSession(r.sid);
    openSheet(`<h2 style="margin-top:0">Lenna couldn't play that</h2><p class="dim small">${esc(sess.item.label)} · ${esc(sess.release || '')}</p>
      <button class="btn primary block" id="other">Try another version</button>`);
    $('other').onclick = () => playExternal(sess.item);
    return;
  }
  const rep = readReport(r, sess);
  if (!rep) return manualProgress(r.sid, sess);
  if (rep.pos < 5 && !sess.startPos) { await closeSession(r.sid); return; }   // opened and closed straight away
  let result;
  try { result = await saveSessionProgress(sess, rep.pos, rep.dur); }
  catch (e) { toast("Couldn't save your place. Check your connection."); return manualProgress(r.sid, sess); }
  await closeSession(r.sid);
  progress.rows = null;
  if (result === 'older') { toast('Kept newer progress from another device'); route(); return; }
  afterSaved(sess, rep.pos, rep.dur, result === 'watched');
}

/** What happens next: a message, or for a finished episode, the next one. */
async function afterSaved(sess, pos, dur, watched) {
  route();
  if (!watched) { toast(`Saved: stopped at ${clock(pos)}`); return; }
  if (sess.item.type !== 'series') { toast(`Finished ${sess.item.name}`); return; }
  const m = await meta('series', sess.item.metaId);
  const n = m && nextEpisode(m, sess.item.season, sess.item.episode);
  if (!n) { toast('Finished. That was the latest episode.'); return; }
  const next = episodeItem(m, n);
  openSheet(`<div class="faint small">Finished ${esc(epCode(sess.item.season, sess.item.episode))}. Up next</div>
    <h2 style="margin:4px 0 12px">${esc(epCode(n.season, n.episode))} · ${esc(next.epName || 'Episode ' + n.episode)}</h2>
    <button class="btn primary block" id="nx">${icon.play} Play in Lenna</button>`);
  $('nx').onclick = () => playExternal(next);
}

/** No numbers came back: ask, starting from a guess (where you started plus the time you were away). */
function manualProgress(sid, sess) {
  const dur = sess.knownDur || 0;
  const away = Math.max(0, (Date.now() - sess.launchedAt) / 1000);
  let pos = Math.round(Math.min((sess.startPos || 0) + away, dur || Infinity) / 60) * 60;
  if (!isFinite(pos)) pos = Math.round(away / 60) * 60;
  const draw = () => { $('mpos').innerHTML = esc(clock(pos)) + (dur ? `<small>of ${esc(clock(dur))}</small>` : ''); };
  openSheet(`<h2 style="margin-top:0">Where did you get to?</h2>
    <p class="dim small" style="margin-top:-4px">${esc(sess.item.label)}. Lenna didn't say, so this is a guess from how long you were away.</p>
    <div class="mstep"><button class="btn" data-d="-300">−5 min</button><div class="mval" id="mpos"></div><button class="btn" data-d="300">+5 min</button></div>
    <button class="btn primary block" id="msave">Save this position</button>
    <button class="btn block" id="mdone" style="margin-top:8px">I finished it</button>
    <button class="btn block" id="mnone" style="margin-top:8px">I didn't watch it</button>`);
  draw();
  $('sheetBody').querySelectorAll('[data-d]').forEach((b) => b.onclick = () => { pos = Math.max(0, Math.min(pos + Number(b.dataset.d), dur || pos + 300)); draw(); });
  const finish = async (p, d) => {
    try {
      const result = await saveSessionProgress(sess, p, d);
      await closeSession(sid); closeSheet(); progress.rows = null;
      if (result === 'older') { toast('Kept newer progress from another device'); route(); return; }
      afterSaved(sess, p, d, result === 'watched');
    } catch (e) { toast("Couldn't save. Check your connection."); }
  };
  $('msave').onclick = () => finish(pos, dur || Math.max(pos * 2, 3600));
  $('mdone').onclick = () => { const d = dur || Math.max(pos, 3600); finish(d, d); };
  $('mnone').onclick = async () => { await closeSession(sid); closeSheet(); };
}

// ------------------------------------------------------------------ downloads
/** Best and backup for each choice: ready-to-go files first, then the size that suits the choice. */
function pickTiers(list, episode) {
  const ok = list.filter((s) => (s.url || s.torrent) && !s.junk && (s.gb > 0.05 || !s.gb));
  const sane = episode ? [0.4, 5] : [1.5, 16];       // a good 1080p file
  const small = episode ? 0.75 : 1.6;                   // "quick download" ceiling in GB
  const rank = (score) => (a, b) => (b.cached - a.cached) || (score(b) - score(a));
  const big = episode ? 8 : 30;                          // past this, a 4K file is a remux: too much to download
  const tiers = [
    { q: '4K', items: ok.filter((s) => s.res === 2160).sort(rank((s) => (s.gb <= big ? 1000 : 0) + s.gb + Math.min(s.seeds, 50) / 50)) },
    { q: '1080p', items: ok.filter((s) => s.res === 1080).sort(rank((s) => (s.gb >= sane[0] && s.gb <= sane[1] ? 100 : 0) + Math.min(s.seeds, 100) / 10 + Math.min(s.gb, sane[1]) / 4)) },
    { q: 'Smaller', items: ok.filter((s) => s.res && s.res <= 720 && s.gb <= small * 1.6).sort(rank((s) => (s.gb <= small ? 100 : 0) + s.res / 100 + Math.min(s.seeds, 50) / 25)) },
  ];
  // No small file at 720p or below: the smallest 1080p instead.
  if (!tiers[2].items.length) tiers[2].items = ok.filter((s) => s.res === 1080 && s.gb <= small * 2.5 && s !== tiers[1].items[0]).sort(rank((s) => -s.gb));
  for (const t of tiers) {
    const best = t.items[0];
    t.best = best;
    t.backup = t.items.find((s) => s !== best && s.hash !== best.hash && s.release !== best.release) || null;
  }
  return tiers;
}

async function downloads(item) {
  if (!hasSources()) return needTorBox();
  openSheet(`<h2 style="margin-top:0">Download · ${esc(item.label)}</h2><div class="spin"></div>`);
  let streams = [];
  try { streams = await fetchStreams(item); }
  catch (e) {
    $('sheetBody').innerHTML = `<h2 style="margin-top:0">${esc(item.label)}</h2><div class="msg err">${esc(e && e.friendly ? e.message : "Couldn't get sources right now. Check your connection (and VPN) and try again.")}</div><button class="btn block" style="margin-top:12px" id="again">Try again</button>`;
    $('again').onclick = () => downloads(item);
    return;
  }
  const tiers = pickTiers(streams, !!item.episodeFile);
  const badge = (s) => !s.cached ? `<span class="ico wait" title="Not ready yet">${icon.wait}</span>` : s.readyKnown ? `<span class="ico ready" title="Ready">${icon.bolt}</span>` : '';
  const card = (t, i) => {
    if (!t.best) return `<div class="empty"><b>${t.q}</b> · none found</div>`;
    const b = t.best, k = t.backup;
    return `<div class="tier">
      <div class="head"><div class="q">${t.q}${badge(b)}</div><div class="size">${fmtSize(b.gb)}</div></div>
      <div class="rel">${b.source ? `<b>${esc(b.source)}</b> · ` : ''}${esc(b.release)}</div>
      <div class="btns">
        <button class="btn primary" data-t="${i}" data-w="best">Download</button>
        ${k ? `<button class="btn" data-t="${i}" data-w="backup">Backup · ${fmtSize(k.gb)}${k.cached ? '' : ` <span class="ico wait">${icon.wait}</span>`}</button>` : '<button class="btn" disabled>No backup</button>'}
      </div>
    </div>`;
  };
  $('sheetBody').innerHTML = `<h2 style="margin-top:0">Download · ${esc(item.label)}</h2>
    ${tiers.map(card).join('')}
    <p class="faint small">Ready files download straight away. A file that isn't ready has to be fetched by TorBox first: tap it once, then come back in a few minutes. On ${caps.apple ? 'an iPhone' : 'a phone'}, open MKV files with VLC.</p>`;
  $('sheetBody').querySelectorAll('button[data-t]').forEach((btn) => btn.onclick = async () => {
    const t = tiers[Number(btn.dataset.t)];
    const s = btn.dataset.w === 'best' ? t.best : t.backup;
    if (!s) return;
    if (!s.cached && s.torrent) { startFetch(item, s); return; }
    if (!s.url && s.torrent) {
      // Open the tab now (while it's still your tap), then send it to the file once TorBox answers.
      const w = window.open('', '_blank');
      toast('Getting the link from TorBox…');
      try { await urlOf(s, item); if (w) w.location.href = s.url; else location.href = s.url; toast('Download starting…'); }
      catch (e) { if (w) w.close(); if (e.notReady) return offerFetch(item, s); toast(e.friendly ? e.message : "Couldn't open that version. Try another."); }
      return;
    }
    if (!s.cached) {
      // Asking for it makes TorBox start fetching; until then the link only gives a placeholder clip.
      fetch(s.url, { mode: 'no-cors', redirect: 'manual' }).catch(() => {});
      toast('TorBox has started fetching this. Try again in a few minutes, or pick a Ready one.');
      return;
    }
    const a = document.createElement('a');
    a.href = s.url; a.rel = 'noopener noreferrer'; a.target = '_blank';
    document.body.append(a); a.click(); a.remove();
    toast('Download starting…');
  });
}

// ------------------------------------------------------------------ routing
function go(hash) { if (location.hash === hash) route(); else location.hash = hash; }
async function route() {
  if (!session) { authView('in'); return; }
  closeSheet();
  if (window.AxonPlayer) window.AxonPlayer.close();
  clearInterval(heroTimer);
  clearTimeout(fetchTimer);
  const h = location.hash.replace(/^#/, '') || '/';
  const parts = h.split('/').filter(Boolean);
  if (parts[0] === 'profiles') { if (!profiles.length) await profilesStore.load(); return whoView(); }
  if (!profile) return start();
  if (parts[0] === 'torbox') return setupView(true);
  chrome(true);
  window.scrollTo(0, 0);
  $('top').classList.toggle('over', !parts.length || parts[0] === 'title' || parts[0] === 'item');
  if (parts[0] === 'title' && parts[2]) return titleView(parts[1], decodeURIComponent(parts[2]));
  if (parts[0] === 'item' && parts[3]) return itemView(parts[1], parts[2], decodeURIComponent(parts.slice(3).join('/')));
  if (parts[0] === 'see' && parts[5]) { const d = (x) => decodeURIComponent(x); return seeAllView(parts[1], parts[2], d(parts[3]), parts[4] === '-' ? '' : d(parts[4]), d(parts.slice(5).join('/'))); }
  if (parts[0] === 'search') return searchView(parts[1] ? decodeURIComponent(parts[1]) : '');
  if (parts[0] === 'discover') return discoverView(parts[1] === 'mood' ? parts[2] : '');
  if (parts[0] === 'tmdb' && parts[2]) return tmdbOpen(parts[1], parts[2]);
  if (parts[0] === 'library') return libraryView();
  if (parts[0] === 'settings') return settingsView();
  return homeView();
}
window.addEventListener('hashchange', route);
$('me').onclick = () => go('#/profiles');

// ------------------------------------------------------------------ staying up to date
// A home-screen app keeps showing the page it saved. Each time it opens or comes back, ask for the
// latest version number (never cached); if it's newer, load the new page once.
const VERSION = 36;
async function checkForUpdate() {
  try {
    const r = await fetch('version.json?t=' + Date.now(), { cache: 'no-store' });
    const v = (await r.json()).v;
    if (!(v > VERSION)) return;
    if (sessionStorage.getItem('axon.updatedTo') === String(v)) return;   // tried already: don't loop
    sessionStorage.setItem('axon.updatedTo', String(v));
    if ((window.AxonPlayer && AxonPlayer.open()) || (document.getElementById('vid') && !document.getElementById('vid').paused)) { sessionStorage.removeItem('axon.updatedTo'); return; }   // not mid-film (in any player)
    if (refreshing) { try { await refreshing; } catch (e) { /* the page reloads anyway */ } }   // let the sign-in renewal finish first
    location.replace(location.pathname + '?v=' + v + (location.hash || ''));
  } catch (e) {}
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') checkForUpdate(); });
checkForUpdate();

captureReturn();
(async () => {
  try { session = JSON.parse(localStorage.getItem(SESSION_KEY) || 'null'); } catch (e) { session = null; }
  await restoreNativeSession();
  if (!session || !session.refresh_token) { session = null; authView('in'); return; }
  try { const last = localStorage.getItem('axon.profile.' + session.user.id); const t = last && localStorage.getItem('axon.theme.' + last); if (t) applyTheme(t); } catch (e) {}
  view.innerHTML = '<div class="spin" style="margin-top:40vh"></div>';
  let state = null;
  try { state = await unlock(null); }
  catch (e) { toast("Couldn't reach your account yet. Trying again…"); vaultRetry(); }
  if (state === 'locked') { unlockView(); return; }
  start();
})();

/** The account's add-ons and keys couldn't be read at start: try again a few times, and whenever Axon comes back to the front. */
let vaultBusy = false;
function vaultRetry() {
  if (vaultBusy) return;
  vaultBusy = true;
  (async () => {
    for (const wait of [2000, 5000, 12000, 30000]) {
      await new Promise((r) => setTimeout(r, wait));
      if (!session) break;
      try {
        const st = await unlock(null);
        if (st === 'locked') { unlockView(); break; }
        if (userAddons.length || tbKey) toast('Your add-ons and keys are ready');
        route();
        break;
      } catch (e) { /* again */ }
    }
    vaultBusy = false;
  })();
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && session && !vaultLoaded) vaultRetry(); });

