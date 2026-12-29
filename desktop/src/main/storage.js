const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { app } = require('electron');

class StorageManager {
  constructor() {
    this.rootDir = path.join(app.getPath('userData'), 'DayscannerData');
    this.docsDir = path.join(this.rootDir, 'docs');
    this.exportsDir = path.join(this.rootDir, 'exports');
    this.signaturesDir = path.join(this.rootDir, 'signatures');
    this.ebooksDir = path.join(this.rootDir, 'ebooks');
    this.cacheDir = path.join(this.rootDir, 'cache');

    this.downloadsDir = path.join(app.getPath('downloads'), 'Dayscanner');

    this.indexFile = path.join(this.rootDir, 'documents.json');
    this.settingsFile = path.join(this.rootDir, 'settings.json');
    this.signaturesFile = path.join(this.rootDir, 'signatures.json');
    this.ebooksFile = path.join(this.rootDir, 'ebooks.json');

    [
      this.rootDir,
      this.docsDir,
      this.exportsDir,
      this.signaturesDir,
      this.ebooksDir,
      this.cacheDir,
    ].forEach((d) => fs.mkdirSync(d, { recursive: true }));
  }

  ensureDownloadsDir() {
    fs.mkdirSync(this.downloadsDir, { recursive: true });
    return this.downloadsDir;
  }

  uniquePath(dir, fileName) {
    fs.mkdirSync(dir, { recursive: true });
    const clean = fileName.replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').trim() || 'Dayscanner_Export';
    const ext = path.extname(clean);
    const base = path.basename(clean, ext);
    let candidate = path.join(dir, clean);
    let idx = 1;
    while (fs.existsSync(candidate)) {
      candidate = path.join(dir, `${base} (${idx})${ext}`);
      idx++;
    }
    return candidate;
  }

  defaultTitle(prefix = 'Scan') {
    const d = new Date();
    const pad = (n) => String(n).padStart(2, '0');
    return `${prefix} ${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}.${pad(d.getMinutes())}`;
  }

  readJson(filePath, fallback) {
    try {
      if (!fs.existsSync(filePath)) return fallback;
      return JSON.parse(fs.readFileSync(filePath, 'utf8'));
    } catch {
      return fallback;
    }
  }

  writeJsonAtomic(filePath, data) {
    const tmp = `${filePath}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(data, null, 2), 'utf8');
    fs.renameSync(tmp, filePath);
  }

  loadDocuments() {
    const docs = this.readJson(this.indexFile, []);
    if (!Array.isArray(docs)) return [];
    return docs.map((doc) => ({
      ...doc,
      pages: (doc.pages || []).filter((p) => {
        const origOk = p.originalPath && fs.existsSync(p.originalPath);
        const procOk = p.processedPath && fs.existsSync(p.processedPath);
        return origOk || procOk;
      }).map((p) => ({
        ...p,
        originalPath: fs.existsSync(p.originalPath) ? p.originalPath : p.processedPath,
        processedPath: fs.existsSync(p.processedPath) ? p.processedPath : p.originalPath,
      })),
    }));
  }

  saveDocuments(docs) {
    this.writeJsonAtomic(this.indexFile, docs);
  }

  defaultSettings() {
    return {
      defaultFilter: 'magic',
      autoApplyFilter: true,
      defaultPageSize: 'a4',
      defaultQuality: 'high',
      includePageNumbers: false,
      gridView: true,
      darkMode: false,
      sortOrder: 'newest',
      ocrLang: 'eng',
      customFolders: ['General', 'ID Cards', 'Receipts', 'Notes'],
      autoSaveToDownloads: true,
    };
  }

  loadSettings() {
    const loaded = this.readJson(this.settingsFile, {});
    const def = this.defaultSettings();
    const folders = Array.isArray(loaded.customFolders) && loaded.customFolders.length > 0
      ? [...new Set(loaded.customFolders.filter((f) => typeof f === 'string' && f.trim()))]
      : def.customFolders;
    return { ...def, ...loaded, customFolders: folders };
  }

  saveSettings(settings) {
    this.writeJsonAtomic(this.settingsFile, { ...this.defaultSettings(), ...settings });
  }

  loadSignatures() {
    const sigs = this.readJson(this.signaturesFile, []);
    if (!Array.isArray(sigs)) return [];
    return sigs.filter((s) => s.path && fs.existsSync(s.path));
  }

  saveSignatures(sigs) {
    this.writeJsonAtomic(this.signaturesFile, sigs);
  }

  loadEbooks() {
    const books = this.readJson(this.ebooksFile, []);
    if (!Array.isArray(books)) return [];
    return books.filter((b) => b.path && fs.existsSync(b.path));
  }

  saveEbooks(books) {
    this.writeJsonAtomic(this.ebooksFile, books);
  }

  newPageFile(docId, pageId, suffix, ext = 'jpg') {
    const dir = path.join(this.docsDir, docId);
    fs.mkdirSync(dir, { recursive: true });
    return path.join(dir, `${pageId}_${suffix}.${ext}`);
  }

  saveDataUrl(dataUrl, destPath) {
    fs.mkdirSync(path.dirname(destPath), { recursive: true });
    const match = /^data:([^;]+);base64,(.+)$/.exec(dataUrl || '');
    if (!match) throw new Error('Invalid image data URL');
    const buf = Buffer.from(match[2], 'base64');
    fs.writeFileSync(destPath, buf);
    return destPath;
  }

  fileToDataUrl(filePath) {
    if (!filePath || !fs.existsSync(filePath)) return null;
    const ext = path.extname(filePath).toLowerCase();
    const mimeMap = {
      '.jpg': 'image/jpeg',
      '.jpeg': 'image/jpeg',
      '.png': 'image/png',
      '.webp': 'image/webp',
      '.bmp': 'image/bmp',
      '.gif': 'image/gif',
      '.svg': 'image/svg+xml',
    };
    const mime = mimeMap[ext] || 'application/octet-stream';
    const b64 = fs.readFileSync(filePath).toString('base64');
    return `data:${mime};base64,${b64}`;
  }

  deleteDocumentFiles(docId) {
    const dir = path.join(this.docsDir, docId);
    if (fs.existsSync(dir)) {
      fs.rmSync(dir, { recursive: true, force: true });
    }
  }

  newSignatureFile(sigId) {
    fs.mkdirSync(this.signaturesDir, { recursive: true });
    return path.join(this.signaturesDir, `sig_${sigId}.png`);
  }

  copyFileToEbooks(srcPath) {
    fs.mkdirSync(this.ebooksDir, { recursive: true });
    const id = crypto.randomUUID();
    const ext = path.extname(srcPath).toLowerCase();
    const dest = path.join(this.ebooksDir, `${id}${ext}`);
    fs.copyFileSync(srcPath, dest);
    return { id, dest };
  }

  dirSizeBytes(dir) {
    if (!fs.existsSync(dir)) return 0;
    let total = 0;
    const stack = [dir];
    while (stack.length > 0) {
      const cur = stack.pop();
      for (const entry of fs.readdirSync(cur, { withFileTypes: true })) {
        const full = path.join(cur, entry.name);
        if (entry.isDirectory()) stack.push(full);
        else {
          try {
            total += fs.statSync(full).size;
          } catch {}
        }
      }
    }
    return total;
  }

  getStorageStats() {
    const docsBytes = this.dirSizeBytes(this.docsDir);
    const sigsBytes = this.dirSizeBytes(this.signaturesDir);
    const ebooksBytes = this.dirSizeBytes(this.ebooksDir);
    const exportsBytes = this.dirSizeBytes(this.exportsDir);
    return {
      rootDir: this.rootDir,
      downloadsDir: this.downloadsDir,
      docsBytes,
      sigsBytes,
      ebooksBytes,
      exportsBytes,
      totalBytes: docsBytes + sigsBytes + ebooksBytes + exportsBytes,
    };
  }
}

module.exports = { StorageManager };
