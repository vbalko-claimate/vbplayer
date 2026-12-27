/* Obal prototypu: televize, dálkový ovladač, scénáře a vysvětlení pravidla, které právě platí. */
{
  const a = (d) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${d}"/></svg>`;
  document.querySelectorAll('[data-proto]').forEach((box) => {
    box.className = 'proto';
    box.innerHTML = `<div class="set-tv"><div data-tv></div></div>
<div class="remote" aria-label="Dálkový ovladač"><div class="pad"><button data-k="up" aria-label="Nahoru">${a('M6 15l6-6 6 6')}</button><button data-k="left" aria-label="Vlevo">${a('M15 6l-6 6 6 6')}</button><button data-k="ok">OK</button><button data-k="right" aria-label="Vpravo">${a('M9 6l6 6-6 6')}</button><button data-k="down" aria-label="Dolů">${a('M6 9l6 6 6-6')}</button></div><div class="two-b"><button data-k="back">Zpět</button><button data-k="play" aria-label="Přehrát nebo pozastavit">${a('M4 5l7 7-7 7zM16 5v14M21 5v14').replace('<svg', '<svg width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linejoin="round"')}</button></div><small>Klávesnice: šipky, Enter, Backspace, mezerník. Enter podržet = možnosti.</small></div>
<p class="why" aria-live="off">Klikněte na televizi a zkuste šipky.</p>
<div class="opts"><label for="scn">Situace <select id="scn"><option value="normal">Běžný provoz</option><option value="slow">Pomalá síť</option><option value="partial">Jedna řada má výpadek</option><option value="offline">Bez internetu</option><option value="unreachable">Server neodpovídá</option><option value="nostream">Video nejde přehrát</option><option value="linkexpired">Adresa videa vyprší</option><option value="linkdead">Video se zasekne nadobro</option><option value="denied">Zdroj odmítl přístup</option><option value="noserver">První spuštění</option><option value="servers">První spuštění, víc serverů</option><option value="noservers">První spuštění, server se nenajde</option><option value="unpaired">Nespárovaná televize</option><option value="revoked">Televizi odpojí správce</option></select></label><label for="safe"><input type="checkbox" id="safe">Bezpečná zóna</label><button type="button" id="again">Začít znovu</button></div>`;
    const $ = (s) => box.querySelector(s), backend = MockBackend.create();
    // Přehrávač tu není, tak jen říká, která adresa přestala platit: první po 2 sekundách, nebo každá.
    const seen = new Map(), videoFails = (url) => { const sc = backend._demo.scenario; if (sc !== 'linkexpired' && sc !== 'linkdead') { seen.clear(); return false; } if (!seen.has(url)) seen.set(url, performance.now()); return (sc === 'linkdead' || seen.keys().next().value === url) && performance.now() - seen.get(url) > 2000; };
    const tv = TvPrototype.mount($('[data-tv]'), backend, { videoFails, onExplain: (t) => { if (t) $('.why').textContent = t; } });
    box.querySelectorAll('.remote button').forEach((b) => {
      const k = b.dataset.k; let t, iv, on = false;
      const down = () => { on = true; tv.keyDown(k, false); if (k !== 'ok') t = setTimeout(() => { iv = setInterval(() => tv.keyDown(k, true), 110); }, 420); };
      const up = () => { if (!on) return; on = false; clearTimeout(t); clearInterval(iv); tv.keyUp(k); };
      b.addEventListener('pointerdown', (e) => { if (e.button) return; try { b.setPointerCapture(e.pointerId); } catch {} down(); });
      b.addEventListener('pointerup', up); b.addEventListener('pointercancel', up);
      b.addEventListener('contextmenu', (e) => e.preventDefault());
      b.addEventListener('click', (e) => { if (e.detail === 0) tv.press(k); });
    });
    $('#scn').onchange = (e) => { backend._demo.setScenario(e.target.value); tv.reset(); };
    $('#safe').onchange = (e) => tv.safe(e.target.checked);
    $('#again').onclick = () => tv.reset();
    globalThis.proto = tv; globalThis.protoBackend = backend;
  });
}
