/* Kontrola prototypu v prohlížeči. Načíst na prototype/index.html a zavolat uiCheck(). */
globalThis.uiCheck = async (part = 'vse', steps = 1200, seed = 7) => {
  const st = document.createElement('style'); st.textContent = '.stage *{transition:none!important;animation:none!important}'; document.head.append(st);
  const out = [], wait = (ms) => new Promise((r) => setTimeout(r, ms));
  const ok = (n, c, x = '') => out.push(`${c ? 'OK  ' : 'CHYBA'} ${n}${c ? '' : ' → ' + JSON.stringify(x || proto.where)}`);
  const p = async (keys, ms = 30) => { for (const k of keys.split(' ')) { proto.press(k); await wait(ms); } };
  const tv = proto.stage, txt = () => tv.innerText, w = () => proto.where;
  const scen = async (s) => { protoBackend._demo.setScenario(s); proto.reset(); await wait(1100); };
  const rect = () => { const a = proto.focused.getBoundingClientRect(), b = tv.getBoundingClientRect(), k = 960 / b.width; return { l: (a.left - b.left) * k, r: (a.right - b.left) * k, t: (a.top - b.top) * k, b: (a.bottom - b.top) * k }; };
  if (part !== 'chuze') {
  await scen('normal');
  ok('start: fokus na první kartě Pokračovat', w().group === 'shelf:continue');
  const first = w().key; await p('down right right down up'); ok('řada si pamatuje kartu', w().group === 'shelf:for-you' && w().key === 'm9');
  await p('ok'); await wait(1100); ok('detail: fokus na Přehrát', w().group === 'actions' && w().key === 'play'); await p('back'); ok('Zpět vrátí na stejnou kartu', w().key === 'm9' && w().depth === 0);
  await p('back'); ok('Zpět → lišta', w().group === 'rail'); await p('back'); ok('Zpět na Domů zavře aplikaci', w().closed); await p('ok'); await wait(900);
  // seriál: podobné tituly na pár stisků
  await p('back up'); await p('down down down ok'); await wait(700); ok('Seriály: fokus na filtrech', w().tab === 'series' && w().group === 'chips');
  await p('down'); const sid = w().key; await p('ok'); await wait(1300); ok('detail seriálu', w().group === 'actions'); let n = 0; while (w().group !== 'similar' && n < 30) { await p('down'); n++; } ok('Podobné nejvýš 3× dolů', n <= 3, n); out.push(`     (${sid}: ${n}× dolů)`);
  // přehrávač
  await scen('normal'); await p('ok'); await wait(1000); ok('Pokračovat hraje rovnou', w().group === 'line');
  const now = () => tv.querySelector('.now').textContent; const a = now(); await p('right right right right right right'); await wait(800); const sec = (t) => t.split(':').reduce((x, y) => x * 60 + +y, 0);
  ok('6× vpravo = +60 s, fokus zůstal na ose', Math.abs(sec(now()) - sec(a) - 60) <= 2 && w().group === 'line', [a, now()]);
  const b = now(); await p('left left'); await p('back'); ok('Zpět zruší posun', Math.abs(sec(now()) - sec(b)) <= 2, [b, now()]);
  proto.press('ok'); ok('OK pozastaví', !!tv.querySelector('.paused')); proto.press('ok'); ok('OK pustí', !tv.querySelector('.paused'));
  await p('down'); ok('dolů → tlačítka', w().group === 'pbtns'); await p('right ok'); ok('panel zvuku', w().overlays === 1 && w().group === 'panel'); await p('left left'); ok('panel drží fokus', w().group === 'panel'); await p('back'); ok('Zpět zavře panel', w().overlays === 0 && w().group === 'pbtns');
  await p('up'); for (let i = 0; i < 160; i++) proto.keyDown('right', i > 0); proto.keyUp('right'); await wait(1200); ok('u titulků se nabídne další díl', w().group === 'next'); await p('back'); ok('Zpět nabídku zruší', w().group === 'line');
  await p('back back'); await wait(600); ok('odchod z přehrávače na Domů', w().depth === 0 && w().tab === 'home');
  // žánr na 9 stisků
  await scen('normal'); await p('back down ok'); await wait(800); await p('right right right ok down down down down'); ok('Pohádky na 9 stisků', tv.querySelector('.panel .on')?.textContent.trim() === 'Pohádky'); await p('ok'); await wait(700); ok('filtr použit', /Žánr: Pohádky/.test(txt()) && /Perníkový trůn/.test(txt()));
  // hledání
  await p('back up up up ok'); await wait(700); ok('Hledat', w().tab === 'search'); await p('up ok'); await wait(800); ok('hlas „majak“ najde Maják', /Maják/.test(tv.querySelector('.scr:not([hidden]) .grid').innerText)); 
  // podržení OK
  await scen('normal'); proto.keyDown('ok'); await wait(600); proto.keyUp('ok'); ok('podržení OK = možnosti', w().overlays === 1 && /Odebrat z historie/.test(txt())); await p('up down down down down down ok'); await wait(500); ok('odebráno z historie, fokus drží', w().group === 'shelf:continue' && w().key !== first);
  // výpadky
  await scen('offline'); ok('offline: stavová obrazovka s akcí', w().group === 'state' && /není připojená/.test(txt())); protoBackend._demo.setScenario('normal'); await p('ok'); await wait(1200); ok('Zkusit znovu obnoví Domů', w().group.startsWith('shelf'));
  await scen('partial'); await p('down down'); ok('výpadek řady: tlačítko v řadě', w().key === 'retry'); await p('ok'); await wait(900); ok('řada se opravila', w().group === 'shelf:new-episodes' && w().key !== 'retry');
  { const pb = protoBackend.playback, real = pb.refresh; let n = 0; pb.refresh = (id) => { n++; return real(id); };
    await scen('linkexpired'); await p('ok'); await wait(1000); const sec = () => { const [m, s] = tv.querySelector('.line .now').textContent.split(':').slice(-2).map(Number); return m * 60 + s; }, from = sec(); await wait(4500);
    ok('vypršelá adresa: obnoví se sama a hraje dál', n === 1 && w().group === 'line' && !tv.querySelector('.state') && sec() >= from && sec() < from + 15, { n, from, now: sec() }); await p('back back');
    n = 0; await scen('linkdead'); await p('ok'); await wait(7500); ok('druhé selhání už divák uvidí', n === 1 && w().group === 'state' && !!tv.querySelector('.state'), { n, ...w() });
    protoBackend._demo.setScenario('normal'); await p('ok'); await wait(1200); ok('Zkusit znovu pokračuje ze stejného místa', w().group === 'line' && sec() >= from, { from, now: sec() }); await p('back back'); pb.refresh = real; }
  await scen('nostream'); await p('ok'); await wait(1000); ok('video nejde přehrát', w().group === 'state' && /nejde přehrát/.test(txt())); await p('back'); ok('Zpět z chyby', w().depth === 0);
  // hodnocení, katalog a varianty
  await scen('normal'); ok('jedno hodnocení z 10', /\d,\d\s*z 10/.test(txt()) && !/ČSFD|IMDb/.test(txt())); await p('back down ok'); await wait(800);
  const sel = () => [...tv.querySelectorAll('.scr:not([hidden]) .pill.sel')].map((e) => e.textContent.trim()).join('|'), grid = () => tv.querySelector('.scr:not([hidden]) .grid').innerText;
  ok('Filmy: výchozí Nově přidané, bez Populární', sel() === 'Nově přidané' && !/Populární/.test(txt()), sel());
  await p('right ok'); await wait(600); await p('right right ok ok'); await wait(700); ok('filtr nechá řazení být', sel() === 'Nejlépe hodnocené|Žánr: Akční', sel());
  await p('right ok down down down ok'); await wait(700); ok('písmeno řadí podle názvu', sel() === 'Podle názvu|Písmeno M' && /Motel/.test(grid()), sel());
  await p('right ok right right ok'); await wait(700); ok('rok', new RegExp('Rok ' + (new Date().getFullYear() - 2)).test(sel()), sel());
  const playId = async (id) => { await scen('normal'); await p('down'); for (let i = 0; i < 9 && w().key !== id; i++) await p('right'); await p('ok'); await wait(1100); await p('ok'); await wait(1000); await p('down'); };
  await playId('m3'); ok('jedno video: bez výběru zvuku', w().group === 'pbtns' && !tv.querySelector('[data-k=audio]') && !!tv.querySelector('[data-k=subs]') && !/null|undefined/.test(txt()));
  await playId('s2'); const au = () => tv.querySelector('[data-k=audio]')?.textContent.trim(); ok('více jazyků v souboru: výběr zvuku', au() === 'Čeština · Full HD', au());
  await p('right ok down ok'); await wait(700); ok('přepnutí jazyka', au() === 'Angličtina · Full HD', au());
  // chyby serveru a zdroje
  await scen('unreachable'); ok('server neodpovídá: vysvětlení a akce', w().group === 'state' && /Server není dostupný/.test(txt()));
  await scen('denied'); await p('ok'); await wait(1000); ok('zdroj odmítl přístup', /Zdroj odmítl přístup/.test(txt()) && w().group === 'state'); await p('back'); ok('procházet jde dál', w().group === 'shelf:continue');
  await scen('revoked'); await p('down ok'); await wait(700); ok('odpojení správcem → nové párování', w().tab === 'setup' && w().depth === 0 && /byla odpojena/.test(txt()) && w().group === 'pair'); await wait(8000); ok('po spárování Domů s fokusem', w().tab === 'home' && w().group === 'shelf:continue');
  // první spuštění
  await scen('noserver'); await wait(2200); ok('jediný server se připojí sám', w().group === 'pair' && /4827/.test(txt())); await wait(7300); ok('po spárování Domů', w().tab === 'home' && w().group.startsWith('shelf'));
  await scen('servers'); await wait(1500); ok('víc serverů: výběr', w().group === 'servers' && /Vyberte server/.test(txt()) && /na chatě/.test(txt())); await p('down ok'); await wait(1100); ok('vybraný server', /Server na chatě/.test(txt()) && w().group === 'pair');
  await p('ok'); await wait(1500); ok('Jiný server vrátí na výběr', w().group === 'servers'); await p('back'); ok('Zpět na párování', w().group === 'pair'); await p('back'); ok('Zpět z párování zavře aplikaci', w().closed); await p('ok'); ok('znovu otevřeno', w().group === 'pair' && !w().closed);
  await scen('noservers'); ok('hledání má fokus', w().group === 'servers'); await wait(9500); ok('po 10 s nabídne ruční adresu', /ručně/.test(txt())); await p('down ok'); ok('ruční adresa', w().group === 'addr');
  const write = async (t) => { for (const c of t) { tv.querySelector(`[data-g=addr] [data-k="${c}"]`).click(); await wait(5); } };
  await write('xy'); await p('back'); ok('Zpět maže znak', tv.querySelector('.query span').textContent === 'x'); tv.querySelector('[data-k=go]').click(); await wait(600); ok('špatná adresa: vysvětlení', /Server není dostupný/.test(txt()) && w().key === 'go'); await p('right ok'); await write('doma.example'); tv.querySelector('[data-k=go]').click(); await wait(1000); ok('ruční adresa připojí', w().group === 'pair' && /4827/.test(txt()));
  await scen('expired'); await wait(200); ok('vypršený kód se vymění', /4827/.test(txt()));
  // nastavení a odpojení
  await scen('normal'); await p('back down down down down ok'); await wait(300); ok('Nastavení', w().tab === 'settings' && w().group === 'settings' && /Domácí server/.test(txt())); await p('down down down down down ok'); ok('odpojení se potvrzuje, fokus na Zrušit', w().group === 'dialog' && w().key === 'no'); await p('right ok'); await wait(800); ok('odpojeno → párování', w().tab === 'setup' && w().group === 'pair' && !/byla odpojena/.test(txt()));
  }
  // náhodná chůze
  if (part !== 'scenare') {
  let lost = 0, loading = 0, outside = 0, ex = [], lx = []; const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647); const K = ['up', 'down', 'left', 'right', 'down', 'right', 'ok', 'ok', 'back', 'hold']; const seen = new Set();
  const S = ['normal', 'partial', 'offline', 'unpaired', 'servers', 'noservers']; for (const s of S) { await scen(s); for (let i = 0; i < steps / S.length; i++) { const k = K[Math.floor(rnd() * K.length)]; if (k === 'hold') { proto.keyDown('ok'); await wait(505); proto.keyUp('ok'); } else proto.press(k); await wait(i % 6 ? 6 : 60); const x = w(); if (x.closed) continue; if (tv.querySelector('.scr:not([hidden]) > .spin:not([hidden])')) { loading++; if (loading % 3 === 0) { const d = x.depth; proto.press('back'); if (w().depth !== d - 1) { lost++; lx.push('Zpět při načítání'); } } continue; } seen.add(x.tab + '/' + x.group?.split(':')[0]); const f = proto.focused; if (!f?.isConnected || tv.querySelectorAll('.f.on').length > 1) { lost++; lx.push([s, i, k, x]); continue; } if (f.offsetParent && !tv.querySelector('.scr:not([hidden]):not(.ctl) .spin')) { const r = rect(); if (r.l < 41 || r.r > 921 || r.t < 20 || r.b > 520) { outside++; ex.push([s, x.group, x.key, Object.values(r).map(Math.round)]); } } } }
  ok(`náhodná chůze ${steps} stisků: fokus se neztratil`, !lost, [lost, ...lx.slice(0, 5)]); ok('náhodná chůze: fokus v bezpečné zóně', !outside, [outside, ...ex.slice(0, 6)]); out.push(`     z toho ${loading}× během načítání videa`); out.push('     navštíveno: ' + [...seen].join(', '));
  }
  const small = new Set(); await scen('normal'); tv.querySelectorAll('.scr:not([hidden]) *').forEach((e) => { if (e.childNodes.length && [...e.childNodes].some((c) => c.nodeType === 3 && c.data.trim()) && parseFloat(getComputedStyle(e).fontSize) < 14) small.add(e.className); }); ok('žádný text pod 14', !small.size, [...small]);
  st.remove(); return out.join('\n');
};
