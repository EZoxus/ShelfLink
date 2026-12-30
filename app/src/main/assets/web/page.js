// Runs in every page of the in-app browser, before the page's own scripts.
(() => {
  if (window.shelflink || !window.shelflinkFiles) return;

  // Some sites make the file inside the page, and throw it away as soon as the download starts.
  // Keeping it for a while gives the app time to fetch it.
  const files = new Map();
  const create = URL.createObjectURL.bind(URL);
  const revoke = URL.revokeObjectURL.bind(URL);
  URL.createObjectURL = object => {
    const url = create(object);
    if (object instanceof Blob) files.set(url, object);
    return url;
  };
  URL.revokeObjectURL = url => setTimeout(() => { files.delete(url); revoke(url); }, 120000);

  const PIECE = 256 * 1024;
  const toBase64 = blob => new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });

  const send = async (url, id) => {
    const post = message => window.shelflinkFiles.postMessage(JSON.stringify({ id, ...message }));
    try {
      const file = files.get(url);
      if (file) {
        for (let start = 0; start < file.size; start += PIECE) {
          post({ size: file.size, data: await toBase64(file.slice(start, start + PIECE)) });
        }
      } else {
        const response = await fetch(url);
        if (!response.ok) throw new Error(response.status);
        const size = Number(response.headers.get('content-length')) || 0;
        // Sent on as it comes in, so the app can see that a large file is still on its way.
        const reader = response.body.getReader();
        for (;;) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value.length) post({ size, data: await toBase64(new Blob([value])) });
        }
      }
      post({ done: true });
    } catch (error) {
      post({ failed: true });
    }
  };

  // Finds the site's own reader: a link or button that says so, or that leads to one.
  const SAYS_READ = /^\W*(read|open|start)\s+(it\s+|this\s+|the\s+|your\s+)?((e-?)?book\s+)?(now|online|here|in\s+(your\s+|the\s+)?browser|on\s+the\s+web)\b|^\W*(open\s+)?(web|online|cloud|browser)\s*-?\s*reader\b|^\W*(read|read\s+(this\s+)?(e-?)?book|borrow\s*(&|and)\s*read)\W*$|lire en ligne|online lesen|jetzt lesen|leer (en línea|ahora|online)|leggi (online|ora)|ler (online|agora)|czytaj online|çevrimiçi oku|hemen oku|читать онлайн/i;
  const LEADS_TO_READER = /\/(web-?|online-?|cloud-?)?(reader|viewer)([\/?#.]|$)|\/read-?online|[?&]view=theater|\/stream\/|\/read\/?([?#]|$)/i;
  const NOT_A_READER = /review|more|sample|preview|excerpt|about|policy|terms|blog|e-?reader devices/i;
  let reader = null;
  const findReader = () => {
    let best = 0;
    reader = null;
    for (const element of document.querySelectorAll('a[href], button, [role=button], input[type=submit]')) {
      if (!element.getClientRects().length) continue;
      const text = (element.innerText || element.value || element.getAttribute('aria-label') || '').trim().slice(0, 80);
      const href = element.href || '';
      if (NOT_A_READER.test(text) || href.startsWith('mailto:')) continue;
      const score = (SAYS_READ.test(text) ? 2 : 0) + (LEADS_TO_READER.test(href) ? 1 : 0);
      if (score > best) { best = score; reader = element; }
    }
    return best > 0;
  };

  Object.defineProperty(window, 'shelflink', {
    value: Object.freeze({ send, findReader, openReader: () => { if (reader) reader.click(); } }),
  });
})();
