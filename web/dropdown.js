'use strict';
/* Axon's own drop-downs. Every <select> on a page keeps working as it is (its value, its "change"), but what you see
 * and click is a button and a menu in Axon's look: dark, rounded, a tick by the current choice, a search box when the
 * list is long, and the arrow keys, Return and Esc. */
(function () {
  const chev = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 9l6 6 6-6"/></svg>';
  const tick = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';
  const valueOf = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value');
  let open = null;   // { sel, btn, menu, list, items, at, search }

  function label(sel) { const o = sel.options[sel.selectedIndex]; return o ? o.textContent : ''; }
  function sync(sel) { const b = sel._dd; if (b) { b.firstElementChild.textContent = label(sel); b.disabled = sel.disabled; } }

  function dress(sel) {
    if (sel._dd || sel.multiple) return;
    const b = document.createElement('button');
    b.type = 'button'; b.className = 'dd';
    b.innerHTML = '<span></span>' + chev;
    b.setAttribute('aria-haspopup', 'listbox'); b.setAttribute('aria-expanded', 'false');
    const l = sel.labels && sel.labels[0];
    if (l) b.setAttribute('aria-label', (l.querySelector('b') || l).textContent.trim());
    sel._dd = b;
    sel.classList.add('ddsel'); sel.tabIndex = -1; sel.setAttribute('aria-hidden', 'true');
    sel.insertAdjacentElement('afterend', b);
    // Set from the page's own code: the button follows.
    Object.defineProperty(sel, 'value', { configurable: true, get() { return valueOf.get.call(sel); }, set(v) { valueOf.set.call(sel, v); sync(sel); } });
    sel.addEventListener('change', () => sync(sel));
    sel.addEventListener('focus', () => b.focus());   // its label was clicked
    b.onclick = () => (open && open.sel === sel ? close() : show(sel));
    b.onkeydown = (e) => { if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); e.stopPropagation(); show(sel); } };
    new MutationObserver(() => sync(sel)).observe(sel, { childList: true, subtree: true, attributes: true, attributeFilter: ['disabled'] });
    sync(sel);
  }

  function close(back = true) {
    if (!open) return;
    const { btn, menu } = open;
    open = null;
    menu.remove();
    btn.setAttribute('aria-expanded', 'false'); btn.classList.remove('open');
    if (back && btn.isConnected) btn.focus({ preventScroll: true });
  }
  function choose(i) {
    const { sel } = open;
    const changed = sel.selectedIndex !== i;
    if (changed) sel.selectedIndex = i;
    sync(sel);
    close();
    if (changed) sel.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function mark(n, scroll = true) {
    const it = open.items; if (!it.length) { open.at = -1; return; }
    open.at = Math.max(0, Math.min(it.length - 1, n));
    it.forEach((el, i) => el.classList.toggle('at', i === open.at));
    if (!scroll) return;
    const el = it[open.at], box = open.list;
    if (el.offsetTop < box.scrollTop) box.scrollTop = el.offsetTop - 6;
    else if (el.offsetTop + el.offsetHeight > box.scrollTop + box.clientHeight) box.scrollTop = el.offsetTop + el.offsetHeight - box.clientHeight + 6;
  }
  function fill(words) {
    const { sel, list } = open;
    const w = words.trim().toLowerCase();
    list.textContent = '';
    open.items = [];
    [...sel.options].forEach((o, i) => {
      if (w && !o.textContent.toLowerCase().includes(w)) return;
      const el = document.createElement('div');
      el.className = 'ddopt' + (i === sel.selectedIndex ? ' on' : '');
      el.setAttribute('role', 'option'); el.setAttribute('aria-selected', String(i === sel.selectedIndex));
      el.innerHTML = `<i>${i === sel.selectedIndex ? tick : ''}</i><span></span>`;
      el.lastElementChild.textContent = o.textContent;
      el.dataset.i = i;
      el.onclick = () => choose(i);
      const n = open.items.length;
      el.onpointermove = () => { if (open && open.at !== n) mark(n, false); };
      open.items.push(el); list.appendChild(el);
    });
    if (!open.items.length) { const p = document.createElement('p'); p.className = 'ddnone'; p.textContent = 'No match'; list.appendChild(p); }
  }
  function show(sel) {
    close(false);
    const btn = sel._dd; if (sel.disabled) return;
    const menu = document.createElement('div'); menu.className = 'ddmenu';
    const list = document.createElement('div'); list.className = 'ddlist'; list.setAttribute('role', 'listbox');
    open = { sel, btn, menu, list, items: [], at: -1, search: null, typed: '', typedAt: 0 };
    if (sel.options.length > 12) {
      const s = document.createElement('input');
      s.type = 'text'; s.className = 'ddsearch'; s.placeholder = 'Search'; s.autocomplete = 'off'; s.spellcheck = false; s.setAttribute('aria-label', 'Search the list');
      s.oninput = () => { fill(s.value); mark(0); };
      open.search = s; menu.appendChild(s);
    }
    menu.appendChild(list);
    // Inside the player (which can be full screen on its own) it has to be part of the player to be seen.
    (btn.closest('.pl') || document.body).appendChild(menu);
    fill('');
    // Below the button, or above it where there's more room.
    const r = btn.getBoundingClientRect(), under = innerHeight - r.bottom - 14, over = r.top - 14;
    const up = under < 220 && over > under;
    menu.style.minWidth = r.width + 'px';
    menu.style.maxHeight = Math.max(140, Math.min(360, up ? over : under)) + 'px';
    if (up) { menu.style.bottom = innerHeight - r.top + 6 + 'px'; menu.classList.add('up'); } else menu.style.top = r.bottom + 6 + 'px';
    // Lined up with the button's left edge, or its right one for a button at the end of a row.
    const left = btn.closest('.srow, .srows') ? r.right - menu.offsetWidth : r.left;
    menu.style.left = Math.max(8, Math.min(left, innerWidth - menu.offsetWidth - 8)) + 'px';
    btn.setAttribute('aria-expanded', 'true'); btn.classList.add('open');
    mark(Math.max(0, open.items.findIndex((x) => x.classList.contains('on'))));
    if (open.search && matchMedia('(pointer: fine)').matches) open.search.focus({ preventScroll: true });
  }

  // Before anything else on the page sees a key (the player's shortcuts, Esc closing a sheet).
  window.addEventListener('keydown', (e) => {
    if (!open) return;
    if (!open.sel.isConnected) { close(false); return; }
    if (e.metaKey || e.ctrlKey) return;
    e.stopImmediatePropagation();
    const k = e.key, eat = () => e.preventDefault();
    if (k === 'Escape' || k === 'Tab') { eat(); close(); }
    else if (k === 'ArrowDown') { eat(); mark(open.at + 1); }
    else if (k === 'ArrowUp') { eat(); mark(open.at - 1); }
    else if (k === 'Home' && !open.search) { eat(); mark(0); }
    else if (k === 'End' && !open.search) { eat(); mark(1e9); }
    else if (k === 'Enter' || (k === ' ' && !open.search)) { eat(); if (open.at >= 0 && open.items[open.at]) choose(Number(open.items[open.at].dataset.i)); }
    else if (!open.search && k.length === 1) {
      // Typing goes to the first choice that starts with it.
      const now = Date.now(); open.typed = (now - open.typedAt > 800 ? '' : open.typed) + k.toLowerCase(); open.typedAt = now;
      const n = open.items.findIndex((x) => x.textContent.trim().toLowerCase().startsWith(open.typed));
      if (n >= 0) mark(n);
    }
  }, true);
  // A click anywhere else only closes the menu, as on a Mac.
  window.addEventListener('pointerdown', (e) => {
    if (!open || open.menu.contains(e.target) || open.btn.contains(e.target)) return;
    close(false);
    const eat = (c) => { c.stopImmediatePropagation(); c.preventDefault(); };
    window.addEventListener('click', eat, { capture: true, once: true });
    setTimeout(() => window.removeEventListener('click', eat, true), 400);
  }, true);
  window.addEventListener('scroll', (e) => { if (open && !(e.target instanceof Node && open.menu.contains(e.target))) close(false); }, true);
  window.addEventListener('resize', () => close(false));
  window.addEventListener('hashchange', () => close(false));

  const all = (n) => { if (n.nodeType !== 1) return; if (n.tagName === 'SELECT') dress(n); else n.querySelectorAll('select').forEach(dress); };
  new MutationObserver((ms) => {
    ms.forEach((m) => m.addedNodes.forEach(all));
    if (open && !open.sel.isConnected) close(false);
  }).observe(document.body, { childList: true, subtree: true });
  all(document.body);
})();
