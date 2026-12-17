'use strict';
// Big-screen touches for a Mac (or an iPad with a keyboard): arrow buttons beside each row and
// keyboard shortcuts. A phone has no mouse or keyboard, so none of this runs there.
(function () {
  const wide = window.matchMedia('(min-width: 1000px) and (hover: hover) and (pointer: fine)');
  const chevron = (d) => `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="${d}"/></svg>`;

  // ---- arrows beside the rows
  function sync(w) {
    const row = w.querySelector('.row'); if (!row) return;
    w.querySelector('.rarrow.l').hidden = row.scrollLeft < 8;
    w.querySelector('.rarrow.r').hidden = row.scrollLeft + row.clientWidth > row.scrollWidth - 8;
  }
  function wrap(row) {
    if (row.parentElement.classList.contains('rw')) return row.parentElement;
    const w = document.createElement('div');
    w.className = 'rw';
    row.parentElement.insertBefore(w, row);
    w.appendChild(row);
    for (const side of ['l', 'r']) {
      const b = document.createElement('button');
      b.type = 'button'; b.className = 'rarrow ' + side;
      b.setAttribute('aria-label', side === 'l' ? 'Scroll left' : 'Scroll right');
      b.innerHTML = chevron(side === 'l' ? 'M15 5l-7 7 7 7' : 'M9 5l7 7-7 7');
      b.onclick = () => row.scrollBy({ left: (side === 'l' ? -1 : 1) * Math.max(320, row.clientWidth * 0.85), behavior: 'smooth' });
      w.appendChild(b);
    }
    row.addEventListener('scroll', () => sync(w), { passive: true });
    return w;
  }
  let queued = false;
  function decorate() {
    queued = false;
    if (!wide.matches) return;
    document.querySelectorAll('#view .row').forEach((row) => sync(wrap(row)));
  }
  const queue = () => { if (!queued) { queued = true; requestAnimationFrame(decorate); } };
  new MutationObserver(queue).observe(document.getElementById('view'), { childList: true, subtree: true });
  window.addEventListener('resize', queue);
  if (wide.addEventListener) wide.addEventListener('change', queue);
  queue();

  // ---- keyboard
  const typing = (t) => t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable);
  function goSearch() {
    if (location.hash !== '#/search') location.hash = '#/search';
    setTimeout(() => { const q = document.getElementById('q'); if (q) { q.focus(); q.select(); } }, 80);
  }
  function fullscreen(v) {
    const shell = window.__TAURI__ && window.__TAURI__.window && window.__TAURI__.window.getCurrentWindow;
    if (document.fullscreenElement) { document.exitFullscreen(); return; }
    if (v.requestFullscreen) { v.requestFullscreen().catch(() => {}); return; }
    if (v.webkitEnterFullscreen) { v.webkitEnterFullscreen(); return; }
    if (shell) { const w = shell(); w.isFullscreen().then((on) => w.setFullscreen(!on)).catch(() => {}); }
  }
  document.addEventListener('keydown', (e) => {
    const k = e.key;
    if ((e.metaKey || e.ctrlKey) && k.toLowerCase() === 'k') { e.preventDefault(); goSearch(); return; }
    if (e.metaKey || e.ctrlKey || e.altKey) return;
    if (k === 'Escape') { const s = document.getElementById('sheet'); if (s && s.classList.contains('open')) { closeSheet(); } return; }
    if (typing(e.target)) return;
    if (k === '/') { e.preventDefault(); goSearch(); return; }
    const v = document.getElementById('vid');
    if (!v || !v.isConnected) return;
    const key = k.toLowerCase();
    if (k === ' ' || key === 'k') { e.preventDefault(); if (v.paused) v.play().catch(() => {}); else v.pause(); }
    else if (key === 'f') { e.preventDefault(); fullscreen(v); }
    else if (key === 'm') { v.muted = !v.muted; }
    else if (key === 'j' || k === 'ArrowLeft') { e.preventDefault(); v.currentTime = Math.max(0, v.currentTime - (key === 'j' ? 10 : 5)); }
    else if (key === 'l' || k === 'ArrowRight') { e.preventDefault(); v.currentTime = Math.min(v.duration || 1e9, v.currentTime + (key === 'l' ? 10 : 5)); }
    else if (k === 'ArrowUp') { e.preventDefault(); v.volume = Math.min(1, v.volume + 0.1); }
    else if (k === 'ArrowDown') { e.preventDefault(); v.volume = Math.max(0, v.volume - 0.1); }
  });
})();
