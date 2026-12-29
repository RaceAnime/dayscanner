const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const {
  app,
  BrowserWindow,
  ipcMain,
  dialog,
  shell,
  clipboard,
  session,
} = require('electron');

const { StorageManager } = require('./storage');
const pdfEngine = require('./pdf-engine');
const { recognizeOffline } = require('./ocr-engine');
const converter = require('./converter-engine');

let mainWindow = null;
let storage = null;

function createWindow() {
  const iconPath = path.join(__dirname, '..', '..', 'build', 'icon.ico');
  mainWindow = new BrowserWindow({
    width: 1380,
    height: 860,
    minWidth: 1020,
    minHeight: 660,
    frame: false,
    titleBarStyle: 'hidden',
    backgroundColor: '#EAF7FB',
    icon: fs.existsSync(iconPath) ? iconPath : undefined,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      webSecurity: true,
    },
  });

  mainWindow.loadFile(path.join(__dirname, '..', 'renderer', 'index.html'));

  mainWindow.once('ready-to-show', () => {
    mainWindow.show();
  });

  mainWindow.on('maximize', () => mainWindow.webContents.send('win:state', { maximized: true }));
  mainWindow.on('unmaximize', () => mainWindow.webContents.send('win:state', { maximized: false }));

  // Enforce 100% offline privacy: block external links/windows
  mainWindow.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  mainWindow.webContents.on('will-navigate', (e, url) => {
    if (!url.startsWith('file://')) {
      e.preventDefault();
    }
  });
}

function resolveOutDir(targetDir) {
  if (targetDir && fs.existsSync(targetDir)) return targetDir;
  return storage.ensureDownloadsDir();
}

async function renderHtmlToPdf(htmlContent, outPath) {
  const tmpHtml = path.join(storage.cacheDir, `render_${Date.now()}_${Math.random().toString(36).slice(2)}.html`);
  fs.writeFileSync(tmpHtml, htmlContent, 'utf8');
  const win = new BrowserWindow({
    show: false,
    width: 900,
    height: 1200,
    webPreferences: { offscreen: true, contextIsolation: true, nodeIntegration: false },
  });
  try {
    await win.loadFile(tmpHtml);
    const pdfBuf = await win.webContents.printToPDF({
      pageSize: 'A4',
      printBackground: true,
      margins: { top: 0.4, bottom: 0.4, left: 0.4, right: 0.4 },
    });
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    fs.writeFileSync(outPath, pdfBuf);
    return { outPath, size: pdfBuf.length };
  } finally {
    win.destroy();
    try { fs.unlinkSync(tmpHtml); } catch {}
  }
}

async function printHtmlContent(htmlContent) {
  const tmpHtml = path.join(storage.cacheDir, `print_${Date.now()}.html`);
  fs.writeFileSync(tmpHtml, htmlContent, 'utf8');
  const win = new BrowserWindow({
    show: false,
    width: 900,
    height: 1200,
    webPreferences: { contextIsolation: true, nodeIntegration: false },
  });
  try {
    await win.loadFile(tmpHtml);
    return await new Promise((resolve) => {
      win.webContents.print({ silent: false, printBackground: true }, (success, failureReason) => {
        resolve({ success, failureReason });
        win.destroy();
        try { fs.unlinkSync(tmpHtml); } catch {}
      });
    });
  } catch (err) {
    win.destroy();
    try { fs.unlinkSync(tmpHtml); } catch {}
    throw err;
  }
}

function registerIpc() {
  // Window controls
  ipcMain.handle('win:minimize', () => mainWindow?.minimize());
  ipcMain.handle('win:maximizeToggle', () => {
    if (!mainWindow) return false;
    if (mainWindow.isMaximized()) mainWindow.unmaximize();
    else mainWindow.maximize();
    return mainWindow.isMaximized();
  });
  ipcMain.handle('win:close', () => mainWindow?.close());
  ipcMain.handle('win:isMaximized', () => Boolean(mainWindow?.isMaximized()));

  // App info
  ipcMain.handle('app:info', () => ({
    name: 'Dayscanner',
    version: app.getVersion(),
    arch: process.arch,
    platform: process.platform,
    electron: process.versions.electron,
    offlineGuaranteed: true,
    downloadsDir: storage.downloadsDir,
    dataDir: storage.rootDir,
  }));

  ipcMain.handle('storage:stats', () => storage.getStorageStats());
  ipcMain.handle('shell:openPath', async (_e, p) => {
    if (p && fs.existsSync(p)) return shell.openPath(p);
    return 'Path not found';
  });
  ipcMain.handle('shell:showInFolder', (_e, p) => {
    if (p && fs.existsSync(p)) shell.showItemInFolder(p);
  });
  ipcMain.handle('clipboard:writeText', (_e, text) => clipboard.writeText(String(text || '')));

  // Dialogs
  ipcMain.handle('dialog:pickFiles', async (_e, opts = {}) => {
    const res = await dialog.showOpenDialog(mainWindow, {
      title: opts.title || 'Select Files',
      properties: opts.multi !== false ? ['openFile', 'multiSelections'] : ['openFile'],
      filters: opts.filters || [{ name: 'All Supported Files', extensions: ['*'] }],
    });
    if (res.canceled) return [];
    return res.filePaths;
  });

  ipcMain.handle('dialog:pickSavePath', async (_e, opts = {}) => {
    const res = await dialog.showSaveDialog(mainWindow, {
      title: opts.title || 'Save As',
      defaultPath: opts.defaultPath || path.join(storage.ensureDownloadsDir(), opts.defaultName || 'Dayscanner_Export.pdf'),
      filters: opts.filters || [{ name: 'All Files', extensions: ['*'] }],
    });
    return res.canceled ? null : res.filePath;
  });

  ipcMain.handle('dialog:pickDirectory', async () => {
    const res = await dialog.showOpenDialog(mainWindow, { properties: ['openDirectory', 'createDirectory'] });
    return res.canceled ? null : res.filePaths[0];
  });

  // Documents
  ipcMain.handle('docs:load', () => storage.loadDocuments());
  ipcMain.handle('docs:save', (_e, docs) => { storage.saveDocuments(docs); return true; });
  ipcMain.handle('docs:deleteFiles', (_e, docId) => { storage.deleteDocumentFiles(docId); return true; });
  ipcMain.handle('docs:savePageImage', (_e, { docId, pageId, suffix, dataUrl, ext }) => {
    const dest = storage.newPageFile(docId, pageId, suffix || 'proc', ext || 'jpg');
    storage.saveDataUrl(dataUrl, dest);
    return dest;
  });

  // File helpers
  ipcMain.handle('file:readDataUrl', (_e, filePath) => storage.fileToDataUrl(filePath));
  ipcMain.handle('file:readBase64', (_e, filePath) => {
    if (!filePath || !fs.existsSync(filePath)) return null;
    return fs.readFileSync(filePath).toString('base64');
  });
  ipcMain.handle('file:writeBase64', (_e, filePath, base64) => {
    fs.mkdirSync(path.dirname(filePath), { recursive: true });
    fs.writeFileSync(filePath, Buffer.from(base64, 'base64'));
    return filePath;
  });
  ipcMain.handle('file:saveDataUrl', (_e, dataUrl, fileName, targetDir) => {
    const dir = resolveOutDir(targetDir);
    const out = storage.uniquePath(dir, fileName);
    storage.saveDataUrl(dataUrl, out);
    return out;
  });
  ipcMain.handle('file:saveText', (_e, text, fileName, targetDir) => {
    const dir = resolveOutDir(targetDir);
    const out = storage.uniquePath(dir, fileName);
    fs.writeFileSync(out, String(text || ''), 'utf8');
    return out;
  });

  // Settings
  ipcMain.handle('settings:load', () => storage.loadSettings());
  ipcMain.handle('settings:save', (_e, s) => { storage.saveSettings(s); return true; });

  // Signatures
  ipcMain.handle('sigs:load', () => storage.loadSignatures());
  ipcMain.handle('sigs:save', (_e, sigs) => { storage.saveSignatures(sigs); return true; });
  ipcMain.handle('sigs:saveImage', (_e, sigId, dataUrl) => {
    const dest = storage.newSignatureFile(sigId || crypto.randomUUID());
    storage.saveDataUrl(dataUrl, dest);
    return dest;
  });

  // Ebooks
  ipcMain.handle('ebooks:load', () => storage.loadEbooks());
  ipcMain.handle('ebooks:save', (_e, books) => { storage.saveEbooks(books); return true; });
  ipcMain.handle('ebooks:import', (_e, srcPath) => {
    const { id, dest } = storage.copyFileToEbooks(srcPath);
    const stat = fs.statSync(dest);
    return {
      id,
      path: dest,
      name: path.basename(srcPath),
      ext: path.extname(srcPath).toLowerCase().replace(/^\./, ''),
      size: stat.size,
      addedAt: Date.now(),
    };
  });
  ipcMain.handle('ebooks:parseEpub', (_e, filePath) => converter.parseEpubFile(filePath));

  // PDF Engine
  ipcMain.handle('pdf:exportImages', async (_e, { images, options, fileName, outPath }) => {
    const target = outPath || storage.uniquePath(storage.ensureDownloadsDir(), fileName || 'Dayscanner_Export.pdf');
    return pdfEngine.exportImagesToPdf(images, options, target);
  });
  ipcMain.handle('pdf:exportSheets', async (_e, { sheetDataUrls, widthMm, heightMm, fileName, outPath, password }) => {
    const target = outPath || storage.uniquePath(storage.ensureDownloadsDir(), fileName || 'Dayscanner_Sheet.pdf');
    return pdfEngine.exportSheetsToPdf(sheetDataUrls, widthMm, heightMm, target, password);
  });
  ipcMain.handle('pdf:info', (_e, filePath, password) => pdfEngine.getPdfInfo(filePath, password));
  ipcMain.handle('pdf:merge', async (_e, { pdfPaths, fileName, outPath, password }) => {
    const target = outPath || storage.uniquePath(storage.ensureDownloadsDir(), fileName || 'Merged_Document.pdf');
    return pdfEngine.mergePdfs(pdfPaths, target, password);
  });
  ipcMain.handle('pdf:split', async (_e, { pdfPath, pages, fileName, outPath, inputPassword, outputPassword }) => {
    const target = outPath || storage.uniquePath(storage.ensureDownloadsDir(), fileName || 'Extracted_Pages.pdf');
    return pdfEngine.splitPdf(pdfPath, pages, target, inputPassword, outputPassword);
  });
  ipcMain.handle('pdf:splitOddEven', async (_e, { pdfPath, baseName, outDir, reverseEven, inputPassword }) => {
    const dir = resolveOutDir(outDir);
    return pdfEngine.splitPdfOddEven(pdfPath, dir, baseName || 'Book_Print', reverseEven !== false, inputPassword);
  });
  ipcMain.handle('pdf:lock', async (_e, { pdfPath, password, fileName, outPath }) => {
    const target = outPath || storage.uniquePath(storage.ensureDownloadsDir(), fileName || 'Protected_PDF.pdf');
    return pdfEngine.lockPdf(pdfPath, password, target);
  });

  // Offline OCR
  ipcMain.handle('ocr:recognize', async (_e, { imageInput, lang }) => {
    return recognizeOffline(imageInput, lang || 'eng', (prog) => {
      mainWindow?.webContents.send('ocr:progress', prog);
    });
  });

  // File Converter
  ipcMain.handle('converter:inspect', (_e, filePath) => converter.inspectSourceFile(filePath));
  ipcMain.handle('converter:convert', async (_e, { filePath, targetExt, outDir, customName }) => {
    const res = await converter.convertDocumentFile(filePath, targetExt);
    const dir = resolveOutDir(outDir);
    const base = customName || path.basename(filePath, path.extname(filePath));
    if (res.renderPdf && res.html) {
      const outPath = storage.uniquePath(dir, `${base}.pdf`);
      const pdfRes = await renderHtmlToPdf(res.html, outPath);
      return { outPath: pdfRes.outPath, size: pdfRes.size, ext: 'pdf' };
    }
    if (res.buffer) {
      const outPath = storage.uniquePath(dir, `${base}.${res.ext}`);
      fs.writeFileSync(outPath, res.buffer);
      return { outPath, size: res.buffer.length, ext: res.ext };
    }
    const outPath = storage.uniquePath(dir, `${base}.${res.ext}`);
    fs.writeFileSync(outPath, res.content, 'utf8');
    return { outPath, size: Buffer.byteLength(res.content, 'utf8'), ext: res.ext, previewText: res.content.slice(0, 4000) };
  });

  // Printing
  ipcMain.handle('print:images', async (_e, { dataUrls, widthMm, heightMm }) => {
    const sizeCss = widthMm && heightMm ? `@page { size: ${widthMm}mm ${heightMm}mm; margin: 0; }` : `@page { size: A4; margin: 8mm; }`;
    const imgs = dataUrls
      .map((u) => `<div class="pg"><img src="${u}" /></div>`)
      .join('');
    const html = `<!DOCTYPE html><html><head><meta charset="utf-8"/><style>
      ${sizeCss}
      html,body{margin:0;padding:0;background:#fff;}
      .pg{page-break-after:always;display:flex;align-items:center;justify-content:center;width:100%;height:100%;}
      .pg:last-child{page-break-after:auto;}
      img{max-width:100%;max-height:100%;display:block;}
    </style></head><body>${imgs}</body></html>`;
    return printHtmlContent(html);
  });
  ipcMain.handle('print:html', async (_e, html) => printHtmlContent(html));
}

app.whenReady().then(() => {
  // Block any outbound HTTP/HTTPS network traffic inside the app (100% offline guarantee)
  session.defaultSession.webRequest.onBeforeRequest((details, callback) => {
    const url = details.url || '';
    if (/^https?:\/\//i.test(url)) {
      callback({ cancel: true });
    } else {
      callback({ cancel: false });
    }
  });

  storage = new StorageManager();
  registerIpc();
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
