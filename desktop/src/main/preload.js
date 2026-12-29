const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('dayscanner', {
  // Window controls
  winMinimize: () => ipcRenderer.invoke('win:minimize'),
  winMaximizeToggle: () => ipcRenderer.invoke('win:maximizeToggle'),
  winClose: () => ipcRenderer.invoke('win:close'),
  winIsMaximized: () => ipcRenderer.invoke('win:isMaximized'),
  onWindowState: (cb) => ipcRenderer.on('win:state', (_e, val) => cb(val)),

  // App info & storage
  getAppInfo: () => ipcRenderer.invoke('app:info'),
  getStorageStats: () => ipcRenderer.invoke('storage:stats'),
  openPath: (targetPath) => ipcRenderer.invoke('shell:openPath', targetPath),
  showInFolder: (targetPath) => ipcRenderer.invoke('shell:showInFolder', targetPath),
  copyText: (text) => ipcRenderer.invoke('clipboard:writeText', text),

  // Native file dialogs
  pickFiles: (opts) => ipcRenderer.invoke('dialog:pickFiles', opts),
  pickSavePath: (opts) => ipcRenderer.invoke('dialog:pickSavePath', opts),
  pickDirectory: () => ipcRenderer.invoke('dialog:pickDirectory'),

  // Data persistence
  loadDocuments: () => ipcRenderer.invoke('docs:load'),
  saveDocuments: (docs) => ipcRenderer.invoke('docs:save', docs),
  deleteDocumentFiles: (docId) => ipcRenderer.invoke('docs:deleteFiles', docId),
  savePageImage: (payload) => ipcRenderer.invoke('docs:savePageImage', payload),
  readFileDataUrl: (filePath) => ipcRenderer.invoke('file:readDataUrl', filePath),
  readFileBase64: (filePath) => ipcRenderer.invoke('file:readBase64', filePath),
  writeBinaryFile: (filePath, base64) => ipcRenderer.invoke('file:writeBase64', filePath, base64),
  saveDataUrlToFile: (dataUrl, fileName, targetDir) => ipcRenderer.invoke('file:saveDataUrl', dataUrl, fileName, targetDir),
  saveTextFile: (text, fileName, targetDir) => ipcRenderer.invoke('file:saveText', text, fileName, targetDir),

  loadSettings: () => ipcRenderer.invoke('settings:load'),
  saveSettings: (settings) => ipcRenderer.invoke('settings:save', settings),

  loadSignatures: () => ipcRenderer.invoke('sigs:load'),
  saveSignatures: (sigs) => ipcRenderer.invoke('sigs:save', sigs),
  saveSignatureImage: (sigId, dataUrl) => ipcRenderer.invoke('sigs:saveImage', sigId, dataUrl),

  loadEbooks: () => ipcRenderer.invoke('ebooks:load'),
  saveEbooks: (books) => ipcRenderer.invoke('ebooks:save', books),
  importEbook: (srcPath) => ipcRenderer.invoke('ebooks:import', srcPath),
  parseEpub: (filePath) => ipcRenderer.invoke('ebooks:parseEpub', filePath),

  // PDF Engine
  pdfExportImages: (payload) => ipcRenderer.invoke('pdf:exportImages', payload),
  pdfExportSheets: (payload) => ipcRenderer.invoke('pdf:exportSheets', payload),
  pdfInfo: (filePath, password) => ipcRenderer.invoke('pdf:info', filePath, password),
  pdfMerge: (payload) => ipcRenderer.invoke('pdf:merge', payload),
  pdfSplit: (payload) => ipcRenderer.invoke('pdf:split', payload),
  pdfSplitOddEven: (payload) => ipcRenderer.invoke('pdf:splitOddEven', payload),
  pdfLock: (payload) => ipcRenderer.invoke('pdf:lock', payload),

  // Offline OCR Engine (English + Hindi)
  ocrRecognize: (payload) => ipcRenderer.invoke('ocr:recognize', payload),
  onOcrProgress: (cb) => ipcRenderer.on('ocr:progress', (_e, val) => cb(val)),

  // Offline File Converter
  converterInspect: (filePath) => ipcRenderer.invoke('converter:inspect', filePath),
  converterConvert: (payload) => ipcRenderer.invoke('converter:convert', payload),

  // Native Print
  printImages: (payload) => ipcRenderer.invoke('print:images', payload),
  printHtml: (html) => ipcRenderer.invoke('print:html', html),
});
