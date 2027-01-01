/* Troškovi — most ka telefonu u Android aplikaciji (Capacitor 8.5.2, uzor Zakazivanje cap/zg-native.js).
   Učitava se SAMO u Android aplikaciji (index.html, posle cap/capacitor.js); u Chrome-u se ne učitava.
   1) TR_NATIVE.sacuvaj(blob, ime) → Android „Sačuvaj kao“ (dodatak SacuvajKao); vraća {ime} ili {otkazano:true}
   2) navigator.share sa fajlom → Android „Podeli“ (dodatak Share); ovde sme i pravi .xlsx
   3) prijem „Podeli“ → Troškovi: slike i PDF (dodatak Prijem) → ista baza i isto pitanje kao u Chrome-u
   4) trake telefona u boji teme, Google AI Studio, čitanje privremene memorije, broj APK-a
   5) dugme Nazad i „Izađi“ */
(function(){
  var C = window.Capacitor;
  if(!(C && C.isNativePlatform && C.isNativePlatform())) return;
  var reg = (window.capacitorExports && capacitorExports.registerPlugin) || C.registerPlugin;
  var Filesystem = reg('Filesystem'), Share = reg('Share'), App = reg('App'),
      SacuvajKao = reg('SacuvajKao'), Spoljno = reg('Spoljno'), Trake = reg('Trake'), Prijem = reg('Prijem');

  function b64(blob){
    return new Promise(function(res, rej){
      var r = new FileReader();
      r.onload = function(){ var s = String(r.result); res(s.slice(s.indexOf(',') + 1)); };
      r.onerror = function(){ rej(r.error); };
      r.readAsDataURL(blob);
    });
  }
  function bezbedno(n){ return String(n || 'fajl').replace(/[\\\/:*?"<>|\u0000-\u001f]+/g, '_').trim().slice(0, 150) || 'fajl'; }
  var DEO = 3 * 1024 * 1024;   /* deljivo sa 3: svaki deo je ceo base64 */
  async function uKes(blob, putanja){
    var r, n = Math.max(1, Math.ceil(blob.size / DEO));
    for(var i = 0; i < n; i++){
      var data = await b64(blob.slice(i * DEO, (i + 1) * DEO));
      if(i === 0) r = await Filesystem.writeFile({ path: putanja, data: data, directory: 'CACHE', recursive: true });
      else await Filesystem.appendFile({ path: putanja, data: data, directory: 'CACHE' });
    }
    return r;
  }
  /* podeljeni fajlovi od prošlog puta: primalac ih čita i posle povratka u aplikaciju, zato se brišu tek pri sledećem otvaranju */
  try{ Filesystem.rmdir({ path: 'deli', directory: 'CACHE', recursive: true }).catch(function(){}); }catch(e){}

  /* v118: „Slikaj“ ostavlja sliku u fascikli aplikacije (Capacitor BridgeWebChromeClient.createImageFile: Pictures/JPEG_*.jpg) i niko je
     ne briše. Stranica je do tada već učitala sliku, pa se pri otvaranju brišu one starije od jednog sata. */
  (async function(){
    var l; try{ l = (await Filesystem.readdir({ path: 'Pictures', directory: 'EXTERNAL' })).files || []; }catch(e){ return; }   /* fascikle još nema */
    for(const f of l){
      if(f.type !== 'file' || !/^JPEG_\d{8}_\d{6}_.*\.jpg$/.test(f.name) || !(f.mtime < Date.now() - 3600000)) continue;
      try{ await Filesystem.deleteFile({ path: 'Pictures/' + f.name, directory: 'EXTERNAL' }); }catch(e){ console.error('tr-native slike', e); }
    }
  })();

  window.TR_NATIVE = {
    sacuvaj: async function(blob, ime){
      var fn = bezbedno(ime), putanja = 'izvoz/' + Date.now() + '/' + fn;
      await uKes(blob, putanja);
      return await SacuvajKao.sacuvaj({ putanja: putanja, ime: fn, mime: blob.type || 'application/octet-stream' });
    },
    /* v120: fascikla za kopiju (Storage Access Framework); APK 3 nema ove radnje → false i ekran se ne nudi */
    imaFasciklu: function(){ return SacuvajKao.proveriFasciklu({ uri: '' }).then(function(){ return true; }, function(){ return false; }); },
    izaberiFasciklu: function(){ return SacuvajKao.izaberiFasciklu(); },
    otpustiFasciklu: function(uri){ return SacuvajKao.otpustiFasciklu({ uri: uri }); },
    uFasciklu: async function(blob, ime, uri, zadrzi){
      var fn = bezbedno(ime), putanja = 'izvoz/' + Date.now() + '/' + fn;
      await uKes(blob, putanja);
      return await SacuvajKao.uFasciklu({ putanja: putanja, uri: uri, ime: fn, mime: 'application/json', zadrzi: zadrzi });
    },
    /* v122: čitanje fascikle za „vrati sa telefona“ (APK 6+); stariji APK nema radnju → false, pa se vraća iz fajla */
    imaCitanje: function(){ return SacuvajKao.spisakFascikle({ uri: '' }).then(function(){ return true; }, function(){ return false; }); },
    spisakFascikle: function(uri){ return SacuvajKao.spisakFascikle({ uri: uri }); },
    citajIzFascikle: async function(uri, ime){
      var delovi = [], od = 0;
      for(;;){
        var d = await SacuvajKao.citajIzFascikle({ uri: uri, ime: ime, od: od }), s = atob(d.podaci || ''), b = new Uint8Array(s.length);
        for(var i = 0; i < s.length; i++) b[i] = s.charCodeAt(i);
        delovi.push(b); od += s.length;
        if(d.kraj) break;
        if(!s.length) throw new Error('fajl je kraći');
      }
      return await new Blob(delovi).text();
    },
    otvori: function(url){ return Spoljno.otvori({ url: url }); },
    traka: function(boja){ try{ Trake.boja({ boja: boja }).catch(function(){}); }catch(e){} },
    apk: function(){ return App.getInfo().then(function(i){ return 'APK ' + ((i && i.build) || '?'); }); },
    /* fajlovi koji su stigli preko „Podeli“ → [File]; greske = koliko ih nije moglo da se pročita */
    prijem: async function(){
      var r = await Prijem.uzmi(), l = [], greske = (r && r.greske) || 0;
      for(const f of (r && r.fajlovi) || []){
        try{
          var delovi = [], od = 0;
          for(;;){
            var d = await Prijem.citaj({ id: f.id, od: od }), s = atob(d.podaci || ''), b = new Uint8Array(s.length);
            for(var i = 0; i < s.length; i++) b[i] = s.charCodeAt(i);
            delovi.push(b); od += s.length;
            if(d.kraj || !s.length) break;
          }
          l.push(new File(delovi, f.ime, { type: f.mime }));
        }catch(e){ console.error('tr-native prijem', e); greske++; }
        Prijem.gotovo({ id: f.id }).catch(function(){});
      }
      return { fajlovi: l, greske: greske };
    },
    naPrijem: function(fn){ Prijem.addListener('stiglo', fn); }
  };

  navigator.canShare = function(d){ return !!(d && d.files && d.files.length); };
  navigator.share = async function(d){
    var f = d && d.files && d.files[0];
    if(!f) throw new DOMException('Nema fajla', 'DataError');
    var r = await uKes(f, 'deli/' + Date.now() + '/' + bezbedno(f.name));
    try{ await Share.share({ title: d.title || f.name, files: [r.uri], dialogTitle: d.title || f.name }); }
    catch(e){ if(/cancel/i.test(String(e && e.message || e))) throw new DOMException('Otkazano', 'AbortError'); throw e; }
  };

  try{
    var cb = navigator.clipboard || {};
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: {
      readText: function(){ return Spoljno.nalepi().then(function(r){ return (r && r.tekst) || ''; }); },
      writeText: cb.writeText ? cb.writeText.bind(cb) : function(){ return Promise.reject(new Error('nema')); }
    } });
  }catch(e){ console.error('tr-native clipboard', e); }

  /* Nazad telefona = jedan korak nazad kroz prozore same aplikacije; sa početnog ekrana pitanje „Izlazak“, pa izlaz */
  function izadji(){ try{ App.exitApp(); }catch(e){} }
  App.addListener('backButton', function(){
    try{
      var ex = document.getElementById('exitBackdrop');
      if(ex && ex.style.display !== 'none'){ izadji(); return; }
      if(typeof overlayStack !== 'undefined' && overlayStack.length){ history.back(); return; }
      if(typeof showExitConfirm === 'function') showExitConfirm(); else izadji();
    }catch(e){ console.error('tr-native nazad', e); }
  });
  document.addEventListener('click', function(e){
    if(e.target && e.target.closest && e.target.closest('#exitLeaveBtn')){ e.stopPropagation(); e.preventDefault(); izadji(); }
  }, true);
})();
