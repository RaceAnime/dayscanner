/**
 * Offline PDF Renderer wrapper powered by bundled pdfjs-dist v4 ESM build.
 * Zero network requests — loads vendor/pdf.min.mjs and vendor/pdf.worker.min.mjs locally.
 */
window.PdfRenderer = (() => {
  let libPromise = null;

  async function getLib() {
    if (!libPromise) {
      libPromise = (async () => {
        const mod = await import('../vendor/pdf.min.mjs');
        mod.GlobalWorkerOptions.workerSrc = new URL('../vendor/pdf.worker.min.mjs', window.location.href).href;
        return mod;
      })();
    }
    return libPromise;
  }

  function base64ToUint8(b64) {
    const bin = atob(b64);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  }

  async function openDocument(filePath, password = '') {
    const pdfjs = await getLib();
    const b64 = await window.dayscanner.readFileBase64(filePath);
    if (!b64) throw new Error('Could not read PDF file');
    const data = base64ToUint8(b64);
    return pdfjs.getDocument({ data, password: password || undefined }).promise;
  }

  async function renderPageToDataUrl(pdfDoc, pageNum1Based, scale = 1.6, mime = 'image/jpeg', quality = 0.92) {
    const page = await pdfDoc.getPage(pageNum1Based);
    const viewport = page.getViewport({ scale });
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(viewport.width));
    canvas.height = Math.max(1, Math.round(viewport.height));
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: ctx, viewport }).promise;
    return {
      dataUrl: canvas.toDataURL(mime, quality),
      width: canvas.width,
      height: canvas.height,
    };
  }

  async function renderAllPages(filePath, scale = 2.0, onProgress = null) {
    const doc = await openDocument(filePath);
    const pages = [];
    for (let i = 1; i <= doc.numPages; i++) {
      const rendered = await renderPageToDataUrl(doc, i, scale, 'image/jpeg', 0.92);
      pages.push(rendered.dataUrl);
      if (onProgress) onProgress(i, doc.numPages);
    }
    return { numPages: doc.numPages, pages };
  }

  async function renderThumbnails(filePath, password = '', maxPages = 60) {
    const doc = await openDocument(filePath, password);
    const count = Math.min(doc.numPages, maxPages);
    const thumbs = [];
    for (let i = 1; i <= count; i++) {
      const r = await renderPageToDataUrl(doc, i, 0.35, 'image/jpeg', 0.72);
      thumbs.push({ page: i, dataUrl: r.dataUrl });
    }
    return { numPages: doc.numPages, thumbs };
  }

  return { openDocument, renderPageToDataUrl, renderAllPages, renderThumbnails };
})();
