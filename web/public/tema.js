// Tema antes de pintar para que no parpadee: lo elegido por la persona, o el del sistema.
// Va en un archivo aparte (no en línea) para que la CSP no necesite 'unsafe-inline'.
try {
  var t = localStorage.getItem('pesca.tema');
  if (t === 'dia' || t === 'noche') document.documentElement.dataset.tema = t;
} catch (e) {}
