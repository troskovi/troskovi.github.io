/* Service worker — Troškovi v50 (uzor Zakazivanje v107, Zoran 12.12.): SAČUVANA KOPIJA PRVO.
   - Otvaranje sa ikone: odmah sačuvana kopija (bez čekanja mreže), a nova verzija se u pozadini preuzme
     i vidi se od SLEDEĆEG otvaranja.
   - Link sa ?v=N (posle objave): uvek prvo mreža → odmah najnovija verzija (i ona postaje sačuvana kopija).
   - Nema sačuvane kopije → mreža; nema mreže → sačuvana kopija.
   Nova verzija sw.js (novi CACHE_NAME) pri instalaciji uzima sveže fajlove mimo HTTP keša (cache:'reload'). */
const PREFIKS = 'troskovi-cache-';
const CACHE_NAME = PREFIKS + 'v122';
const FILES_TO_CACHE = [
  './',
  './index.html',
  './manifest.json',
  './icon-192.png',
  './icon-512.png',
  './xlsx.min.js',   // v51: Excel biblioteka (učitava se tek na izvoz/uvoz)
  './cap/capacitor.js', './cap/tr-native.js'   // v116: most ka telefonu (učitava ga samo Android aplikacija)
];
const STRANA = './index.html';   // jedna sačuvana kopija aplikacije, bez obzira na adresu kojom je otvorena

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then((cache) => cache.addAll(FILES_TO_CACHE.map((u) => new Request(u, { cache: 'reload' }))))
      .catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k.startsWith(PREFIKS) && k !== CACHE_NAME).map((k) => caches.delete(k)))   // samo svoj keš
    )
  );
  self.clients.claim();
});

/* v59: postoji li noviji keš ove aplikacije (veći broj verzije) → ovaj sw je zastareo */
function brojVerzije(k) { const m = /v(\d+)$/.exec(k); return m ? +m[1] : 0; }
function zastareo() { return caches.keys().then((keys) => keys.some((k) => k.startsWith(PREFIKS) && brojVerzije(k) > brojVerzije(CACHE_NAME))); }

/* v59: čita se SAMO iz svog keša (caches.match bez imena traži po svim keševima, i po zaostalom starom) */
function mojKes(req, opt) { return caches.has(CACHE_NAME).then((ima) => ima ? caches.open(CACHE_NAME).then((c) => c.match(req, opt)) : undefined); }

/* sa mreže (mimo HTTP keša); dobar odgovor se čuva pod ključem `kljuc` */
function saMreze(req, kljuc) {
  return fetch(req, { cache: 'no-store' }).then((resp) => {
    if (resp && resp.ok) {
      const copy = resp.clone();
      /* v59: stari sw ne sme da ostavi svoj keš posle objave nove verzije (pozadinsko osvežavanje kasni) */
      return caches.has(CACHE_NAME).then((ima) => ima ? caches.open(CACHE_NAME).then((cache) => cache.put(kljuc, copy)) : null)
        .then(() => zastareo()).then((z) => z ? caches.delete(CACHE_NAME) : null).catch(() => {}).then(() => resp);
    }
    return resp;
  });
}

/* ista baza kao devDb() u index.html */
async function primiDeljeno(req) {
  let ok = 0;
  try {
    const f = (await req.formData()).getAll('racun').filter((x) => x && x.size);
    if (f.length) {
      const db = await new Promise((res, rej) => { const r = indexedDB.open('troskovi-uredjaj', 1); r.onupgradeneeded = () => r.result.createObjectStore('kv'); r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });
      await new Promise((res, rej) => { const tx = db.transaction('kv', 'readwrite'), st = tx.objectStore('kv'), g = st.get('podeljeno'); g.onsuccess = () => st.put((g.result || []).concat(f), 'podeljeno'); tx.oncomplete = res; tx.onerror = () => rej(tx.error); });
      db.close(); ok = 1;
    }
  } catch (e) {}
  return Response.redirect(new URL('./index.html?podeljeno=' + ok, self.location.href).href, 303);
}

self.addEventListener('fetch', (event) => {
  const req = event.request;
  // v74: „Podeli“ → Troškovi (manifest share_target): fajl u bazu, pa 303 na aplikaciju (MDN, share_target)
  if (req.method === 'POST' && new URL(req.url).origin === self.location.origin && /\/podeli$/.test(new URL(req.url).pathname)) {
    event.respondWith(primiDeljeno(req)); return;
  }
  // samo GET zahtevi ka samoj aplikaciji; sve ostalo (npr. Gemini API) ide direktno, bez service workera
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (/\/sw\.js$/.test(url.pathname)) return;   // v121: provera nove verzije ide pravo na mrežu i ne čuva se

  if (req.mode === 'navigate') {
    if (url.searchParams.has('v')) {
      // link posle objave: mreža prvo
      event.respondWith(saMreze(req, STRANA).catch(() => mojKes(STRANA).then((c) => c || Response.error())));
      return;
    }
    // ikona: sačuvana kopija odmah, osvežavanje u pozadini
    event.respondWith(
      mojKes(STRANA).then((cached) => {
        if (cached) {
          event.waitUntil(saMreze(new Request(STRANA), STRANA).catch(() => {}));
          return cached;
        }
        return saMreze(req, STRANA);
      })
    );
    return;
  }

  // ostali fajlovi aplikacije (ikonice, manifest): sačuvana kopija, inače mreža
  event.respondWith(
    mojKes(req, { ignoreSearch: true }).then((cached) => cached || saMreze(req, req))
  );
});
