/* TMDB and MDBList for Axon (the same extras the TV app gets from your own free keys).
 *
 * TMDB gives the details page its cast and crew with photos, reviews, certificate, network or studio and
 * score, and gives Discover its filters (service, decade, rating, length). MDBList adds IMDb, Rotten
 * Tomatoes, Metacritic and Letterboxd scores. Without a key none of it shows and nothing else changes.
 * The keys live encrypted in the account like the TorBox key (app.js keeps them, this file just uses them).
 */
(function () {
  'use strict';
  let key = '', mdb = '';
  const base = 'https://api.themoviedb.org/3/';
  const web = (u, i) => (window.__TAURI__ && window.__TAURI__.http && window.__TAURI__.http.fetch ? window.__TAURI__.http.fetch(u, i) : fetch(u, i));
  const cache = new Map();
  let busy = 0;
  const queue = [];
  const gate = () => new Promise((res) => { if (busy < 6) { busy++; res(); } else queue.push(res); });
  const release = () => { const n = queue.shift(); if (n) n(); else busy--; };
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const img = (p, size) => (p ? `https://image.tmdb.org/t/p/${size}${p}` : '');

  /** A long key is a "read access token"; a short one is the classic API key. */
  async function get(path, params = {}) {
    if (!key) return null;
    const url = new URL(base + path);
    for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v);
    const bearer = key.length > 40;
    if (!bearer) url.searchParams.set('api_key', key);
    const ck = url.toString().replace(key, '');
    if (cache.has(ck)) return cache.get(ck);
    await gate();
    try {
      for (let attempt = 0; attempt < 3; attempt++) {
        try {
          const r = await web(url.toString(), bearer ? { headers: { Authorization: 'Bearer ' + key } } : undefined);
          if (r.ok) { const j = await r.json(); cache.set(ck, j); return j; }
          if (r.status !== 429 && r.status < 500) return null;
        } catch (e) { /* try again */ }
        await sleep((attempt + 1) * 700);
      }
    } finally { release(); }
    return null;
  }

  const year = (d) => Number(String(d || '').slice(0, 4)) || 0;
  /** One title in a list: TMDB's own ids (an IMDb one is looked up when you open it). */
  function item(o, kind) {
    const k = kind || (o.media_type === 'tv' ? 'tv' : 'movie');
    return { tmdbId: o.id, kind: k, type: k === 'tv' ? 'series' : 'movie', name: o.title || o.name || '', year: year(o.release_date || o.first_air_date), poster: img(o.poster_path, 'w342'), genreIds: o.genre_ids || [], overview: o.overview || '', rating: o.vote_average || 0 };
  }

  const API = {
    get enabled() { return !!key; },
    get mdbEnabled() { return !!mdb; },
    setKeys(t, m) { key = String(t || '').trim(); mdb = String(m || '').trim(); cache.clear(); },
    img, item,
    async check() { return !!(await get('configuration')); },
    async checkMdb() {
      if (!mdb) return false;
      try { const r = await web(`https://api.mdblist.com/tmdb/movie/550?apikey=${encodeURIComponent(mdb)}`); return r.ok; } catch (e) { return null; }
    },

    /** TMDB's id for an IMDb one: { id, kind }. */
    async find(imdb, type) {
      const id = String(imdb || '').split(':')[0];
      if (!/^tt\d+$/.test(id)) return null;
      const f = await get(`find/${id}`, { external_source: 'imdb_id' });
      if (!f) return null;
      const tv = type === 'series';
      const r = (tv ? f.tv_results : f.movie_results) || [];
      return r[0] ? { id: r[0].id, kind: tv ? 'tv' : 'movie' } : null;
    },
    /** A streaming service's wide logo from TMDB's network page ('' when the name doesn't fit, so another service's logo never shows). */
    async networkLogo(id, names) {
      const j = await get('network/' + id);
      if (!j) return '';
      const name = String(j.name || '').trim().toLowerCase();
      return names.some((n) => name.startsWith(n)) ? img(j.logo_path, 'w300') : '';
    },
    /** IMDb's id for one of TMDB's (null if it has none). */
    async imdbOf(kind, tmdbId) {
      const o = await get(`${kind}/${tmdbId}/external_ids`);
      return o && /^tt\d+$/.test(o.imdb_id || '') ? o.imdb_id : null;
    },

    /** Everything the details page can use, or null. */
    async details(imdb, type) {
      const ck = 'd|' + type + '|' + imdb;
      if (cache.has(ck)) return cache.get(ck);
      const f = await API.find(imdb, type);
      if (!f) return null;
      const tv = f.kind === 'tv';
      const o = await get(`${f.kind}/${f.id}`, { append_to_response: 'credits,reviews,recommendations,videos,keywords,' + (tv ? 'content_ratings' : 'release_dates') });
      if (!o) return null;
      const list = (a) => (Array.isArray(a) ? a : []);
      const cast = list(o.credits && o.credits.cast).slice(0, 16).map((p) => ({ id: p.id, name: p.name, role: p.character || '', photo: img(p.profile_path, 'w185') }));
      const crewAll = list(o.credits && o.credits.crew);
      const makers = new Map();
      const add = (p, job) => {
        if (!p || !p.id || !p.name) return;
        const had = makers.get(p.id);
        if (!had) makers.set(p.id, { id: p.id, name: p.name, role: job, photo: img(p.profile_path, 'w185') });
        else if (!had.role.split(' · ').includes(job)) had.role += ' · ' + job;
      };
      list(o.created_by).slice(0, 3).forEach((p) => add(p, 'Creator'));
      crewAll.filter((p) => p.job === 'Director').slice(0, 3).forEach((p) => add(p, 'Director'));
      crewAll.filter((p) => ['Screenplay', 'Writer', 'Story'].includes(p.job)).slice(0, 3).forEach((p) => add(p, 'Writer'));
      crewAll.filter((p) => p.job === 'Original Music Composer').slice(0, 1).forEach((p) => add(p, 'Composer'));
      const cert = (() => {
        const rows = tv ? list(o.content_ratings && o.content_ratings.results) : list(o.release_dates && o.release_dates.results);
        const r = rows.find((x) => x.iso_3166_1 === 'GB') || rows.find((x) => x.iso_3166_1 === 'US');
        if (!r) return '';
        return tv ? r.rating || '' : (list(r.release_dates).map((x) => x.certification).find(Boolean) || '');
      })();
      const company = tv
        ? list(o.networks)[0]
        : (list(o.production_companies).find((c) => c.logo_path) || list(o.production_companies)[0]);
      const d = {
        tmdbId: f.id, kind: f.kind,
        tagline: o.tagline || '', certification: cert,
        network: company ? company.name : '',
        cast, crew: [...makers.values()].slice(0, 7),
        reviews: list(o.reviews && o.reviews.results).slice(0, 6).map((r) => ({ author: r.author || 'Someone', rating: r.author_details && r.author_details.rating != null ? r.author_details.rating : null, text: String(r.content || '').replace(/\s+/g, ' ').trim() })).filter((r) => r.text),
        keywords: list((o.keywords && (o.keywords.keywords || o.keywords.results))).map((k) => k.name).filter(Boolean).slice(0, 12),
        voteAverage: o.vote_average || 0, voteCount: o.vote_count || 0,
        language: o.original_language || '',
        trailer: (list(o.videos && o.videos.results).filter((v) => v.site === 'YouTube' && v.key && ['Trailer', 'Teaser'].includes(v.type)).sort((a, b) => (b.type === 'Trailer') - (a.type === 'Trailer') || (b.official === true) - (a.official === true) || (b.size || 0) - (a.size || 0))[0] || {}).key || '',
        recommendations: list(o.recommendations && o.recommendations.results).slice(0, 20).map((x) => item(x, f.kind)),
      };
      cache.set(ck, d);
      return d;
    },

    /** TMDB's Discover: [kind] 'movie' or 'tv'; [params] its own filters. */
    async discover(kind, params, page = 1) {
      const o = await get(`discover/${kind}`, { ...params, page: String(page), include_adult: 'false', language: 'en-GB', watch_region: 'GB' });
      return o ? (o.results || []).map((x) => item(x, kind)) : [];
    },
    async trending(kind) {
      const o = await get(`trending/${kind}/week`);
      return o ? (o.results || []).map((x) => item(x, kind)) : [];
    },

    /** [{ name, value, good }] scores from MDBList (IMDb, Rotten Tomatoes, Metacritic, Letterboxd...). */
    async scores(imdb, type) {
      if (!mdb) return [];
      const ck = 's|' + type + '|' + imdb;
      if (cache.has(ck)) return cache.get(ck);
      const f = await API.find(imdb, type);
      if (!f) return [];
      let o = null;
      try {
        const r = await web(`https://api.mdblist.com/tmdb/${type === 'series' ? 'show' : 'movie'}/${f.id}?apikey=${encodeURIComponent(mdb)}`);
        if (r.ok) o = await r.json();
      } catch (e) { return []; }
      const by = {};
      for (const r of (o && o.ratings) || []) { const v = Number(r.value); if (v > 0) by[String(r.source || '').toLowerCase()] = v; }
      const out = [];
      if (by.imdb) out.push({ name: 'IMDb', value: by.imdb.toFixed(1) });
      if (by.tomatoes) out.push({ name: 'Rotten Tomatoes', value: Math.round(by.tomatoes) + '%', good: by.tomatoes >= 60 });
      if (by.popcorn) out.push({ name: 'Audience', value: Math.round(by.popcorn) + '%', good: by.popcorn >= 60 });
      if (by.metacritic) out.push({ name: 'Metacritic', value: String(Math.round(by.metacritic)), good: by.metacritic >= 61 });
      if (by.letterboxd) out.push({ name: 'Letterboxd', value: by.letterboxd.toFixed(1) });
      cache.set(ck, out);
      return out;
    },
  };
  window.AxonTmdb = API;
})();
