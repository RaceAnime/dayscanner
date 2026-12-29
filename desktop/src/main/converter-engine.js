const fs = require('fs');
const path = require('path');
const mammoth = require('mammoth');
const XLSX = require('xlsx');
const JSZip = require('jszip');

function escapeHtml(s) {
  return String(s || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function wrapStyledHtml(title, bodyHtml) {
  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<title>${escapeHtml(title)}</title>
<style>
  @page { size: A4; margin: 18mm; }
  body {
    font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
    color: #083344;
    line-height: 1.55;
    font-size: 11.5pt;
    margin: 0;
    padding: 20px;
  }
  h1, h2, h3 { color: #006c7d; margin-top: 1.1em; }
  table { border-collapse: collapse; width: 100%; margin: 14px 0; font-size: 9.5pt; }
  th, td { border: 1px solid #cbd5e1; padding: 6px 8px; text-align: left; }
  th { background: #e0f4f7; color: #083344; font-weight: 600; }
  tr:nth-child(even) td { background: #f8fcfd; }
  pre, code { background: #eef6f8; border-radius: 6px; padding: 2px 6px; font-family: Consolas, monospace; font-size: 9.5pt; }
  pre { padding: 12px; overflow-x: auto; white-space: pre-wrap; }
  img { max-width: 100%; height: auto; }
  blockquote { border-left: 4px solid #00899d; margin: 12px 0; padding: 6px 14px; background: #f1fafc; color: #335562; }
</style>
</head>
<body>${bodyHtml}</body>
</html>`;
}

function simpleMarkdownToHtml(md) {
  const lines = String(md || '').replace(/\r\n/g, '\n').split('\n');
  let out = [];
  let inCode = false;
  let codeBuf = [];
  let inList = false;

  const inline = (t) =>
    escapeHtml(t)
      .replace(/`([^`]+)`/g, '<code>$1</code>')
      .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
      .replace(/\*([^*]+)\*/g, '<em>$1</em>');

  for (const line of lines) {
    if (line.trim().startsWith('```')) {
      if (inCode) {
        out.push(`<pre><code>${escapeHtml(codeBuf.join('\n'))}</code></pre>`);
        codeBuf = [];
        inCode = false;
      } else {
        if (inList) { out.push('</ul>'); inList = false; }
        inCode = true;
      }
      continue;
    }
    if (inCode) { codeBuf.push(line); continue; }
    if (/^###\s+/.test(line)) { if (inList) { out.push('</ul>'); inList = false; } out.push(`<h3>${inline(line.replace(/^###\s+/, ''))}</h3>`); }
    else if (/^##\s+/.test(line)) { if (inList) { out.push('</ul>'); inList = false; } out.push(`<h2>${inline(line.replace(/^##\s+/, ''))}</h2>`); }
    else if (/^#\s+/.test(line)) { if (inList) { out.push('</ul>'); inList = false; } out.push(`<h1>${inline(line.replace(/^#\s+/, ''))}</h1>`); }
    else if (/^>\s+/.test(line)) { if (inList) { out.push('</ul>'); inList = false; } out.push(`<blockquote>${inline(line.replace(/^>\s+/, ''))}</blockquote>`); }
    else if (/^[-*]\s+/.test(line)) { if (!inList) { out.push('<ul>'); inList = true; } out.push(`<li>${inline(line.replace(/^[-*]\s+/, ''))}</li>`); }
    else if (/^---+$/.test(line.trim())) { if (inList) { out.push('</ul>'); inList = false; } out.push('<hr/>'); }
    else if (line.trim() === '') { if (inList) { out.push('</ul>'); inList = false; } }
    else { if (inList) { out.push('</ul>'); inList = false; } out.push(`<p>${inline(line)}</p>`); }
  }
  if (inList) out.push('</ul>');
  if (inCode) out.push(`<pre><code>${escapeHtml(codeBuf.join('\n'))}</code></pre>`);
  return out.join('\n');
}

function getAvailableTargets(ext) {
  const e = (ext || '').toLowerCase().replace(/^\./, '');
  if (['jpg', 'jpeg', 'png', 'webp', 'bmp', 'gif'].includes(e)) {
    return ['pdf', 'png', 'jpg', 'webp'];
  }
  if (e === 'svg') return ['pdf', 'png', 'jpg', 'html'];
  if (['docx', 'doc'].includes(e)) return ['pdf', 'html', 'txt', 'md'];
  if (['xlsx', 'xls', 'csv', 'tsv'].includes(e)) return ['pdf', 'html', 'csv', 'json', 'xlsx'];
  if (['md', 'markdown'].includes(e)) return ['pdf', 'html', 'txt'];
  if (['html', 'htm'].includes(e)) return ['pdf', 'txt'];
  if (['txt', 'log'].includes(e)) return ['pdf', 'html', 'md'];
  if (e === 'json') return ['pdf', 'html', 'csv', 'txt'];
  if (e === 'xml') return ['pdf', 'html', 'txt'];
  if (e === 'pdf') return ['txt-info'];
  if (e === 'epub') return ['html', 'txt'];
  return ['pdf', 'txt'];
}

async function inspectSourceFile(filePath) {
  const stat = fs.statSync(filePath);
  const ext = path.extname(filePath).toLowerCase().replace(/^\./, '');
  return {
    path: filePath,
    name: path.basename(filePath),
    ext,
    size: stat.size,
    targets: getAvailableTargets(ext),
  };
}

/**
 * Converts document/text/data files (DOCX, XLSX, CSV, MD, HTML, TXT, JSON, XML, EPUB)
 * offline into HTML/TXT/CSV/JSON/XLSX or returns HTML for vector printToPDF.
 */
async function convertDocumentFile(filePath, targetExt) {
  const ext = path.extname(filePath).toLowerCase().replace(/^\./, '');
  const baseName = path.basename(filePath, path.extname(filePath));
  const target = targetExt.toLowerCase().replace(/^\./, '');

  if (ext === 'docx') {
    const htmlRes = await mammoth.convertToHtml({ path: filePath });
    const textRes = await mammoth.extractRawText({ path: filePath });
    if (target === 'txt' || target === 'md') {
      return { content: textRes.value, mime: 'text/plain', ext: target };
    }
    const html = wrapStyledHtml(baseName, htmlRes.value);
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (['xlsx', 'xls', 'csv', 'tsv'].includes(ext)) {
    const wb = XLSX.readFile(filePath);
    if (target === 'csv') {
      const sheet = wb.Sheets[wb.SheetNames[0]];
      return { content: XLSX.utils.sheet_to_csv(sheet), mime: 'text/csv', ext: 'csv' };
    }
    if (target === 'json') {
      const out = {};
      for (const name of wb.SheetNames) {
        out[name] = XLSX.utils.sheet_to_json(wb.Sheets[name], { defval: '' });
      }
      const data = wb.SheetNames.length === 1 ? out[wb.SheetNames[0]] : out;
      return { content: JSON.stringify(data, null, 2), mime: 'application/json', ext: 'json' };
    }
    if (target === 'xlsx') {
      const buf = XLSX.write(wb, { type: 'buffer', bookType: 'xlsx' });
      return { buffer: buf, ext: 'xlsx' };
    }
    const parts = wb.SheetNames.map((name) => {
      const tableHtml = XLSX.utils.sheet_to_html(wb.Sheets[name], { editable: false });
      return `<h2>${escapeHtml(name)}</h2>${tableHtml}`;
    });
    const html = wrapStyledHtml(baseName, parts.join('\n'));
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (['md', 'markdown'].includes(ext)) {
    const raw = fs.readFileSync(filePath, 'utf8');
    if (target === 'txt') return { content: raw, mime: 'text/plain', ext: 'txt' };
    const html = wrapStyledHtml(baseName, simpleMarkdownToHtml(raw));
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (['html', 'htm'].includes(ext)) {
    const raw = fs.readFileSync(filePath, 'utf8');
    if (target === 'txt') {
      const stripped = raw.replace(/<script[\s\S]*?<\/script>/gi, '').replace(/<style[\s\S]*?<\/style>/gi, '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
      return { content: stripped, mime: 'text/plain', ext: 'txt' };
    }
    return { content: raw, html: raw, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (ext === 'json') {
    const raw = fs.readFileSync(filePath, 'utf8');
    if (target === 'txt') return { content: raw, mime: 'text/plain', ext: 'txt' };
    if (target === 'csv') {
      const parsed = JSON.parse(raw);
      const arr = Array.isArray(parsed) ? parsed : [parsed];
      const ws = XLSX.utils.json_to_sheet(arr);
      return { content: XLSX.utils.sheet_to_csv(ws), mime: 'text/csv', ext: 'csv' };
    }
    let pretty = raw;
    try { pretty = JSON.stringify(JSON.parse(raw), null, 2); } catch {}
    const html = wrapStyledHtml(baseName, `<h1>${escapeHtml(baseName)}</h1><pre><code>${escapeHtml(pretty)}</code></pre>`);
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (ext === 'svg') {
    const raw = fs.readFileSync(filePath, 'utf8');
    if (target === 'html') {
      const html = wrapStyledHtml(baseName, raw);
      return { content: html, html, mime: 'text/html', ext: 'html' };
    }
    const html = wrapStyledHtml(baseName, `<div style="display:flex;justify-content:center;align-items:center;">${raw}</div>`);
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  if (ext === 'epub') {
    const book = await parseEpubFile(filePath);
    if (target === 'txt') {
      const txt = book.chapters
        .map((c) => `# ${c.title}\n\n${c.html.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim()}`)
        .join('\n\n---\n\n');
      return { content: txt, mime: 'text/plain', ext: 'txt' };
    }
    const body = book.chapters.map((c) => `<section><h1>${escapeHtml(c.title)}</h1>${c.html}</section>`).join('\n<hr/>\n');
    const html = wrapStyledHtml(book.title || baseName, body);
    return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
  }

  // Fallback text / xml / log
  const raw = fs.readFileSync(filePath, 'utf8');
  if (target === 'txt' || target === 'md') {
    return { content: raw, mime: 'text/plain', ext: target };
  }
  const html = wrapStyledHtml(baseName, `<h1>${escapeHtml(baseName)}</h1><pre>${escapeHtml(raw)}</pre>`);
  return { content: html, html, mime: 'text/html', ext: 'html', renderPdf: target === 'pdf' };
}

/**
 * Pure-JS offline EPUB parser using JSZip.
 * Extracts metadata, cover image data URL, TOC, and sanitized chapter HTML.
 */
async function parseEpubFile(filePath) {
  const raw = fs.readFileSync(filePath);
  const zip = await JSZip.loadAsync(raw);

  const containerEntry = zip.file('META-INF/container.xml');
  if (!containerEntry) throw new Error('Invalid EPUB: missing META-INF/container.xml');
  const containerXml = await containerEntry.async('string');
  const rootMatch = /full-path="([^"]+)"/i.exec(containerXml);
  if (!rootMatch) throw new Error('Invalid EPUB: missing rootfile path');
  const opfPath = rootMatch[1];
  const opfDir = path.posix.dirname(opfPath);
  const resolveHref = (href) => {
    const clean = decodeURIComponent(href.split('#')[0]);
    if (!opfDir || opfDir === '.') return clean.replace(/^\//, '');
    return path.posix.normalize(`${opfDir}/${clean}`).replace(/^\//, '');
  };

  const opfEntry = zip.file(opfPath);
  if (!opfEntry) throw new Error(`Invalid EPUB: missing OPF at ${opfPath}`);
  const opfXml = await opfEntry.async('string');

  const getTag = (tag) => {
    const re = new RegExp(`<(?:dc:)?${tag}[^>]*>([\\s\\S]*?)<\\/(?:dc:)?${tag}>`, 'i');
    const m = re.exec(opfXml);
    return m ? m[1].replace(/<[^>]+>/g, '').trim() : '';
  };

  const title = getTag('title') || path.basename(filePath, path.extname(filePath));
  const author = getTag('creator') || 'Unknown Author';

  // Manifest map: id -> { href, mediaType }
  const manifest = {};
  const itemRe = /<item\s+([^>]+?)\/?\s*>/gi;
  let m;
  while ((m = itemRe.exec(opfXml)) !== null) {
    const attrs = m[1];
    const id = /id="([^"]+)"/i.exec(attrs)?.[1];
    const href = /href="([^"]+)"/i.exec(attrs)?.[1];
    const mediaType = /media-type="([^"]+)"/i.exec(attrs)?.[1] || '';
    const properties = /properties="([^"]+)"/i.exec(attrs)?.[1] || '';
    if (id && href) {
      manifest[id] = { href, mediaType, properties };
    }
  }

  // Spine order
  const spineIds = [];
  const spineRe = /<itemref\s+[^>]*idref="([^"]+)"[^>]*\/?>/gi;
  while ((m = spineRe.exec(opfXml)) !== null) {
    spineIds.push(m[1]);
  }

  // Cover image
  let coverDataUrl = null;
  let coverId = /name="cover"\s+content="([^"]+)"/i.exec(opfXml)?.[1];
  if (!coverId) {
    coverId = Object.keys(manifest).find((k) => manifest[k].properties.includes('cover-image'));
  }
  if (coverId && manifest[coverId]) {
    const coverEntry = zip.file(resolveHref(manifest[coverId].href));
    if (coverEntry) {
      const b64 = await coverEntry.async('base64');
      coverDataUrl = `data:${manifest[coverId].mediaType || 'image/jpeg'};base64,${b64}`;
    }
  }

  // Extract chapters
  const chapters = [];
  for (let i = 0; i < spineIds.length; i++) {
    const item = manifest[spineIds[i]];
    if (!item) continue;
    const fullHref = resolveHref(item.href);
    const entry = zip.file(fullHref);
    if (!entry) continue;
    let html = await entry.async('string');

    // Extract title
    const hMatch = /<h[1-3][^>]*>([\s\S]*?)<\/h[1-3]>/i.exec(html);
    const tMatch = /<title[^>]*>([\s\S]*?)<\/title>/i.exec(html);
    const chTitle = (hMatch?.[1] || tMatch?.[1] || `Chapter ${i + 1}`).replace(/<[^>]+>/g, '').trim() || `Chapter ${i + 1}`;

    // Keep body innerHTML and inline local images
    const bodyMatch = /<body[^>]*>([\s\S]*?)<\/body>/i.exec(html);
    let body = bodyMatch ? bodyMatch[1] : html;
    body = body.replace(/<script[\s\S]*?<\/script>/gi, '');

    // Strip external links/styles for offline safety; inline chapter images
    const chapterDir = path.posix.dirname(fullHref);
    const imgRegex = /<img([^>]*?)src="([^"]+)"([^>]*?)>/gi;
    const replacements = [];
    let im;
    while ((im = imgRegex.exec(body)) !== null) {
      const src = im[2];
      if (!src.startsWith('data:') && !src.startsWith('http')) {
        const imgZipPath = path.posix.normalize(`${chapterDir}/${decodeURIComponent(src)}`).replace(/^\//, '');
        const imgEntry = zip.file(imgZipPath);
        if (imgEntry) {
          const ext = path.extname(imgZipPath).toLowerCase();
          const mime = ext === '.png' ? 'image/png' : ext === '.svg' ? 'image/svg+xml' : 'image/jpeg';
          const b64 = await imgEntry.async('base64');
          replacements.push({ from: im[0], to: `<img${im[1]}src="data:${mime};base64,${b64}"${im[3]}>` });
        }
      }
    }
    for (const r of replacements) body = body.replace(r.from, r.to);

    chapters.push({ index: i, title: chTitle, html: body });
  }

  return { title, author, coverDataUrl, chapterCount: chapters.length, chapters };
}

module.exports = {
  inspectSourceFile,
  convertDocumentFile,
  parseEpubFile,
  wrapStyledHtml,
  getAvailableTargets,
};
