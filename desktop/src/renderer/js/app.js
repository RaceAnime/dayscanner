/**
 * Dayscanner Desktop — Core Shell, Home Library, 3-Pane Document Editor,
 * 4-Point Homography Crop, Signature Stamping, Export Modal, Camera Scan & Settings.
 */
(() => {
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

  const fmtDate = (ts) => {
    try { return new Date(ts).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' }); }
    catch { return ''; }
  };

  const defaultTitle = (prefix = 'Scan') => {
    const d = new Date();
    const p = (n) => String(n).padStart(2, '0');
    return `${prefix} ${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}.${p(d.getMinutes())}`;
  };

  const App = {
    view: 'home',
    folder: 'All',
    starredOnly: false,
    searchQuery: '',
    activeDocId: null,
    activePageId: null,
    cropMode: false,
    cropCorners: null, // [{x,y} x 4] normalized
    sigStamp: null, // { dataUrl, x, y, w, h }
    compareOriginal: false,
    thumbCache: new Map(), // filePath -> dataUrl
    state: {
      docs: [],
      settings: {},
      signatures: [],
      ebooks: [],
      appInfo: {},
    },
    studioState: {
      ocr: { lang: 'eng', imageDataUrl: null, sourceLabel: '', text: '', confidence: 0, running: false, progress: 0, statusText: '', targetDocId: null, targetPageId: null },
      pdf: { bookPath: null, bookName: '', bookPages: 0, reverseEven: true, mergePaths: [], mergeName: 'Merged_Document', mergePwd: '', lockPath: null, lockName: '', lockOutName: 'Protected_PDF', lockPwd: '', splitPath: null, splitName: '', splitTotalPages: 0, splitThumbs: [], splitSelected: new Set(), splitOutName: 'Extracted_Pages', splitOutPwd: '' },
      passport: { items: [], activeId: null, previewPage: 0, opts: { paper: 'a4', marginMm: 8, gapMm: 4, cutGuide: 'crop_marks', photoBorder: true, calibrationRuler: true, allowRotate: false, alignH: 'center', alignV: 'top' } },
      collage: { templateId: 'id_card', tiles: [] },
      sig: { name: 'My Signature', color: '#0f172a', width: 3 },
      converter: { source: null, target: null, quality: 90, lastResult: null },
      reader: { activeBook: null, epubData: null, chapterIdx: 0, pdfDoc: null, pdfPage: 1, pdfScale: 1.4, theme: 'light', dyslexic: false, fontSize: 17 },
    },

    toast(msg, type = 'info', openFilePath = null) {
      const root = document.getElementById('toastRoot');
      const el = document.createElement('div');
      el.className = `toast ${type}`;
      el.innerHTML = `<span>${esc(msg)}</span>${openFilePath ? `<button>Open</button>` : ''}`;
      if (openFilePath) {
        el.querySelector('button').addEventListener('click', () => window.dayscanner.showInFolder(openFilePath));
      }
      root.appendChild(el);
      setTimeout(() => { el.style.opacity = '0'; el.style.transition = 'opacity 0.25s'; setTimeout(() => el.remove(), 260); }, openFilePath ? 5200 : 3200);
    },

    async readCached(filePath) {
      if (!filePath) return null;
      if (this.thumbCache.has(filePath)) return this.thumbCache.get(filePath);
      const u = await window.dayscanner.readFileDataUrl(filePath);
      if (u) this.thumbCache.set(filePath, u);
      return u;
    },

    async persistDocs() {
      await window.dayscanner.saveDocuments(this.state.docs);
      this.refreshStorageStats();
      this.renderSidebar();
    },

    async persistSettings() {
      await window.dayscanner.saveSettings(this.state.settings);
      document.body.classList.toggle('dark', Boolean(this.state.settings.darkMode));
    },

    async refreshStorageStats() {
      const stats = await window.dayscanner.getStorageStats();
      const el = document.getElementById('sidebarStorageVal');
      if (el) el.textContent = fmtBytes(stats.totalBytes);
    },

    navigate(view, opts = {}) {
      this.view = view;
      this.cropMode = false;
      this.sigStamp = null;
      if (opts.docId) {
        this.activeDocId = opts.docId;
        const d = this.state.docs.find((x) => x.id === opts.docId);
        this.activePageId = opts.pageId || d?.pages?.[0]?.id || null;
      }
      this.renderSidebar();
      this.renderStage();
    },

    async createDocumentFromDataUrls(dataUrls, title = null, folder = null) {
      if (!dataUrls || !dataUrls.length) return;
      const docId = crypto.randomUUID();
      const defFilter = this.state.settings.autoApplyFilter ? (this.state.settings.defaultFilter || 'magic') : 'original';
      const pages = [];

      for (const rawUrl of dataUrls) {
        const pageId = crypto.randomUUID();
        const origPath = await window.dayscanner.savePageImage({ docId, pageId, suffix: 'orig', dataUrl: rawUrl, ext: 'jpg' });
        let procUrl = rawUrl;
        if (defFilter !== 'original') {
          const img = await ImageEngine.loadImage(rawUrl);
          procUrl = ImageEngine.applyFilterAndAdjust(img, { filter: defFilter, maxDim: 2200 }).toDataURL('image/jpeg', 0.92);
        }
        const procPath = await window.dayscanner.savePageImage({ docId, pageId, suffix: 'proc', dataUrl: procUrl, ext: 'jpg' });
        this.thumbCache.set(origPath, rawUrl);
        this.thumbCache.set(procPath, procUrl);
        pages.push({
          id: pageId,
          originalPath: origPath,
          processedPath: procPath,
          filter: defFilter,
          rotation: 0,
          brightness: 0,
          contrast: 1,
          sharpness: 0,
          ocrText: '',
          createdAt: Date.now(),
        });
      }

      const doc = {
        id: docId,
        title: title || defaultTitle('Scan'),
        folder: folder || (this.folder !== 'All' ? this.folder : 'General'),
        pages,
        createdAt: Date.now(),
        updatedAt: Date.now(),
        tags: [],
        starred: false,
      };
      this.state.docs.unshift(doc);
      await this.persistDocs();
      this.toast(`Created "${doc.title}" (${pages.length} page${pages.length > 1 ? 's' : ''})`, 'success');
      this.navigate('editor', { docId: doc.id, pageId: pages[0].id });
    },

    async importFilesDialog(targetDocId = null) {
      const files = await window.dayscanner.pickFiles({
        multi: true,
        title: 'Import Images or PDF',
        filters: [
          { name: 'Images & PDFs', extensions: ['png', 'jpg', 'jpeg', 'webp', 'bmp', 'pdf'] },
          { name: 'All Files', extensions: ['*'] },
        ],
      });
      if (!files.length) return;
      await this.importFilePaths(files, targetDocId);
    },

    async importFilePaths(files, targetDocId = null) {
      const urls = [];
      for (const f of files) {
        if (/\.pdf$/i.test(f)) {
          this.toast('Rendering PDF pages...');
          const res = await window.PdfRenderer.renderAllPages(f, 1.9);
          urls.push(...res.pages);
        } else {
          const u = await window.dayscanner.readFileDataUrl(f);
          if (u) urls.push(u);
        }
      }
      if (!urls.length) return;

      if (targetDocId) {
        const doc = this.state.docs.find((d) => d.id === targetDocId);
        if (doc) {
          for (const rawUrl of urls) {
            const pageId = crypto.randomUUID();
            const origPath = await window.dayscanner.savePageImage({ docId: doc.id, pageId, suffix: 'orig', dataUrl: rawUrl, ext: 'jpg' });
            const procPath = await window.dayscanner.savePageImage({ docId: doc.id, pageId, suffix: 'proc', dataUrl: rawUrl, ext: 'jpg' });
            this.thumbCache.set(origPath, rawUrl);
            this.thumbCache.set(procPath, rawUrl);
            doc.pages.push({ id: pageId, originalPath: origPath, processedPath: procPath, filter: 'original', rotation: 0, brightness: 0, contrast: 1, sharpness: 0, ocrText: '', createdAt: Date.now() });
          }
          doc.updatedAt = Date.now();
          await this.persistDocs();
          this.toast(`Added ${urls.length} page(s)`, 'success');
          this.renderStage();
          return;
        }
      }
      const firstTitle = files.length === 1 ? files[0].split(/[\\/]/).pop().replace(/\.[^.]+$/, '') : null;
      await this.createDocumentFromDataUrls(urls, firstTitle);
    },

    initChrome() {
      document.getElementById('searchIcon').innerHTML = Icons.search();
      document.getElementById('importBtnIcon').innerHTML = Icons.plus();
      document.getElementById('btnWinMin').innerHTML = Icons.min();
      document.getElementById('btnWinMax').innerHTML = Icons.max();
      document.getElementById('btnWinClose').innerHTML = Icons.close();

      document.getElementById('btnWinMin').addEventListener('click', () => window.dayscanner.winMinimize());
      document.getElementById('btnWinMax').addEventListener('click', () => window.dayscanner.winMaximizeToggle());
      document.getElementById('btnWinClose').addEventListener('click', () => window.dayscanner.winClose());
      window.dayscanner.onWindowState(({ maximized }) => {
        document.getElementById('btnWinMax').innerHTML = maximized ? Icons.restore() : Icons.max();
      });

      document.getElementById('btnSidebarImport').addEventListener('click', () => this.openImportModal());

      const search = document.getElementById('globalSearchInput');
      search.addEventListener('input', (e) => {
        this.searchQuery = e.target.value;
        if (this.view !== 'home') this.navigate('home');
        else this.renderStage();
      });

      // Global keyboard shortcuts
      document.addEventListener('keydown', (e) => {
        if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
          e.preventDefault(); search.focus(); search.select();
        } else if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'o') {
          e.preventDefault(); this.importFilesDialog();
        } else if (e.key === 'Escape') {
          this.closeModal();
        }
      });

      // OCR live progress listener
      window.dayscanner.onOcrProgress((prog) => {
        this.studioState.ocr.progress = prog.progress || 0;
        this.studioState.ocr.statusText = prog.status || 'Recognizing...';
        const bar = document.getElementById('ocrProgBar');
        const pct = document.getElementById('ocrProgPct');
        const lbl = document.getElementById('ocrProgLabel');
        if (bar) bar.style.width = `${Math.round(prog.progress * 100)}%`;
        if (pct) pct.textContent = `${Math.round(prog.progress * 100)}%`;
        if (lbl) lbl.textContent = prog.status || 'Recognizing...';
      });

      // Drag & drop anywhere into the window to import documents
      window.addEventListener('dragover', (e) => e.preventDefault());
      window.addEventListener('drop', (e) => {
        e.preventDefault();
        const files = [...(e.dataTransfer?.files || [])].map((f) => f.path).filter(Boolean);
        if (files.length && this.view !== 'converter') {
          this.importFilePaths(files);
        }
      });
    },

    renderSidebar() {
      const navPrimary = [
        { id: 'home', label: 'Library', icon: Icons.home(), badge: this.state.docs.length || '' },
        { id: 'settings', label: 'Settings', icon: Icons.settings() },
      ];
      document.getElementById('navPrimary').innerHTML = navPrimary.map((n) => `
        <button class="nav-item ${this.view === n.id && !this.starredOnly ? 'active' : ''}" data-nav="${n.id}">
          ${n.icon}<span>${n.label}</span>${n.badge ? `<span class="nav-badge">${n.badge}</span>` : ''}
        </button>
      `).join('');

      const navStudios = [
        { id: 'ocr', label: 'OCR Studio', icon: Icons.ocr() },
        { id: 'pdf', label: 'PDF Tools', icon: Icons.pdf() },
        { id: 'passport', label: 'Passport Studio', icon: Icons.passport() },
        { id: 'collage', label: 'ID Card & Collage', icon: Icons.collage() },
        { id: 'signatures', label: 'Signature Vault', icon: Icons.signature() },
        { id: 'converter', label: 'File Converter', icon: Icons.convert() },
        { id: 'reader', label: 'eBook Reader', icon: Icons.book() },
      ];
      document.getElementById('navStudios').innerHTML = navStudios.map((n) => `
        <button class="nav-item ${this.view === n.id ? 'active' : ''}" data-nav="${n.id}">
          ${n.icon}<span>${n.label}</span>
        </button>
      `).join('');

      const folders = ['All', ...(this.state.settings.customFolders || ['General'])];
      document.getElementById('navFolders').innerHTML =
        `<button class="nav-item ${this.view === 'home' && this.starredOnly ? 'active' : ''}" data-star-filter="1">${Icons.star(true)}<span>Starred</span></button>` +
        folders.map((f) => `
          <button class="nav-item ${this.view === 'home' && !this.starredOnly && this.folder === f ? 'active' : ''}" data-folder="${esc(f)}">
            ${Icons.folder()}<span>${esc(f)}</span>
          </button>
        `).join('');

      document.querySelectorAll('[data-nav]').forEach((b) =>
        b.addEventListener('click', () => { this.starredOnly = false; this.navigate(b.dataset.nav); })
      );
      document.querySelectorAll('[data-folder]').forEach((b) =>
        b.addEventListener('click', () => { this.starredOnly = false; this.folder = b.dataset.folder; this.navigate('home'); })
      );
      document.querySelector('[data-star-filter]')?.addEventListener('click', () => {
        this.starredOnly = true; this.folder = 'All'; this.navigate('home');
      });
    },

    renderStage() {
      const stage = document.getElementById('stage');
      switch (this.view) {
        case 'home': return this.renderHome(stage);
        case 'editor': return this.renderEditor(stage);
        case 'ocr': return Studios.renderOcr(stage, this);
        case 'pdf': return Studios.renderPdfTools(stage, this);
        case 'passport': return Studios.renderPassport(stage, this);
        case 'collage': return Studios.renderCollage(stage, this);
        case 'signatures': return Studios.renderSignatures(stage, this);
        case 'converter': return Studios.renderConverter(stage, this);
        case 'reader': return Studios.renderReader(stage, this);
        case 'settings': return this.renderSettings(stage);
        default: return this.renderHome(stage);
      }
    },

    // ==================== HOME / LIBRARY ====================
    async renderHome(stage) {
      const q = (this.searchQuery || '').trim().toLowerCase();
      let list = [...this.state.docs];
      if (this.starredOnly) list = list.filter((d) => d.starred);
      else if (this.folder && this.folder !== 'All') list = list.filter((d) => d.folder === this.folder);
      if (q) {
        list = list.filter((d) => {
          const ocr = (d.pages || []).map((p) => p.ocrText || '').join(' ');
          return d.title.toLowerCase().includes(q) || d.folder.toLowerCase().includes(q) || ocr.toLowerCase().includes(q);
        });
      }
      const sort = this.state.settings.sortOrder || 'newest';
      list.sort((a, b) => {
        if (sort === 'oldest') return a.updatedAt - b.updatedAt;
        if (sort === 'name') return a.title.localeCompare(b.title);
        if (sort === 'pages') return (b.pages?.length || 0) - (a.pages?.length || 0);
        return b.updatedAt - a.updatedAt;
      });

      const thumbs = await Promise.all(list.map((d) => this.readCached(d.pages?.[0]?.processedPath)));
      const gridView = this.state.settings.gridView !== false;

      stage.innerHTML = `
        <div class="view-scroll">
          <div class="view-header">
            <div>
              <h1 class="view-title">${this.starredOnly ? 'Starred Documents' : this.folder === 'All' ? 'Document Library' : esc(this.folder)}</h1>
              <p class="view-subtitle">${list.length} document${list.length !== 1 ? 's' : ''} · 100% offline local vault</p>
            </div>
            <div class="header-actions">
              <select class="select" id="homeSort">
                <option value="newest" ${sort === 'newest' ? 'selected' : ''}>Newest</option>
                <option value="oldest" ${sort === 'oldest' ? 'selected' : ''}>Oldest</option>
                <option value="name" ${sort === 'name' ? 'selected' : ''}>Name</option>
                <option value="pages" ${sort === 'pages' ? 'selected' : ''}>Pages</option>
              </select>
              <button class="btn btn-icon" id="homeViewToggle" title="Toggle Grid/List">${gridView ? Icons.list() : Icons.grid()}</button>
              <button class="btn btn-icon" id="homeThemeToggle" title="Toggle Theme">${this.state.settings.darkMode ? Icons.sun() : Icons.moon()}</button>
              <button class="btn" id="homeCameraBtn">${Icons.camera()} Camera</button>
              <button class="btn btn-primary" id="homeImportBtn">${Icons.upload()} Import Files</button>
            </div>
          </div>

          <div class="quick-grid">
            <button class="quick-card" data-q="import">
              <div class="quick-icon" style="background:linear-gradient(135deg,#00c2d1,#007d94);">${Icons.scan()}</div>
              <div><div class="quick-label">New Scan</div><div class="quick-desc">Import or webcam</div></div>
            </button>
            <button class="quick-card" data-q="passport">
              <div class="quick-icon" style="background:linear-gradient(135deg,#0ea5e9,#2563eb);">${Icons.passport()}</div>
              <div><div class="quick-label">Passport Photo</div><div class="quick-desc">300 DPI exact-mm</div></div>
            </button>
            <button class="quick-card" data-q="collage">
              <div class="quick-icon" style="background:linear-gradient(135deg,#14b8a6,#0f766e);">${Icons.collage()}</div>
              <div><div class="quick-label">ID Card Collage</div><div class="quick-desc">Front &amp; Back A4</div></div>
            </button>
            <button class="quick-card" data-q="pdf">
              <div class="quick-icon" style="background:linear-gradient(135deg,#6366f1,#4338ca);">${Icons.pdf()}</div>
              <div><div class="quick-label">PDF Tools</div><div class="quick-desc">Merge, Split, Lock</div></div>
            </button>
            <button class="quick-card" data-q="ocr">
              <div class="quick-icon" style="background:linear-gradient(135deg,#f59e0b,#d97706);">${Icons.ocr()}</div>
              <div><div class="quick-label">Offline OCR</div><div class="quick-desc">English &amp; Hindi</div></div>
            </button>
          </div>

          ${list.length === 0 ? `
            <div class="dropzone" id="homeEmptyDrop">
              <div style="color:var(--cyan-primary);margin-bottom:10px;">${Icons.upload()}</div>
              <h3 style="margin:0 0 6px;">${q ? 'No documents match your search' : 'Drop images or PDFs here to start scanning'}</h3>
              <p class="muted" style="margin:0 0 14px;">Zero ads · Zero watermarks · Zero cloud uploads · Everything stays on your PC</p>
              <div class="row" style="justify-content:center;">
                <button class="btn btn-primary" id="homeEmptyImport">${Icons.upload()} Import Files</button>
                <button class="btn" id="homeEmptyCam">${Icons.camera()} Scan with Webcam</button>
              </div>
            </div>
          ` : gridView ? `
            <div class="doc-grid">
              ${list.map((d, i) => `
                <div class="doc-card" data-open-doc="${d.id}">
                  <div class="doc-thumb">
                    ${thumbs[i] ? `<img src="${thumbs[i]}" />` : Icons.pdf()}
                    <button class="doc-star-btn ${d.starred ? 'starred' : ''}" data-star-doc="${d.id}">${Icons.star(d.starred)}</button>
                    <span class="doc-page-pill">${d.pages.length}p</span>
                  </div>
                  <div class="doc-meta">
                    <div class="doc-title">${esc(d.title)}</div>
                    <div class="doc-sub"><span>${esc(d.folder)}</span><span>${fmtDate(d.updatedAt)}</span></div>
                  </div>
                  <div class="doc-actions">
                    <button class="btn btn-primary" data-open-doc="${d.id}">Edit</button>
                    <button class="btn" data-exp-doc="${d.id}">PDF</button>
                    <button class="btn btn-danger" data-del-doc="${d.id}">${Icons.trash()}</button>
                  </div>
                </div>
              `).join('')}
            </div>
          ` : `
            <div class="doc-list">
              ${list.map((d, i) => `
                <div class="doc-list-row" data-open-doc="${d.id}">
                  ${thumbs[i] ? `<img class="doc-list-thumb" src="${thumbs[i]}" />` : ''}
                  <div style="flex:1;min-width:0;">
                    <div class="doc-title">${esc(d.title)}</div>
                    <div class="muted">${esc(d.folder)} · ${d.pages.length} page(s) · Updated ${fmtDate(d.updatedAt)}</div>
                  </div>
                  <button class="btn btn-sm" data-star-doc="${d.id}">${Icons.star(d.starred)}</button>
                  <button class="btn btn-sm btn-primary" data-exp-doc="${d.id}">Export PDF</button>
                  <button class="btn btn-sm btn-danger" data-del-doc="${d.id}">${Icons.trash()}</button>
                </div>
              `).join('')}
            </div>
          `}
        </div>
      `;

      stage.querySelector('#homeSort')?.addEventListener('change', async (e) => {
        this.state.settings.sortOrder = e.target.value; await this.persistSettings(); this.renderHome(stage);
      });
      stage.querySelector('#homeViewToggle')?.addEventListener('click', async () => {
        this.state.settings.gridView = !gridView; await this.persistSettings(); this.renderHome(stage);
      });
      stage.querySelector('#homeThemeToggle')?.addEventListener('click', async () => {
        this.state.settings.darkMode = !this.state.settings.darkMode; await this.persistSettings(); this.renderHome(stage);
      });
      stage.querySelector('#homeImportBtn')?.addEventListener('click', () => this.importFilesDialog());
      stage.querySelector('#homeEmptyImport')?.addEventListener('click', () => this.importFilesDialog());
      stage.querySelector('#homeEmptyDrop')?.addEventListener('click', (e) => { if (e.target.id === 'homeEmptyDrop') this.importFilesDialog(); });
      stage.querySelector('#homeCameraBtn')?.addEventListener('click', () => this.openCameraModal());
      stage.querySelector('#homeEmptyCam')?.addEventListener('click', () => this.openCameraModal());

      stage.querySelectorAll('[data-q]').forEach((b) =>
        b.addEventListener('click', () => {
          const k = b.dataset.q;
          if (k === 'import') this.openImportModal();
          else this.navigate(k);
        })
      );
      stage.querySelectorAll('[data-open-doc]').forEach((el) =>
        el.addEventListener('click', () => this.navigate('editor', { docId: el.dataset.openDoc }))
      );
      stage.querySelectorAll('[data-star-doc]').forEach((b) =>
        b.addEventListener('click', async (e) => {
          e.stopPropagation();
          const d = this.state.docs.find((x) => x.id === b.dataset.starDoc);
          if (d) { d.starred = !d.starred; await this.persistDocs(); this.renderHome(stage); }
        })
      );
      stage.querySelectorAll('[data-exp-doc]').forEach((b) =>
        b.addEventListener('click', (e) => {
          e.stopPropagation();
          const d = this.state.docs.find((x) => x.id === b.dataset.expDoc);
          if (d) this.openExportModal(d);
        })
      );
      stage.querySelectorAll('[data-del-doc]').forEach((b) =>
        b.addEventListener('click', async (e) => {
          e.stopPropagation();
          const id = b.dataset.delDoc;
          const doc = this.state.docs.find((x) => x.id === id);
          if (!doc || !confirm(`Delete "${doc.title}"? This cannot be undone.`)) return;
          this.state.docs = this.state.docs.filter((x) => x.id !== id);
          await window.dayscanner.deleteDocumentFiles(id);
          await this.persistDocs();
          this.toast('Document deleted');
          this.renderHome(stage);
        })
      );
    },

    // ==================== 3-PANE DOCUMENT EDITOR ====================
    async renderEditor(stage) {
      const doc = this.state.docs.find((d) => d.id === this.activeDocId);
      if (!doc || !doc.pages.length) { this.navigate('home'); return; }
      const page = doc.pages.find((p) => p.id === this.activePageId) || doc.pages[0];
      this.activePageId = page.id;

      const pageThumbs = await Promise.all(doc.pages.map((p) => this.readCached(p.processedPath)));
      const displayUrl = this.compareOriginal ? await this.readCached(page.originalPath) : await this.readCached(page.processedPath);
      const blurImg = displayUrl ? await ImageEngine.loadImage(displayUrl) : null;
      const blur = blurImg ? ImageEngine.computeBlurScore(ImageEngine.imageToCanvas(blurImg, 400, 0)) : { score: 0, label: '—' };
      const blurCls = blur.label === 'Sharp' ? 'badge-sharp' : blur.label === 'Soft' ? 'badge-soft' : 'badge-blur';

      const sigEntries = await Promise.all(
        this.state.signatures.map(async (s) => ({ ...s, dataUrl: await this.readCached(s.path) }))
      );

      stage.innerHTML = `
        <div class="studio-shell">
          <div class="studio-toolbar">
            <div class="row">
              <button class="btn btn-sm" id="edBack">${Icons.back()} Library</button>
              <input class="input" id="edTitle" value="${esc(doc.title)}" style="font-weight:700;width:240px;padding:5px 10px;" />
              <select class="select" id="edFolder" style="padding:5px 8px;">
                ${(this.state.settings.customFolders || ['General']).map((f) => `<option value="${esc(f)}" ${doc.folder === f ? 'selected' : ''}>${esc(f)}</option>`).join('')}
              </select>
              <span class="badge ${blurCls}">${blur.label} (${blur.score})</span>
            </div>
            <div class="row">
              <button class="btn btn-sm ${this.compareOriginal ? 'btn-primary' : ''}" id="edCompare">Before / After</button>
              <button class="btn btn-sm ${this.cropMode ? 'btn-primary' : ''}" id="edCropBtn">${Icons.crop()} ${this.cropMode ? 'Cancel Crop' : 'Perspective Crop'}</button>
              <button class="btn btn-sm" id="edRotateBtn">${Icons.rotate()} Rotate</button>
              <button class="btn btn-sm" id="edOcrBtn">${Icons.ocr()} OCR</button>
              <button class="btn btn-sm" id="edPrintBtn">${Icons.print()} Print</button>
              <button class="btn btn-sm btn-primary" id="edExportBtn">${Icons.download()} Export PDF</button>
            </div>
          </div>

          <div class="studio-body">
            <!-- Filmstrip -->
            <div class="studio-left">
              <div class="row-between">
                <span class="panel-title">Pages (${doc.pages.length})</span>
                <button class="btn btn-sm" id="edAddPage" title="Add page">${Icons.plus()}</button>
              </div>
              ${doc.pages.map((p, i) => `
                <div class="film-thumb ${p.id === page.id ? 'active' : ''}" data-ed-pg="${p.id}">
                  <img src="${pageThumbs[i] || ''}" />
                  <span class="film-num">${i + 1}</span>
                  <div class="film-actions">
                    <div>
                      <button data-pg-up="${i}" ${i === 0 ? 'disabled' : ''}>↑</button>
                      <button data-pg-dn="${i}" ${i === doc.pages.length - 1 ? 'disabled' : ''}>↓</button>
                    </div>
                    <button class="del" data-pg-del="${p.id}" ${doc.pages.length <= 1 ? 'disabled' : ''}>✕</button>
                  </div>
                </div>
              `).join('')}
              <button class="btn btn-sm" id="edAddCam">${Icons.camera()} Camera Page</button>
            </div>

            <!-- Interactive Center Canvas -->
            <div class="studio-center">
              <div class="canvas-stage-wrap" id="edCanvasWrap">
                <img id="edPreviewImg" src="${displayUrl || ''}" style="max-height:calc(100vh - 155px);max-width:100%;display:block;border-radius:6px;" draggable="false" />
                ${this.cropMode ? `<svg class="crop-overlay" id="cropSvg" viewBox="0 0 100 100" preserveAspectRatio="none" style="pointer-events:none;width:100%;height:100%;"><polygon id="cropPoly" fill="rgba(0,194,209,0.18)" stroke="#00c2d1" stroke-width="0.6"/></svg><div id="cropHandles" style="position:absolute;inset:0;"></div>` : ''}
                ${this.sigStamp ? `
                  <div class="sig-overlay" id="sigOverlay" style="left:${this.sigStamp.x * 100}%;top:${this.sigStamp.y * 100}%;width:${this.sigStamp.w * 100}%;height:${this.sigStamp.h * 100}%;">
                    <img src="${this.sigStamp.dataUrl}" />
                    <div class="sig-resize" id="sigResize"></div>
                  </div>
                ` : ''}
              </div>
              ${this.cropMode ? `
                <div class="row mt-1">
                  <button class="btn btn-sm" id="cropReset">Reset Corners</button>
                  <button class="btn btn-sm btn-primary" id="cropApply">${Icons.check()} Apply Perspective Warp</button>
                </div>
              ` : this.sigStamp ? `
                <div class="row mt-1">
                  <button class="btn btn-sm" id="sigCancelStamp">Cancel</button>
                  <button class="btn btn-sm btn-primary" id="sigFlattenStamp">${Icons.check()} Stamp Signature Onto Page</button>
                </div>
              ` : ''}
            </div>

            <!-- Right Inspector -->
            <div class="studio-right">
              <div class="panel-section">
                <div class="panel-title">Document Filters</div>
                <div class="filter-grid">
                  ${ImageEngine.FILTERS.map((f) => `
                    <button class="filter-pill ${page.filter === f.id ? 'active' : ''}" data-ed-filter="${f.id}">${f.label}</button>
                  `).join('')}
                </div>
              </div>

              <div class="panel-section">
                <div class="panel-title">Enhance &amp; Deblur</div>
                <div class="slider-row">
                  <div class="slider-head"><span>Brightness</span><span>${page.brightness}</span></div>
                  <input type="range" min="-80" max="80" id="edBright" value="${page.brightness}" />
                </div>
                <div class="slider-row">
                  <div class="slider-head"><span>Contrast</span><span>${page.contrast.toFixed(2)}</span></div>
                  <input type="range" min="0.5" max="2.0" step="0.05" id="edContrast" value="${page.contrast}" />
                </div>
                <div class="slider-row">
                  <div class="slider-head"><span>Sharpness (Deblur)</span><span>${Math.round(page.sharpness * 100)}%</span></div>
                  <input type="range" min="0" max="1" step="0.05" id="edSharp" value="${page.sharpness}" />
                </div>
                <button class="btn btn-sm" id="edApplyAll">${Icons.sparkles()} Apply Settings to All Pages</button>
              </div>

              <div class="panel-section">
                <div class="row-between">
                  <span class="panel-title">Stamp Signature</span>
                  <button class="btn btn-sm" id="edManageSigs">Vault</button>
                </div>
                ${sigEntries.length === 0 ? `<div class="muted">Save a signature in Signature Vault to stamp pages.</div>` : `
                  <div class="chip-row">
                    ${sigEntries.map((s) => `<button class="chip" data-stamp-sig="${s.id}">${esc(s.name)}</button>`).join('')}
                  </div>
                `}
              </div>

              ${page.ocrText ? `
                <div class="panel-section">
                  <div class="panel-title">Saved OCR Text</div>
                  <div class="muted select-text" style="max-height:110px;overflow-y:auto;background:var(--input-bg);padding:8px;border-radius:8px;">${esc(page.ocrText.slice(0, 500))}</div>
                </div>
              ` : ''}
            </div>
          </div>
        </div>
      `;

      // Helper to re-process current page from its original image
      const reprocess = async (targetPage, updateUi = true) => {
        const origUrl = await this.readCached(targetPage.originalPath);
        const img = await ImageEngine.loadImage(origUrl);
        const c = ImageEngine.applyFilterAndAdjust(img, {
          filter: targetPage.filter,
          rotation: targetPage.rotation,
          brightness: targetPage.brightness,
          contrast: targetPage.contrast,
          sharpness: targetPage.sharpness,
          maxDim: 2200,
        });
        const newUrl = c.toDataURL('image/jpeg', 0.92);
        await window.dayscanner.savePageImage({ docId: doc.id, pageId: targetPage.id, suffix: 'proc', dataUrl: newUrl, ext: 'jpg' });
        this.thumbCache.set(targetPage.processedPath, newUrl);
        doc.updatedAt = Date.now();
        await this.persistDocs();
        if (updateUi) this.renderEditor(stage);
      };

      stage.querySelector('#edBack')?.addEventListener('click', () => this.navigate('home'));
      stage.querySelector('#edTitle')?.addEventListener('change', async (e) => { doc.title = e.target.value.trim() || 'Untitled Scan'; await this.persistDocs(); });
      stage.querySelector('#edFolder')?.addEventListener('change', async (e) => { doc.folder = e.target.value; await this.persistDocs(); });
      stage.querySelector('#edCompare')?.addEventListener('click', () => { this.compareOriginal = !this.compareOriginal; this.renderEditor(stage); });
      stage.querySelector('#edAddPage')?.addEventListener('click', () => this.importFilesDialog(doc.id));
      stage.querySelector('#edAddCam')?.addEventListener('click', () => this.openCameraModal(doc.id));
      stage.querySelector('#edManageSigs')?.addEventListener('click', () => this.navigate('signatures'));

      stage.querySelector('#edRotateBtn')?.addEventListener('click', async () => {
        page.rotation = (page.rotation + 90) % 360;
        await reprocess(page);
      });

      stage.querySelectorAll('[data-ed-filter]').forEach((btn) =>
        btn.addEventListener('click', async () => {
          page.filter = btn.dataset.edFilter;
          this.compareOriginal = false;
          await reprocess(page);
        })
      );

      stage.querySelector('#edBright')?.addEventListener('change', async (e) => { page.brightness = Number(e.target.value); await reprocess(page); });
      stage.querySelector('#edContrast')?.addEventListener('change', async (e) => { page.contrast = Number(e.target.value); await reprocess(page); });
      stage.querySelector('#edSharp')?.addEventListener('change', async (e) => { page.sharpness = Number(e.target.value); await reprocess(page); });

      stage.querySelector('#edApplyAll')?.addEventListener('click', async () => {
        this.toast('Applying to all pages...');
        for (const p of doc.pages) {
          p.filter = page.filter; p.brightness = page.brightness; p.contrast = page.contrast; p.sharpness = page.sharpness;
          await reprocess(p, false);
        }
        this.toast('Applied to all pages!', 'success');
        this.renderEditor(stage);
      });

      stage.querySelector('#edOcrBtn')?.addEventListener('click', async () => {
        const u = await this.readCached(page.processedPath);
        Object.assign(this.studioState.ocr, {
          imageDataUrl: u,
          sourceLabel: `${doc.title} · p${doc.pages.indexOf(page) + 1}`,
          text: page.ocrText || '',
          targetDocId: doc.id,
          targetPageId: page.id,
          confidence: 0,
        });
        this.navigate('ocr');
      });

      stage.querySelector('#edExportBtn')?.addEventListener('click', () => this.openExportModal(doc));
      stage.querySelector('#edPrintBtn')?.addEventListener('click', async () => {
        const urls = await Promise.all(doc.pages.map((p) => this.readCached(p.processedPath)));
        await window.dayscanner.printImages({ dataUrls: urls });
      });

      stage.querySelectorAll('[data-ed-pg]').forEach((el) =>
        el.addEventListener('click', () => { this.activePageId = el.dataset.edPg; this.cropMode = false; this.sigStamp = null; this.renderEditor(stage); })
      );
      stage.querySelectorAll('[data-pg-up]').forEach((b) =>
        b.addEventListener('click', async (e) => {
          e.stopPropagation();
          const i = Number(b.dataset.pgUp);
          if (i > 0) { [doc.pages[i - 1], doc.pages[i]] = [doc.pages[i], doc.pages[i - 1]]; await this.persistDocs(); this.renderEditor(stage); }
        })
      );
      stage.querySelectorAll('[data-pg-dn]').forEach((b) =>
        b.addEventListener('click', async (e) => {
          e.stopPropagation();
          const i = Number(b.dataset.pgDn);
          if (i < doc.pages.length - 1) { [doc.pages[i + 1], doc.pages[i]] = [doc.pages[i], doc.pages[i + 1]]; await this.persistDocs(); this.renderEditor(stage); }
        })
      );
      stage.querySelectorAll('[data-pg-del]').forEach((b) =>
        b.addEventListener('click', async (e) => {
          e.stopPropagation();
          if (doc.pages.length <= 1) return;
          doc.pages = doc.pages.filter((p) => p.id !== b.dataset.pgDel);
          await this.persistDocs();
          this.activePageId = doc.pages[0].id;
          this.renderEditor(stage);
        })
      );

      // 4-Point Perspective Crop
      stage.querySelector('#edCropBtn')?.addEventListener('click', () => {
        this.cropMode = !this.cropMode;
        this.sigStamp = null;
        if (this.cropMode) {
          this.cropCorners = [{ x: 0.08, y: 0.08 }, { x: 0.92, y: 0.08 }, { x: 0.92, y: 0.92 }, { x: 0.08, y: 0.92 }];
        }
        this.renderEditor(stage);
      });

      if (this.cropMode && this.cropCorners) {
        const handlesEl = stage.querySelector('#cropHandles');
        const polyEl = stage.querySelector('#cropPoly');
        const drawCrop = () => {
          polyEl.setAttribute('points', this.cropCorners.map((p) => `${p.x * 100},${p.y * 100}`).join(' '));
          handlesEl.innerHTML = this.cropCorners.map((p, i) => `<div class="crop-handle" data-ch="${i}" style="left:${p.x * 100}%;top:${p.y * 100}%;"></div>`).join('');
          handlesEl.querySelectorAll('.crop-handle').forEach((h) => {
            h.addEventListener('pointerdown', (e) => {
              const idx = Number(h.dataset.ch);
              const rect = handlesEl.getBoundingClientRect();
              const move = (me) => {
                this.cropCorners[idx].x = Math.max(0.01, Math.min(0.99, (me.clientX - rect.left) / rect.width));
                this.cropCorners[idx].y = Math.max(0.01, Math.min(0.99, (me.clientY - rect.top) / rect.height));
                h.style.left = `${this.cropCorners[idx].x * 100}%`;
                h.style.top = `${this.cropCorners[idx].y * 100}%`;
                polyEl.setAttribute('points', this.cropCorners.map((p) => `${p.x * 100},${p.y * 100}`).join(' '));
              };
              const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
              window.addEventListener('pointermove', move);
              window.addEventListener('pointerup', up);
            });
          });
        };
        drawCrop();
        stage.querySelector('#cropReset')?.addEventListener('click', () => {
          this.cropCorners = [{ x: 0.08, y: 0.08 }, { x: 0.92, y: 0.08 }, { x: 0.92, y: 0.92 }, { x: 0.08, y: 0.92 }];
          drawCrop();
        });
        stage.querySelector('#cropApply')?.addEventListener('click', async () => {
          const origUrl = await this.readCached(page.originalPath);
          const img = await ImageEngine.loadImage(origUrl);
          const srcCanvas = ImageEngine.imageToCanvas(img, 2400, page.rotation);
          const warped = ImageEngine.warpPerspective(srcCanvas, this.cropCorners);
          const warpedUrl = warped.toDataURL('image/jpeg', 0.94);
          await window.dayscanner.savePageImage({ docId: doc.id, pageId: page.id, suffix: 'orig', dataUrl: warpedUrl, ext: 'jpg' });
          this.thumbCache.set(page.originalPath, warpedUrl);
          page.rotation = 0;
          this.cropMode = false;
          await reprocess(page);
          this.toast('Perspective warp applied!', 'success');
        });
      }

      // Signature stamp placement & flatten
      stage.querySelectorAll('[data-stamp-sig]').forEach((b) =>
        b.addEventListener('click', () => {
          const sig = sigEntries.find((s) => s.id === b.dataset.stampSig);
          if (!sig) return;
          this.cropMode = false;
          this.sigStamp = { dataUrl: sig.dataUrl, x: 0.56, y: 0.72, w: 0.3, h: 0.14 };
          this.renderEditor(stage);
        })
      );
      if (this.sigStamp) {
        const ov = stage.querySelector('#sigOverlay');
        const rz = stage.querySelector('#sigResize');
        const wrap = stage.querySelector('#edCanvasWrap');
        ov?.addEventListener('pointerdown', (e) => {
          if (e.target === rz) return;
          const rect = wrap.getBoundingClientRect();
          const sx = e.clientX, sy = e.clientY, ox = this.sigStamp.x, oy = this.sigStamp.y;
          const move = (me) => {
            this.sigStamp.x = Math.max(0, Math.min(1 - this.sigStamp.w, ox + (me.clientX - sx) / rect.width));
            this.sigStamp.y = Math.max(0, Math.min(1 - this.sigStamp.h, oy + (me.clientY - sy) / rect.height));
            ov.style.left = `${this.sigStamp.x * 100}%`;
            ov.style.top = `${this.sigStamp.y * 100}%`;
          };
          const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
          window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
        });
        rz?.addEventListener('pointerdown', (e) => {
          e.stopPropagation();
          const rect = wrap.getBoundingClientRect();
          const sx = e.clientX, sy = e.clientY, ow = this.sigStamp.w, oh = this.sigStamp.h;
          const move = (me) => {
            this.sigStamp.w = Math.max(0.08, Math.min(1 - this.sigStamp.x, ow + (me.clientX - sx) / rect.width));
            this.sigStamp.h = Math.max(0.04, Math.min(1 - this.sigStamp.y, oh + (me.clientY - sy) / rect.height));
            ov.style.width = `${this.sigStamp.w * 100}%`;
            ov.style.height = `${this.sigStamp.h * 100}%`;
          };
          const up = () => { window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); };
          window.addEventListener('pointermove', move); window.addEventListener('pointerup', up);
        });
        stage.querySelector('#sigCancelStamp')?.addEventListener('click', () => { this.sigStamp = null; this.renderEditor(stage); });
        stage.querySelector('#sigFlattenStamp')?.addEventListener('click', async () => {
          const procUrl = await this.readCached(page.processedPath);
          const baseImg = await ImageEngine.loadImage(procUrl);
          const sigImg = await ImageEngine.loadImage(this.sigStamp.dataUrl);
          const c = ImageEngine.imageToCanvas(baseImg, 2400, 0);
          const ctx = c.getContext('2d');
          ctx.drawImage(sigImg, this.sigStamp.x * c.width, this.sigStamp.y * c.height, this.sigStamp.w * c.width, this.sigStamp.h * c.height);
          const outUrl = c.toDataURL('image/jpeg', 0.94);
          await window.dayscanner.savePageImage({ docId: doc.id, pageId: page.id, suffix: 'proc', dataUrl: outUrl, ext: 'jpg' });
          this.thumbCache.set(page.processedPath, outUrl);
          this.sigStamp = null;
          this.toast('Signature stamped onto page!', 'success');
          this.renderEditor(stage);
        });
      }
    },

    // ==================== MODALS ====================
    closeModal() {
      const root = document.getElementById('modalRoot');
      if (this._camStream) { this._camStream.getTracks().forEach((t) => t.stop()); this._camStream = null; }
      root.innerHTML = '';
    },

    openImportModal() {
      const root = document.getElementById('modalRoot');
      root.innerHTML = `
        <div class="modal-backdrop">
          <div class="modal">
            <div class="row-between"><h2 class="modal-title">New Scan / Import</h2><button class="btn btn-icon" id="mClose">${Icons.close()}</button></div>
            <div class="grid-2">
              <button class="glass-card col" id="mPickFiles" style="align-items:center;cursor:pointer;padding:24px;">
                <span style="color:var(--cyan-primary);">${Icons.upload()}</span>
                <strong>Images / PDF Files</strong>
                <span class="muted">PNG, JPG, WEBP, PDF</span>
              </button>
              <button class="glass-card col" id="mCamera" style="align-items:center;cursor:pointer;padding:24px;">
                <span style="color:var(--cyan-primary);">${Icons.camera()}</span>
                <strong>Webcam Capture</strong>
                <span class="muted">Snap documents live</span>
              </button>
            </div>
          </div>
        </div>`;
      root.querySelector('#mClose').addEventListener('click', () => this.closeModal());
      root.querySelector('#mPickFiles').addEventListener('click', () => { this.closeModal(); this.importFilesDialog(); });
      root.querySelector('#mCamera').addEventListener('click', () => { this.closeModal(); this.openCameraModal(); });
    },

    async openCameraModal(targetDocId = null) {
      const root = document.getElementById('modalRoot');
      const captured = [];
      root.innerHTML = `
        <div class="modal-backdrop">
          <div class="modal modal-lg">
            <div class="row-between">
              <h2 class="modal-title">Camera Scanner</h2>
              <button class="btn btn-icon" id="camClose">${Icons.close()}</button>
            </div>
            <div style="background:#071117;border-radius:14px;overflow:hidden;position:relative;min-height:360px;display:flex;align-items:center;justify-content:center;">
              <video id="camVideo" autoplay playsinline style="width:100%;max-height:420px;object-fit:contain;"></video>
              <div id="camError" class="muted" style="color:#fff;position:absolute;padding:18px;text-align:center;"></div>
            </div>
            <div class="row-between">
              <span class="muted" id="camCount">0 photo(s) captured</span>
              <div class="row">
                <button class="btn" id="camSnap">${Icons.camera()} Capture Page</button>
                <button class="btn btn-primary" id="camDone" disabled>${Icons.check()} Use Captured</button>
              </div>
            </div>
          </div>
        </div>`;
      root.querySelector('#camClose').addEventListener('click', () => this.closeModal());

      try {
        this._camStream = await navigator.mediaDevices.getUserMedia({ video: { width: { ideal: 1920 }, height: { ideal: 1080 } } });
        root.querySelector('#camVideo').srcObject = this._camStream;
      } catch (err) {
        root.querySelector('#camError').textContent = `Camera unavailable: ${err.message}. You can still import image/PDF files directly.`;
      }

      root.querySelector('#camSnap').addEventListener('click', () => {
        const v = root.querySelector('#camVideo');
        if (!v.videoWidth) return;
        const c = document.createElement('canvas');
        c.width = v.videoWidth; c.height = v.videoHeight;
        c.getContext('2d').drawImage(v, 0, 0);
        captured.push(c.toDataURL('image/jpeg', 0.94));
        root.querySelector('#camCount').textContent = `${captured.length} photo(s) captured`;
        root.querySelector('#camDone').disabled = false;
      });
      root.querySelector('#camDone').addEventListener('click', async () => {
        this.closeModal();
        if (targetDocId) {
          const doc = this.state.docs.find((d) => d.id === targetDocId);
          if (doc) {
            for (const rawUrl of captured) {
              const pageId = crypto.randomUUID();
              const origPath = await window.dayscanner.savePageImage({ docId: doc.id, pageId, suffix: 'orig', dataUrl: rawUrl, ext: 'jpg' });
              const procPath = await window.dayscanner.savePageImage({ docId: doc.id, pageId, suffix: 'proc', dataUrl: rawUrl, ext: 'jpg' });
              this.thumbCache.set(origPath, rawUrl); this.thumbCache.set(procPath, rawUrl);
              doc.pages.push({ id: pageId, originalPath: origPath, processedPath: procPath, filter: 'original', rotation: 0, brightness: 0, contrast: 1, sharpness: 0, ocrText: '', createdAt: Date.now() });
            }
            doc.updatedAt = Date.now(); await this.persistDocs(); this.renderStage();
          }
        } else {
          await this.createDocumentFromDataUrls(captured);
        }
      });
    },

    openExportModal(doc) {
      const root = document.getElementById('modalRoot');
      const s = this.state.settings;
      root.innerHTML = `
        <div class="modal-backdrop">
          <div class="modal">
            <div class="row-between"><h2 class="modal-title">Export "${esc(doc.title)}"</h2><button class="btn btn-icon" id="expClose">${Icons.close()}</button></div>
            <div class="grid-2">
              <div class="field"><label>Page Size</label>
                <select class="select" id="expSize">
                  <option value="a4" ${s.defaultPageSize === 'a4' ? 'selected' : ''}>A4</option>
                  <option value="letter" ${s.defaultPageSize === 'letter' ? 'selected' : ''}>Letter</option>
                  <option value="legal" ${s.defaultPageSize === 'legal' ? 'selected' : ''}>Legal</option>
                  <option value="fit" ${s.defaultPageSize === 'fit' ? 'selected' : ''}>Fit Image</option>
                </select>
              </div>
              <div class="field"><label>Quality</label>
                <select class="select" id="expQual">
                  <option value="high">Print HD (300 DPI)</option>
                  <option value="balanced">High</option>
                  <option value="small">Compact</option>
                </select>
              </div>
            </div>
            <div class="field"><label>Diagonal Watermark (optional)</label><input class="input" id="expWm" placeholder="e.g. CONFIDENTIAL" /></div>
            <div class="field"><label>Password Lock PDF (optional)</label><input class="input" type="password" id="expPwd" placeholder="Leave blank for no password" /></div>
            <label class="toggle-row"><span>Add Margins</span><span class="switch on" id="expMargin"></span></label>
            <label class="toggle-row"><span>Include Page Numbers</span><span class="switch ${s.includePageNumbers ? 'on' : ''}" id="expPgNum"></span></label>
            <div class="row" style="justify-content:flex-end;">
              <button class="btn" id="expJpgs">${Icons.download()} Save JPGs</button>
              <button class="btn btn-primary" id="expPdf">${Icons.pdf()} Export PDF</button>
            </div>
          </div>
        </div>`;

      let addMargin = true;
      let addPageNumbers = Boolean(s.includePageNumbers);
      root.querySelector('#expClose').addEventListener('click', () => this.closeModal());
      root.querySelector('#expMargin').addEventListener('click', (e) => { addMargin = !addMargin; e.target.classList.toggle('on', addMargin); });
      root.querySelector('#expPgNum').addEventListener('click', (e) => { addPageNumbers = !addPageNumbers; e.target.classList.toggle('on', addPageNumbers); });

      root.querySelector('#expJpgs').addEventListener('click', async () => {
        let last = null;
        for (let i = 0; i < doc.pages.length; i++) {
          const u = await this.readCached(doc.pages[i].processedPath);
          last = await window.dayscanner.saveDataUrlToFile(u, `${doc.title}_p${i + 1}.jpg`);
        }
        this.closeModal();
        this.toast(`Saved ${doc.pages.length} JPG(s) to Downloads/Dayscanner`, 'success', last);
      });

      root.querySelector('#expPdf').addEventListener('click', async () => {
        const qual = root.querySelector('#expQual').value;
        const jpegQ = qual === 'small' ? 0.72 : qual === 'balanced' ? 0.88 : 0.96;
        const maxDim = qual === 'small' ? 1600 : qual === 'balanced' ? 2400 : 3400;
        const images = [];
        for (const p of doc.pages) {
          const u = await this.readCached(p.processedPath);
          const img = await ImageEngine.loadImage(u);
          images.push(ImageEngine.imageToCanvas(img, maxDim, 0).toDataURL('image/jpeg', jpegQ));
        }
        const res = await window.dayscanner.pdfExportImages({
          images,
          fileName: `${doc.title}.pdf`,
          options: {
            title: doc.title,
            pageSize: root.querySelector('#expSize').value,
            addMargin,
            addPageNumbers,
            watermarkText: root.querySelector('#expWm').value.trim(),
            password: root.querySelector('#expPwd').value,
          },
        });
        this.closeModal();
        this.toast(`Exported PDF (${res.pageCount}p · ${fmtBytes(res.size)})`, 'success', res.outPath);
      });
    },

    // ==================== SETTINGS ====================
    async renderSettings(stage) {
      const s = this.state.settings;
      const stats = await window.dayscanner.getStorageStats();
      stage.innerHTML = `
        <div class="view-scroll">
          <div class="view-header">
            <div>
              <h1 class="view-title">Settings &amp; Privacy</h1>
              <p class="view-subtitle">Dayscanner Desktop v${esc(this.state.appInfo.version || '6.1.0')} · Windows ${esc(this.state.appInfo.arch || 'x64')}</p>
            </div>
          </div>

          <div class="tools-grid">
            <div class="glass-card strong col">
              <div class="panel-title">Appearance &amp; Scanning</div>
              <label class="toggle-row"><span>Dark Mode</span><span class="switch ${s.darkMode ? 'on' : ''}" id="setDark"></span></label>
              <label class="toggle-row"><span>Auto-Apply Default Filter on Import</span><span class="switch ${s.autoApplyFilter ? 'on' : ''}" id="setAutoFilter"></span></label>
              <div class="field"><label>Default Filter</label>
                <select class="select" id="setDefFilter">
                  ${ImageEngine.FILTERS.map((f) => `<option value="${f.id}" ${s.defaultFilter === f.id ? 'selected' : ''}>${f.label}</option>`).join('')}
                </select>
              </div>
              <div class="field"><label>Default PDF Page Size</label>
                <select class="select" id="setPageSize">
                  <option value="a4" ${s.defaultPageSize === 'a4' ? 'selected' : ''}>A4</option>
                  <option value="letter" ${s.defaultPageSize === 'letter' ? 'selected' : ''}>Letter</option>
                  <option value="legal" ${s.defaultPageSize === 'legal' ? 'selected' : ''}>Legal</option>
                  <option value="fit" ${s.defaultPageSize === 'fit' ? 'selected' : ''}>Fit Image</option>
                </select>
              </div>
              <label class="toggle-row"><span>Include Page Numbers by Default</span><span class="switch ${s.includePageNumbers ? 'on' : ''}" id="setPgNums"></span></label>
            </div>

            <div class="glass-card strong col">
              <div class="panel-title">Custom Folders</div>
              <div class="chip-row">
                ${(s.customFolders || []).map((f) => `
                  <span class="chip">${esc(f)} ${f !== 'General' ? `<b data-del-folder="${esc(f)}" style="cursor:pointer;margin-left:3px;">×</b>` : ''}</span>
                `).join('')}
              </div>
              <div class="row">
                <input class="input" id="newFolderInput" placeholder="New folder name..." style="flex:1;" />
                <button class="btn btn-primary" id="addFolderBtn">${Icons.plus()} Add</button>
              </div>
            </div>

            <div class="glass-card strong col">
              <div class="panel-title">Local Storage &amp; Exports</div>
              <div class="muted">Documents: ${fmtBytes(stats.docsBytes)} · Signatures: ${fmtBytes(stats.sigsBytes)} · eBooks: ${fmtBytes(stats.ebooksBytes)}</div>
              <div class="muted"><strong>Total: ${fmtBytes(stats.totalBytes)}</strong></div>
              <div class="row">
                <button class="btn btn-sm" id="openDlBtn">Open Downloads/Dayscanner</button>
                <button class="btn btn-sm" id="openDataBtn">Open Data Folder</button>
              </div>
            </div>

            <div class="glass-card strong col">
              <div class="panel-title">100% Offline Privacy Guarantee</div>
              <p class="muted" style="margin:0;line-height:1.6;">
                All outbound HTTP/HTTPS network requests are blocked inside the Electron session.
                Document scanning, 4-point perspective warp, enhancement filters, English &amp; Hindi OCR,
                PDF merging/splitting/encryption, Passport Studio, signatures, and eBook reading run
                entirely locally on your Windows PC.
              </p>
              <div><span class="badge badge-sharp">MIT License · Great Love Sovereign</span></div>
            </div>
          </div>
        </div>
      `;

      stage.querySelector('#setDark')?.addEventListener('click', async () => { s.darkMode = !s.darkMode; await this.persistSettings(); this.renderSettings(stage); });
      stage.querySelector('#setAutoFilter')?.addEventListener('click', async () => { s.autoApplyFilter = !s.autoApplyFilter; await this.persistSettings(); this.renderSettings(stage); });
      stage.querySelector('#setPgNums')?.addEventListener('click', async () => { s.includePageNumbers = !s.includePageNumbers; await this.persistSettings(); this.renderSettings(stage); });
      stage.querySelector('#setDefFilter')?.addEventListener('change', async (e) => { s.defaultFilter = e.target.value; await this.persistSettings(); });
      stage.querySelector('#setPageSize')?.addEventListener('change', async (e) => { s.defaultPageSize = e.target.value; await this.persistSettings(); });
      stage.querySelector('#addFolderBtn')?.addEventListener('click', async () => {
        const name = stage.querySelector('#newFolderInput').value.trim();
        if (!name || s.customFolders.includes(name)) return;
        s.customFolders.push(name); await this.persistSettings(); this.renderSidebar(); this.renderSettings(stage);
      });
      stage.querySelectorAll('[data-del-folder]').forEach((b) =>
        b.addEventListener('click', async () => {
          s.customFolders = s.customFolders.filter((f) => f !== b.dataset.delFolder);
          await this.persistSettings(); this.renderSidebar(); this.renderSettings(stage);
        })
      );
      stage.querySelector('#openDlBtn')?.addEventListener('click', () => window.dayscanner.openPath(stats.downloadsDir));
      stage.querySelector('#openDataBtn')?.addEventListener('click', () => window.dayscanner.openPath(stats.rootDir));
    },

    async boot() {
      this.initChrome();
      const [docs, settings, sigs, books, info] = await Promise.all([
        window.dayscanner.loadDocuments(),
        window.dayscanner.loadSettings(),
        window.dayscanner.loadSignatures(),
        window.dayscanner.loadEbooks(),
        window.dayscanner.getAppInfo(),
      ]);
      this.state.docs = docs || [];
      this.state.settings = settings || {};
      this.state.signatures = sigs || [];
      this.state.ebooks = books || [];
      this.state.appInfo = info || {};
      this.studioState.ocr.lang = this.state.settings.ocrLang || 'eng';
      document.body.classList.toggle('dark', Boolean(this.state.settings.darkMode));
      this.renderSidebar();
      this.renderStage();
      this.refreshStorageStats();
    },
  };

  window.DayscannerApp = App;
  window.addEventListener('DOMContentLoaded', () => App.boot());
})();
