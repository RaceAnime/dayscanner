const fs = require('fs');
const path = require('path');

/**
 * Generates a valid multi-size Windows .ico file (PNG-compressed entries)
 * using Electron's nativeImage for crisp bicubic resampling.
 * Run with: npx electron build/make-ico.js
 */
const { app, nativeImage } = require('electron');

function buildIco(pngBuffers, sizes) {
  const count = pngBuffers.length;
  const header = Buffer.alloc(6);
  header.writeUInt16LE(0, 0); // reserved
  header.writeUInt16LE(1, 2); // type: 1 = ICO
  header.writeUInt16LE(count, 4);

  const dirEntries = [];
  let offset = 6 + count * 16;

  for (let i = 0; i < count; i++) {
    const buf = pngBuffers[i];
    const sz = sizes[i];
    const entry = Buffer.alloc(16);
    entry.writeUInt8(sz >= 256 ? 0 : sz, 0); // width (0 means 256)
    entry.writeUInt8(sz >= 256 ? 0 : sz, 1); // height (0 means 256)
    entry.writeUInt8(0, 2); // color palette
    entry.writeUInt8(0, 3); // reserved
    entry.writeUInt16LE(1, 4); // color planes
    entry.writeUInt16LE(32, 6); // bits per pixel
    entry.writeUInt32LE(buf.length, 8); // size
    entry.writeUInt32LE(offset, 12); // offset
    dirEntries.push(entry);
    offset += buf.length;
  }

  return Buffer.concat([header, ...dirEntries, ...pngBuffers]);
}

app.whenReady().then(() => {
  const srcPath = path.join(__dirname, '..', 'src', 'assets', 'dayscanner-icon.png');
  const outPath = path.join(__dirname, 'icon.ico');
  const img = nativeImage.createFromPath(srcPath);
  if (img.isEmpty()) {
    console.error('Failed to load source icon:', srcPath);
    app.exit(1);
    return;
  }
  const sizes = [16, 24, 32, 48, 64, 128, 256];
  const pngBuffers = sizes.map((sz) => img.resize({ width: sz, height: sz, quality: 'best' }).toPNG());
  const ico = buildIco(pngBuffers, sizes);
  fs.writeFileSync(outPath, ico);

  // Also write a 256x256 PNG for electron-builder / titlebar
  fs.writeFileSync(path.join(__dirname, 'icon.png'), pngBuffers[pngBuffers.length - 1]);
  console.log(`Generated ${outPath} (${ico.length} bytes, sizes: ${sizes.join(', ')})`);
  app.quit();
});
