/**
 * Dayscanner Desktop Image, Homography, Background Removal, Passport & Collage Engine.
 * 100% pure Canvas 2D / ImageData — zero network calls, zero native deps.
 */
window.ImageEngine = (() => {
  const FILTERS = [
    { id: 'original', label: 'Original' },
    { id: 'lighten', label: 'Lighten' },
    { id: 'magic', label: 'Magic' },
    { id: 'no_shadow', label: 'No Shadow' },
    { id: 'vibrant', label: 'Vibrant' },
    { id: 'bw', label: 'B&W' },
    { id: 'gray', label: 'Gray' },
    { id: 'whiteboard', label: 'Clear' },
    { id: 'invert', label: 'Invert' },
  ];

  const PASSPORT_PAPERS = {
    a4: { id: 'a4', label: 'A4 (210×297 mm)', wMm: 210, hMm: 297 },
    '4x6': { id: '4x6', label: '4×6 in (101.6×152.4 mm)', wMm: 101.6, hMm: 152.4 },
    letter: { id: 'letter', label: 'Letter (215.9×279.4 mm)', wMm: 215.9, hMm: 279.4 },
    legal: { id: 'legal', label: 'Legal (215.9×355.6 mm)', wMm: 215.9, hMm: 355.6 },
  };

  const PASSPORT_PRESETS = [
    { id: 'in_pp', label: 'India (35×45)', wMm: 35, hMm: 45 },
    { id: 'us_visa', label: 'US / Visa (51×51)', wMm: 50.8, hMm: 50.8 },
    { id: 'pan', label: 'PAN (25×35)', wMm: 25, hMm: 35 },
    { id: 'stamp', label: 'Stamp (20×25)', wMm: 20, hMm: 25 },
    { id: 'cn_pp', label: 'China (33×48)', wMm: 33, hMm: 48 },
    { id: 'custom', label: 'Custom', wMm: 35, hMm: 45 },
  ];

  const COLLAGE_TEMPLATES = [
    { id: 'id_card', label: 'ID Card', cols: 1, rows: 2, isId: true },
    { id: '2x1', label: '2×1', cols: 1, rows: 2 },
    { id: '1x2', label: '1×2', cols: 2, rows: 1 },
    { id: '3x1', label: '3×1', cols: 1, rows: 3 },
    { id: '2x2', label: '2×2', cols: 2, rows: 2 },
    { id: '2x3', label: '2×3', cols: 2, rows: 3 },
    { id: '3x2', label: '3×2', cols: 3, rows: 2 },
    { id: '3x3', label: '3×3', cols: 3, rows: 3 },
    { id: '8x1', label: '8×1', cols: 2, rows: 4 },
    { id: 'free', label: 'Freeform', cols: 2, rows: 2, isFree: true },
  ];

  function loadImage(src) {
    return new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = (e) => reject(new Error('Failed to load image'));
      img.src = src;
    });
  }

  function clamp(v, lo = 0, hi = 255) {
    return v < lo ? lo : v > hi ? hi : v;
  }

  function imageToCanvas(img, maxDim = 2600, rotationDeg = 0) {
    let w = img.naturalWidth || img.width;
    let h = img.naturalHeight || img.height;
    const scale = Math.min(1, maxDim / Math.max(1, Math.max(w, h)));
    w = Math.max(1, Math.round(w * scale));
    h = Math.max(1, Math.round(h * scale));
    const rot = ((rotationDeg % 360) + 360) % 360;
    const swap = rot === 90 || rot === 270;
    const canvas = document.createElement('canvas');
    canvas.width = swap ? h : w;
    canvas.height = swap ? w : h;
    const ctx = canvas.getContext('2d');
    ctx.translate(canvas.width / 2, canvas.height / 2);
    ctx.rotate((rot * Math.PI) / 180);
    ctx.drawImage(img, -w / 2, -h / 2, w, h);
    return canvas;
  }

  // Laplacian-variance blur score estimator (matches Dayscanner Android thresholds)
  function computeBlurScore(canvas) {
    const maxSide = 280;
    const scale = Math.min(1, maxSide / Math.max(1, Math.max(canvas.width, canvas.height)));
    const w = Math.max(8, Math.round(canvas.width * scale));
    const h = Math.max(8, Math.round(canvas.height * scale));
    const c = document.createElement('canvas');
    c.width = w; c.height = h;
    const ctx = c.getContext('2d');
    ctx.drawImage(canvas, 0, 0, w, h);
    const data = ctx.getImageData(0, 0, w, h).data;
    const gray = new Float32Array(w * h);
    for (let i = 0; i < w * h; i++) {
      const o = i * 4;
      gray[i] = 0.299 * data[o] + 0.587 * data[o + 1] + 0.114 * data[o + 2];
    }
    let sum = 0, sumSq = 0, count = 0;
    for (let y = 1; y < h - 1; y++) {
      for (let x = 1; x < w - 1; x++) {
        const i = y * w + x;
        const lap = -4 * gray[i] + gray[i - 1] + gray[i + 1] + gray[i - w] + gray[i + w];
        sum += lap;
        sumSq += lap * lap;
        count++;
      }
    }
    const mean = sum / Math.max(1, count);
    const variance = sumSq / Math.max(1, count) - mean * mean;
    // Scale to match Dayscanner's 0..100+ intuitive range
    const score = Math.round(Math.min(100, Math.max(0, variance / 18)));
    const label = score < 14 ? 'Blurry' : score < 32 ? 'Soft' : 'Sharp';
    return { score, label };
  }

  function applyBackgroundIlluminationFlatten(data, w, h, strength = 0.85, boostWhite = 1.04) {
    // Coarse block-mean background estimation to remove shadows cleanly & fast
    const block = Math.max(16, Math.round(Math.min(w, h) / 14));
    const bw = Math.ceil(w / block);
    const bh = Math.ceil(h / block);
    const bgR = new Float32Array(bw * bh);
    const bgG = new Float32Array(bw * bh);
    const bgB = new Float32Array(bw * bh);

    for (let by = 0; by < bh; by++) {
      for (let bx = 0; bx < bw; bx++) {
        let topR = 0, topG = 0, topB = 0;
        const vals = [];
        const x0 = bx * block;
        const y0 = by * block;
        const x1 = Math.min(w, x0 + block);
        const y1 = Math.min(h, y0 + block);
        const step = Math.max(1, Math.floor(block / 6));
        for (let y = y0; y < y1; y += step) {
          for (let x = x0; x < x1; x += step) {
            const o = (y * w + x) * 4;
            const lum = 0.299 * data[o] + 0.587 * data[o + 1] + 0.114 * data[o + 2];
            vals.push({ lum, r: data[o], g: data[o + 1], b: data[o + 2] });
          }
        }
        vals.sort((a, b) => b.lum - a.lum);
        const take = Math.max(1, Math.floor(vals.length * 0.25));
        for (let k = 0; k < take; k++) {
          topR += vals[k].r;
          topG += vals[k].g;
          topB += vals[k].b;
        }
        const bi = by * bw + bx;
        bgR[bi] = Math.max(90, topR / take);
        bgG[bi] = Math.max(90, topG / take);
        bgB[bi] = Math.max(90, topB / take);
      }
    }

    for (let y = 0; y < h; y++) {
      const fy = Math.min(bh - 1, Math.max(0, y / block - 0.5));
      const y0 = Math.floor(fy);
      const y1 = Math.min(bh - 1, y0 + 1);
      const ty = fy - y0;
      for (let x = 0; x < w; x++) {
        const fx = Math.min(bw - 1, Math.max(0, x / block - 0.5));
        const x0 = Math.floor(fx);
        const x1 = Math.min(bw - 1, x0 + 1);
        const tx = fx - x0;

        const i00 = y0 * bw + x0, i10 = y0 * bw + x1, i01 = y1 * bw + x0, i11 = y1 * bw + x1;
        const br = (bgR[i00] * (1 - tx) + bgR[i10] * tx) * (1 - ty) + (bgR[i01] * (1 - tx) + bgR[i11] * tx) * ty;
        const bg = (bgG[i00] * (1 - tx) + bgG[i10] * tx) * (1 - ty) + (bgG[i01] * (1 - tx) + bgG[i11] * tx) * ty;
        const bb = (bgB[i00] * (1 - tx) + bgB[i10] * tx) * (1 - ty) + (bgB[i01] * (1 - tx) + bgB[i11] * tx) * ty;

        const o = (y * w + x) * 4;
        const nr = clamp((data[o] / br) * 255 * boostWhite);
        const ng = clamp((data[o + 1] / bg) * 255 * boostWhite);
        const nb = clamp((data[o + 2] / bb) * 255 * boostWhite);
        data[o] = clamp(data[o] * (1 - strength) + nr * strength);
        data[o + 1] = clamp(data[o + 1] * (1 - strength) + ng * strength);
        data[o + 2] = clamp(data[o + 2] * (1 - strength) + nb * strength);
      }
    }
  }

  function applyColorAdjust(data, contrast = 1, saturation = 1, brightness = 0) {
    for (let i = 0; i < data.length; i += 4) {
      let r = data[i], g = data[i + 1], b = data[i + 2];
      // Contrast + brightness
      r = (r - 128) * contrast + 128 + brightness;
      g = (g - 128) * contrast + 128 + brightness;
      b = (b - 128) * contrast + 128 + brightness;
      if (saturation !== 1) {
        const lum = 0.299 * r + 0.587 * g + 0.114 * b;
        r = lum + (r - lum) * saturation;
        g = lum + (g - lum) * saturation;
        b = lum + (b - lum) * saturation;
      }
      data[i] = clamp(r);
      data[i + 1] = clamp(g);
      data[i + 2] = clamp(b);
    }
  }

  function applyUnsharpMask(ctx, w, h, strength = 0.5) {
    const src = ctx.getImageData(0, 0, w, h);
    const d = src.data;
    const copy = new Uint8ClampedArray(d);
    const amt = strength * 1.45;
    for (let y = 1; y < h - 1; y++) {
      for (let x = 1; x < w - 1; x++) {
        const o = (y * w + x) * 4;
        for (let c = 0; c < 3; c++) {
          const center = copy[o + c];
          const avg =
            (copy[o + c - 4] +
              copy[o + c + 4] +
              copy[o + c - w * 4] +
              copy[o + c + w * 4]) * 0.25;
          d[o + c] = clamp(center + (center - avg) * amt);
        }
      }
    }
    ctx.putImageData(src, 0, 0);
  }

  function applyFilterAndAdjust(srcImg, opts = {}) {
    const {
      filter = 'original',
      rotation = 0,
      brightness = 0,
      contrast = 1,
      sharpness = 0,
      maxDim = 2200,
    } = opts;

    const canvas = imageToCanvas(srcImg, maxDim, rotation);
    const ctx = canvas.getContext('2d', { willReadFrequently: true });
    const w = canvas.width;
    const h = canvas.height;
    const imgData = ctx.getImageData(0, 0, w, h);
    const d = imgData.data;

    switch (filter) {
      case 'lighten':
        applyColorAdjust(d, 1.12, 1.06, 28);
        break;
      case 'magic':
        applyBackgroundIlluminationFlatten(d, w, h, 0.82, 1.03);
        applyColorAdjust(d, 1.24, 1.18, 6);
        break;
      case 'no_shadow':
        applyBackgroundIlluminationFlatten(d, w, h, 0.94, 1.02);
        applyColorAdjust(d, 1.08, 1.04, 4);
        break;
      case 'vibrant':
        applyColorAdjust(d, 1.28, 1.28, 16);
        break;
      case 'gray':
        applyColorAdjust(d, 1.22, 0, 12);
        break;
      case 'bw': {
        applyBackgroundIlluminationFlatten(d, w, h, 0.92, 1.04);
        for (let i = 0; i < d.length; i += 4) {
          const lum = 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2];
          const v = lum < 168 ? 12 : 255;
          d[i] = d[i + 1] = d[i + 2] = v;
        }
        break;
      }
      case 'whiteboard': {
        applyBackgroundIlluminationFlatten(d, w, h, 0.95, 1.08);
        applyColorAdjust(d, 1.48, 1.15, 22);
        break;
      }
      case 'invert':
        for (let i = 0; i < d.length; i += 4) {
          d[i] = 255 - d[i];
          d[i + 1] = 255 - d[i + 1];
          d[i + 2] = 255 - d[i + 2];
        }
        break;
      default:
        break;
    }

    if (brightness !== 0 || Math.abs(contrast - 1) > 0.01) {
      applyColorAdjust(d, contrast, 1, brightness);
    }

    ctx.putImageData(imgData, 0, 0);

    if (sharpness > 0.02) {
      applyUnsharpMask(ctx, w, h, sharpness);
    }
    return canvas;
  }

  /**
   * Solves 8x8 linear system Ax = b via Gaussian elimination with partial pivoting
   * to compute the exact inverse projective homography matrix for 4-point crop.
   */
  function solveHomography(dst, src) {
    // Maps dst(u,v) -> src(x,y)
    const A = [];
    const b = [];
    for (let i = 0; i < 4; i++) {
      const u = dst[i].x, v = dst[i].y;
      const x = src[i].x, y = src[i].y;
      A.push([u, v, 1, 0, 0, 0, -u * x, -v * x]);
      b.push(x);
      A.push([0, 0, 0, u, v, 1, -u * y, -v * y]);
      b.push(y);
    }
    const n = 8;
    for (let i = 0; i < n; i++) {
      let maxRow = i;
      for (let r = i + 1; r < n; r++) {
        if (Math.abs(A[r][i]) > Math.abs(A[maxRow][i])) maxRow = r;
      }
      [A[i], A[maxRow]] = [A[maxRow], A[i]];
      [b[i], b[maxRow]] = [b[maxRow], b[i]];
      const pivot = A[i][i] || 1e-12;
      for (let c = i; c < n; c++) A[i][c] /= pivot;
      b[i] /= pivot;
      for (let r = 0; r < n; r++) {
        if (r === i) continue;
        const factor = A[r][i];
        for (let c = i; c < n; c++) A[r][c] -= factor * A[i][c];
        b[r] -= factor * b[i];
      }
    }
    return b; // [h0..h7], h8 = 1
  }

  /**
   * Warps a quad defined in normalized (0..1) image coords [TL, TR, BR, BL]
   * into a crisp upright rectangular canvas with bilinear sampling.
   */
  function warpPerspective(srcCanvas, normCorners) {
    const sw = srcCanvas.width;
    const sh = srcCanvas.height;
    const pts = normCorners.map((p) => ({ x: p.x * sw, y: p.y * sh }));
    const dist = (a, b) => Math.hypot(a.x - b.x, a.y - b.y);
    const outW = Math.max(40, Math.round(Math.max(dist(pts[0], pts[1]), dist(pts[3], pts[2]))));
    const outH = Math.max(40, Math.round(Math.max(dist(pts[0], pts[3]), dist(pts[1], pts[2]))));

    const dstCorners = [
      { x: 0, y: 0 },
      { x: outW - 1, y: 0 },
      { x: outW - 1, y: outH - 1 },
      { x: 0, y: outH - 1 },
    ];
    const H = solveHomography(dstCorners, pts);

    const srcData = srcCanvas.getContext('2d').getImageData(0, 0, sw, sh).data;
    const outCanvas = document.createElement('canvas');
    outCanvas.width = outW;
    outCanvas.height = outH;
    const outCtx = outCanvas.getContext('2d');
    const outImg = outCtx.createImageData(outW, outH);
    const od = outImg.data;

    for (let v = 0; v < outH; v++) {
      for (let u = 0; u < outW; u++) {
        const denom = H[6] * u + H[7] * v + 1;
        const sx = (H[0] * u + H[1] * v + H[2]) / denom;
        const sy = (H[3] * u + H[4] * v + H[5]) / denom;
        const x0 = Math.floor(sx), y0 = Math.floor(sy);
        const oi = (v * outW + u) * 4;
        if (x0 >= 0 && y0 >= 0 && x0 < sw - 1 && y0 < sh - 1) {
          const dx = sx - x0, dy = sy - y0;
          const i00 = (y0 * sw + x0) * 4;
          const i10 = i00 + 4;
          const i01 = i00 + sw * 4;
          const i11 = i01 + 4;
          for (let c = 0; c < 3; c++) {
            const top = srcData[i00 + c] * (1 - dx) + srcData[i10 + c] * dx;
            const bot = srcData[i01 + c] * (1 - dx) + srcData[i11 + c] * dx;
            od[oi + c] = top * (1 - dy) + bot * dy;
          }
          od[oi + 3] = 255;
        } else {
          od[oi] = od[oi + 1] = od[oi + 2] = 255;
          od[oi + 3] = 255;
        }
      }
    }
    outCtx.putImageData(outImg, 0, 0);
    return outCanvas;
  }

  /**
   * Auto-trims uniform light/dark margins from a scanned card or photo.
   */
  function autoTrimCanvas(srcCanvas, tolerance = 24) {
    const w = srcCanvas.width, h = srcCanvas.height;
    const d = srcCanvas.getContext('2d').getImageData(0, 0, w, h).data;
    const bgR = d[0], bgG = d[1], bgB = d[2];
    const diff = (i) =>
      Math.abs(d[i] - bgR) + Math.abs(d[i + 1] - bgG) + Math.abs(d[i + 2] - bgB);
    let minX = w, minY = h, maxX = 0, maxY = 0;
    for (let y = 0; y < h; y++) {
      for (let x = 0; x < w; x++) {
        if (diff((y * w + x) * 4) > tolerance * 3) {
          if (x < minX) minX = x;
          if (x > maxX) maxX = x;
          if (y < minY) minY = y;
          if (y > maxY) maxY = y;
        }
      }
    }
    if (maxX <= minX || maxY <= minY) return srcCanvas;
    const pad = 4;
    minX = Math.max(0, minX - pad);
    minY = Math.max(0, minY - pad);
    maxX = Math.min(w - 1, maxX + pad);
    maxY = Math.min(h - 1, maxY + pad);
    const out = document.createElement('canvas');
    out.width = maxX - minX + 1;
    out.height = maxY - minY + 1;
    out.getContext('2d').drawImage(srcCanvas, minX, minY, out.width, out.height, 0, 0, out.width, out.height);
    return out;
  }

  /**
   * Removes white/light paper background from a handwritten signature photo
   * with smooth alpha feathering so the ink stamps cleanly onto PDFs & scans.
   */
  function removeSignatureBackground(srcImg, threshold = 195, tintColor = null) {
    const canvas = imageToCanvas(srcImg, 1600, 0);
    const ctx = canvas.getContext('2d');
    const imgData = ctx.getImageData(0, 0, canvas.width, canvas.height);
    const d = imgData.data;
    let tint = null;
    if (tintColor) {
      const m = /^#?([a-f\d]{2})([a-f\d]{2})([a-f\d]{2})$/i.exec(tintColor);
      if (m) tint = [parseInt(m[1], 16), parseInt(m[2], 16), parseInt(m[3], 16)];
    }
    for (let i = 0; i < d.length; i += 4) {
      const lum = 0.299 * d[i] + 0.587 * d[i + 1] + 0.114 * d[i + 2];
      if (lum >= threshold) {
        d[i + 3] = 0;
      } else if (lum >= threshold - 38) {
        const a = clamp(((threshold - lum) / 38) * 255);
        d[i + 3] = a;
        if (tint) { d[i] = tint[0]; d[i + 1] = tint[1]; d[i + 2] = tint[2]; }
      } else {
        d[i + 3] = 255;
        if (tint) { d[i] = tint[0]; d[i + 1] = tint[1]; d[i + 2] = tint[2]; }
      }
    }
    ctx.putImageData(imgData, 0, 0);
    return canvas;
  }

  /**
   * Offline edge-aware background removal for Passport Studio photos.
   * Flood-fills from all image borders using sampled border color distance,
   * then softens boundary alpha for clean compositing onto any solid backdrop.
   */
  function removePortraitBackground(srcImg, tolerance = 48) {
    const canvas = imageToCanvas(srcImg, 1400, 0);
    const ctx = canvas.getContext('2d');
    const w = canvas.width, h = canvas.height;
    const imgData = ctx.getImageData(0, 0, w, h);
    const d = imgData.data;

    // Sample average background color from top, left, and right border pixels
    let sr = 0, sg = 0, sb = 0, sc = 0;
    const addSample = (x, y) => {
      const o = (y * w + x) * 4;
      sr += d[o]; sg += d[o + 1]; sb += d[o + 2]; sc++;
    };
    const step = Math.max(1, Math.floor(Math.min(w, h) / 40));
    for (let x = 0; x < w; x += step) { addSample(x, 0); addSample(x, Math.min(h - 1, 2)); }
    for (let y = 0; y < Math.floor(h * 0.65); y += step) { addSample(0, y); addSample(w - 1, y); }
    const bgR = sr / sc, bgG = sg / sc, bgB = sb / sc;

    const visited = new Uint8Array(w * h);
    const mask = new Uint8Array(w * h); // 1 = background
    const queue = new Int32Array(w * h);
    let head = 0, tail = 0;

    const push = (idx) => {
      if (!visited[idx]) {
        visited[idx] = 1;
        queue[tail++] = idx;
      }
    };

    for (let x = 0; x < w; x++) { push(x); }
    for (let y = 0; y < h; y++) { push(y * w); push(y * w + w - 1); }

    const tolSq = tolerance * tolerance * 3;
    const softTolSq = (tolerance + 22) * (tolerance + 22) * 3;

    while (head < tail) {
      const idx = queue[head++];
      const o = idx * 4;
      const dr = d[o] - bgR, dg = d[o + 1] - bgG, db = d[o + 2] - bgB;
      const distSq = dr * dr + dg * dg + db * db;
      if (distSq <= tolSq) {
        mask[idx] = 255;
        const x = idx % w, y = (idx - x) / w;
        if (x > 0) push(idx - 1);
        if (x < w - 1) push(idx + 1);
        if (y > 0) push(idx - w);
        if (y < h - 1) push(idx + w);
      } else if (distSq <= softTolSq) {
        mask[idx] = Math.round(((softTolSq - distSq) / (softTolSq - tolSq)) * 180);
      }
    }

    for (let i = 0; i < w * h; i++) {
      if (mask[i] > 0) {
        d[i * 4 + 3] = Math.max(0, 255 - mask[i]);
      }
    }
    ctx.putImageData(imgData, 0, 0);
    return canvas;
  }

  function applyPassportPhotoAdjust(img, item) {
    const w = Math.max(100, Math.round(item.wMm * 11.811));
    const h = Math.max(100, Math.round(item.hMm * 11.811));
    const c = document.createElement('canvas');
    c.width = w;
    c.height = h;
    const ctx = c.getContext('2d');
    ctx.fillStyle = item.bgColor || '#FFFFFF';
    ctx.fillRect(0, 0, w, h);

    // Draw image with cover crop + zoom + pan + rotation + straighten
    const iw = img.naturalWidth || img.width;
    const ih = img.naturalHeight || img.height;
    const baseScale = Math.max(w / iw, h / ih);
    const scale = baseScale * (item.zoom || 1);

    ctx.save();
    ctx.translate(w / 2 + (item.panX || 0) * w, h / 2 + (item.panY || 0) * h);
    ctx.rotate((((item.rotationDeg || 0) + (item.straightenDeg || 0)) * Math.PI) / 180);
    const bPct = 100 + (item.brightness || 0) * 0.7;
    const cPct = (item.contrast || 1) * 100;
    const sPct = (item.saturation || 1) * 100;
    ctx.filter = `brightness(${bPct}%) contrast(${cPct}%) saturate(${sPct}%)`;
    ctx.drawImage(img, (-iw * scale) / 2, (-ih * scale) / 2, iw * scale, ih * scale);
    ctx.restore();

    if (item.warmth && Math.abs(item.warmth) > 0.01) {
      ctx.fillStyle = item.warmth > 0
        ? `rgba(255, 165, 60, ${Math.min(0.22, item.warmth * 0.2)})`
        : `rgba(80, 175, 255, ${Math.min(0.22, -item.warmth * 0.2)})`;
      ctx.fillRect(0, 0, w, h);
    }
    if (item.sharpness && item.sharpness > 0.05) {
      applyUnsharpMask(ctx, w, h, item.sharpness * 0.7);
    }
    return c;
  }

  /**
   * Exact-millimeter 300 DPI Passport Photo Sheet Renderer.
   * Matches Dayscanner Android PassportSheetRenderer.kt.
   */
  async function renderPassportSheets(items, opts, dpi = 150) {
    const paper = PASSPORT_PAPERS[opts.paper] || PASSPORT_PAPERS.a4;
    const pxPerMm = dpi / 25.4;
    const sheetW = Math.round(paper.wMm * pxPerMm);
    const sheetH = Math.round(paper.hMm * pxPerMm);
    const margin = Number(opts.marginMm ?? 8);
    const gap = Number(opts.gapMm ?? 4);
    const rulerReserve = opts.calibrationRuler ? 11 : 0;

    // Expand copies
    const expanded = [];
    for (const item of items) {
      const count = Math.max(1, Math.min(80, Number(item.copies || 1)));
      for (let i = 0; i < count; i++) expanded.push(item);
    }
    if (expanded.length === 0) return { paper, pages: [], pageCount: 0 };

    // Load rendered photo canvases once per unique item
    const imgCache = new Map();
    for (const item of items) {
      const src = item.useCutout && item.cutoutDataUrl ? item.cutoutDataUrl : item.originalDataUrl;
      if (!src) continue;
      const img = await loadImage(src);
      imgCache.set(item.id, applyPassportPhotoAdjust(img, item));
    }

    // Flow layout onto exact mm pages
    const availW = Math.max(10, paper.wMm - margin * 2);
    const availH = Math.max(10, paper.hMm - margin * 2 - rulerReserve);
    const pages = [];
    let curPage = [];
    let x = 0, y = 0, rowH = 0;

    for (const item of expanded) {
      let wMm = Number(item.wMm || 35);
      let hMm = Number(item.hMm || 45);
      let rotated = false;
      if (opts.allowRotate && x + wMm > availW && x + hMm <= availW) {
        [wMm, hMm] = [hMm, wMm];
        rotated = true;
      }
      if (x > 0 && x + wMm > availW + 0.01) {
        x = 0;
        y += rowH + gap;
        rowH = 0;
      }
      if (y > 0 && y + hMm > availH + 0.01) {
        pages.push(curPage);
        curPage = [];
        x = 0; y = 0; rowH = 0;
      }
      curPage.push({ item, xMm: x, yMm: y, wMm, hMm, rotated });
      x += wMm + gap;
      rowH = Math.max(rowH, hMm);
    }
    if (curPage.length > 0) pages.push(curPage);

    const renderedPages = [];
    for (const placements of pages) {
      // Compute bounding box for H/V alignment
      let maxX = 0, maxY = 0;
      for (const p of placements) {
        maxX = Math.max(maxX, p.xMm + p.wMm);
        maxY = Math.max(maxY, p.yMm + p.hMm);
      }
      const offX =
        opts.alignH === 'left' ? margin :
        opts.alignH === 'right' ? paper.wMm - margin - maxX :
        (paper.wMm - maxX) / 2;
      const offY =
        opts.alignV === 'middle' ? margin + (availH - maxY) / 2 :
        opts.alignV === 'bottom' ? margin + availH - maxY :
        margin;

      const c = document.createElement('canvas');
      c.width = sheetW;
      c.height = sheetH;
      const ctx = c.getContext('2d');
      ctx.fillStyle = '#FFFFFF';
      ctx.fillRect(0, 0, sheetW, sheetH);

      if (opts.pageBorder) {
        ctx.strokeStyle = '#94a3b8';
        ctx.lineWidth = Math.max(1, 0.3 * pxPerMm);
        ctx.strokeRect(margin * pxPerMm * 0.5, margin * pxPerMm * 0.5, sheetW - margin * pxPerMm, sheetH - margin * pxPerMm);
      }

      for (const p of placements) {
        const px = (offX + p.xMm) * pxPerMm;
        const py = (offY + p.yMm) * pxPerMm;
        const pw = p.wMm * pxPerMm;
        const ph = p.hMm * pxPerMm;
        const photoCanvas = imgCache.get(p.item.id);
        if (photoCanvas) {
          ctx.save();
          if (p.rotated) {
            ctx.translate(px + pw / 2, py + ph / 2);
            ctx.rotate(Math.PI / 2);
            ctx.drawImage(photoCanvas, -ph / 2, -pw / 2, ph, pw);
          } else {
            ctx.drawImage(photoCanvas, px, py, pw, ph);
          }
          ctx.restore();
        }

        if (opts.photoBorder) {
          ctx.strokeStyle = opts.photoBorderColor || '#334155';
          ctx.lineWidth = Math.max(1, (opts.photoBorderMm || 0.25) * pxPerMm);
          ctx.strokeRect(px, py, pw, ph);
        }

        // Cut guides
        const guideColor = opts.cutGuideColor || '#475569';
        ctx.strokeStyle = guideColor;
        ctx.lineWidth = Math.max(1, 0.22 * pxPerMm);
        if (opts.cutGuide === 'crop_marks') {
          const tick = 2.4 * pxPerMm;
          const off = 0.9 * pxPerMm;
          ctx.beginPath();
          // TL
          ctx.moveTo(px - off - tick, py); ctx.lineTo(px - off, py);
          ctx.moveTo(px, py - off - tick); ctx.lineTo(px, py - off);
          // TR
          ctx.moveTo(px + pw + off, py); ctx.lineTo(px + pw + off + tick, py);
          ctx.moveTo(px + pw, py - off - tick); ctx.lineTo(px + pw, py - off);
          // BL
          ctx.moveTo(px - off - tick, py + ph); ctx.lineTo(px - off, py + ph);
          ctx.moveTo(px, py + ph + off); ctx.lineTo(px, py + ph + off + tick);
          // BR
          ctx.moveTo(px + pw + off, py + ph); ctx.lineTo(px + pw + off + tick, py + ph);
          ctx.moveTo(px + pw, py + ph + off); ctx.lineTo(px + pw, py + ph + off + tick);
          ctx.stroke();
        } else if (opts.cutGuide === 'lines') {
          ctx.save();
          ctx.setLineDash([3 * pxPerMm * 0.5, 2 * pxPerMm * 0.5]);
          ctx.strokeRect(px - 1, py - 1, pw + 2, ph + 2);
          ctx.restore();
        } else if (opts.cutGuide === 'outlines') {
          ctx.strokeRect(px, py, pw, ph);
        }
      }

      if (opts.calibrationRuler) {
        const rulerMm = Math.min(50, paper.wMm - margin * 2 - 4);
        const rx = (paper.wMm - rulerMm) / 2 * pxPerMm;
        const ry = (paper.hMm - margin - 3.5) * pxPerMm;
        ctx.strokeStyle = '#083344';
        ctx.fillStyle = '#083344';
        ctx.lineWidth = Math.max(1, 0.3 * pxPerMm);
        ctx.beginPath();
        ctx.moveTo(rx, ry);
        ctx.lineTo(rx + rulerMm * pxPerMm, ry);
        for (let mm = 0; mm <= rulerMm; mm += 5) {
          const tx = rx + mm * pxPerMm;
          const th = mm % 10 === 0 ? 2.8 * pxPerMm : 1.6 * pxPerMm;
          ctx.moveTo(tx, ry - th);
          ctx.lineTo(tx, ry);
        }
        ctx.stroke();
        ctx.font = `bold ${Math.round(2.4 * pxPerMm)}px Segoe UI, sans-serif`;
        ctx.textAlign = 'center';
        ctx.fillText(`Verification Ruler: ${Math.round(rulerMm)} mm (Print at 100% / Actual Size)`, sheetW / 2, ry - 3.6 * pxPerMm);
      }

      renderedPages.push(c.toDataURL('image/png'));
    }

    return { paper, pages: renderedPages, pageCount: renderedPages.length };
  }

  function computePassportFillCount(paperId, wMm, hMm, marginMm = 8, gapMm = 4, hasRuler = true) {
    const paper = PASSPORT_PAPERS[paperId] || PASSPORT_PAPERS.a4;
    const availW = Math.max(10, paper.wMm - marginMm * 2);
    const availH = Math.max(10, paper.hMm - marginMm * 2 - (hasRuler ? 11 : 0));
    const cols = Math.max(1, Math.floor((availW + gapMm) / (wMm + gapMm)));
    const rows = Math.max(1, Math.floor((availH + gapMm) / (hMm + gapMm)));
    return Math.max(1, cols * rows);
  }

  /**
   * Renders ID Card (ISO 85.6×53.98 mm Front + Back on A4) or Grid Collage sheets.
   */
  async function renderCollageSheet(templateId, tiles, dpi = 150) {
    const tpl = COLLAGE_TEMPLATES.find((t) => t.id === templateId) || COLLAGE_TEMPLATES[0];
    const pxPerMm = dpi / 25.4;
    const wMm = 210, hMm = 297; // A4
    const cw = Math.round(wMm * pxPerMm);
    const ch = Math.round(hMm * pxPerMm);
    const canvas = document.createElement('canvas');
    canvas.width = cw;
    canvas.height = ch;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, cw, ch);

    if (tpl.isId) {
      // Exact ISO/IEC 7810 ID-1 card dimensions: 85.60 × 53.98 mm (Aadhaar / PAN / DL / License)
      const idW = 85.6 * pxPerMm;
      const idH = 53.98 * pxPerMm;
      const cx = (cw - idW) / 2;
      const topY = 48 * pxPerMm;
      const gapY = 18 * pxPerMm;
      const labels = ['FRONT', 'BACK'];

      for (let i = 0; i < 2; i++) {
        const y = topY + i * (idH + gapY);
        const tile = tiles[i];
        ctx.save();
        // Rounded cut border
        ctx.strokeStyle = '#64748b';
        ctx.setLineDash([4, 4]);
        ctx.lineWidth = Math.max(1, 0.3 * pxPerMm);
        ctx.strokeRect(cx - 2, y - 2, idW + 4, idH + 4);
        ctx.setLineDash([]);
        if (tile && tile.dataUrl) {
          const img = await loadImage(tile.dataUrl);
          ctx.translate(cx + idW / 2, y + idH / 2);
          ctx.rotate(((tile.rotation || 0) * Math.PI) / 180);
          const swap = (tile.rotation || 0) % 180 !== 0;
          const dw = swap ? idH : idW;
          const dh = swap ? idW : idH;
          const ratio = Math.min(dw / img.width, dh / img.height);
          ctx.drawImage(img, (-img.width * ratio) / 2, (-img.height * ratio) / 2, img.width * ratio, img.height * ratio);
        } else {
          ctx.fillStyle = '#f1f5f9';
          ctx.fillRect(cx, y, idW, idH);
          ctx.fillStyle = '#94a3b8';
          ctx.font = `600 ${Math.round(4 * pxPerMm)}px Segoe UI, sans-serif`;
          ctx.textAlign = 'center';
          ctx.fillText(labels[i], cx + idW / 2, y + idH / 2 + 4);
        }
        ctx.restore();
      }
      ctx.fillStyle = '#64748b';
      ctx.font = `600 ${Math.round(2.5 * pxPerMm)}px Segoe UI, sans-serif`;
      ctx.textAlign = 'center';
      ctx.fillText('ISO ID-1 True Size (85.6 × 54 mm) — Print at 100% Actual Size', cw / 2, ch - 12 * pxPerMm);
      return canvas.toDataURL('image/png');
    }

    if (tpl.isFree) {
      const sorted = [...tiles].sort((a, b) => (a.zOrder || 0) - (b.zOrder || 0));
      for (const tile of sorted) {
        if (!tile.dataUrl) continue;
        const img = await loadImage(tile.dataUrl);
        const bw = tile.boxW * cw;
        const bh = tile.boxH * ch;
        const bx = tile.centerX * cw;
        const by = tile.centerY * ch;
        ctx.save();
        ctx.translate(bx, by);
        ctx.rotate(((tile.rotation || 0) * Math.PI) / 180);
        const ratio = Math.min(bw / img.width, bh / img.height);
        ctx.drawImage(img, (-img.width * ratio) / 2, (-img.height * ratio) / 2, img.width * ratio, img.height * ratio);
        ctx.restore();
      }
      return canvas.toDataURL('image/png');
    }

    // Standard grid template
    const margin = 10 * pxPerMm;
    const gap = 5 * pxPerMm;
    const cellW = (cw - margin * 2 - gap * (tpl.cols - 1)) / tpl.cols;
    const cellH = (ch - margin * 2 - gap * (tpl.rows - 1)) / tpl.rows;
    for (let r = 0; r < tpl.rows; r++) {
      for (let c = 0; c < tpl.cols; c++) {
        const idx = r * tpl.cols + c;
        const tile = tiles[idx];
        const x = margin + c * (cellW + gap);
        const y = margin + r * (cellH + gap);
        if (tile && tile.dataUrl) {
          const img = await loadImage(tile.dataUrl);
          ctx.save();
          ctx.translate(x + cellW / 2, y + cellH / 2);
          ctx.rotate(((tile.rotation || 0) * Math.PI) / 180);
          const swap = (tile.rotation || 0) % 180 !== 0;
          const dw = swap ? cellH : cellW;
          const dh = swap ? cellW : cellH;
          const ratio = Math.min(dw / img.width, dh / img.height);
          ctx.drawImage(img, (-img.width * ratio) / 2, (-img.height * ratio) / 2, img.width * ratio, img.height * ratio);
          ctx.restore();
        }
        ctx.strokeStyle = 'rgba(148,163,184,0.35)';
        ctx.lineWidth = 1;
        ctx.strokeRect(x, y, cellW, cellH);
      }
    }
    return canvas.toDataURL('image/png');
  }

  return {
    FILTERS,
    PASSPORT_PAPERS,
    PASSPORT_PRESETS,
    COLLAGE_TEMPLATES,
    loadImage,
    imageToCanvas,
    computeBlurScore,
    applyFilterAndAdjust,
    warpPerspective,
    autoTrimCanvas,
    removeSignatureBackground,
    removePortraitBackground,
    renderPassportSheets,
    computePassportFillCount,
    renderCollageSheet,
  };
})();
