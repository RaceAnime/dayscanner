/**
 * Dayscanner Desktop — Studio Views:
 *   1. OCR Studio (English + Hindi offline)
 *   2. PDF Tools (Import PDF as Scans, Merge, Split, Odd/Even Book Print, Lock)
 *   3. Passport Photo Studio (Exact-mm 300 DPI + Offline BG Removal)
 *   4. ID Card & Collage Studio (ISO 85.6x54mm Front/Back + 9 grid/freeform templates)
 *   5. Signature Studio (Draw + Photo Import with Paper BG Removal)
 *   6. File Converter (Images, SVG, DOCX, XLSX, CSV, MD, HTML, JSON, EPUB)
 *   7. eBook & PDF Reader (OpenDyslexic, Themes, Bookmarks, TOC)
 */
window.Studios = (() => {
  const esc = (s) =>
    String(s ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');

  const fmtBytes = (b) => {
    if (!b || b <= 0) return '0 B';
    const u = ['B', 'KB', 'MB', 'GB'];
    const i = Math.min(u.length - 1, Math.floor(Math.log(b) / Math.log(1024)));
    return `${(b / Math.pow(1024, i)).toFixed(i === 0 ? 0 : 1)} ${u[i]}`;
  };

  // ==================== 1. OCR STUDIO ====================
  async function renderOcr(stage, App) {
    const st = App.studioState.ocr;
    stage.innerHTML = `
      <div class="view-scroll">
        <div class="view-header">
          <div>
            <h1 class="view-title">Offline OCR Studio</h1>
            <p class="view-subtitle">On-device English &amp; Hindi (Devanagari) text recognition · Zero internet</p>
          </div>
          <div class="header-actions">
            <select class="select" id="ocrLang">
              <option value="eng" ${st.lang === 'eng' ? 'selected' : ''}>English (Latin)</option>
              <option value="hin" ${st.lang === 'hin' ? 'selected' : ''}>Hindi (Devanagari)</option>
              <option value="eng+hin" ${st.lang === 'eng+hin' ? 'selected' : ''}>English + Hindi</option>
            </select>
            <button class="btn" id="ocrPickImg">${Icons.upload()} Open Image</button>
            <button class="btn btn-primary" id="ocrRunBtn" ${!st.imageDataUrl || st.running ? 'disabled' : ''}>${Icons.ocr()} ${st.running ? 'Extracting...' : 'Extract Text'}</button>
          </div>
        </div>

        ${st.running ? `
          <div class="glass-card compact" style="margin-bottom:14px;">
            <div class="row-between" style="margin-bottom:6px;">
              <strong style="font-size:12.5px;" id="ocrProgLabel">${esc(st.statusText || 'Initializing offline engine...')}</strong>
              <span class="badge badge-cyan" id="ocrProgPct">${Math.round((st.progress || 0) * 100)}%</span>
            </div>
            <div class="progress-track"><div class="progress-fill" id="ocrProgBar" style="width:${Math.round((st.progress || 0) * 100)}%"></div></div>
          </div>
        ` : ''}

        <div class="grid-2" style="gap:16px;align-items:stretch;">
          <div class="glass-card strong col" style="min-height:460px;">
            <div class="row-between">
              <span class="panel-title">Source Image</span>
              ${st.sourceLabel ? `<span class="badge badge-cyan">${esc(st.sourceLabel)}</span>` : ''}
            </div>
            <div style="flex:1;display:flex;align-items:center;justify-content:center;background:var(--input-bg);border-radius:12px;border:1px solid var(--glass-hairline);overflow:hidden;min-height:360px;">
              ${st.imageDataUrl
                ? `<img src="${st.imageDataUrl}" style="max-width:100%;max-height:460px;object-fit:contain;" />`
                : `<div class="empty-state">${Icons.ocr()}<h3>Pick an image to extract text</h3><p class="muted">Supports PNG, JPG, WEBP, or any scanned page from your library.</p><button class="btn btn-primary" id="ocrPickImg2">${Icons.upload()} Choose Image</button></div>`}
            </div>
          </div>

          <div class="glass-card strong col" style="min-height:460px;">
            <div class="row-between">
              <span class="panel-title">Extracted Text ${st.confidence ? `· ${st.confidence}% confidence` : ''}</span>
              <div class="row">
                ${st.targetDocId ? `<button class="btn btn-sm" id="ocrSaveToPage" ${!st.text ? 'disabled' : ''}>${Icons.check()} Save to Page</button>` : ''}
                <button class="btn btn-sm" id="ocrCopyBtn" ${!st.text ? 'disabled' : ''}>${Icons.copy()} Copy</button>
                <button class="btn btn-sm" id="ocrSaveTxtBtn" ${!st.text ? 'disabled' : ''}>${Icons.download()} .TXT</button>
              </div>
            </div>
            <textarea class="textarea" id="ocrTextOut" placeholder="Recognized text will appear here. You can edit, copy, or export it as a .txt file..." style="flex:1;min-height:380px;font-size:13.5px;user-select:text;">${esc(st.text || '')}</textarea>
          </div>
        </div>
      </div>
    `;

    const pickImg = async () => {
      const files = await window.dayscanner.pickFiles({
        multi: false,
        title: 'Choose Image for OCR',
        filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp', 'bmp'] }],
      });
      if (!files.length) return;
      const dataUrl = await window.dayscanner.readFileDataUrl(files[0]);
      st.imageDataUrl = dataUrl;
      st.sourceLabel = files[0].split(/[\\/]/).pop();
      st.targetDocId = null;
      st.targetPageId = null;
      st.confidence = 0;
      renderOcr(stage, App);
    };

    stage.querySelector('#ocrPickImg')?.addEventListener('click', pickImg);
    stage.querySelector('#ocrPickImg2')?.addEventListener('click', pickImg);
    stage.querySelector('#ocrLang')?.addEventListener('change', (e) => {
      st.lang = e.target.value;
      App.state.settings.ocrLang = e.target.value;
      App.persistSettings();
    });
    stage.querySelector('#ocrTextOut')?.addEventListener('input', (e) => { st.text = e.target.value; });

    stage.querySelector('#ocrRunBtn')?.addEventListener('click', async () => {
      if (!st.imageDataUrl || st.running) return;
      st.running = true;
      st.progress = 0;
      st.statusText = 'Loading offline Tesseract engine...';
      renderOcr(stage, App);
      try {
        const res = await window.dayscanner.ocrRecognize({ imageInput: st.imageDataUrl, lang: st.lang });
        st.text = res.text;
        st.confidence = res.confidence;
        App.toast(`OCR complete (${res.confidence}% confidence)`, 'success');
      } catch (err) {
        App.toast(`OCR failed: ${err.message}`, 'error');
      } finally {
        st.running = false;
        renderOcr(stage, App);
      }
    });

    stage.querySelector('#ocrCopyBtn')?.addEventListener('click', async () => {
      await window.dayscanner.copyText(st.text);
      App.toast('Copied text to clipboard', 'success');
    });

    stage.querySelector('#ocrSaveTxtBtn')?.addEventListener('click', async () => {
      const name = `${(st.sourceLabel || 'OCR_Output').replace(/\.[^.]+$/, '')}.txt`;
      const out = await window.dayscanner.saveTextFile(st.text, name);
      App.toast(`Saved ${name}`, 'success', out);
    });

    stage.querySelector('#ocrSaveToPage')?.addEventListener('click', async () => {
      const doc = App.state.docs.find((d) => d.id === st.targetDocId);
      const pg = doc?.pages.find((p) => p.id === st.targetPageId);
      if (!pg) return;
      pg.ocrText = st.text;
      doc.updatedAt = Date.now();
      await App.persistDocs();
      App.toast('OCR text saved to document page', 'success');
    });
  }

  // ==================== 2. PDF TOOLS ====================
  async function renderPdfTools(stage, App) {
    const st = App.studioState.pdf;
    stage.innerHTML = `
      <div class="view-scroll">
        <div class="view-header">
          <div>
            <h1 class="view-title">PDF Toolkit</h1>
            <p class="view-subtitle">Import, merge, split, odd/even book print &amp; password-lock PDFs offline</p>
          </div>
        </div>

        <div class="tools-grid">
          <!-- Import PDF as Editable Scans -->
          <div class="glass-card strong col">
            <div class="row-between">
              <strong style="font-size:15px;">Import PDF to Edit</strong>
              <span class="badge badge-cyan">PDF → Scans</span>
            </div>
            <p class="muted" style="margin:0;">Converts every page of a PDF into an editable Dayscanner document with filters, crop, OCR &amp; signatures.</p>
            <button class="btn btn-primary" id="pdfImportBtn">${Icons.upload()} Select PDF &amp; Import</button>
          </div>

          <!-- Book Print: Odd / Even Split -->
          <div class="glass-card strong col">
            <div class="row-between">
              <strong style="font-size:15px;">Book Print: Odd &amp; Even Split</strong>
              <span class="badge badge-sharp">Manual Duplex</span>
            </div>
            <p class="muted" style="margin:0;">${st.bookPath ? `${esc(st.bookName)} (${st.bookPages} pages → ${Math.ceil(st.bookPages / 2)} odd · ${Math.floor(st.bookPages / 2)} even)` : 'Split any PDF into Odd (1,3,5…) and Even (2,4,6…) PDFs for easy double-sided printing.'}</p>
            <div class="row">
              <button class="btn" id="bookPickBtn">${Icons.pdf()} ${st.bookPath ? 'Change PDF' : 'Choose PDF'}</button>
              <label class="toggle-row" style="font-size:11.5px;flex:1;justify-content:flex-end;">
                <span>Reverse Even</span>
                <span class="switch ${st.reverseEven ? 'on' : ''}" id="bookRevToggle"></span>
              </label>
            </div>
            <button class="btn btn-primary" id="bookRunBtn" ${!st.bookPath ? 'disabled' : ''}>${Icons.print()} Generate Odd &amp; Even PDFs</button>
          </div>

          <!-- Merge PDFs -->
          <div class="glass-card strong col">
            <div class="row-between">
              <strong style="font-size:15px;">Merge Multiple PDFs</strong>
              <span class="badge badge-cyan">${st.mergePaths.length} files</span>
            </div>
            <div style="display:flex;flex-direction:column;gap:5px;max-height:140px;overflow-y:auto;">
              ${st.mergePaths.length === 0
                ? `<div class="muted">No PDFs added yet.</div>`
                : st.mergePaths.map((p, i) => `
                  <div class="row-between" style="padding:5px 8px;background:var(--input-bg);border-radius:8px;font-size:12px;">
                    <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${i + 1}. ${esc(p.split(/[\\/]/).pop())}</span>
                    <div class="row" style="gap:3px;">
                      <button class="btn btn-sm" data-merge-up="${i}" ${i === 0 ? 'disabled' : ''}>↑</button>
                      <button class="btn btn-sm btn-danger" data-merge-del="${i}">×</button>
                    </div>
                  </div>`).join('')}
            </div>
            <div class="grid-2">
              <input class="input" id="mergeName" value="${esc(st.mergeName)}" placeholder="Output name" />
              <input class="input" id="mergePwd" type="password" value="${esc(st.mergePwd)}" placeholder="Optional password" />
            </div>
            <div class="row">
              <button class="btn" id="mergeAddBtn">${Icons.plus()} Add PDFs</button>
              <button class="btn btn-primary" style="flex:1;" id="mergeRunBtn" ${st.mergePaths.length < 2 ? 'disabled' : ''}>Merge &amp; Save</button>
            </div>
          </div>

          <!-- Password Lock PDF -->
          <div class="glass-card strong col">
            <div class="row-between">
              <strong style="font-size:15px;">Lock PDF with Password</strong>
              <span class="badge badge-cyan">Encrypted</span>
            </div>
            <p class="muted" style="margin:0;">${st.lockPath ? esc(st.lockName) : 'Encrypt any PDF locally so only someone with the password can open it.'}</p>
            <div class="grid-2">
              <input class="input" id="lockName" value="${esc(st.lockOutName)}" placeholder="Output name" />
              <input class="input" id="lockPwd" type="password" value="${esc(st.lockPwd)}" placeholder="New password" />
            </div>
            <div class="row">
              <button class="btn" id="lockPickBtn">${Icons.pdf()} Choose PDF</button>
              <button class="btn btn-primary" style="flex:1;" id="lockRunBtn" ${!st.lockPath ? 'disabled' : ''}>${Icons.lock()} Protect PDF</button>
            </div>
          </div>
        </div>

        <!-- Visual Split / Extract Pages Card -->
        <div class="glass-card strong col mt-2">
          <div class="row-between">
            <div>
              <strong style="font-size:15px;">Split / Extract Pages</strong>
              <span class="muted" style="margin-left:8px;">${st.splitPath ? `${esc(st.splitName)} · ${st.splitTotalPages} pages · ${st.splitSelected.size} selected` : 'Click thumbnails to choose exact pages to extract'}</span>
            </div>
            <div class="row">
              <button class="btn" id="splitPickBtn">${Icons.pdf()} Choose PDF</button>
              ${st.splitThumbs.length ? `
                <button class="btn btn-sm" id="splitAllBtn">All</button>
                <button class="btn btn-sm" id="splitOddBtn">Odd</button>
                <button class="btn btn-sm" id="splitEvenBtn">Even</button>
                <button class="btn btn-sm" id="splitClearBtn">Clear</button>
              ` : ''}
            </div>
          </div>

          ${st.splitThumbs.length ? `
            <div class="thumb-select-grid">
              ${st.splitThumbs.map((t) => `
                <div class="thumb-select-item ${st.splitSelected.has(t.page) ? 'selected' : ''}" data-split-pg="${t.page}">
                  <img src="${t.dataUrl}" />
                  <span>${t.page}</span>
                </div>`).join('')}
            </div>
            <div class="row">
              <input class="input" id="splitOutName" value="${esc(st.splitOutName)}" placeholder="Extracted PDF name" style="flex:1;" />
              <input class="input" id="splitOutPwd" type="password" value="${esc(st.splitOutPwd)}" placeholder="Optional password" style="width:190px;" />
              <button class="btn btn-primary" id="splitRunBtn" ${st.splitSelected.size === 0 ? 'disabled' : ''}>Extract ${st.splitSelected.size} Page(s)</button>
            </div>
          ` : `<div class="muted" style="padding:10px 0;">Choose a PDF to preview pages and pick which ones to extract.</div>`}
        </div>
      </div>
    `;

    // Handlers
    stage.querySelector('#pdfImportBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: false, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
      if (!files.length) return;
      App.toast('Rendering PDF pages into editable scans...');
      try {
        const res = await window.PdfRenderer.renderAllPages(files[0], 1.9);
        const title = files[0].split(/[\\/]/).pop().replace(/\.pdf$/i, '');
        await App.createDocumentFromDataUrls(res.pages, title);
      } catch (err) {
        App.toast(`Failed to import PDF: ${err.message}`, 'error');
      }
    });

    stage.querySelector('#bookPickBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: false, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
      if (!files.length) return;
      const info = await window.dayscanner.pdfInfo(files[0]);
      st.bookPath = files[0];
      st.bookName = files[0].split(/[\\/]/).pop();
      st.bookPages = info.pageCount;
      renderPdfTools(stage, App);
    });
    stage.querySelector('#bookRevToggle')?.addEventListener('click', () => {
      st.reverseEven = !st.reverseEven;
      renderPdfTools(stage, App);
    });
    stage.querySelector('#bookRunBtn')?.addEventListener('click', async () => {
      try {
        const base = (st.bookName || 'Book_Print').replace(/\.pdf$/i, '');
        const res = await window.dayscanner.pdfSplitOddEven({
          pdfPath: st.bookPath,
          baseName: base,
          reverseEven: st.reverseEven,
        });
        App.toast(`Created ${res.files.length} PDF(s) in Downloads/Dayscanner`, 'success', res.files[0]?.path);
      } catch (err) {
        App.toast(`Split failed: ${err.message}`, 'error');
      }
    });

    stage.querySelector('#mergeAddBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: true, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
      if (files.length) { st.mergePaths.push(...files); renderPdfTools(stage, App); }
    });
    stage.querySelectorAll('[data-merge-up]').forEach((b) =>
      b.addEventListener('click', () => {
        const i = Number(b.dataset.mergeUp);
        if (i > 0) {
          [st.mergePaths[i - 1], st.mergePaths[i]] = [st.mergePaths[i], st.mergePaths[i - 1]];
          renderPdfTools(stage, App);
        }
      })
    );
    stage.querySelectorAll('[data-merge-del]').forEach((b) =>
      b.addEventListener('click', () => {
        st.mergePaths.splice(Number(b.dataset.mergeDel), 1);
        renderPdfTools(stage, App);
      })
    );
    stage.querySelector('#mergeName')?.addEventListener('input', (e) => { st.mergeName = e.target.value; });
    stage.querySelector('#mergePwd')?.addEventListener('input', (e) => { st.mergePwd = e.target.value; });
    stage.querySelector('#mergeRunBtn')?.addEventListener('click', async () => {
      try {
        const name = `${(st.mergeName || 'Merged_Document').replace(/\.pdf$/i, '')}.pdf`;
        const res = await window.dayscanner.pdfMerge({ pdfPaths: st.mergePaths, fileName: name, password: st.mergePwd });
        App.toast(`Merged ${res.pageCount} pages (${fmtBytes(res.size)})`, 'success', res.outPath);
      } catch (err) {
        App.toast(`Merge failed: ${err.message}`, 'error');
      }
    });

    stage.querySelector('#lockPickBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: false, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
      if (!files.length) return;
      st.lockPath = files[0];
      st.lockName = files[0].split(/[\\/]/).pop();
      st.lockOutName = `${st.lockName.replace(/\.pdf$/i, '')}_Locked`;
      renderPdfTools(stage, App);
    });
    stage.querySelector('#lockName')?.addEventListener('input', (e) => { st.lockOutName = e.target.value; });
    stage.querySelector('#lockPwd')?.addEventListener('input', (e) => { st.lockPwd = e.target.value; });
    stage.querySelector('#lockRunBtn')?.addEventListener('click', async () => {
      try {
        const res = await window.dayscanner.pdfLock({
          pdfPath: st.lockPath,
          password: st.lockPwd,
          fileName: `${(st.lockOutName || 'Protected').replace(/\.pdf$/i, '')}.pdf`,
        });
        App.toast(`Locked PDF saved (${fmtBytes(res.size)})`, 'success', res.outPath);
      } catch (err) {
        App.toast(`Lock failed: ${err.message}`, 'error');
      }
    });

    stage.querySelector('#splitPickBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: false, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
      if (!files.length) return;
      App.toast('Generating page thumbnails...');
      try {
        const res = await window.PdfRenderer.renderThumbnails(files[0]);
        st.splitPath = files[0];
        st.splitName = files[0].split(/[\\/]/).pop();
        st.splitTotalPages = res.numPages;
        st.splitThumbs = res.thumbs;
        st.splitSelected = new Set();
        st.splitOutName = `${st.splitName.replace(/\.pdf$/i, '')}_Extracted`;
        renderPdfTools(stage, App);
      } catch (err) {
        App.toast(`Could not read PDF: ${err.message}`, 'error');
      }
    });
    stage.querySelectorAll('[data-split-pg]').forEach((el) =>
      el.addEventListener('click', () => {
        const pg = Number(el.dataset.splitPg);
        if (st.splitSelected.has(pg)) st.splitSelected.delete(pg);
        else st.splitSelected.add(pg);
        renderPdfTools(stage, App);
      })
    );
    stage.querySelector('#splitAllBtn')?.addEventListener('click', () => {
      st.splitThumbs.forEach((t) => st.splitSelected.add(t.page));
      renderPdfTools(stage, App);
    });
    stage.querySelector('#splitOddBtn')?.addEventListener('click', () => {
      st.splitSelected = new Set(st.splitThumbs.filter((t) => t.page % 2 === 1).map((t) => t.page));
      renderPdfTools(stage, App);
    });
    stage.querySelector('#splitEvenBtn')?.addEventListener('click', () => {
      st.splitSelected = new Set(st.splitThumbs.filter((t) => t.page % 2 === 0).map((t) => t.page));
      renderPdfTools(stage, App);
    });
    stage.querySelector('#splitClearBtn')?.addEventListener('click', () => {
      st.splitSelected.clear();
      renderPdfTools(stage, App);
    });
    stage.querySelector('#splitOutName')?.addEventListener('input', (e) => { st.splitOutName = e.target.value; });
    stage.querySelector('#splitOutPwd')?.addEventListener('input', (e) => { st.splitOutPwd = e.target.value; });
    stage.querySelector('#splitRunBtn')?.addEventListener('click', async () => {
      try {
        const pages = [...st.splitSelected].sort((a, b) => a - b);
        const res = await window.dayscanner.pdfSplit({
          pdfPath: st.splitPath,
          pages,
          fileName: `${(st.splitOutName || 'Extracted_Pages').replace(/\.pdf$/i, '')}.pdf`,
          outputPassword: st.splitOutPwd,
        });
        App.toast(`Extracted ${res.pageCount} page(s)`, 'success', res.outPath);
      } catch (err) {
        App.toast(`Extract failed: ${err.message}`, 'error');
      }
    });
  }

  // ==================== 3. PASSPORT PHOTO STUDIO ====================
  async function renderPassport(stage, App) {
    const st = App.studioState.passport;
    const active = st.items.find((i) => i.id === st.activeId) || st.items[0] || null;
    if (active) st.activeId = active.id;

    const preview = st.items.length > 0
      ? await ImageEngine.renderPassportSheets(st.items, st.opts, 120)
      : { pages: [], pageCount: 0, paper: ImageEngine.PASSPORT_PAPERS[st.opts.paper] };

    const bgSwatches = ['#FFFFFF', '#E0F2FE', '#93C5FD', '#2563EB', '#E2E8F0', '#DC2626'];

    stage.innerHTML = `
      <div class="studio-shell">
        <div class="studio-toolbar">
          <div class="row">
            <strong style="font-size:15px;">Passport Photo Studio</strong>
            <span class="badge badge-cyan">300 DPI Exact-mm</span>
            ${preview.pageCount > 0 ? `<span class="badge badge-sharp">${preview.pageCount} sheet(s) · ${esc(preview.paper.label)}</span>` : ''}
          </div>
          <div class="row">
            <button class="btn" id="ppAddPhoto">${Icons.plus()} Add Photo</button>
            <button class="btn" id="ppPrintBtn" ${!st.items.length ? 'disabled' : ''}>${Icons.print()} Print</button>
            <button class="btn" id="ppSavePngBtn" ${!st.items.length ? 'disabled' : ''}>${Icons.download()} PNG (300 DPI)</button>
            <button class="btn btn-primary" id="ppExportPdfBtn" ${!st.items.length ? 'disabled' : ''}>${Icons.pdf()} Export PDF</button>
          </div>
        </div>

        <div class="studio-body">
          <div class="studio-left">
            <div class="panel-title">Photo Queue (${st.items.length})</div>
            ${st.items.length === 0 ? `<div class="muted">Add one or more portrait photos to build a true-size printable sheet.</div>` : ''}
            ${st.items.map((it, idx) => `
              <div class="film-thumb ${active && active.id === it.id ? 'active' : ''}" data-pp-sel="${it.id}">
                <img src="${it.useCutout && it.cutoutDataUrl ? it.cutoutDataUrl : it.originalDataUrl}" style="background:${it.bgColor};" />
                <span class="film-num">${it.copies}×</span>
                <div class="film-actions">
                  <span style="font-size:10.5px;color:var(--ink-muted);padding-left:4px;">#${idx + 1} ${it.wMm}×${it.hMm}</span>
                  <button class="del" data-pp-del="${it.id}">✕</button>
                </div>
              </div>
            `).join('')}
          </div>

          <div class="studio-center">
            ${preview.pages.length > 0 ? `
              <div class="canvas-stage-wrap" style="max-height:calc(100vh - 150px);overflow:hidden;">
                <img src="${preview.pages[Math.min(st.previewPage, preview.pages.length - 1)]}" style="max-height:calc(100vh - 165px);max-width:100%;display:block;" />
              </div>
              ${preview.pageCount > 1 ? `
                <div class="row mt-1">
                  <button class="btn btn-sm" id="ppPrevPg" ${st.previewPage <= 0 ? 'disabled' : ''}>Prev</button>
                  <span class="muted">Sheet ${st.previewPage + 1} / ${preview.pageCount}</span>
                  <button class="btn btn-sm" id="ppNextPg" ${st.previewPage >= preview.pageCount - 1 ? 'disabled' : ''}>Next</button>
                </div>` : ''}
            ` : `
              <div class="empty-state">
                ${Icons.passport()}
                <h3>Exact-Millimeter Passport Sheets</h3>
                <p class="muted" style="max-width:340px;">Supports India (35×45 mm), US/Visa (51×51 mm), PAN (25×35 mm), Stamp &amp; Custom sizes with offline background removal and crop marks.</p>
                <button class="btn btn-primary btn-lg" id="ppAddPhotoEmpty">${Icons.plus()} Add Portrait Photo</button>
              </div>
            `}
          </div>

          <div class="studio-right">
            ${active ? `
              <div class="panel-section">
                <div class="panel-title">Photo Size Preset</div>
                <div class="chip-row">
                  ${ImageEngine.PASSPORT_PRESETS.map((p) => `
                    <button class="chip ${active.presetId === p.id ? 'active' : ''}" data-pp-preset="${p.id}">${esc(p.label)}</button>
                  `).join('')}
                </div>
                <div class="grid-2">
                  <div class="field"><label>Width (mm)</label><input class="input" type="number" step="0.5" id="ppW" value="${active.wMm}" /></div>
                  <div class="field"><label>Height (mm)</label><input class="input" type="number" step="0.5" id="ppH" value="${active.hMm}" /></div>
                </div>
                <div class="row">
                  <div class="field" style="flex:1;"><label>Copies</label><input class="input" type="number" min="1" max="80" id="ppCopies" value="${active.copies}" /></div>
                  <button class="btn" id="ppFillBtn" style="margin-top:18px;">Fill Sheet</button>
                </div>
              </div>

              <div class="panel-section">
                <div class="panel-title">Background Removal (Offline)</div>
                <div class="row">
                  <button class="btn btn-sm ${active.useCutout ? 'btn-primary' : ''}" id="ppBgToggle" style="flex:1;">${Icons.sparkles()} ${active.useCutout ? 'Cutout Active' : 'Remove Background'}</button>
                </div>
                <div class="slider-row">
                  <div class="slider-head"><span>Tolerance</span><span>${active.bgTol}</span></div>
                  <input type="range" min="18" max="95" id="ppBgTol" value="${active.bgTol}" />
                </div>
                <div class="swatch-row">
                  ${bgSwatches.map((hex) => `<div class="swatch ${active.bgColor.toUpperCase() === hex ? 'active' : ''}" data-pp-bg="${hex}" style="background:${hex};"></div>`).join('')}
                  <input type="color" id="ppBgCustom" value="${active.bgColor}" title="Custom background" style="width:28px;height:28px;border:none;background:none;cursor:pointer;" />
                </div>
              </div>

              <div class="panel-section">
                <div class="panel-title">Framing &amp; Color</div>
                <div class="slider-row"><div class="slider-head"><span>Zoom</span><span>${active.zoom.toFixed(2)}×</span></div><input type="range" min="0.8" max="2.6" step="0.05" id="ppZoom" value="${active.zoom}" /></div>
                <div class="slider-row"><div class="slider-head"><span>Pan Y (Headroom)</span><span>${Math.round(active.panY * 100)}%</span></div><input type="range" min="-0.4" max="0.4" step="0.02" id="ppPanY" value="${active.panY}" /></div>
                <div class="slider-row"><div class="slider-head"><span>Brightness</span><span>${active.brightness}</span></div><input type="range" min="-40" max="50" id="ppBright" value="${active.brightness}" /></div>
                <div class="slider-row"><div class="slider-head"><span>Contrast</span><span>${active.contrast.toFixed(2)}</span></div><input type="range" min="0.7" max="1.6" step="0.05" id="ppContrast" value="${active.contrast}" /></div>
                <div class="slider-row"><div class="slider-head"><span>Warmth</span><span>${active.warmth.toFixed(2)}</span></div><input type="range" min="-0.5" max="0.5" step="0.05" id="ppWarmth" value="${active.warmth}" /></div>
              </div>
            ` : ''}

            <div class="panel-section">
              <div class="panel-title">Sheet Layout</div>
              <div class="field"><label>Paper Size</label>
                <select class="select" id="ppPaper">
                  ${Object.values(ImageEngine.PASSPORT_PAPERS).map((p) => `<option value="${p.id}" ${st.opts.paper === p.id ? 'selected' : ''}>${esc(p.label)}</option>`).join('')}
                </select>
              </div>
              <div class="field"><label>Cut Guides</label>
                <select class="select" id="ppCut">
                  <option value="crop_marks" ${st.opts.cutGuide === 'crop_marks' ? 'selected' : ''}>Crop marks</option>
                  <option value="lines" ${st.opts.cutGuide === 'lines' ? 'selected' : ''}>Dashed cutting lines</option>
                  <option value="outlines" ${st.opts.cutGuide === 'outlines' ? 'selected' : ''}>Solid outlines</option>
                  <option value="none" ${st.opts.cutGuide === 'none' ? 'selected' : ''}>None</option>
                </select>
              </div>
              <div class="grid-2">
                <div class="field"><label>Margin (mm)</label><input class="input" type="number" id="ppMargin" value="${st.opts.marginMm}" min="2" max="30" /></div>
                <div class="field"><label>Gap (mm)</label><input class="input" type="number" id="ppGap" value="${st.opts.gapMm}" min="0" max="20" /></div>
              </div>
              <label class="toggle-row"><span>Photo Border</span><span class="switch ${st.opts.photoBorder ? 'on' : ''}" id="ppPhotoBorder"></span></label>
              <label class="toggle-row"><span>50 mm Verification Ruler</span><span class="switch ${st.opts.calibrationRuler ? 'on' : ''}" id="ppRuler"></span></label>
              <label class="toggle-row"><span>Rotate to Fit</span><span class="switch ${st.opts.allowRotate ? 'on' : ''}" id="ppAllowRot"></span></label>
            </div>
          </div>
        </div>
      </div>
    `;

    const addPhotos = async () => {
      const files = await window.dayscanner.pickFiles({
        multi: true,
        title: 'Add Passport Photo(s)',
        filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp'] }],
      });
      for (const f of files) {
        const dataUrl = await window.dayscanner.readFileDataUrl(f);
        const item = {
          id: crypto.randomUUID(),
          originalDataUrl: dataUrl,
          cutoutDataUrl: null,
          useCutout: false,
          bgTol: 48,
          bgColor: '#FFFFFF',
          presetId: 'in_pp',
          wMm: 35,
          hMm: 45,
          copies: 8,
          zoom: 1,
          panX: 0,
          panY: 0,
          brightness: 0,
          contrast: 1,
          saturation: 1,
          warmth: 0,
          sharpness: 0.15,
          rotationDeg: 0,
          straightenDeg: 0,
        };
        st.items.push(item);
        st.activeId = item.id;
      }
      renderPassport(stage, App);
    };

    stage.querySelector('#ppAddPhoto')?.addEventListener('click', addPhotos);
    stage.querySelector('#ppAddPhotoEmpty')?.addEventListener('click', addPhotos);
    stage.querySelectorAll('[data-pp-sel]').forEach((el) =>
      el.addEventListener('click', () => { st.activeId = el.dataset.ppSel; renderPassport(stage, App); })
    );
    stage.querySelectorAll('[data-pp-del]').forEach((el) =>
      el.addEventListener('click', (e) => {
        e.stopPropagation();
        st.items = st.items.filter((i) => i.id !== el.dataset.ppDel);
        renderPassport(stage, App);
      })
    );
    stage.querySelector('#ppPrevPg')?.addEventListener('click', () => { st.previewPage--; renderPassport(stage, App); });
    stage.querySelector('#ppNextPg')?.addEventListener('click', () => { st.previewPage++; renderPassport(stage, App); });

    if (active) {
      stage.querySelectorAll('[data-pp-preset]').forEach((btn) =>
        btn.addEventListener('click', () => {
          const p = ImageEngine.PASSPORT_PRESETS.find((x) => x.id === btn.dataset.ppPreset);
          if (p) {
            active.presetId = p.id;
            if (p.id !== 'custom') { active.wMm = p.wMm; active.hMm = p.hMm; }
            renderPassport(stage, App);
          }
        })
      );
      stage.querySelector('#ppW')?.addEventListener('change', (e) => { active.wMm = Math.max(10, Number(e.target.value) || 35); active.presetId = 'custom'; renderPassport(stage, App); });
      stage.querySelector('#ppH')?.addEventListener('change', (e) => { active.hMm = Math.max(10, Number(e.target.value) || 45); active.presetId = 'custom'; renderPassport(stage, App); });
      stage.querySelector('#ppCopies')?.addEventListener('change', (e) => { active.copies = Math.max(1, Math.min(80, Number(e.target.value) || 1)); renderPassport(stage, App); });
      stage.querySelector('#ppFillBtn')?.addEventListener('click', () => {
        active.copies = ImageEngine.computePassportFillCount(st.opts.paper, active.wMm, active.hMm, st.opts.marginMm, st.opts.gapMm, st.opts.calibrationRuler);
        renderPassport(stage, App);
      });

      const runBgRemove = async () => {
        const img = await ImageEngine.loadImage(active.originalDataUrl);
        active.cutoutDataUrl = ImageEngine.removePortraitBackground(img, active.bgTol).toDataURL('image/png');
      };
      stage.querySelector('#ppBgToggle')?.addEventListener('click', async () => {
        if (!active.useCutout) {
          App.toast('Removing background offline...');
          await runBgRemove();
          active.useCutout = true;
        } else {
          active.useCutout = false;
        }
        renderPassport(stage, App);
      });
      stage.querySelector('#ppBgTol')?.addEventListener('change', async (e) => {
        active.bgTol = Number(e.target.value);
        if (active.useCutout) await runBgRemove();
        renderPassport(stage, App);
      });
      stage.querySelectorAll('[data-pp-bg]').forEach((sw) =>
        sw.addEventListener('click', () => { active.bgColor = sw.dataset.ppBg; renderPassport(stage, App); })
      );
      stage.querySelector('#ppBgCustom')?.addEventListener('input', (e) => { active.bgColor = e.target.value; renderPassport(stage, App); });

      const bindChange = (sel, key) => stage.querySelector(sel)?.addEventListener('change', (e) => { active[key] = Number(e.target.value); renderPassport(stage, App); });
      bindChange('#ppZoom', 'zoom');
      bindChange('#ppPanY', 'panY');
      bindChange('#ppBright', 'brightness');
      bindChange('#ppContrast', 'contrast');
      bindChange('#ppWarmth', 'warmth');
    }

    stage.querySelector('#ppPaper')?.addEventListener('change', (e) => { st.opts.paper = e.target.value; renderPassport(stage, App); });
    stage.querySelector('#ppCut')?.addEventListener('change', (e) => { st.opts.cutGuide = e.target.value; renderPassport(stage, App); });
    stage.querySelector('#ppMargin')?.addEventListener('change', (e) => { st.opts.marginMm = Math.max(0, Number(e.target.value) || 0); renderPassport(stage, App); });
    stage.querySelector('#ppGap')?.addEventListener('change', (e) => { st.opts.gapMm = Math.max(0, Number(e.target.value) || 0); renderPassport(stage, App); });
    stage.querySelector('#ppPhotoBorder')?.addEventListener('click', () => { st.opts.photoBorder = !st.opts.photoBorder; renderPassport(stage, App); });
    stage.querySelector('#ppRuler')?.addEventListener('click', () => { st.opts.calibrationRuler = !st.opts.calibrationRuler; renderPassport(stage, App); });
    stage.querySelector('#ppAllowRot')?.addEventListener('click', () => { st.opts.allowRotate = !st.opts.allowRotate; renderPassport(stage, App); });

    stage.querySelector('#ppExportPdfBtn')?.addEventListener('click', async () => {
      App.toast('Rendering 300 DPI Passport PDF...');
      const hi = await ImageEngine.renderPassportSheets(st.items, st.opts, 300);
      const res = await window.dayscanner.pdfExportSheets({
        sheetDataUrls: hi.pages,
        widthMm: hi.paper.wMm,
        heightMm: hi.paper.hMm,
        fileName: `Passport_Sheet_${hi.paper.id.toUpperCase()}.pdf`,
      });
      App.toast(`Exported 300 DPI PDF (${fmtBytes(res.size)})`, 'success', res.outPath);
    });
    stage.querySelector('#ppSavePngBtn')?.addEventListener('click', async () => {
      App.toast('Rendering 300 DPI PNG...');
      const hi = await ImageEngine.renderPassportSheets(st.items, st.opts, 300);
      let lastPath = null;
      for (let i = 0; i < hi.pages.length; i++) {
        lastPath = await window.dayscanner.saveDataUrlToFile(hi.pages[i], `Passport_Sheet_${i + 1}_300DPI.png`);
      }
      App.toast(`Saved ${hi.pages.length} 300 DPI PNG sheet(s)`, 'success', lastPath);
    });
    stage.querySelector('#ppPrintBtn')?.addEventListener('click', async () => {
      const hi = await ImageEngine.renderPassportSheets(st.items, st.opts, 300);
      await window.dayscanner.printImages({ dataUrls: hi.pages, widthMm: hi.paper.wMm, heightMm: hi.paper.hMm });
    });
  }

  // ==================== 4. ID CARD & COLLAGE STUDIO ====================
  async function renderCollage(stage, App) {
    const st = App.studioState.collage;
    const sheetUrl = await ImageEngine.renderCollageSheet(st.templateId, st.tiles, 120);
    const tpl = ImageEngine.COLLAGE_TEMPLATES.find((t) => t.id === st.templateId);

    stage.innerHTML = `
      <div class="studio-shell">
        <div class="studio-toolbar">
          <div class="row">
            <strong style="font-size:15px;">ID Card &amp; Collage Studio</strong>
            <span class="badge badge-cyan">${esc(tpl?.label || st.templateId)}</span>
          </div>
          <div class="row">
            <button class="btn" id="colAddBtn">${Icons.plus()} Add Image(s)</button>
            <button class="btn" id="colClearBtn" ${!st.tiles.length ? 'disabled' : ''}>Clear</button>
            <button class="btn" id="colPrintBtn" ${!st.tiles.length ? 'disabled' : ''}>${Icons.print()} Print</button>
            <button class="btn btn-primary" id="colExportPdfBtn" ${!st.tiles.length ? 'disabled' : ''}>${Icons.pdf()} Export A4 PDF</button>
          </div>
        </div>

        <div class="studio-body">
          <div class="studio-left">
            <div class="panel-title">Templates</div>
            <div class="chip-row">
              ${ImageEngine.COLLAGE_TEMPLATES.map((t) => `
                <button class="chip ${st.templateId === t.id ? 'active' : ''}" data-col-tpl="${t.id}" style="width:100%;justify-content:center;">${esc(t.label)}</button>
              `).join('')}
            </div>
          </div>

          <div class="studio-center">
            <div class="canvas-stage-wrap" id="colSheetWrap" style="position:relative;${tpl?.isFree ? 'background:#fff;height:calc(100vh - 150px);aspect-ratio:210/297;' : ''}">
              ${tpl?.isFree
                ? st.tiles.map((t) => `
                  <div class="free-tile ${st.selectedTileId === t.id ? 'selected' : ''}" data-ft-id="${t.id}" style="left:${(t.centerX - t.boxW / 2) * 100}%;top:${(t.centerY - t.boxH / 2) * 100}%;width:${t.boxW * 100}%;height:${t.boxH * 100}%;">
                    <img src="${t.dataUrl}" style="transform:rotate(${t.rotation || 0}deg);" />
                    <div class="sig-resize" data-ft-rz="${t.id}"></div>
                  </div>
                `).join('')
                : `<img src="${sheetUrl}" id="colSheetImg" style="max-height:calc(100vh - 150px);display:block;" draggable="false" />`}
            </div>
          </div>

          <div class="studio-right">
            <div class="panel-section">
              <div class="panel-title">Items on Sheet (${st.tiles.length})</div>
              <p class="muted" style="margin:0;">${tpl?.isId ? 'Slot 1 = Front · Slot 2 = Back (True ISO ID-1 size: 85.6 × 54 mm on A4).' : 'Rotate, auto-trim, or reorder images. Export at crisp 300 DPI onto A4.'}</p>
              ${st.tiles.map((t, i) => `
                <div class="glass-card compact row" style="padding:7px;gap:8px;">
                  <img src="${t.dataUrl}" style="width:44px;height:44px;object-fit:cover;border-radius:6px;" />
                  <div style="flex:1;min-width:0;">
                    <div style="font-size:11.5px;font-weight:700;">${tpl?.isId ? (i === 0 ? 'Front' : i === 1 ? 'Back' : `Extra ${i + 1}`) : `Image #${i + 1}`}</div>
                    <div class="muted">${t.rotation || 0}°</div>
                  </div>
                  <button class="btn btn-sm" data-col-rot="${i}" title="Rotate 90°">↻</button>
                  <button class="btn btn-sm" data-col-trim="${i}" title="Auto-Trim">✂</button>
                  <button class="btn btn-sm btn-danger" data-col-del="${i}">×</button>
                </div>
              `).join('')}
              <button class="btn" id="colAddBtn2">${Icons.plus()} Add Image(s)</button>
            </div>
          </div>
        </div>
      </div>
    `;

    const addImgs = async () => {
      const files = await window.dayscanner.pickFiles({ multi: true, filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp'] }] });
      for (const f of files) {
        const dataUrl = await window.dayscanner.readFileDataUrl(f);
        const idx = st.tiles.length;
        st.tiles.push({
          id: crypto.randomUUID(),
          dataUrl,
          rotation: 0,
          centerX: 0.35 + (idx % 2) * 0.3,
          centerY: 0.3 + Math.floor(idx / 2) * 0.25,
          boxW: 0.42,
          boxH: 0.28,
          zOrder: idx,
        });
      }
      renderCollage(stage, App);
    };

    stage.querySelector('#colAddBtn')?.addEventListener('click', addImgs);
    stage.querySelector('#colAddBtn2')?.addEventListener('click', addImgs);
    stage.querySelector('#colClearBtn')?.addEventListener('click', () => { st.tiles = []; renderCollage(stage, App); });
    stage.querySelectorAll('[data-col-tpl]').forEach((b) =>
      b.addEventListener('click', () => { st.templateId = b.dataset.colTpl; renderCollage(stage, App); })
    );
    stage.querySelectorAll('[data-col-rot]').forEach((b) =>
      b.addEventListener('click', () => {
        const t = st.tiles[Number(b.dataset.colRot)];
        if (t) { t.rotation = ((t.rotation || 0) + 90) % 360; renderCollage(stage, App); }
      })
    );
    stage.querySelectorAll('[data-col-trim]').forEach((b) =>
      b.addEventListener('click', async () => {
        const t = st.tiles[Number(b.dataset.colTrim)];
        if (!t) return;
        const img = await ImageEngine.loadImage(t.dataUrl);
        const c = ImageEngine.imageToCanvas(img, 1800, 0);
        t.dataUrl = ImageEngine.autoTrimCanvas(c).toDataURL('image/png');
        renderCollage(stage, App);
      })
    );
    stage.querySelectorAll('[data-col-del]').forEach((b) =>
      b.addEventListener('click', () => { st.tiles.splice(Number(b.dataset.colDel), 1); renderCollage(stage, App); })
    );

    // Interactive drag & resize for Freeform collage tiles
    if (tpl?.isFree) {
      const wrap = stage.querySelector('#colSheetWrap');
      stage.querySelectorAll('.free-tile').forEach((el) => {
        const id = el.dataset.ftId;
        const tile = st.tiles.find((x) => x.id === id);
        if (!tile) return;
        const rz = el.querySelector('[data-ft-rz]');
        el.addEventListener('pointerdown', (e) => {
          if (e.target === rz) return;
          st.selectedTileId = id;
          const rect = wrap.getBoundingClientRect();
          const sx = e.clientX, sy = e.clientY, cx = tile.centerX, cy = tile.centerY;
          const move = (me) => {
            tile.centerX = Math.max(0.05, Math.min(0.95, cx + (me.clientX - sx) / rect.width));
            tile.centerY = Math.max(0.05, Math.min(0.95, cy + (me.clientY - sy) / rect.height));
            el.style.left = `${(tile.centerX - tile.boxW / 2) * 100}%`;
            el.style.top = `${(tile.centerY - tile.boxH / 2) * 100}%`;
          };
          const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
          window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
        });
        rz?.addEventListener('pointerdown', (e) => {
          e.stopPropagation();
          const rect = wrap.getBoundingClientRect();
          const sx = e.clientX, sy = e.clientY, ow = tile.boxW, oh = tile.boxH;
          const move = (me) => {
            tile.boxW = Math.max(0.1, Math.min(0.95, ow + (me.clientX - sx) / rect.width));
            tile.boxH = Math.max(0.08, Math.min(0.95, oh + (me.clientY - sy) / rect.height));
            el.style.width = `${tile.boxW * 100}%`;
            el.style.height = `${tile.boxH * 100}%`;
            el.style.left = `${(tile.centerX - tile.boxW / 2) * 100}%`;
            el.style.top = `${(tile.centerY - tile.boxH / 2) * 100}%`;
          };
          const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
          window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
        });
      });
    }
    stage.querySelector('#colExportPdfBtn')?.addEventListener('click', async () => {
      App.toast('Exporting 300 DPI A4 Sheet...');
      const hi = await ImageEngine.renderCollageSheet(st.templateId, st.tiles, 300);
      const res = await window.dayscanner.pdfExportSheets({
        sheetDataUrls: [hi],
        widthMm: 210,
        heightMm: 297,
        fileName: `Dayscanner_${st.templateId.toUpperCase()}_Sheet.pdf`,
      });
      App.toast(`Saved sheet PDF (${fmtBytes(res.size)})`, 'success', res.outPath);
    });
    stage.querySelector('#colPrintBtn')?.addEventListener('click', async () => {
      const hi = await ImageEngine.renderCollageSheet(st.templateId, st.tiles, 250);
      await window.dayscanner.printImages({ dataUrls: [hi], widthMm: 210, heightMm: 297 });
    });
  }

  // ==================== 5. SIGNATURE STUDIO ====================
  async function renderSignatures(stage, App) {
    const st = App.studioState.sig;
    const sigEntries = await Promise.all(
      App.state.signatures.map(async (s) => ({
        ...s,
        dataUrl: await window.dayscanner.readFileDataUrl(s.path),
      }))
    );

    stage.innerHTML = `
      <div class="view-scroll">
        <div class="view-header">
          <div>
            <h1 class="view-title">Signature Vault</h1>
            <p class="view-subtitle">Draw smooth transparent e-signatures or import a photo with automatic paper removal</p>
          </div>
          <div class="header-actions">
            <button class="btn" id="sigImportBtn">${Icons.upload()} Import Photo</button>
          </div>
        </div>

        <div class="glass-card strong col" style="margin-bottom:18px;">
          <div class="row-between">
            <div class="row">
              <input class="input" id="sigName" value="${esc(st.name)}" placeholder="Signature name (e.g. Primary)" style="width:210px;" />
              <div class="swatch-row">
                ${['#0f172a', '#1d4ed8', '#006c7d', '#991b1b'].map((c) => `
                  <div class="swatch ${st.color === c ? 'active' : ''}" data-sig-color="${c}" style="background:${c};width:22px;height:22px;"></div>
                `).join('')}
              </div>
              <label class="row muted">Pen <input type="range" min="1.5" max="8" step="0.5" id="sigWidth" value="${st.width}" style="width:90px;" /></label>
            </div>
            <div class="row">
              <button class="btn btn-sm" id="sigClearBtn">Clear</button>
              <button class="btn btn-primary" id="sigSaveBtn">${Icons.check()} Save Signature</button>
            </div>
          </div>
          <div class="checkerboard" style="border-radius:14px;border:1px solid var(--glass-hairline);overflow:hidden;">
            <canvas id="sigCanvas" width="900" height="240" style="width:100%;height:210px;display:block;cursor:crosshair;"></canvas>
          </div>
        </div>

        <div class="panel-title" style="margin-bottom:10px;">Saved Signatures (${sigEntries.length})</div>
        ${sigEntries.length === 0 ? `<div class="glass-card empty-state">${Icons.signature()}<h3>No saved signatures yet</h3><p class="muted">Draw above or import a photo of your signature on white paper.</p></div>` : `
          <div class="doc-grid">
            ${sigEntries.map((s) => `
              <div class="glass-card strong col" style="padding:12px;">
                <div class="checkerboard" style="height:105px;border-radius:10px;display:flex;align-items:center;justify-content:center;padding:8px;">
                  <img src="${s.dataUrl}" style="max-width:100%;max-height:100%;object-fit:contain;" />
                </div>
                <div class="row-between">
                  <strong style="font-size:13px;">${esc(s.name)}</strong>
                  <div class="row" style="gap:4px;">
                    <button class="btn btn-sm" data-sig-exp="${s.id}" title="Save PNG">${Icons.download()}</button>
                    <button class="btn btn-sm btn-danger" data-sig-del="${s.id}">${Icons.trash()}</button>
                  </div>
                </div>
              </div>
            `).join('')}
          </div>
        `}
      </div>
    `;

    // Drawing canvas
    const canvas = stage.querySelector('#sigCanvas');
    const ctx = canvas.getContext('2d');
    let drawing = false;
    let last = null;
    const pt = (e) => {
      const r = canvas.getBoundingClientRect();
      return { x: ((e.clientX - r.left) / r.width) * canvas.width, y: ((e.clientY - r.top) / r.height) * canvas.height };
    };
    canvas.addEventListener('pointerdown', (e) => { drawing = true; last = pt(e); canvas.setPointerCapture(e.pointerId); });
    canvas.addEventListener('pointermove', (e) => {
      if (!drawing) return;
      const cur = pt(e);
      ctx.strokeStyle = st.color;
      ctx.lineWidth = st.width * 1.4;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.beginPath();
      ctx.moveTo(last.x, last.y);
      ctx.lineTo(cur.x, cur.y);
      ctx.stroke();
      last = cur;
    });
    canvas.addEventListener('pointerup', () => { drawing = false; });

    stage.querySelector('#sigName')?.addEventListener('input', (e) => { st.name = e.target.value; });
    stage.querySelector('#sigWidth')?.addEventListener('input', (e) => { st.width = Number(e.target.value); });
    stage.querySelectorAll('[data-sig-color]').forEach((sw) =>
      sw.addEventListener('click', () => { st.color = sw.dataset.sigColor; renderSignatures(stage, App); })
    );
    stage.querySelector('#sigClearBtn')?.addEventListener('click', () => ctx.clearRect(0, 0, canvas.width, canvas.height));

    stage.querySelector('#sigSaveBtn')?.addEventListener('click', async () => {
      const id = crypto.randomUUID();
      const dataUrl = canvas.toDataURL('image/png');
      const filePath = await window.dayscanner.saveSignatureImage(id, dataUrl);
      App.state.signatures.unshift({ id, name: st.name || 'Signature', path: filePath, createdAt: Date.now() });
      await window.dayscanner.saveSignatures(App.state.signatures);
      App.toast('Signature saved to vault!', 'success');
      renderSignatures(stage, App);
    });

    stage.querySelector('#sigImportBtn')?.addEventListener('click', async () => {
      const files = await window.dayscanner.pickFiles({ multi: false, filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp'] }] });
      if (!files.length) return;
      const raw = await window.dayscanner.readFileDataUrl(files[0]);
      const img = await ImageEngine.loadImage(raw);
      const cleaned = ImageEngine.removeSignatureBackground(img, 195, st.color).toDataURL('image/png');
      const id = crypto.randomUUID();
      const filePath = await window.dayscanner.saveSignatureImage(id, cleaned);
      App.state.signatures.unshift({ id, name: files[0].split(/[\\/]/).pop().replace(/\.[^.]+$/, ''), path: filePath, createdAt: Date.now() });
      await window.dayscanner.saveSignatures(App.state.signatures);
      App.toast('Imported & removed paper background!', 'success');
      renderSignatures(stage, App);
    });

    stage.querySelectorAll('[data-sig-del]').forEach((b) =>
      b.addEventListener('click', async () => {
        App.state.signatures = App.state.signatures.filter((s) => s.id !== b.dataset.sigDel);
        await window.dayscanner.saveSignatures(App.state.signatures);
        renderSignatures(stage, App);
      })
    );
    stage.querySelectorAll('[data-sig-exp]').forEach((b) =>
      b.addEventListener('click', async () => {
        const sig = sigEntries.find((s) => s.id === b.dataset.sigExp);
        if (!sig) return;
        const out = await window.dayscanner.saveDataUrlToFile(sig.dataUrl, `${sig.name}.png`);
        App.toast(`Exported ${sig.name}.png`, 'success', out);
      })
    );
  }

  // ==================== 6. FILE CONVERTER ====================
  async function renderConverter(stage, App) {
    const st = App.studioState.converter;
    stage.innerHTML = `
      <div class="view-scroll">
        <div class="view-header">
          <div>
            <h1 class="view-title">File Converter</h1>
            <p class="view-subtitle">Convert Images, SVG, DOCX, XLSX, CSV, Markdown, HTML, JSON &amp; EPUB 100% offline</p>
          </div>
          <button class="btn btn-primary" id="convPickBtn">${Icons.upload()} Select File</button>
        </div>

        <div class="glass-card strong col" style="max-width:780px;gap:14px;">
          <div class="dropzone" id="convDrop">
            <div style="color:var(--cyan-primary);margin-bottom:8px;">${Icons.convert()}</div>
            <h3 style="margin:0 0 4px;">${st.source ? esc(st.source.name) : 'Drop or click to choose a file'}</h3>
            <p class="muted" style="margin:0;">${st.source ? `${st.source.ext.toUpperCase()} · ${fmtBytes(st.source.size)}` : 'Images, SVG, Word (.docx), Excel (.xlsx), CSV, Markdown, HTML, JSON, TXT, EPUB'}</p>
          </div>

          ${st.source ? `
            <div class="field">
              <label>Convert To</label>
              <div class="chip-row">
                ${st.source.targets.map((t) => `
                  <button class="chip ${st.target === t ? 'active' : ''}" data-conv-tgt="${t}">${t.toUpperCase()}</button>
                `).join('')}
              </div>
            </div>
            <div class="slider-row">
              <div class="slider-head"><span>Image Quality</span><span>${st.quality}%</span></div>
              <input type="range" min="40" max="100" id="convQual" value="${st.quality}" />
            </div>
            <button class="btn btn-primary btn-lg" id="convRunBtn">${Icons.convert()} Convert to ${esc((st.target || '').toUpperCase())}</button>
          ` : ''}

          ${st.lastResult ? `
            <div class="glass-card compact row-between" style="background:rgba(20,184,166,0.1);border-color:rgba(20,184,166,0.3);">
              <div>
                <strong style="color:var(--success);font-size:13px;">Converted successfully!</strong>
                <div class="muted">${esc(st.lastResult.outPath)} (${fmtBytes(st.lastResult.size)})</div>
              </div>
              <div class="row">
                <button class="btn btn-sm" id="convOpenFile">Open</button>
                <button class="btn btn-sm" id="convShowFolder">Show in Folder</button>
              </div>
            </div>
          ` : ''}
        </div>
      </div>
    `;

    const loadFile = async (p) => {
      const info = await window.dayscanner.converterInspect(p);
      st.source = info;
      st.target = info.targets[0];
      st.lastResult = null;
      renderConverter(stage, App);
    };

    const pick = async () => {
      const files = await window.dayscanner.pickFiles({ multi: false });
      if (files.length) loadFile(files[0]);
    };

    stage.querySelector('#convPickBtn')?.addEventListener('click', pick);
    stage.querySelector('#convDrop')?.addEventListener('click', pick);
    stage.querySelectorAll('[data-conv-tgt]').forEach((b) =>
      b.addEventListener('click', () => { st.target = b.dataset.convTgt; renderConverter(stage, App); })
    );
    stage.querySelector('#convQual')?.addEventListener('input', (e) => { st.quality = Number(e.target.value); });
    stage.querySelector('#convOpenFile')?.addEventListener('click', () => window.dayscanner.openPath(st.lastResult.outPath));
    stage.querySelector('#convShowFolder')?.addEventListener('click', () => window.dayscanner.showInFolder(st.lastResult.outPath));

    stage.querySelector('#convRunBtn')?.addEventListener('click', async () => {
      if (!st.source || !st.target) return;
      try {
        const ext = st.source.ext;
        const isImg = ['jpg', 'jpeg', 'png', 'webp', 'bmp', 'gif', 'svg'].includes(ext);
        if (isImg && ['pdf', 'png', 'jpg', 'webp'].includes(st.target)) {
          const dataUrl = await window.dayscanner.readFileDataUrl(st.source.path);
          const img = await ImageEngine.loadImage(dataUrl);
          const canvas = ImageEngine.imageToCanvas(img, 3000, 0);
          const base = st.source.name.replace(/\.[^.]+$/, '');
          if (st.target === 'pdf') {
            const jpg = canvas.toDataURL('image/jpeg', st.quality / 100);
            const res = await window.dayscanner.pdfExportImages({ images: [jpg], options: { pageSize: 'fit' }, fileName: `${base}.pdf` });
            st.lastResult = res;
          } else {
            const mime = st.target === 'png' ? 'image/png' : st.target === 'webp' ? 'image/webp' : 'image/jpeg';
            const outUrl = canvas.toDataURL(mime, st.quality / 100);
            const outPath = await window.dayscanner.saveDataUrlToFile(outUrl, `${base}.${st.target}`);
            st.lastResult = { outPath, size: Math.round(outUrl.length * 0.75) };
          }
        } else {
          st.lastResult = await window.dayscanner.converterConvert({
            filePath: st.source.path,
            targetExt: st.target,
          });
        }
        App.toast('File converted!', 'success', st.lastResult.outPath);
        renderConverter(stage, App);
      } catch (err) {
        App.toast(`Conversion failed: ${err.message}`, 'error');
      }
    });
  }

  // ==================== 7. EBOOK & PDF READER ====================
  async function renderReader(stage, App) {
    const st = App.studioState.reader;

    if (st.activeBook && st.activeBook.ext === 'epub' && st.epubData) {
      const ch = st.epubData.chapters[st.chapterIdx] || st.epubData.chapters[0];
      stage.innerHTML = `
        <div class="studio-shell">
          <div class="studio-toolbar">
            <div class="row">
              <button class="btn btn-sm" id="rdrBack">${Icons.back()} Library</button>
              <strong style="font-size:14px;">${esc(st.epubData.title)}</strong>
              <span class="muted">· ${esc(st.epubData.author)}</span>
            </div>
            <div class="row">
              <button class="btn btn-sm ${st.dyslexic ? 'btn-primary' : ''}" id="rdrDyslexic">OpenDyslexic</button>
              <select class="select" id="rdrTheme" style="padding:4px 8px;">
                <option value="light" ${st.theme === 'light' ? 'selected' : ''}>Light</option>
                <option value="sepia" ${st.theme === 'sepia' ? 'selected' : ''}>Sepia</option>
                <option value="dark" ${st.theme === 'dark' ? 'selected' : ''}>Dark</option>
              </select>
              <button class="btn btn-sm" id="rdrFontMinus">A-</button>
              <span class="muted">${st.fontSize}px</span>
              <button class="btn btn-sm" id="rdrFontPlus">A+</button>
            </div>
          </div>
          <div class="studio-body">
            <div class="studio-left" style="width:230px;min-width:230px;">
              <div class="panel-title">Chapters (${st.epubData.chapters.length})</div>
              ${st.epubData.chapters.map((c, idx) => `
                <button class="nav-item ${idx === st.chapterIdx ? 'active' : ''}" data-rdr-ch="${idx}" style="font-size:12px;">
                  <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${esc(c.title)}</span>
                </button>
              `).join('')}
            </div>
            <div class="view-scroll" style="flex:1;">
              <article class="reader-surface theme-${st.theme} ${st.dyslexic ? 'dyslexic' : ''}" style="font-size:${st.fontSize}px;">
                ${ch ? ch.html : '<p>Empty chapter.</p>'}
              </article>
              <div class="row-between" style="max-width:820px;margin:18px auto 0;">
                <button class="btn" id="rdrPrev" ${st.chapterIdx <= 0 ? 'disabled' : ''}>← Previous Chapter</button>
                <span class="muted">Chapter ${st.chapterIdx + 1} of ${st.epubData.chapters.length}</span>
                <button class="btn btn-primary" id="rdrNext" ${st.chapterIdx >= st.epubData.chapters.length - 1 ? 'disabled' : ''}>Next Chapter →</button>
              </div>
            </div>
          </div>
        </div>
      `;
      stage.querySelector('#rdrBack')?.addEventListener('click', () => { st.activeBook = null; renderReader(stage, App); });
      stage.querySelector('#rdrDyslexic')?.addEventListener('click', () => { st.dyslexic = !st.dyslexic; renderReader(stage, App); });
      stage.querySelector('#rdrTheme')?.addEventListener('change', (e) => { st.theme = e.target.value; renderReader(stage, App); });
      stage.querySelector('#rdrFontMinus')?.addEventListener('click', () => { st.fontSize = Math.max(12, st.fontSize - 2); renderReader(stage, App); });
      stage.querySelector('#rdrFontPlus')?.addEventListener('click', () => { st.fontSize = Math.min(30, st.fontSize + 2); renderReader(stage, App); });
      stage.querySelectorAll('[data-rdr-ch]').forEach((b) =>
        b.addEventListener('click', () => { st.chapterIdx = Number(b.dataset.rdrCh); renderReader(stage, App); })
      );
      stage.querySelector('#rdrPrev')?.addEventListener('click', () => { st.chapterIdx--; renderReader(stage, App); });
      stage.querySelector('#rdrNext')?.addEventListener('click', () => { st.chapterIdx++; renderReader(stage, App); });
      return;
    }

    if (st.activeBook && st.activeBook.ext === 'pdf' && st.pdfDoc) {
      const rendered = await window.PdfRenderer.renderPageToDataUrl(st.pdfDoc, st.pdfPage, st.pdfScale, 'image/jpeg', 0.9);
      stage.innerHTML = `
        <div class="studio-shell">
          <div class="studio-toolbar">
            <div class="row">
              <button class="btn btn-sm" id="rdrBack">${Icons.back()} Library</button>
              <strong style="font-size:14px;">${esc(st.activeBook.name)}</strong>
            </div>
            <div class="row">
              <button class="btn btn-sm" id="rdrPdfPrev" ${st.pdfPage <= 1 ? 'disabled' : ''}>←</button>
              <span class="muted">Page ${st.pdfPage} / ${st.pdfDoc.numPages}</span>
              <button class="btn btn-sm" id="rdrPdfNext" ${st.pdfPage >= st.pdfDoc.numPages ? 'disabled' : ''}>→</button>
              <button class="btn btn-sm" id="rdrZoomOut">-</button>
              <span class="muted">${Math.round(st.pdfScale * 100)}%</span>
              <button class="btn btn-sm" id="rdrZoomIn">+</button>
            </div>
          </div>
          <div class="view-scroll" style="display:flex;justify-content:center;align-items:flex-start;">
            <img src="${rendered.dataUrl}" style="box-shadow:0 16px 48px rgba(8,51,68,0.2);border-radius:8px;max-width:100%;" />
          </div>
        </div>
      `;
      stage.querySelector('#rdrBack')?.addEventListener('click', () => { st.activeBook = null; renderReader(stage, App); });
      stage.querySelector('#rdrPdfPrev')?.addEventListener('click', () => { st.pdfPage--; renderReader(stage, App); });
      stage.querySelector('#rdrPdfNext')?.addEventListener('click', () => { st.pdfPage++; renderReader(stage, App); });
      stage.querySelector('#rdrZoomOut')?.addEventListener('click', () => { st.pdfScale = Math.max(0.6, st.pdfScale - 0.25); renderReader(stage, App); });
      stage.querySelector('#rdrZoomIn')?.addEventListener('click', () => { st.pdfScale = Math.min(3, st.pdfScale + 0.25); renderReader(stage, App); });
      return;
    }

    stage.innerHTML = `
      <div class="view-scroll">
        <div class="view-header">
          <div>
            <h1 class="view-title">eBook &amp; PDF Reader</h1>
            <p class="view-subtitle">Read EPUB &amp; PDF books offline with OpenDyslexic font, themes &amp; chapter navigation</p>
          </div>
          <button class="btn btn-primary" id="rdrAddBook">${Icons.plus()} Import EPUB / PDF</button>
        </div>

        ${App.state.ebooks.length === 0 ? `
          <div class="glass-card empty-state">
            ${Icons.book()}
            <h3>Your offline library is empty</h3>
            <p class="muted">Import any .epub or .pdf book to read distraction-free with zero cloud sync.</p>
            <button class="btn btn-primary btn-lg" id="rdrAddBook2">${Icons.upload()} Import Book</button>
          </div>
        ` : `
          <div class="doc-grid">
            ${App.state.ebooks.map((b) => `
              <div class="doc-card" data-open-book="${b.id}">
                <div class="doc-thumb" style="font-size:28px;font-weight:800;color:var(--cyan-primary);">
                  ${esc(b.ext.toUpperCase())}
                </div>
                <div class="doc-meta">
                  <div class="doc-title">${esc(b.name)}</div>
                  <div class="doc-sub"><span>${fmtBytes(b.size)}</span><span>${esc(b.ext.toUpperCase())}</span></div>
                </div>
                <div class="doc-actions">
                  <button class="btn btn-primary" data-open-book="${b.id}">Read</button>
                  <button class="btn btn-danger" data-del-book="${b.id}">${Icons.trash()}</button>
                </div>
              </div>
            `).join('')}
          </div>
        `}
      </div>
    `;

    const importBook = async () => {
      const files = await window.dayscanner.pickFiles({
        multi: true,
        filters: [{ name: 'Books & PDFs', extensions: ['epub', 'pdf'] }],
      });
      for (const f of files) {
        const entry = await window.dayscanner.importEbook(f);
        App.state.ebooks.unshift(entry);
      }
      await window.dayscanner.saveEbooks(App.state.ebooks);
      renderReader(stage, App);
    };

    stage.querySelector('#rdrAddBook')?.addEventListener('click', importBook);
    stage.querySelector('#rdrAddBook2')?.addEventListener('click', importBook);
    stage.querySelectorAll('[data-del-book]').forEach((b) =>
      b.addEventListener('click', async (e) => {
        e.stopPropagation();
        App.state.ebooks = App.state.ebooks.filter((x) => x.id !== b.dataset.delBook);
        await window.dayscanner.saveEbooks(App.state.ebooks);
        renderReader(stage, App);
      })
    );
    stage.querySelectorAll('[data-open-book]').forEach((el) =>
      el.addEventListener('click', async () => {
        const book = App.state.ebooks.find((x) => x.id === el.dataset.openBook);
        if (!book) return;
        try {
          if (book.ext === 'epub') {
            App.toast('Opening EPUB...');
            st.epubData = await window.dayscanner.parseEpub(book.path);
            st.activeBook = book;
            st.chapterIdx = 0;
          } else {
            App.toast('Opening PDF...');
            st.pdfDoc = await window.PdfRenderer.openDocument(book.path);
            st.activeBook = book;
            st.pdfPage = 1;
            st.pdfScale = 1.4;
          }
          renderReader(stage, App);
        } catch (err) {
          App.toast(`Failed to open book: ${err.message}`, 'error');
        }
      })
    );
  }

  return { renderOcr, renderPdfTools, renderPassport, renderCollage, renderSignatures, renderConverter, renderReader };
})();
