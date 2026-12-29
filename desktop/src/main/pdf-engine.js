const fs = require('fs');
const path = require('path');
const { PDFDocument, StandardFonts, rgb, degrees } = require('@cantoo/pdf-lib');

const PAGE_SIZES = {
  a4: { width: 595.28, height: 841.89 },
  letter: { width: 612, height: 792 },
  legal: { width: 612, height: 1008 },
};

const MM_TO_PT = 72 / 25.4;

function dataUrlToBuffer(dataUrl) {
  const m = /^data:([^;]+);base64,(.+)$/.exec(dataUrl || '');
  if (!m) throw new Error('Invalid data URL');
  return { mime: m[1], buffer: Buffer.from(m[2], 'base64') };
}

function applyEncryption(pdfDoc, password) {
  if (password && String(password).trim().length > 0) {
    const pwd = String(password);
    pdfDoc.encrypt({
      userPassword: pwd,
      ownerPassword: pwd,
      permissions: {
        printing: 'highResolution',
        modifying: false,
        copying: false,
        annotating: false,
        fillingForms: false,
        contentAccessibility: true,
        documentAssembly: false,
      },
    });
  }
}

async function embedImageBuffer(pdfDoc, buffer, mimeOrPath) {
  const hint = String(mimeOrPath || '').toLowerCase();
  const isPng =
    hint.includes('png') ||
    (buffer.length > 8 && buffer[0] === 0x89 && buffer[1] === 0x50 && buffer[2] === 0x4e && buffer[3] === 0x47);
  if (isPng) return pdfDoc.embedPng(buffer);
  return pdfDoc.embedJpg(buffer);
}

/**
 * Exports an array of images (file paths or data URLs) into a print-ready PDF
 * with page size, margins, page numbers, diagonal watermark, and AES/RC4 password lock.
 */
async function exportImagesToPdf(images, options = {}, outPath) {
  const pdfDoc = await PDFDocument.create();
  pdfDoc.setTitle(options.title || 'Dayscanner Document');
  pdfDoc.setCreator('Dayscanner Desktop (Offline)');
  pdfDoc.setProducer('Dayscanner v6.1.0');

  const font = await pdfDoc.embedFont(StandardFonts.Helvetica);
  const preset = options.pageSize || 'a4';
  const addMargin = options.addMargin !== false;
  const addPageNumbers = Boolean(options.addPageNumbers);
  const watermarkText = (options.watermarkText || '').trim();
  const watermarkOpacity = typeof options.watermarkOpacity === 'number' ? Math.max(0.05, Math.min(0.85, options.watermarkOpacity)) : 0.22;
  const watermarkAngle = typeof options.watermarkAngle === 'number' ? options.watermarkAngle : -35;

  for (let i = 0; i < images.length; i++) {
    const item = images[i];
    let buf, hint;
    if (typeof item === 'string' && item.startsWith('data:')) {
      const parsed = dataUrlToBuffer(item);
      buf = parsed.buffer;
      hint = parsed.mime;
    } else if (typeof item === 'string' && fs.existsSync(item)) {
      buf = fs.readFileSync(item);
      hint = item;
    } else if (item && item.dataUrl) {
      const parsed = dataUrlToBuffer(item.dataUrl);
      buf = parsed.buffer;
      hint = parsed.mime;
    } else {
      continue;
    }

    const img = await embedImageBuffer(pdfDoc, buf, hint);
    const imgW = img.width;
    const imgH = img.height;

    let pageW, pageH;
    if (preset === 'fit' || !PAGE_SIZES[preset]) {
      // Fit image to reasonable PDF points (assume ~150dpi capped to A4 max width if huge)
      const scale = Math.min(1, 595.28 / Math.max(1, imgW));
      pageW = imgW * scale;
      pageH = imgH * scale;
    } else {
      const base = PAGE_SIZES[preset];
      // Auto-match orientation to image aspect ratio
      if (imgW > imgH * 1.08) {
        pageW = Math.max(base.width, base.height);
        pageH = Math.min(base.width, base.height);
      } else {
        pageW = Math.min(base.width, base.height);
        pageH = Math.max(base.width, base.height);
      }
    }

    const page = pdfDoc.addPage([pageW, pageH]);
    const margin = preset === 'fit' ? 0 : addMargin ? 24 : 0;
    const bottomReserve = addPageNumbers && preset !== 'fit' ? 18 : 0;

    const availW = Math.max(10, pageW - margin * 2);
    const availH = Math.max(10, pageH - margin * 2 - bottomReserve);
    const ratio = Math.min(availW / imgW, availH / imgH);
    const drawW = imgW * ratio;
    const drawH = imgH * ratio;
    const drawX = margin + (availW - drawW) / 2;
    const drawY = margin + bottomReserve + (availH - drawH) / 2;

    page.drawImage(img, { x: drawX, y: drawY, width: drawW, height: drawH });

    if (watermarkText) {
      const fontSize = Math.max(24, Math.min(68, pageW / Math.max(5, watermarkText.length * 0.7)));
      const textW = font.widthOfTextAtSize(watermarkText, fontSize);
      // Tile gently across diagonal center
      page.drawText(watermarkText, {
        x: (pageW - textW * Math.cos((watermarkAngle * Math.PI) / 180)) / 2,
        y: (pageH - textW * Math.sin((watermarkAngle * Math.PI) / 180)) / 2,
        size: fontSize,
        font,
        color: rgb(0.03, 0.42, 0.5),
        opacity: watermarkOpacity,
        rotate: degrees(watermarkAngle),
      });
    }

    if (addPageNumbers) {
      const label = `Page ${i + 1} of ${images.length}`;
      const size = 9;
      const textW = font.widthOfTextAtSize(label, size);
      page.drawText(label, {
        x: (pageW - textW) / 2,
        y: 10,
        size,
        font,
        color: rgb(0.32, 0.45, 0.5),
      });
    }
  }

  applyEncryption(pdfDoc, options.password);
  const bytes = await pdfDoc.save({ useObjectStreams: !options.password });
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, bytes);
  return { outPath, size: bytes.length, pageCount: pdfDoc.getPageCount() };
}

/**
 * Exports exact-millimeter sheets (Passport Studio / ID Card / Collage) to PDF.
 */
async function exportSheetsToPdf(sheetDataUrls, widthMm, heightMm, outPath, password = '') {
  const pdfDoc = await PDFDocument.create();
  pdfDoc.setCreator('Dayscanner Desktop (300 DPI Exact-mm Engine)');

  const wPt = widthMm * MM_TO_PT;
  const hPt = heightMm * MM_TO_PT;

  for (const dataUrl of sheetDataUrls) {
    const { buffer, mime } = dataUrlToBuffer(dataUrl);
    const img = await embedImageBuffer(pdfDoc, buffer, mime);
    const page = pdfDoc.addPage([wPt, hPt]);
    page.drawImage(img, { x: 0, y: 0, width: wPt, height: hPt });
  }

  applyEncryption(pdfDoc, password);
  const bytes = await pdfDoc.save({ useObjectStreams: !password });
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, bytes);
  return { outPath, size: bytes.length, pageCount: pdfDoc.getPageCount() };
}

async function getPdfInfo(pdfPath, password = '') {
  const raw = fs.readFileSync(pdfPath);
  const doc = await PDFDocument.load(raw, {
    ignoreEncryption: !password,
    password: password || undefined,
  });
  return {
    pageCount: doc.getPageCount(),
    isEncrypted: doc.isEncrypted,
    pages: doc.getPages().map((p, i) => ({
      index: i + 1,
      width: Math.round(p.getWidth()),
      height: Math.round(p.getHeight()),
    })),
  };
}

async function mergePdfs(pdfPaths, outPath, password = '') {
  const merged = await PDFDocument.create();
  merged.setCreator('Dayscanner Desktop');
  for (const p of pdfPaths) {
    const bytes = fs.readFileSync(p);
    const src = await PDFDocument.load(bytes, { ignoreEncryption: true });
    const copied = await merged.copyPages(src, src.getPageIndices());
    copied.forEach((pg) => merged.addPage(pg));
  }
  applyEncryption(merged, password);
  const out = await merged.save({ useObjectStreams: !password });
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, out);
  return { outPath, size: out.length, pageCount: merged.getPageCount() };
}

async function splitPdf(pdfPath, pageNumbers1Based, outPath, inputPassword = '', outputPassword = '') {
  const bytes = fs.readFileSync(pdfPath);
  const src = await PDFDocument.load(bytes, {
    ignoreEncryption: !inputPassword,
    password: inputPassword || undefined,
  });
  const total = src.getPageCount();
  const indices = [...new Set(pageNumbers1Based.map((n) => Number(n) - 1).filter((i) => i >= 0 && i < total))];
  if (indices.length === 0) throw new Error('No valid pages selected');

  const outDoc = await PDFDocument.create();
  const copied = await outDoc.copyPages(src, indices);
  copied.forEach((pg) => outDoc.addPage(pg));

  applyEncryption(outDoc, outputPassword);
  const out = await outDoc.save({ useObjectStreams: !outputPassword });
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, out);
  return { outPath, size: out.length, pageCount: indices.length };
}

async function splitPdfOddEven(pdfPath, outDir, baseName, reverseEven = true, inputPassword = '') {
  const bytes = fs.readFileSync(pdfPath);
  const src = await PDFDocument.load(bytes, {
    ignoreEncryption: !inputPassword,
    password: inputPassword || undefined,
  });
  const total = src.getPageCount();
  const oddIdx = [];
  const evenIdx = [];
  for (let i = 0; i < total; i++) {
    if ((i + 1) % 2 === 1) oddIdx.push(i);
    else evenIdx.push(i);
  }
  if (reverseEven) evenIdx.reverse();

  fs.mkdirSync(outDir, { recursive: true });
  const results = [];

  if (oddIdx.length > 0) {
    const oddDoc = await PDFDocument.create();
    (await oddDoc.copyPages(src, oddIdx)).forEach((p) => oddDoc.addPage(p));
    const oddBytes = await oddDoc.save();
    const oddPath = path.join(outDir, `${baseName}_ODD.pdf`);
    fs.writeFileSync(oddPath, oddBytes);
    results.push({ label: 'ODD', path: oddPath, pageCount: oddIdx.length, size: oddBytes.length });
  }

  if (evenIdx.length > 0) {
    const evenDoc = await PDFDocument.create();
    (await evenDoc.copyPages(src, evenIdx)).forEach((p) => evenDoc.addPage(p));
    const evenBytes = await evenDoc.save();
    const suffix = reverseEven ? 'EVEN_REVERSED' : 'EVEN';
    const evenPath = path.join(outDir, `${baseName}_${suffix}.pdf`);
    fs.writeFileSync(evenPath, evenBytes);
    results.push({ label: suffix, path: evenPath, pageCount: evenIdx.length, size: evenBytes.length });
  }

  return { totalPages: total, files: results };
}

async function lockPdf(pdfPath, password, outPath) {
  if (!password || !String(password).trim()) {
    throw new Error('Please enter a password to protect this PDF.');
  }
  const bytes = fs.readFileSync(pdfPath);
  const src = await PDFDocument.load(bytes, { ignoreEncryption: true });
  applyEncryption(src, String(password));
  const out = await src.save({ useObjectStreams: false });
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, out);
  return { outPath, size: out.length, pageCount: src.getPageCount() };
}

module.exports = {
  PAGE_SIZES,
  MM_TO_PT,
  exportImagesToPdf,
  exportSheetsToPdf,
  getPdfInfo,
  mergePdfs,
  splitPdf,
  splitPdfOddEven,
  lockPdf,
};
