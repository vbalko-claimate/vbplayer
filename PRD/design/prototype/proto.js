/* Prototyp TV rozhraní. S daty mluví jen přes kontrakt (contract/TvBackend.kt), o mocku nic neví. */
(function (root) {
  'use strict';
  ICONS.mic = 'M128 176a48 48 0 0 0 48-48V64a48 48 0 0 0-96 0v64a48 48 0 0 0 48 48m80-48a8 8 0 0 0-16 0a64 64 0 0 1-128 0a8 8 0 0 0-16 0a80 80 0 0 0 72 79.6V240a8 8 0 0 0 16 0v-32.4a80 80 0 0 0 72-79.6';
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
  const ico = (n) => `<svg class="ico" viewBox="0 0 256 256" aria-hidden="true"><path d="${ICONS[n]}"/></svg>`;
  const LOGO = '<svg viewBox="0 0 64 64" aria-hidden="true"><defs><linearGradient id="lg" x2="1" y2="1"><stop stop-color="#ffb347"/><stop offset=".5" stop-color="#ff5a36"/><stop offset="1" stop-color="#e0245e"/></linearGradient></defs><circle cx="32" cy="32" r="22" fill="none" stroke="url(#lg)" stroke-width="7" stroke-linecap="round" stroke-dasharray="117 21" transform="rotate(-50 32 32)"/><path d="M27.5 22.8 41.3 32 27.5 41.3z" fill="#fff" stroke="#fff" stroke-width="2.8" stroke-linejoin="round"/></svg>';
  const LANG = { cs: 'Čeština', sk: 'Slovenština', en: 'Angličtina' }, QUAL = { UHD: '4K', FHD: 'Full HD', HD: 'HD', SD: 'SD' };
  // Texty chyb vlastní UI, backend posílá jen kód.
  const ERR = { OFFLINE: ['Televize není připojená k internetu', 'Zkontrolujte Wi-Fi nebo kabel. Jakmile bude síť, zkuste to znovu.'], TIMEOUT: ['Služba neodpovídá', 'Trvá to déle než obvykle.'], SERVICE_DOWN: ['Služba má výpadek', 'Na vaší straně je vše v pořádku. Zkuste to za chvíli.'], SERVER_UNREACHABLE: ['Server není dostupný', 'Zkontrolujte, že běží domácí server a jste ve stejné síti.'], SOURCE_DENIED: ['Zdroj odmítl přístup', 'Opravte ho v nastavení serveru.'], DEVICE_REVOKED: ['Televize byla odpojena', 'Spárujte ji prosím znovu.'], RATE_LIMITED: ['Příliš mnoho dotazů', 'Zkuste to za chvíli.'], NOT_FOUND: ['Titul už není v nabídce', ''], NO_STREAM: ['Titul teď nejde přehrát', 'Zdroj videa není dostupný. Ostatní tituly fungují.'], UNSUPPORTED: ['Tuhle funkci zdroj neumí', ''], INTERNAL: ['Něco se pokazilo', 'Zkuste to prosím znovu.'] };
  const dur = (ms) => { const m = Math.round(ms / 60000); return m >= 60 ? `${Math.floor(m / 60)} h ${m % 60} min` : `${m} min`; };
  const clock = (ms) => { const s = Math.max(0, Math.floor(ms / 1000)), p = (n) => String(n).padStart(2, '0'); return s >= 3600 ? `${Math.floor(s / 3600)}:${p(Math.floor(s / 60) % 60)}:${p(s % 60)}` : `${Math.floor(s / 60)}:${p(s % 60)}`; };
  const seasons = (n) => (n < 5 ? `${n} série` : `${n} sérií`);
  const epName = (t) => `${t.episode.season}. série, ${t.episode.number}. díl`;
  const rating = (x) => x.toFixed(1).replace('.', ',');
  /** Zdroj nemusí uvést jazyk ani kvalitu. */
  const variantName = (v) => [v.audio && (LANG[v.audio] || v.audio.toUpperCase()), v.quality ? QUAL[v.quality] : v.qualityLabel].filter(Boolean).join(' · ') || 'Neznámá kvalita';
  const left = (t) => (t.progress.type === 'Partial' ? `Zbývá ${dur(t.progress.durationMs - t.progress.positionMs)}` : '');

  function mount(host, backend, hooks = {}) {
    const caps = new Set(backend.contract.capabilities);
    host.classList.add('tv');
    host.innerHTML = `<div class="stage" tabindex="0" role="application" aria-label="Prototyp televizní aplikace. Ovládání šipkami, Enter a Backspace."><div class="views"></div><div class="rail"><nav data-g="rail" data-axis="y"></nav></div><div class="overs"></div><div class="toast" role="status"></div><div class="safe" hidden></div><div class="sr" aria-live="polite"></div></div>`;
    const $ = (s, e = host) => e.querySelector(s), $$ = (s, e = host) => [...e.querySelectorAll(s)];
    const stage = $('.stage'), views = $('.views'), rail = $('.rail'), overs = $('.overs'), toastEl = $('.toast'), live = $('.sr');
    const fit = new ResizeObserver(() => { stage.style.transform = `scale(${host.clientWidth / 960})`; }); fit.observe(host);

    let cur = null, tab = 'home', closed = false, setup = null, leaving = null;
    const tabs = {}, stack = [], overlays = [];
    const session = () => backend.session.state.value;
    const top = () => setup || stack.at(-1) || tabs[tab];
    const explain = (t) => hooks.onExplain?.(t);
    let toastT; const toast = (t) => { toastEl.textContent = t; toastEl.classList.add('show'); clearTimeout(toastT); toastT = setTimeout(() => toastEl.classList.remove('show'), 2600); };

    // ───────── fokus: obrazovka je sloupec zón, zóna si pamatuje poslední prvek
    const scopeEl = () => overlays.at(-1)?.el || (cur && rail.contains(cur) ? rail : top().el);
    const items = (g) => $$('.f', g);
    const seen = (f) => !!f?.isConnected && !!f.offsetParent;
    const groups = (e) => $$('[data-g]', e).filter((g) => items(g).some(seen));
    const byKey = (g, k) => items(g).find((f) => f.dataset.k === k);
    function enter(g, from) { const l = items(g); if (!l.length) return false; focus(byKey(g, g.dataset.last) || $('.f.def', g) || (from === 'up' && g.dataset.axis === 'y' ? l.at(-1) : l[0])); return true; }
    function focus(el, quiet) {
      if (!el) return;
      $$('.f.on', stage).forEach((f) => f.classList.remove('on')); cur = el; el.classList.add('on');
      const g = el.closest('[data-g]'); g.dataset.last = el.dataset.k;
      rail.classList.toggle('open', rail.contains(el));
      if (!rail.contains(el) && !overlays.length) top().last = el;
      scroll(el, g); top().onFocus?.(el, g);
      live.textContent = el.dataset.say || el.textContent.trim();
      if (!quiet) explain(RULES[g.dataset.g.split(':')[0]] || '');
    }
    const offset = (el, to) => { let y = 0; for (let e = el; e && e !== to; e = e.offsetParent) y += e.offsetTop; return y; };
    function scroll(el, g) {
      const tr = el.closest('.track');
      if (tr) { const view = 960 - 112 - 48, max = Math.max(0, tr.scrollWidth - 48 - view); tr.style.transform = `translateX(${-Math.min(max, Math.max(0, el.offsetLeft))}px)`; }
      const vs = el.closest('.vs'); if (!vs) return;
      const h = vs.parentElement.clientHeight, z = el.closest('.zone'); let y = -(vs.dataset.y || 0);
      if (g.dataset.top != null) y = offset(z || g, vs) - +g.dataset.top;
      else { const a = offset(el, vs), b = a + el.offsetHeight, mt = 44, mb = +(vs.dataset.mb || 40); if (a - mt < y) y = a - mt; if (b + mb > y + h) y = b + mb - h; }
      y = Math.max(0, y); if (g.dataset.home != null) y = 0;
      vs.dataset.y = -y; vs.style.transform = `translateY(${-y}px)`;
    }
    const bump = (d) => { if (!cur) return; const c = 'bump-' + (d === 'left' || d === 'right' ? 'x' : 'y'); cur.classList.remove(c); void cur.offsetWidth; cur.classList.add(c); };
    /** Fokus nesmí nikdy zmizet: poslední prvek → první zóna → lišta. */
    function ensure() {
      if (seen(cur) && scopeEl().contains(cur)) return;
      const s = overlays.at(-1)?.el || top().el, l = top().last;
      if (!overlays.length && seen(l) && s.contains(l)) return focus(l, true);
      const g = groups(s)[0]; if (g) return enter(g);
      if (!rail.hidden) focus($('.f.sel', rail), true); // přehrávač při načítání nemá co zaměřit, funguje jen Zpět
    }
    function move(d) {
      const g = cur.closest('[data-g]'), l = items(g), i = l.indexOf(cur), ax = g.dataset.axis, inRail = rail.contains(cur);
      if (inRail && d === 'right') { const s = top(); if (seen(s.last)) return focus(s.last); const f = groups(s.el)[0]; return f ? enter(f) : bump(d); }
      const h = d === 'left' || d === 'right', s = d === 'right' || d === 'down' ? 1 : -1; let n = null;
      if (ax === 'x' && h) n = l[i + s]; else if (ax === 'y' && !h) n = l[i + s];
      else if (ax === 'grid') { const c = +g.dataset.cols, row = Math.floor(i / c); if (h) { if (Math.floor((i + s) / c) === row) n = l[i + s]; } else if (s < 0) n = l[i - c]; else if (Math.floor((l.length - 1) / c) > row) n = l[Math.min(i + c, l.length - 1)]; }
      if (n) return focus(n);
      if (h) {
        const side = g.dataset[d]; const t = side && $(`[data-g="${side}"]`, scopeEl()); if (t && items(t).length) return enter(t);
        if (d === 'left' && !overlays.length && !inRail && !stack.length && !setup) return focus($('.f.sel', rail));
        return bump(d);
      }
      if (g.dataset[d === 'up' ? 'noup' : 'nodown'] != null) return bump(d);
      const gs = groups(scopeEl()), t = gs[gs.indexOf(g) + s]; return t ? enter(t, d) : bump(d);
    }
    // ───────── klávesy: OK krátce = akce, OK podržet = možnosti
    let okT = 0, okHeld = false, okDown = false;
    function keyDown(k, repeat) {
      if (closed) { if (k === 'ok' && !repeat) reopen(); return; }
      const s = top(); if (!overlays.length && s.key?.(k, repeat)) return;
      if (k === 'back') { if (!repeat) back(); return; }
      if (k === 'play') return;
      if (k === 'ok') { if (repeat || okDown) return; okDown = true; okHeld = false; okT = setTimeout(() => { okHeld = true; hold(cur); }, 500); return; }
      ensure(); if (cur) move(k);
    }
    function keyUp(k) { if (closed) return; if (!overlays.length && top().keyup?.(k)) return; if (k !== 'ok' || !okDown) return; okDown = false; clearTimeout(okT); if (!okHeld) click(cur); }
    const click = (el) => { if (el?.isConnected) el._act?.() ?? top().act?.(el); };
    const hold = (el) => { const t = el && card(el); if (t) menu(t, el); };
    function back() {
      if (overlays.length) return closeOver();
      const s = top();
      if (s.back?.()) return;
      if (setup) return close('Bez spárování není kam se vrátit, Zpět proto aplikaci zavře.');
      if (stack.length) return pop();
      if (!rail.contains(cur)) { explain(RULES.backrail); return focus($('.f.sel', rail), true); }
      if (tab !== 'home') { go('home'); focus($('.f.sel', rail), true); explain('Zpět na liště vede na Domů. Domů je první i poslední obrazovka aplikace.'); return; }
      close('Zpět na Domů zavře aplikaci bez dotazu. Dialog „Opravdu odejít?“ Google výslovně nedoporučuje.');
    }
    function close(why) {
      closed = true; const d = document.createElement('div'); d.className = 'gtv'; d.innerHTML = '<p class="t28">Plocha Google TV</p><p class="t16">Aplikace se zavřela hned, bez potvrzení. OK ji otevře znovu.</p><span class="pill on">Otevřít VBPlayer</span>'; d.onclick = reopen; stage.append(d);
      explain(why);
    }
    function reopen() { closed = false; $('.gtv')?.remove(); if (setup) { cur = null; return ensure(); } go('home'); const g = groups(top().el)[0]; if (g) enter(g); }

    // ───────── navigace
    const TABS = [['search', 'Hledat', 'magnifying-glass'], ['home', 'Domů', 'house'], ['movies', 'Filmy', 'film-slate'], ['series', 'Seriály', 'television-simple'], ['my', 'Můj seznam', 'bookmark-simple'], ['settings', 'Nastavení', 'gear']];
    function drawRail() { const n = $('nav', rail), was = cur && rail.contains(cur); n.innerHTML = `<div class="logo">${LOGO}<span>VBPlayer</span></div><div class="sp"></div>` + TABS.map(([k, l, i]) => (k === 'settings' ? '<div class="sp"></div>' : '') + `<div class="f${k === tab ? ' sel' : ''}" data-k="${k}">${ico(i)}<span>${l}</span></div>`).join(''); items(n).forEach((f) => { f._act = () => { const same = f.dataset.k === tab; go(f.dataset.k); if (same && top().last?.isConnected) return focus(top().last) ?? true; intoContent(); return true; }; }); if (was) focus($('.f.sel', n), true); }
    function intoContent() { const s = top(); const f = () => { const g = groups(s.el)[0]; if (g) { s.last?.isConnected ? focus(s.last) : enter(g); return true; } }; if (!f()) s.wantFocus = true; }
    function go(k) {
      tab = k; $$('.f', rail).forEach((f) => f.classList.toggle('sel', f.dataset.k === k));
      if (!tabs[k]) { tabs[k] = SCREENS[k](); views.append(tabs[k].el); }
      show();
    }
    function show() { const t = top(); [...Object.values(tabs), ...stack, ...(setup ? [setup] : [])].forEach((s) => { s.el.hidden = s !== t; }); rail.hidden = stack.length > 0 || !!setup; t.shown?.(); }
    function push(s) { views.append(s.el); stack.push(s); show(); const g = groups(s.el)[0]; if (g) enter(g); else { cur?.classList.remove('on'); cur = null; } }
    function pop() { const s = stack.pop(); s.gone?.(); s.el.remove(); show(); cur = null; ensure(); explain('Zpět vrátí fokus přesně na kartu, ze které jste odešli.'); }
    const mk = (cls = '') => { const e = document.createElement('div'); e.className = 'scr ' + cls; return e; };
    /** Data dorazila: když divák čeká na obsah, dostane fokus. Jinak se fokus nehýbe. */
    const arrived = (s) => { if (s !== top() || closed) return; if (s.wantFocus) { s.wantFocus = false; const g = groups(s.el)[0]; if (g) enter(g); } else ensure(); };

    // ───────── stavební prvky
    const reg = new WeakMap(); const card = (el) => reg.get(el);
    const bar = (t) => (t.progress.type === 'Partial' ? `<div class="bar"><i style="width:${(100 * t.progress.positionMs) / t.progress.durationMs}%"></i></div>` : '');
    const say = (t) => [t.title, t.episode && epName(t), left(t)].filter(Boolean).join(', ');
    function cardHtml(t, layout, play) {
      if (layout === 'WIDE') { const sub = t.episode ? `${epName(t)}${t.progress.type === 'Partial' ? ' · ' + left(t).toLowerCase() : ''}` : left(t) || t.year; return `<div class="f card wide" data-k="${t.id}" data-say="${esc(say(t))}"><div class="pic" style='background-image:${ART.wide(t.art)}'>${play ? `<div class="go"><i>${ico('play')}</i></div>` : ''}${t.progress.type === 'Finished' ? `<div class="flag">${ico('check')}</div>` : ''}${bar(t)}</div><div class="cap"><b class="one">${esc(play && t.episode ? t.title : t.episode ? `${t.episode.number}. ${t.episode.name}` : t.title)}</b><span class="one">${esc(play ? sub : t.episode ? (left(t) || dur(t.durationMs)) : sub)}</span></div></div>`; }
      return `<div class="f card poster ${t.progress.type === 'Partial' ? 'has' : ''}" data-k="${t.id}" data-say="${esc(say(t))}"><div class="pic" style='background-image:${ART.poster(t.art)}'><div class="nm">${esc(t.title)}</div>${t.watchlisted ? `<div class="flag">${ico('bookmark-simple')}</div>` : ''}${bar(t)}</div></div>`;
    }
    const wire = (g, list, act, ctx) => items(g).forEach((f, i) => { reg.set(f, list[i]); f._ctx = ctx; f._act = () => { act(list[i]); return true; }; });
    const meta = (t) => `<div class="meta">${[t.kind === 'SERIES' ? 'Seriál' : t.kind === 'MOVIE' ? 'Film' : epName(t), t.year, t.kind === 'SERIES' ? t.seasonCount && seasons(t.seasonCount) : t.durationMs && dur(t.durationMs)].filter(Boolean).map((x) => `<span>${esc(x)}</span>`).join('<span>·</span>')}${t.rating == null ? '' : `<span><b class="${t.rating >= 7 ? 'hi' : 'md'}">${rating(t.rating)}</b> z 10</span>`}</div>`;
    const pill = (k, label, icon, cls = '') => `<div class="f pill ${cls}" data-k="${k}">${icon ? ico(icon) : ''}${esc(label)}</div>`;
    const stateBox = (code, btn = 'Zkusit znovu', i = 'arrow-counter-clockwise') => `<div class="state"><p class="t28">${ERR[code][0]}</p><p class="t16">${ERR[code][1]}</p><div data-g="state" data-axis="x">${pill('retry', btn, i)}</div></div>`;
    const skeleton = (n, w, h) => Array.from({ length: n }, () => `<div class="sk" style="width:${w}px;height:${h}px;flex:none"></div>`).join('');

    // ───────── překryvy: vždy zamknou fokus a po zavření ho vrátí
    function open(html, after) { const e = document.createElement('div'); e.className = 'over'; e.innerHTML = html; overs.append(e); const o = { el: e, ret: cur }; overlays.push(o); after?.(e); const g = groups(e)[0]; if (g) enter(g); return o; }
    function closeOver() { const o = overlays.pop(); if (!o) return; o.el.remove(); o.closed?.(); cur?.classList.remove('on'); cur = null; if (o.ret?.isConnected && !o.stay) focus(o.ret, true); else if (!o.stay) ensure(); }
    function panel(title, opts, grid) {
      open(`<div class="panel${grid ? ' broad' : ''}"><h3 class="t20">${esc(title)}</h3><div class="${grid ? 'gg' : 'port'}" ${grid ? 'data-g="panel" data-axis="grid" data-cols="4"' : 'style="inset:82px 48px 27px 24px"'}>${grid ? '' : '<div class="vs" data-g="panel" data-axis="y">'}${opts.map((o, i) => `<div class="f row ${o.sel ? 'def cur' : ''}" data-k="${i}">${o.icon ? ico(o.icon) : ''}<div class="g"><div>${esc(o.label)}</div>${o.sub ? `<div class="t14">${esc(o.sub)}</div>` : ''}</div>${o.sel && !grid ? `<span class="ck">${ico('check')}</span>` : ''}</div>`).join('')}${grid ? '' : '</div>'}</div></div>`, (e) => $$('.f', e).forEach((f, i) => { f._act = () => { closeOver(); opts[i].act(); return true; }; }));
    }
    function confirm(title, text, yes, act) { open(`<div class="dialog"><p class="t20">${title}</p><p class="t16">${text}</p><div class="btns" data-g="dialog" data-axis="x">${pill('no', 'Zrušit')}${pill('yes', yes)}</div></div>`, (e) => { $('[data-k=no]', e)._act = () => { closeOver(); return true; }; $('[data-k=yes]', e)._act = () => { closeOver(); act(); return true; }; }); }
    const failToast = (o) => toast(ERR[o.error.code][0]);
    async function setWanted(t, v, done) { done?.(v); const o = await backend.library.setWatchlisted(t.id, v); if (!o.ok) { done?.(!v); failToast(o); } else toast(v ? 'Přidáno do Chci vidět' : 'Odebráno z Chci vidět'); }
    function menu(t, el) {
      const opts = [], partial = t.progress.type === 'Partial';
      if (t.kind !== 'SERIES') { opts.push({ label: partial ? 'Pokračovat' : 'Přehrát', sub: left(t), icon: 'play', act: () => play(t, 'RESUME') }); if (partial) opts.push({ label: 'Přehrát od začátku', icon: 'arrow-counter-clockwise', act: () => play(t, 'BEGINNING') }); }
      if (el._ctx !== 'episodes') opts.push({ label: t.episode ? 'Otevřít seriál' : 'Podrobnosti', icon: 'info', act: () => detail(t) });
      if (caps.has('WATCHLIST') && t.watchlisted != null && !t.episode) opts.push({ label: t.watchlisted ? 'Odebrat z Chci vidět' : 'Přidat do Chci vidět', icon: 'bookmark-simple', act: () => setWanted(t, !t.watchlisted, (v) => { t.watchlisted = v; }) });
      if (el._ctx === 'continue' || el._ctx === 'finished') opts.push({ label: 'Odebrat z historie', sub: t.episode ? 'Zapomene i zhlédnuté díly' : '', icon: 'clock-counter-clockwise', act: async () => { const o = await backend.library.removeFromHistory(t.id); o.ok ? toast('Odebráno z historie') : failToast(o); } });
      panel(t.title, opts);
    }

    // ───────── obrazovky
    function homeScreen() {
      const el = mk(); el.innerHTML = '<div class="back"></div><div class="hero" style="position:absolute;left:112px;top:34px;width:600px"></div><div class="port" style="top:250px"><div class="vs"></div></div><div class="box"></div>';
      const vs = $('.vs', el), hero = $('.hero', el), bg = $('.back', el), box = $('.box', el), prev = new Map(); let off, t, shown;
      const s = { el, onFocus(f) { const c = card(f); if (!c || rail.contains(f)) return; clearTimeout(t); t = setTimeout(() => paint(c), shown ? 140 : 0); }, gone: () => off?.() };
      function paint(c) { shown = c; bg.style.backgroundImage = ART.wide(c.art); hero.innerHTML = `<p class="${c.title.length > 20 ? 't28' : 't40'} one">${esc(c.title)}</p><div style="margin:10px 0 9px">${meta(c)}</div><p class="t14 one" style="margin-bottom:9px;color:var(--ink)">${esc(c.reason ? c.reason + ' · ' : '')}${esc(c.genres.join(', '))}</p><p class="t16 three">${esc(c.synopsis)}</p>`; }
      function start() {
        off?.(); prev.clear(); vs.innerHTML = ''; box.innerHTML = '';
        off = backend.catalog.home().observe((shelves) => {
          const allFailed = shelves.every((x) => x.content.type === 'Failed');
          $('.port', el).style.display = allFailed ? 'none' : '';
          if (allFailed) { if (!box.innerHTML) { hero.innerHTML = ''; bg.style.backgroundImage = 'none'; box.innerHTML = stateBox(shelves[0].content.error.code); $('.f', box)._act = () => { s.wantFocus = true; start(); return true; }; } return arrived(s); }
          box.innerHTML = '';
          shelves.forEach((sh) => {
            const sig = JSON.stringify(sh.content); if (prev.get(sh.id) === sig) return; prev.set(sh.id, sig);
            let z = $(`[data-z="${sh.id}"]`, vs); if (!z) { z = document.createElement('div'); z.className = 'zone'; z.dataset.z = sh.id; z.style.paddingBottom = '26px'; vs.append(z); }
            const had = cur && z.contains(cur), key = had && cur.dataset.k, at = had ? items(z).indexOf(cur) : 0, c = sh.content, wide = sh.layout === 'WIDE', last = $('[data-g]', z)?.dataset.last;
            const wrap = (inner) => `<h3 class="t20">${esc(sh.title)}</h3><div class="track" data-g="shelf:${sh.id}" data-axis="x" data-top="0" ${last ? `data-last="${last}"` : ''}>${inner}</div>`;
            z.hidden = c.type === 'Empty';
            z.innerHTML = c.type === 'Empty' ? '' : c.type === 'Loading' ? wrap(`<div class="f card ${wide ? 'wide' : 'poster'}" data-k="load" data-say="Načítám ${esc(sh.title)}"><div class="pic sk"></div>${wide ? '<div class="cap"><span>Načítám…</span></div>' : ''}</div>` + skeleton(5, wide ? 256 : 120, wide ? 144 : 180)) : c.type === 'Failed' ? wrap(`<div class="f tile" data-k="retry">${ico('arrow-counter-clockwise')}<div><div>Řadu se nepodařilo načíst</div><div class="t14">OK ji zkusí načíst znovu. Zbytek funguje.</div></div></div>`) : wrap(c.items.map((x) => cardHtml(x, sh.layout, sh.onSelect === 'PLAY')).join(''));
            const g = $('[data-g]', z); if (c.type === 'Ready') wire(g, c.items, (x) => (sh.onSelect === 'PLAY' ? play(x, 'RESUME') : detail(x)), sh.id);
            if (c.type === 'Failed') $('.f', g)._act = () => { backend.catalog.retryShelf(sh.id); return true; };
            if (c.type === 'Ready' && !shown) paint(c.items[0]);
            if (had) { cur = null; const l = g ? items(g) : []; if (l.length) focus(byKey(g, key) || l[Math.min(at, l.length - 1)], true); else ensure(); }
          });
          arrived(s);
        });
      }
      s.reload = start; start(); return s;
    }

    function browseScreen(kind) {
      const el = mk(), chips = caps.has('BROWSE_SORT') ? [['RecentlyAdded', 'Nově přidané'], ['TopRated', 'Nejlépe hodnocené'], ['ByTitle', 'Podle názvu']] : [], letters = [...'ABCDEFGHIJKLMNOPQRSTUVWXYZ', '#'], thisYear = new Date().getFullYear(), years = Array.from({ length: 22 }, (_, i) => thisYear - i), ALL = { type: 'All' };
      el.innerHTML = `<div class="port"><div class="vs" data-mb="104" style="padding:27px 0 120px"><div class="zone" style="padding-bottom:22px"><h2 class="t28" style="margin-bottom:16px">${kind === 'MOVIE' ? 'Filmy' : 'Seriály'}</h2><div class="track tight" data-g="chips" data-axis="x" data-home></div></div><div class="zone"><div class="grid" data-g="grid" data-axis="grid" data-cols="6"></div><div class="msg"></div></div></div></div><div class="info"></div>`;
      const g = $('.grid', el), info = $('.info', el), chipBox = $('[data-g=chips]', el); let filter = ALL, sort = 'RecentlyAdded', label = null, list = [], next = null, busy = false, run = 0, genres = [];
      const s = { el, onFocus(f, z) { const c = card(f); info.innerHTML = c && z === g ? `<span class="t20 one">${esc(c.title)}</span>${meta(c)}` : ''; info.style.opacity = c && z === g ? 1 : 0; if (z === g && items(g).indexOf(f) > list.length - 12) more(); }, act(f) { pick(f.dataset.k); },
        back() { const i = cur?.closest('.grid') ? items(g).indexOf(cur) : -1; if (i < 12 || !items(chipBox).length) return false; g.dataset.last = ''; enter(chipBox); explain('Hluboko v mřížce vrátí první Zpět na filtry, druhé na lištu. Nikdo nemusí mačkat nahoru přes desítky řádků.'); return true; } };
      const fpill = (k, type, text, on, icon) => { const a = filter.type === type || on; return pill(k, a ? on || text(filter) : text(null), icon, a ? 'sel def' : ''); };
      const drawChips = () => { const had = cur && chipBox.contains(cur) && cur.dataset.k, plain = filter.type === 'All' && sort !== 'ByYear';
        chipBox.innerHTML = chips.map(([k, l]) => pill(k, l, null, sort === k ? 'sel' + (plain ? ' def' : '') : '')).join('') + (caps.has('BROWSE_BY_GENRE') ? fpill('genre', 'InGenre', (f) => (f ? 'Žánr: ' + label : 'Žánr'), '', 'sliders-horizontal') : '') + (caps.has('BROWSE_BY_LETTER') ? fpill('letter', 'Letter', (f) => (f ? 'Písmeno ' + f.letter : 'A–Z')) : '') + (caps.has('BROWSE_BY_YEAR') ? fpill('year', 'Year', (f) => (f ? 'Rok ' + f.year : 'Rok'), sort === 'ByYear' && filter.type !== 'Year' ? 'Od nejnovějších' : '') : '');
        if (had) { cur = null; focus(byKey(chipBox, had), true); } };
      const set = (f, s2, l) => { filter = f; sort = s2; label = l; drawChips(); load(); };
      /** Filtr a řazení se kombinují: změna jednoho nechá druhé být. */
      function pick(k) {
        const keep = sort === 'ByYear' ? 'RecentlyAdded' : sort;
        if (k === 'genre') { if (!genres.length) return toast('Žánry se nenačetly'); panel('Žánr', [...genres.map((x) => ({ label: x.label, sel: filter.id === x.id, act: () => set({ type: 'InGenre', id: x.id }, sort, x.label) })), { label: 'Všechny', act: () => set(ALL, sort) }], true); }
        else if (k === 'letter') panel('Podle abecedy', [...letters.map((x) => ({ label: x, sel: filter.letter === x, act: () => set({ type: 'Letter', letter: x }, caps.has('BROWSE_SORT') ? 'ByTitle' : sort) })), { label: 'Všechny', act: () => set(ALL, sort) }], true);
        else if (k === 'year') panel('Rok', [...years.map((x) => ({ label: String(x), sel: filter.year === x, act: () => set({ type: 'Year', year: x }, keep) })), ...(caps.has('BROWSE_SORT') ? [{ label: 'Od nejnovějších', sel: sort === 'ByYear' && filter.type !== 'Year', act: () => set(ALL, 'ByYear') }] : []), { label: 'Všechny', act: () => set(ALL, keep) }], true);
        else set(filter, k, label);
      }
      function msg(h) { $('.msg', el).innerHTML = h; }
      async function load() { const r = ++run; list = []; next = null; g.dataset.last = ''; g.innerHTML = skeleton(12, 120, 180); msg(''); const o = await backend.catalog.browse({ kind, filter, sort }); if (r !== run) return; g.innerHTML = ''; if (!o.ok) { msg(stateBox(o.error.code).replace('class="state"', 'style="padding-top:40px"')); $('.msg .f', el)._act = () => { if (!enter(chipBox)) s.wantFocus = true; load(); return true; }; } else if (!o.value.items.length) msg('<p class="t16" style="padding-top:30px">Tady zatím nic není. Zkuste jiný filtr.</p>'); else add(o.value); arrived(s); }
      function add(p) { const start = list.length; list = list.concat(p.items); next = p.next; g.insertAdjacentHTML('beforeend', p.items.map((x) => cardHtml(x, 'POSTER')).join('')); items(g).slice(start).forEach((f, i) => { reg.set(f, p.items[i]); f._act = () => { detail(p.items[i]); return true; }; }); }
      async function more() { if (busy || !next) return; busy = true; const r = run, o = await backend.catalog.browse({ kind, filter, sort }, next); busy = false; if (r === run && o.ok) add(o.value); }
      s.reload = () => { drawChips(); load(); if (caps.has('BROWSE_BY_GENRE')) backend.catalog.genres(kind).then((o) => { if (o.ok) genres = o.value; }); }; s.reload(); return s;
    }

    function searchScreen() {
      const el = mk(), keys = [...'abcdefghijklmnopqrstuvwxyz0123456789']; let q = '', run = 0, t;
      el.innerHTML = `<div style="position:absolute;left:112px;top:27px"><div class="query"><span></span><i></i></div><div class="btns" data-g="kbtop" data-axis="x" data-right="results" style="margin:14px 0 12px;gap:6px">${pill('voice', 'Hlasem', 'mic')}${pill('space', 'Mezera')}${pill('del', 'Smazat')}</div><div class="kb" data-g="kb" data-axis="grid" data-cols="6" data-right="results" data-nodown>${keys.map((k) => `<div class="f key" data-k="${k}">${k.toUpperCase()}</div>`).join('')}</div></div><div class="port" style="left:440px"><div class="vs" style="padding:36px 6px 60px 20px"><h3 class="t20" style="margin-bottom:16px"></h3><div class="grid" style="grid-template-columns:repeat(3,120px)" data-g="results" data-axis="grid" data-cols="3" data-left="kb" data-noup></div><div class="msg"></div></div></div>`;
      $$('.btns .pill', el).forEach((p) => { p.style.padding = '0 13px'; }); $('[data-g=kbtop]', el).dataset.g = 'kbtop';
      const g = $('.grid', el), head = $('h3', el), msg = $('.msg', el), kb = $('[data-g=kb]', el);
      kb.dataset.last = 'a';
      const s = { el, act(f) { const k = f.dataset.k; if (k === 'voice') { q = 'majak'; toast('Ukázka: řekli jste „maják“'); } else if (k === 'del') q = q.slice(0, -1); else if (k === 'space') { if (q && !q.endsWith(' ')) q += ' '; } else if (q.length < 18) q += k; draw(); },
        key(k) { if (k === 'back' && q && cur && kb.parentElement.contains(cur)) { q = q.slice(0, -1); draw(); explain('Při psaní Zpět maže poslední písmeno. Na prázdném poli vede na lištu.'); return true; } } };
      function draw() { $('.query span', el).textContent = q; clearTimeout(t); t = setTimeout(load, 250); }
      async function load() { const r = ++run; const o = q.trim() ? await backend.catalog.search(q) : await backend.catalog.browse({ kind: 'SERIES', filter: { type: 'All' }, sort: 'RecentlyAdded' }); if (r !== run) return; msg.innerHTML = ''; head.textContent = q.trim() ? 'Výsledky' : 'Nově přidané seriály'; g.dataset.last = '';
        const list = o.ok ? o.value.items || o.value : []; const had = cur && g.contains(cur); g.innerHTML = list.map((x) => cardHtml(x, 'POSTER')).join(''); wire(g, list, detail);
        if (!o.ok) msg.innerHTML = `<p class="t20">${ERR[o.error.code][0]}</p><p class="t16" style="margin-top:8px;width:380px">${ERR[o.error.code][1]} Další písmeno hledání zopakuje.</p>`; else if (!list.length) msg.innerHTML = `<p class="t20">Nic nenalezeno</p><p class="t16" style="margin-top:8px;width:380px">Háčky a čárky psát nemusíte. Zkuste kratší část názvu.</p>`;
        if (had) { cur = null; enter(items(g).length ? g : kb); } }
      s.reload = load; load(); return s;
    }

    function myScreen() {
      const el = mk(); let off; el.innerHTML = '<div class="port"><div class="vs" style="padding:27px 0 60px"></div></div>'; const vs = $('.vs', el);
      const s = { el, gone: () => off?.(), reload() { off?.(); vs.innerHTML = `<h2 class="t28" style="padding:0 0 18px 112px">Můj seznam</h2><div class="zone"><div class="track" data-g="my:load" data-axis="x" data-home><div class="f card wide" data-k="load" data-say="Načítám"><div class="pic sk"></div></div>${skeleton(3, 256, 144)}</div></div>`; if (s === top() && cur && !seen(cur)) { cur = null; ensure(); }
        off = backend.library.library().observe((o) => {
          const had = cur && vs.contains(cur) && [cur.closest('[data-g]').dataset.g, cur.dataset.k]; const y = vs.dataset.y;
          if (!o.ok) { vs.innerHTML = stateBox(o.error.code); $('.f', vs)._act = () => { s.wantFocus = true; s.reload(); return true; }; return arrived(s); }
          const rows = [['inProgress', 'Rozkoukané', 'WIDE'], ['watchlist', 'Chci vidět', 'POSTER'], ['finished', 'Dokoukané', 'POSTER']].filter(([k]) => o.value[k].length);
          vs.innerHTML = '<h2 class="t28" style="padding:0 0 18px 112px">Můj seznam</h2>' + (rows.length ? rows.map(([k, l, w], i) => `<div class="zone" style="padding-bottom:26px"><h3 class="t20">${l}</h3><div class="track" data-g="my:${k}" data-axis="x" ${i ? 'data-top="60"' : 'data-home'}>${o.value[k].map((x) => cardHtml(x, w, w === 'WIDE')).join('')}</div></div>`).join('') : '<p class="t16" style="padding-left:112px;width:560px">Zatím tu nic není. Podržte OK na libovolném titulu a zvolte Přidat do Chci vidět.</p>');
          rows.forEach(([k, , w]) => wire($(`[data-g="my:${k}"]`, vs), o.value[k], (x) => (w === 'WIDE' ? play(x, 'RESUME') : detail(x)), k === 'inProgress' ? 'continue' : k));
          if (had) { cur = null; const g = $(`[data-g="${had[0]}"]`, vs); if (g) focus(byKey(g, had[1]) || items(g)[0], true); } else if (y) vs.dataset.y = y;
          arrived(s);
        }); } }; s.reload(); return s;
    }

    function settingsScreen() {
      const el = mk(), s = { el, act(f) { set[f.dataset.k]?.(); } };
      const P = backend.preferences, up = (x) => P.update({ ...P.playback.value, ...x }).then(settings);
      const orders = [[['cs', 'sk', 'en'], 'Čeština, pak slovenština'], [['sk', 'cs', 'en'], 'Slovenština, pak čeština'], [['en', 'cs', 'sk'], 'Původní znění']];
      const ord = () => orders.find((o) => o[0].join() === P.playback.value.audioOrder.join())[1];
      const set = { q: () => panel('Nejvyšší kvalita', [['UHD', 'Potřebuje rychlé připojení'], ['FHD', 'Doporučeno'], ['HD', 'Pomalejší připojení'], ['SD', 'Úspora dat']].map(([k, sub]) => ({ label: QUAL[k], sub, sel: P.playback.value.maxQuality === k, act: () => up({ maxQuality: k }) }))),
        a: () => panel('Jazyk zvuku', orders.map(([o, l]) => ({ label: l, sel: l === ord(), act: () => up({ audioOrder: o }) }))), s: () => up({ subtitlesWhenForeign: !P.playback.value.subtitlesWhenForeign }), n: () => up({ autoplayNext: !P.playback.value.autoplayNext }),
        l: () => panel('Umístění zdroje', [1, 2].map((n) => ({ label: 'Umístění ' + n, sub: n === 2 ? 'Zkuste, když se video zasekává' : 'Výchozí', sel: P.playback.value.serverLocation === n, act: () => up({ serverLocation: n }) }))), 
        srv: () => confirm('Změnit server?', 'Televize se odpojí a vyhledá jiný server. Seznam a rozkoukané tituly zůstanou na tom současném.', 'Změnit', () => { leaving = 'find'; backend.session.unpair(); }),
        out: () => confirm('Odpojit televizi?', 'Seznam a rozkoukané tituly zůstanou na serveru. Televizi půjde kdykoli spárovat znovu.', 'Odpojit', () => { leaving = 'pair'; backend.session.unpair(); }) };
      function settings() { const v = P.playback.value, had = cur && el.contains(cur) && cur.dataset.k, a = session();
        if (a.type !== 'Paired') return; const row = (k, l, val) => `<div class="f row" data-k="${k}"><div class="g">${l}</div><span class="t14" style="font-size:16px">${val}</span></div>`;
        el.innerHTML = `<div class="port"><div class="vs" style="padding:27px 0 60px 112px"><h2 class="t28">Nastavení</h2><p class="t16" style="margin:4px 0 20px">Televize ${esc(a.deviceName)} je spárovaná.</p><h3 class="t20" style="margin-bottom:10px">Přehrávání</h3><div class="set" data-g="settings" data-axis="y">${caps.has('QUALITY_SELECTION') ? row('q', 'Nejvyšší kvalita', QUAL[v.maxQuality]) : ''}${caps.has('AUDIO_TRACKS') ? row('a', 'Jazyk zvuku', ord()) : ''}${caps.has('SUBTITLES') ? row('s', 'České titulky u cizího zvuku', v.subtitlesWhenForeign ? 'Zapnuto' : 'Vypnuto') : ''}${row('n', 'Přehrát další díl automaticky', v.autoplayNext ? 'Zapnuto' : 'Vypnuto')}${caps.has('SERVER_LOCATION') ? row('l', 'Umístění zdroje', 'Umístění ' + (v.serverLocation || 1)) : ''}${row('srv', 'Server', esc(a.server.name))}${row('out', 'Odpojit televizi', '')}</div></div></div>`;
        if (had) { cur = null; focus(byKey($('[data-g]', el), had), true); } }
      s.reload = settings; settings(); return s;
    }

    /** První spuštění a znovuspárování: najít server → spárovat telefonem. Bez spárování není co ukázat, proto tu není lišta. */
    function setupScreen() {
      const el = mk(), s = { el }; let off, timers = [], busy = false, mode = '', q = '', serversFound = [];
      const later = (f, ms) => timers.push(setTimeout(f, ms));
      const stop = () => { off?.(); off = null; timers.forEach(clearTimeout); timers = []; };
      const put = (html) => { el.innerHTML = html; if (s === setup) { cur = null; if (!closed) ensure(); } };
      const note = (h) => { const n = $('.st', el); if (n) n.innerHTML = h; };
      const error = (o) => note(`<b style="color:var(--ink)">${ERR[o.error.code][0]}.</b> ${ERR[o.error.code][1]}`);
      async function connect(address) {
        if (busy) return; busy = true; const at = mode; note('Připojuji…'); const o = await backend.session.connect(address); busy = false;
        if (s !== setup || at !== mode) return; if (o.ok) pair(); else error(o);
      }
      /** auto: jediný nalezený server se připojí sám. Když divák server mění, vybere si vždy sám. */
      function find(auto) {
        stop(); mode = 'find'; serversFound = []; let slow = false, tried = false;
        put('<div class="setup"><h2 class="t28">Hledám domácí server</h2><p class="t16 st">Televize musí být ve stejné síti jako server.</p><div class="set" data-g="servers" data-axis="y"></div></div>');
        const box = $('.set', el), row = (k, i, l, sub) => `<div class="f row" data-k="${k}">${ico(i)}<div class="g"><div>${esc(l)}</div>${sub ? `<div class="t14">${esc(sub)}</div>` : ''}</div></div>`;
        const draw = () => {
          const had = cur && box.contains(cur) && cur.dataset.k, n = serversFound.length; if (n > 1 || (n && !auto) || slow) $('h2', el).textContent = n ? 'Vyberte server' : 'Server se zatím nenašel';
          box.innerHTML = serversFound.map((x, i) => row('s' + i, 'house', x.name, x.address.replace('https://', ''))).join('') + (n ? '' : row('load', 'magnifying-glass', slow ? 'Hledám dál…' : 'Hledám…')) + (slow || n ? row('manual', 'plus', 'Zadat adresu ručně') : '');
          items(box).forEach((f) => { f._act = () => { const k = f.dataset.k; if (k === 'manual') manual(); else if (k !== 'load') connect(serversFound[+k.slice(1)].address); return true; }; });
          if (had) { cur = null; focus(byKey(box, had) || items(box)[0], true); }
        };
        draw(); if (s === setup && !closed) ensure();
        off = backend.session.findServers().observe((l) => {
          serversFound = l; if (l.length) draw();
          if (auto && l.length === 1) later(() => { if (serversFound.length === 1 && mode === 'find' && !tried) { tried = true; connect(serversFound[0].address); } }, 1200);
        });
        later(() => { if (!serversFound.length) { slow = true; note('Zkontrolujte, že server běží. Hledám dál, nebo zadejte jeho adresu ručně.'); draw(); } }, 10000);
      }
      function manual() {
        stop(); mode = 'manual'; q = ''; const keys = [...'abcdefghijklmnopqrstuvwxyz0123456789.-:'];
        put(`<div style="position:absolute;left:112px;top:27px"><div class="query" style="width:500px;font-size:20px"><span></span><i></i></div><div class="btns" data-g="addrtop" data-axis="x" style="margin:12px 0 10px">${pill('go', 'Připojit')}${pill('del', 'Smazat')}</div><div class="kb" data-g="addr" data-axis="grid" data-cols="6" data-nodown>${keys.map((k) => `<div class="f key" data-k="${k}">${k.toUpperCase()}</div>`).join('')}</div></div><div style="position:absolute;left:470px;top:149px;width:420px"><h2 class="t20">Adresa serveru</h2><p class="t16 st" style="margin-top:8px">Najdete ji na stránce správy serveru, třeba doma.example.</p></div>`);
        items($('[data-g=addr]', el)).forEach((f) => { f._act = () => { if (q.length < 40) q += f.dataset.k; type(); return true; }; });
        $('[data-k=del]', el)._act = () => { q = q.slice(0, -1); type(); return true; };
        $('[data-k=go]', el)._act = () => { q ? connect(q) : note('Nejdřív napište adresu serveru.'); return true; };
        enter($('[data-g=addr]', el));
      }
      const type = () => { $('.query span', el).textContent = q; };
      function pair(lead) {
        stop(); mode = 'pair'; const { server } = session();
        put(`<div class="pair"><div class="qr"></div><div style="width:480px"><h2 class="t28">${lead ? ERR.DEVICE_REVOKED[0] : 'Spárujte televizi telefonem'}</h2><ol><li>Připojte telefon ke stejné Wi-Fi jako televizi.</li><li>Namiřte fotoaparát na kód, nebo otevřete <b class="u"></b></li><li>Přihlaste se jako správce a opište tento kód:</li></ol><div class="code">····</div><p class="t16 st" style="margin:10px 0 18px">Připravuji…</p><div class="btns" data-g="pair" data-axis="x">${pill('other', 'Jiný server')}</div></div></div>`);
        const btns = $('.btns', el); $('[data-k=other]', btns)._act = () => { find(false); return true; };
        off = backend.session.pairWithPhone().observe((p) => {
          if (mode !== 'pair') return;
          if (p.type === 'Waiting') { $('.u', el).textContent = p.url.replace('https://', ''); $('.code', el).textContent = p.code; $('.qr', el).innerHTML = qr(); note(`Čekám na telefon (v ukázce se připojí sám). Server: ${esc(server.name)}`); }
          if (p.type === 'Verifying') note('Ověřuji…');
          if (p.type === 'Failed') { error(p); btns.insertAdjacentHTML('afterbegin', pill('retry', 'Zkusit znovu', 'arrow-counter-clockwise')); $('[data-k=retry]', btns)._act = () => { pair(lead); return true; }; }
        });
      }
      s.begin = (how) => { const t = session().type; if (t === 'NoServer') find(true); else if (how === 'find') find(false); else pair(how === 'revoked'); };
      s.key = (k) => { if (k === 'back' && mode === 'manual' && q && cur && el.contains(cur)) { q = q.slice(0, -1); type(); explain('Při psaní Zpět maže poslední znak. Na prázdném poli vede zpátky na hledání.'); return true; } };
      s.back = () => { if (mode === 'manual') { find(false); return true; } if (mode === 'find' && session().type === 'Unpaired') { pair(); return true; } return false; };
      s.gone = stop; return s;
    }
    // Jen vzhled QR kódu, nedá se načíst.
    const qr = () => { let o = '', v = 7; for (let y = 0; y < 25; y++) for (let x = 0; x < 25; x++) { v = (v * 73 + 41) % 251; const f = [[0, 0], [18, 0], [0, 18]].find(([a, b]) => x >= a - 1 && x < a + 8 && y >= b - 1 && y < b + 8); let on = v % 2; if (f) { const a = x - f[0], b = y - f[1], r = Math.max(Math.abs(a - 3), Math.abs(b - 3)); on = r === 3 || r <= 1; } if (on) o += `M${x} ${y}h1v1h-1z`; } return `<svg viewBox="0 0 25 25" shape-rendering="crispEdges"><path d="${o}" fill="#0a0a0a"/></svg>`; };

    function detail(t) {
      const id = t.episode ? t.episode.seriesId : t.id, el = mk(); let d = null, si = 0;
      el.innerHTML = `<div class="back" style='width:960px;height:540px;background-image:${ART.wide(t.art)}'></div><div class="port"><div class="vs" style="padding:64px 0 60px"><div class="head" style="padding-left:112px;width:752px"></div><div class="more"></div></div></div>`;
      const head = $('.head', el), more = $('.more', el), bg = $('.back', el), s = { el, onFocus(f, g) { bg.style.opacity = g.dataset.g === 'actions' || g.dataset.g === 'state' ? 1 : .25; if (g.dataset.g === 'seasons' && +f.dataset.k !== si) { si = +f.dataset.k; episodes(true); } if (g.dataset.g === 'episodes') note(card(f)); } };
      const note = (e) => { const n = $('.note', el); if (n && e) n.textContent = e.synopsis; };
      function drawHead(c, loading) { const p = d?.primaryPlay, part = p?.progress.type === 'Partial';
        const label = loading ? 'Načítám…' : !p ? 'Teď nejde přehrát' : part ? 'Pokračovat' : 'Přehrát';
        head.innerHTML = `<h2 class="t40">${esc(c.title)}</h2><div style="margin:12px 0 10px">${meta(c)}</div><p class="t14" style="margin-bottom:10px;color:var(--ink)">${esc(c.genres.join(', '))}</p><p class="t16 three" style="width:600px">${esc(c.synopsis)}</p><div class="btns" data-g="actions" data-axis="x" data-home style="margin-top:22px">${pill('play', label + (p?.episode ? ` ${p.episode.season}. sérii, ${p.episode.number}. díl` : ''), 'play')}${part ? pill('begin', 'Od začátku', 'arrow-counter-clockwise') : ''}${!loading && c.watchlisted != null && caps.has('WATCHLIST') ? pill('want', c.watchlisted ? 'V Chci vidět' : 'Chci vidět', c.watchlisted ? 'check' : 'plus') : ''}</div><p class="t14" style="margin-top:14px">${esc(p ? left(p) : '')}</p>`; }
      s.act = (f) => { const k = f.dataset.k; if (!d) return; if (k === 'play' && d.primaryPlay) play(d.primaryPlay, 'RESUME'); if (k === 'begin') play(d.primaryPlay, 'BEGINNING'); if (k === 'want') setWanted(d.card, !d.card.watchlisted, (v) => { d.card.watchlisted = v; keep(() => drawHead(d.card)); }); };
      const keep = (fn) => { const k = cur && el.contains(cur) ? [cur.closest('[data-g]').dataset.g, cur.dataset.k] : null; fn(); if (k && s === top()) { cur = null; const g = $(`[data-g="${k[0]}"]`, el); focus((g && (byKey(g, k[1]) || items(g)[0])) || $('.f', el), true); } };
      function episodes(keepFocus) { const box = $('.eps', el), l = d.seasons[si].episodes; box.innerHTML = `<div class="track" data-g="episodes" data-axis="x" data-top="110">${l.map((e) => cardHtml(e, 'WIDE')).join('')}</div>`; const g = $('.track', box); wire(g, l, (e) => play(e, 'RESUME'), 'episodes'); const n = l.find((e) => e.id === d.primaryPlay?.id); if (n) g.dataset.last = n.id; note(n || l[0]); if (!keepFocus) return; }
      async function load() {
        const first = !d; const o = await backend.catalog.detail(id); if (!el.isConnected) return;
        if (!o.ok) { head.innerHTML = ''; more.innerHTML = stateBox(o.error.code); $('.f', more)._act = () => { more.innerHTML = ''; drawHead(t, true); cur = null; ensure(); load(); return true; }; cur = null; return s === top() && ensure(); }
        d = o.value; keep(() => drawHead(d.card)); bg.style.backgroundImage = ART.wide(d.card.art);
        if (d.seasons.length) { if (first) si = Math.max(0, d.seasons.findIndex((x) => x.number === d.primaryPlay?.episode.season)); keep(() => { let z = $('.sz', more); if (!z) { more.insertAdjacentHTML('afterbegin', '<div class="sz"></div>'); z = $('.sz', more); } z.innerHTML = `<div class="zone" style="padding-top:26px"><h3 class="t20">Díly</h3>${d.seasons.length > 1 ? `<div class="track tight" style="padding-bottom:16px" data-g="seasons" data-axis="x" data-top="16">${d.seasons.map((x, i) => pill(i, `${x.number}. série`, null, i === si ? 'def' : '')).join('')}</div>` : ''}</div><div class="zone eps"></div><p class="t16 note one" style="padding:12px 48px 0 112px"></p>`; episodes(); }); }
        if (first && caps.has('SIMILAR_TITLES')) backend.catalog.similar(id).then((r) => { if (!r.ok || !r.value.length || !el.isConnected) return; more.insertAdjacentHTML('beforeend', `<div class="zone" style="padding-top:26px"><h3 class="t20">${d.card.kind === 'SERIES' ? 'Podobné seriály' : 'Podobné filmy'}</h3><div class="track" data-g="similar" data-axis="x" data-top="90">${r.value.map((x) => cardHtml(x, 'POSTER')).join('')}</div></div>`); wire($('[data-g=similar]', more), r.value, detail); });
      }
      s.shown = () => { if (d) load(); };
      drawHead(t.episode ? { ...t, kind: 'SERIES', seasonCount: t.seasonCount || 1 } : t, true); push(s); load();
    }

    let autoRuns = 0;
    function play(t, startAt, auto) {
      autoRuns = auto ? autoRuns + 1 : 0;
      const el = mk('ctl'); el.innerHTML = `<div class="video" style='background-image:${ART.wide(t.art)}'></div><div class="spin"></div><div class="subs"></div><div class="big">${ico('play')}</div><div class="hud"><div class="top"><p class="t28 one">${esc(t.title)}</p><p class="t16">${t.episode ? esc(`${epName(t)} · ${t.episode.name}`) : ''}</p></div><div class="bot" hidden></div></div><div class="nx"></div>`;
      let ps = null, pos = 0, total = t.durationMs, playing = false, target = null, commitT, hideT, tick, lastRep = 0, stamp = 0, nxShown = false, nxOff = false, reps = 0, stop = false, renewing = false, renewedAt = -Infinity;
      const video = $('.video', el), bot = $('.bot', el), nx = $('.nx', el), subs = $('.subs', el), LINES = ['Tohle světlo tu včera nebylo.', '', 'Počkej na mě u brány.', 'Kdo další o tom ví?', ''];
      const rep = (type) => ps && backend.playback.report(ps.id, { type, positionMs: Math.round(pos), durationMs: total });
      const ctl = (v) => { el.classList.toggle('ctl', v); clearTimeout(hideT); if (v && playing) hideT = setTimeout(() => { if (!overlays.length && !nxShown && target == null) ctl(false); }, 4500); if (!v && cur && el.contains(cur)) { cur.classList.remove('on'); cur = $('.line', el); } };
      const vis = () => el.classList.contains('ctl');
      const setPlay = (v) => { playing = v; el.classList.toggle('paused', !v); video.classList.toggle('run', v); if (!v) rep('Position'); ctl(true); };
      function draw() { const p = target ?? pos, pc = (100 * p) / total; const L = $('.line', el); if (!L) return; $('.rod i', L).style.width = $('.rod u', L).style.left = $('.bub', L).style.left = pc + '%'; $('.now', L).textContent = clock(p); $('.rem', L).textContent = '−' + clock(total - p); $('.bub', L).textContent = clock(p); subs.textContent = ps?.selectedSubtitleId ? LINES[Math.floor(pos / 4000) % 5] : ''; }
      function seek(dir, repeat) { reps = repeat ? reps + 1 : 0; const step = reps < 4 ? 10 : reps < 12 ? 30 : 60; target = Math.min(total - 5000, Math.max(0, (target ?? pos) + dir * step * 1000)); el.classList.add('scrub'); ctl(true); focusLine(); draw(); clearTimeout(commitT); commitT = setTimeout(commit, 600); explain(repeat ? 'Podržení šipky zrychluje posun: 10, 30 a nakonec 60 sekund na krok. Video skočí až po puštění.' : RULES.line); }
      const commit = () => { clearTimeout(commitT); if (target == null) return; pos = target; target = null; el.classList.remove('scrub'); if (pos < (ps.creditsStartMs ?? total)) nxOff = false; rep('Position'); draw(); ctl(true); };
      const focusLine = () => { const L = $('.line', el); if (cur !== L) focus(L, true); };
      const s = { el,
        key(k, repeat) {
          if (!ps) return k !== 'back'; if (nxShown) return false;
          const was = vis(), onLine = !was || cur === $('.line', el); if (k !== 'back') ctl(true);
          if (k === 'play') { if (!repeat) setPlay(!playing); return true; }
          if (k === 'left' || k === 'right') { if (onLine) { seek(k === 'left' ? -1 : 1, repeat); return true; } return false; }
          if (k === 'ok' && onLine) { if (repeat) return true; if (target != null) commit(); else { setPlay(!playing); focusLine(); explain('OK při přehrávání vždy pozastaví a pustí. Nikde se nehledá tlačítko.'); } return true; }
          if ((k === 'up' || k === 'down') && !was) { focusLine(); explain('Nahoru nebo dolů jen ukáže informace, video běží dál.'); return true; }
          return false;
        },
        back() { if (nxShown) { closeNext(); nxOff = true; explain('Zpět nabídku dalšího dílu zruší a titulky doběhnou.'); return true; } if (target != null) { target = null; clearTimeout(commitT); el.classList.remove('scrub'); draw(); explain('Zpět během posunu vrátí původní místo.'); return true; } if (vis() && playing) { ctl(false); explain('První Zpět schová ovládání, druhé vrátí na předchozí obrazovku.'); return true; } return false; },
        gone() { stop = true; clearInterval(tick); clearTimeout(hideT); clearTimeout(commitT); if (ps && pos < total) rep('Stopped'); },
        act(f) { const k = f.dataset.k; if (k === 'line') setPlay(!playing); if (k === 'begin') { pos = 0; draw(); rep('Position'); focusLine(); } if (k === 'next') swap(ps.next);
          if (k === 'audio') panel('Zvuk a kvalita', ps.variants.map((x) => ({ label: variantName(x), sel: x.id === ps.selectedVariantId, act: async () => { rep('Position'); $('.spin', el).hidden = false; const o = await backend.playback.selectVariant(ps.id, x.id); $('.spin', el).hidden = true; if (!o.ok) return failToast(o); ps = o.value; buttons(); toast(variantName(x)); } })));
          if (k === 'subs') panel('Titulky', [{ id: null, label: 'Vypnuté' }, ...ps.subtitles].map((x) => ({ label: x.label, sel: x.id === ps.selectedSubtitleId, act: () => { ps.selectedSubtitleId = x.id; buttons(); draw(); } }))); },
      };
      function buttons() { const v = ps.variants.find((x) => x.id === ps.selectedVariantId), sb = ps.subtitles.find((x) => x.id === ps.selectedSubtitleId), k = cur && bot.contains(cur) && cur.dataset.k; bot.hidden = false;
        bot.innerHTML = `<div class="line f" data-k="line" data-say="Časová osa"><span class="now"></span><div class="rod"><i></i><u></u><div class="bub"></div></div><span class="rem"></span></div><div class="btns" data-g="pbtns" data-axis="x">${ps.next ? pill('next', 'Další díl', 'skip-forward') : ''}${ps.variants.length > 1 ? pill('audio', variantName(v), 'speaker-high') : ''}${ps.subtitles.length ? pill('subs', sb ? 'Titulky: ' + sb.label.toLowerCase() : 'Titulky vypnuté', 'subtitles') : ''}${pill('begin', 'Od začátku', 'arrow-counter-clockwise')}</div>`;
        const L = $('.line', bot), w = document.createElement('div'); w.dataset.g = 'line'; w.dataset.axis = 'x'; L.replaceWith(w); w.append(L); draw(); if (k) { cur = null; focus($(`[data-k="${k}"]`, bot), true); } }
      const swap = (n, auto2) => { closeNext(); stack.pop(); s.gone(); el.remove(); play(n, 'BEGINNING', auto2); };
      function closeNext() { nxShown = false; nx.innerHTML = ''; if (s === top()) { cur = null; ctl(playing ? false : true); focusLine(); } }
      function offer() { const n = ps.next, ask = autoRuns >= 3, count = backend.preferences.playback.value.autoplayNext && !ask; nxShown = true; let c = 10; if (overlays.length) closeOver(); el.classList.remove('ctl');
        nx.innerHTML = `<div class="next"><p class="t20">${ask ? 'Ještě se díváte?' : 'Následuje'}</p><div class="pic" style='background-image:${ART.wide(n.art)}'></div><p class="t16 one" style="color:var(--ink)">${epName(n)} · ${esc(n.episode.name)}</p><div class="btns" data-g="next" data-axis="x">${pill('now', count ? 'Pustit (10)' : 'Pustit', 'play')}${pill('stay', 'Titulky')}</div></div>`; const b = $('[data-k=now]', nx); b._act = () => { swap(n); return true; }; $('[data-k=stay]', nx)._act = () => { nxOff = true; closeNext(); return true; }; focus(b);
        const iv = setInterval(() => { if (!nxShown || stop) return clearInterval(iv); if (!count) return clearInterval(iv); if (--c <= 0) { clearInterval(iv); return swap(n, true); } b.lastChild.textContent = `Pustit (${c})`; }, 1000); }
      /** Chyba přes celý přehrávač, „Zkusit znovu“ ho otevře od `again`. */
      function broken(code, again) { clearInterval(tick); clearTimeout(hideT); clearTimeout(commitT); while (overlays.length) closeOver(); playing = nxShown = false; el.classList.remove('ctl', 'scrub'); video.classList.remove('run'); video.style.opacity = .25; subs.textContent = ''; nx.innerHTML = stateBox(code, 'Zkusit znovu'); $('.f', nx)._act = () => { stack.pop(); s.gone(); el.remove(); play(t, again); return true; }; ps = null; s.key = () => false; s.back = null; cur = null; return s === top() && enter($('[data-g]', nx)); }
      /** Přehrávač ohlásil, že adresa nejde číst. Jednou si řekneme o novou sami, druhé selhání do minuty ukážeme. */
      async function renew() {
        renewing = true; rep('Position'); if (performance.now() - renewedAt < 60000) return broken('SERVICE_DOWN', 'RESUME');
        $('.spin', el).hidden = false; const o = await backend.playback.refresh(ps.id); if (stop) return; $('.spin', el).hidden = true;
        if (!o.ok) return broken(o.error.code, 'RESUME');
        ps = { ...o.value, selectedSubtitleId: ps.selectedSubtitleId }; renewedAt = stamp = performance.now(); renewing = false;
      }
      push(s);
      (async () => {
        const o = await backend.playback.open(t.id, startAt); if (stop) { return; } $('.spin', el).hidden = true;
        if (!o.ok) return broken(o.error.code, startAt);
        ps = o.value; pos = ps.startPositionMs; total = ps.title.durationMs; buttons(); rep('Started'); setPlay(true); focusLine(); explain(RULES.line);
        stamp = performance.now(); lastRep = stamp;
        tick = setInterval(() => { if (renewing) return; if (hooks.videoFails?.(ps.source.url)) return renew(); const n = performance.now(); if (playing && target == null) { pos = Math.min(total, pos + n - stamp); if (n - lastRep > 30000) { rep('Position'); lastRep = n; } } stamp = n; if (vis() || ps.selectedSubtitleId) draw(); if (ps.next && !nxShown && !nxOff && target == null && pos >= (ps.creditsStartMs ?? total - 30000)) offer(); if (pos >= total && playing) { playing = false; rep('Completed'); if (!nxShown) { clearInterval(tick); if (s === top() && !overlays.length) pop(); } } }, 250);
      })();
    }

    const RULES = {
      shelf: 'Vlevo a vpravo se projíždí řada, nahoru a dolů se mění řada. Každá řada si pamatuje, kde jste skončili. Podržte OK pro další možnosti.',
      rail: 'Lišta se s fokusem rozbalí. Obrazovka se přepne až po OK, takže projetí lišty nic nenačítá.', chips: 'Řazení a filtr se kombinují a použijí se až po OK, protože sahají na síť. Žánry jsou v mřížce na pár stisků, ne ve dvacetičlenné řadě.', grid: 'Název a hodnocení vybraného plakátu jsou vždy dole na stejném místě.',
      kb: 'Klávesnice zůstává vedle výsledků. Vpravo z posledního sloupce skočí fokus na výsledky.', kbtop: 'Hlasové zadání je první volba, psaní ovladačem až záloha.', results: 'Vlevo z prvního sloupce vrátí fokus na klávesnici.',
      actions: 'Fokus začíná na nejpravděpodobnější akci: jedno OK a hraje.', seasons: 'Série se přepíná už fokusem. Díly jsou v paměti, nic se nestahuje.', episodes: 'Díly jsou vodorovně. Pod nimi je další řada jen jeden stisk daleko, i když má série 24 dílů.', similar: 'Podobné tituly. Zpět vrátí na předchozí detail.',
      line: 'Fokus je na časové ose. Vlevo a vpravo posouvá o 10 sekund, opakovaně i podržením. OK pozastaví.', pbtns: 'Tlačítka jsou pod osou. Nahoru vrátí k posouvání.', next: 'Další díl se nabídne při závěrečných titulcích. Po třech dílech bez zásahu se aplikace zeptá.',
      panel: 'Panel zamkne fokus a otevře se na platné volbě. Zpět ho zavře beze změny.', dialog: 'U nevratných kroků začíná fokus na bezpečné volbě.', settings: 'OK ukáže všechny možnosti najednou. Nic se nepřepíná naslepo.', pair: 'Kód potvrdí správce na telefonu. Na televizi se nemusí psát nic.', servers: 'Jediný nalezený server se připojí sám. Když jich je víc, vyberete si.', addr: 'Ruční adresa je záloha, když se server v síti nenajde.', addrtop: 'Ruční adresa je záloha, když se server v síti nenajde.', state: 'Chyba řekne, co se stalo, a nabídne jednu akci.', my: 'Rozkoukané je první, protože kvůli němu se sem chodí nejčastěji.', backrail: 'Zpět z obsahu otevře lištu na právě vybrané položce.',
    };
    const SCREENS = { home: homeScreen, movies: () => browseScreen('MOVIE'), series: () => browseScreen('SERIES'), search: searchScreen, my: myScreen, settings: settingsScreen };

    const KEYS = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right', Enter: 'ok', Escape: 'back', Backspace: 'back', ' ': 'play' };
    stage.addEventListener('keydown', (e) => { const k = KEYS[e.key]; if (!k || e.metaKey || e.ctrlKey || e.altKey) return; e.preventDefault(); keyDown(k, e.repeat); });
    stage.addEventListener('keyup', (e) => { const k = KEYS[e.key]; if (k) { e.preventDefault(); keyUp(k); } });
    stage.addEventListener('click', (e) => { stage.focus({ preventScroll: true }); if (closed) return; const f = e.target.closest('.f'); if (f && scopeEl2(f)) { focus(f); click(f); } });
    const scopeEl2 = (f) => (overlays.length ? overlays.at(-1).el.contains(f) : true);

    function clear() { while (overlays.length) overlays.pop().el.remove(); while (stack.length) { const s = stack.pop(); s.gone?.(); s.el.remove(); } Object.keys(tabs).forEach((k) => { tabs[k].gone?.(); tabs[k].el.remove(); delete tabs[k]; }); if (setup) { setup.gone(); setup.el.remove(); setup = null; } okDown = false; clearTimeout(okT); cur = null; }
    function start(how) {
      clear();
      if (session().type === 'Paired') { go('home'); tabs.home.wantFocus = true; arrived(tabs.home); return; }
      tab = 'home'; $$('.f', rail).forEach((f) => f.classList.toggle('sel', f.dataset.k === tab)); setup = setupScreen(); views.append(setup.el); show(); setup.begin(how);
    }
    // Spárování a odpojení mění celou aplikaci. Odpojení, o které divák nežádal, přišlo od serveru.
    let paired = null; backend.session.state.observe((st) => {
      const now = st.type === 'Paired', before = paired; paired = now; if (before === null || before === now) return;
      if (now) { start(); toast('Televize je spárovaná'); } else { const how = leaving || 'revoked'; leaving = null; start(how); }
    });

    drawRail(); start();
    return {
      keyDown, keyUp, press(k) { keyDown(k, false); keyUp(k); }, focusStage: () => stage.focus({ preventScroll: true }),
      safe(v) { $('.safe').hidden = !v; },
      reset() { $('.gtv')?.remove(); closed = false; leaving = null; start(); },
      get focused() { return cur; }, get where() { return { tab: setup ? 'setup' : tab, depth: stack.length, overlays: overlays.length, closed, group: cur?.closest('[data-g]')?.dataset.g, key: cur?.dataset.k }; }, stage,
    };
  }
  root.TvPrototype = { mount };
})(globalThis);
