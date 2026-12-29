const fs = require('fs');
const path = require('path');

/**
 * Copies browser-ready vendor bundles (pdf.js + worker) into src/renderer/vendor
 * so the renderer runs 100% offline with zero CDN requests.
 */
const root = path.join(__dirname, '..');
const vendorDir = path.join(root, 'src', 'renderer', 'vendor');
fs.mkdirSync(vendorDir, { recursive: true });

function copyIfExists(src, destName) {
  if (fs.existsSync(src)) {
    fs.copyFileSync(src, path.join(vendorDir, destName));
    console.log('Copied vendor:', destName);
  }
}

// pdfjs-dist v4 ESM builds
copyIfExists(path.join(root, 'node_modules', 'pdfjs-dist', 'build', 'pdf.min.mjs'), 'pdf.min.mjs');
copyIfExists(path.join(root, 'node_modules', 'pdfjs-dist', 'build', 'pdf.worker.min.mjs'), 'pdf.worker.min.mjs');
copyIfExists(path.join(root, 'node_modules', 'pdfjs-dist', 'build', 'pdf.mjs'), 'pdf.mjs');
copyIfExists(path.join(root, 'node_modules', 'pdfjs-dist', 'build', 'pdf.worker.mjs'), 'pdf.worker.mjs');

// Marked (UMD/browser bundle)
copyIfExists(path.join(root, 'node_modules', 'marked', 'lib', 'marked.umd.js'), 'marked.umd.js');
copyIfExists(path.join(root, 'node_modules', 'marked', 'marked.min.js'), 'marked.min.js');
