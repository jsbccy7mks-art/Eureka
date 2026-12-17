/* Axon: choosing sources, the way the TV app does it (data/SourceRank.kt and friends).
 *
 *   score = ready (10,000) + quality (2160 / 1080 / 720 / 480) + how this source has done before
 *           + the picture setting + trusted release groups + whether this player can play it.
 *
 * A quality step is about 1,000, so the nudges (best a few hundred) reorder versions of the same
 * quality and never lift a 1080p above a 4K, while a source that can't play, or a known low-quality
 * release, sinks below the next quality down. Plain functions only, so it runs in Node for tests.
 * Release group tiers: TRaSH Guides (MIT licence), in release_groups.json.
 */
(function (root) {
  'use strict';

  const NOT_GROUP = new Set(['DL', 'RIP', 'HD', 'SDR', 'HDR', 'X264', 'X265', 'H264', 'H265', 'HEVC']);

  /** The release group from a file name: "…x264-RARBG.mkv" gives "RARBG" (SourceStats.releaseGroup). */
  function groupOf(release) {
    const text = String(release || '').trim();
    if (!text) return null;
    const name = text.split('/').pop().replace(/\.[A-Za-z0-9]{2,4}$/, '').trim();
    const m = /-([A-Za-z0-9]{2,20})(?:\[[^\]]*\])?$/.exec(name);
    if (!m) return null;
    const g = m[1].toUpperCase();
    return NOT_GROUP.has(g) ? null : g;
  }

  /** The picture, from the release's words: 0 normal, 1 HDR, 2 Dolby Vision with an HDR fallback, 3 Dolby Vision only. */
  function pictureKind(s) {
    const t = String(s.raw || s.release || '').toLowerCase();
    const dv = /dolby.?vision|dovi/.test(t) || /\bdv\b/.test(t);
    const hdr = /hdr|hlg/.test(t);
    return dv && hdr ? 2 : dv ? 3 : hdr ? 1 : 0;
  }

  // ---- release groups
  let lists = null;
  /** [json] is release_groups.json. Patterns Java couldn't run are skipped here too. */
  function loadGroups(json) {
    const rx = (key) => (json && json[key] || []).map((p) => { try { return new RegExp(p, 'i'); } catch (e) { return null; } }).filter(Boolean);
    lists = { tiers: [rx('tier1'), rx('tier2'), rx('tier3')], avoid: rx('avoid'), avoidTitle: rx('avoidTitle') };
  }
  const tierCache = new Map();
  /** 1 best, 2, 3, 0 unknown, -1 a known low-quality group or retag. */
  function tier(s) {
    if (!lists) return 0;
    const title = String(s.release || '').trim();
    if (tierCache.has(title)) return tierCache.get(title);
    const group = groupOf(title);
    let t;
    if (group && lists.avoid.some((r) => r.test(group))) t = -1;
    else if (lists.avoidTitle.some((r) => r.test(title))) t = -1;
    else if (!group) t = 0;
    else { const i = lists.tiers.findIndex((l) => l.some((r) => r.test(group))); t = i < 0 ? 0 : i + 1; }
    tierCache.set(title, t);
    return t;
  }
  const groupBonus = (s) => ({ 1: 300, 2: 200, 3: 100, '-1': -1500 })[tier(s)] || 0;
  const groupLabel = (s) => ({ 1: 'Top release', 2: 'Trusted release', 3: 'Trusted release', '-1': 'Low quality release' })[tier(s)] || null;

  // ---- how sources have done on this device (SourceStats)
  /** [data] is {key: {ok, fail, sw, ms}}; keys are "a:<add-on>" and "g:<group>". */
  const statKeys = (s) => ['a:' + (s.source || ''), groupOf(s.release) ? 'g:' + groupOf(s.release) : null].filter((k) => k && k !== 'a:');
  function worstStat(data, s) {
    let worst = null;
    for (const k of statKeys(s)) {
      const o = data && data[k]; if (!o) continue;
      const attempts = (o.ok || 0) + (o.fail || 0) + (o.sw || 0);
      if (attempts < 3) continue;
      const reliability = ((o.ok || 0) + 1) / (attempts + 2);
      if (!worst || reliability < worst.reliability) worst = { reliability, ms: o.ms || 0 };
    }
    return worst;
  }
  function statBonus(data, s) {
    const st = worstStat(data, s); if (!st) return 0;
    let b = Math.trunc((st.reliability - 0.5) * 300);
    if (st.reliability < 0.35) b -= 400;
    if (st.ms > 0 && st.ms <= 3000) b += 30;
    return b;
  }
  const oftenFails = (data, s) => { const st = worstStat(data, s); return !!st && st.reliability < 0.4; };
  const statNote = (data, s) => { const st = worstStat(data, s); return !st ? null : st.reliability >= 0.8 ? 'Reliable' : st.reliability < 0.4 ? 'Often fails' : null; };
  /** Notes one more try: 'ok' (with start time in ms), 'fail' or 'sw' (switched away soon after). */
  function record(data, s, what, ms) {
    const next = Object.assign({}, data);
    for (const k of statKeys(s)) {
      const o = Object.assign({ ok: 0, fail: 0, sw: 0, ms: 0 }, next[k]);
      if (what === 'ok') { const n = o.ok; o.ms = n === 0 ? ms : Math.round((o.ms * n + ms) / (n + 1)); o.ok = n + 1; }
      else o[what] = (o[what] || 0) + 1;
      o.t = Date.now();
      next[k] = o;
    }
    const keys = Object.keys(next);
    if (keys.length > 400) { keys.sort((a, b) => (next[a].t || 0) - (next[b].t || 0)); for (const k of keys.slice(0, keys.length - 400)) delete next[k]; }
    return next;
  }

  // ---- the picture setting
  // Modes (what is saved): auto, prefer-dv, prefer-hdr, prefer-sdr, sdr-only, no-dv.
  const PICTURE = [['auto', 'Auto'], ['prefer-dv', 'Prefer Dolby Vision'], ['prefer-hdr', 'Prefer HDR'], ['prefer-sdr', 'Prefer SDR'], ['sdr-only', 'SDR only'], ['no-dv', 'No Dolby Vision']];
  /** Which sources to keep at all (PictureFilter.keep). */
  function keepPicture(mode, k, screen) {
    if (mode === 'sdr-only') return k === 0;
    if (mode === 'no-dv') return k < 2;
    // Auto and the rest: Dolby Vision with no HDR fallback shows wrong colours without Dolby Vision.
    return !(k === 3 && !(screen && screen.dv));
  }
  /** A sorting nudge (PictureFilter.bonusFor). */
  function pictureBonus(mode, k, screen) {
    if (k === 0) return 0;
    const sDv = !!(screen && screen.dv), sHdr = !!(screen && screen.hdr);
    let avoid = false;
    if (mode === 'prefer-sdr') avoid = true;
    else if (mode === 'auto' || mode === 'prefer-dv' || mode === 'prefer-hdr') avoid = k >= 2 ? !sDv && !sHdr : !sHdr;
    if (avoid) return -5000;
    const dv = k >= 2;
    if (mode === 'prefer-dv') return dv ? 500 : 250;
    if (mode === 'prefer-hdr') return dv ? 250 : 500;
    return 0;
  }

  /**
   * opts: { picture, maxQuality (0 any, 1080, 720), trusted, stats, screen: {hdr, dv},
   *         canPlay(s) -> 0|1|2 (omit when the player plays everything) }
   */
  function score(s, opts) {
    const o = opts || {};
    const k = pictureKind(s);
    let n = (s.cached ? 10000 : 0) + (s.res || 0) + statBonus(o.stats, s);
    const pb = pictureBonus(o.picture || 'auto', k, o.screen);
    n += pb > 0 && oftenFails(o.stats, s) ? 0 : pb;
    if (o.trusted !== false) n += groupBonus(s);
    if (o.canPlay) { const p = o.canPlay(s); n += p === 0 ? -5000 : p === 1 ? -100 : 0; }
    return n;
  }
  /** Drops what should never be offered (cams, over the quality cap, a picture the setting rules out). */
  function keep(s, opts) {
    const o = opts || {};
    if (s.junk) return false;
    if (o.maxQuality && s.res && s.res > o.maxQuality) return false;
    return keepPicture(o.picture || 'auto', pictureKind(s), o.screen);
  }
  /**
   * Every source worth offering, best first: ready ones (by score), then torrents TorBox would have to
   * fetch first (most seeders). Each gets .score, .kind and its tags for the list.
   */
  function rank(list, opts) {
    const kept = list.filter((s) => (s.url || s.torrent) && keep(s, opts));
    const ready = kept.filter((s) => s.cached).map((s) => Object.assign({}, s, { score: score(s, opts), kind: pictureKind(s) }));
    const later = kept.filter((s) => !s.cached && s.torrent).map((s) => Object.assign({}, s, { score: 0, kind: pictureKind(s) }));
    ready.sort((a, b) => b.score - a.score || (b.gb || 0) - (a.gb || 0));
    later.sort((a, b) => (b.seeds || 0) - (a.seeds || 0) || (b.res || 0) - (a.res || 0));
    return { ready, later, all: ready.concat(later) };
  }

  /**
   * What to start with (the TV's "same source", then the best). [last] is what played last for this
   * title: {key, addon, res, binge, video: 'id of the episode'}. [list] is from rank().ready, best first.
   */
  function choose(list, last, videoId) {
    if (!list.length) return null;
    if (last) {
      const sameFile = last.videoId === videoId && last.key ? list.find((s) => s.hash === last.key) : null;
      if (sameFile) return sameFile;
      const group = last.binge ? list.find((s) => s.binge && s.binge === last.binge) : null;
      if (group) return group;
      const sameAddon = list.find((s) => s.source === last.addon && s.res === last.res);
      if (sameAddon) return sameAddon;
    }
    return list[0];
  }

  const api = { groupOf, pictureKind, loadGroups, tier, groupLabel, groupBonus, statBonus, statNote, oftenFails, record, PICTURE, score, keep, rank, choose };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; else root.AxonSources = api;
})(typeof window !== 'undefined' ? window : globalThis);
