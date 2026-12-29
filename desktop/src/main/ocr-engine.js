const fs = require('fs');
const path = require('path');
const { createWorker } = require('tesseract.js');

/**
 * 100% Offline OCR engine using bundled @tesseract.js-data/eng & @tesseract.js-data/hin
 * traineddata + local tesseract.js-core WASM. Zero internet requests ever.
 */
function resolveResourcePaths() {
  const pkgTessdata = path.join(process.resourcesPath || '', 'tessdata');
  let langPath = null;

  if (pkgTessdata && fs.existsSync(path.join(pkgTessdata, 'eng.traineddata.gz'))) {
    langPath = pkgTessdata;
  } else {
    const devCache = path.join(__dirname, '..', '..', 'build', 'tessdata-cache');
    fs.mkdirSync(devCache, { recursive: true });
    for (const lang of ['eng', 'hin']) {
      const src = path.join(__dirname, '..', '..', 'node_modules', '@tesseract.js-data', lang, '4.0.0_best_int', `${lang}.traineddata.gz`);
      const dst = path.join(devCache, `${lang}.traineddata.gz`);
      if (fs.existsSync(src) && !fs.existsSync(dst)) {
        fs.copyFileSync(src, dst);
      }
    }
    langPath = devCache;
  }

  return { langPath };
}

async function recognizeOffline(imageInput, lang = 'eng', onProgress = null) {
  const validLang = ['eng', 'hin', 'eng+hin'].includes(lang) ? lang : 'eng';
  const { langPath } = resolveResourcePaths();

  let worker;
  try {
    // Pass only langPath + cacheMethod: 'none' + gzip: true so tesseract.js uses its
    // native Node worker-script/node/index.js with zero network requests.
    worker = await createWorker(validLang, 1, {
      langPath,
      cacheMethod: 'none',
      gzip: true,
      logger: (m) => {
        if (onProgress && m) {
          onProgress({
            status: m.status || 'Processing',
            progress: typeof m.progress === 'number' ? m.progress : 0,
          });
        }
      },
    });

    const input =
      typeof imageInput === 'string' && imageInput.startsWith('data:')
        ? Buffer.from(imageInput.split(',')[1], 'base64')
        : imageInput;

    const result = await worker.recognize(input);
    const text = (result?.data?.text || '').trim();
    const confidence = typeof result?.data?.confidence === 'number' ? Math.round(result.data.confidence) : 0;
    return { text, confidence, lang: validLang };
  } finally {
    if (worker) {
      await worker.terminate().catch(() => {});
    }
  }
}

module.exports = { recognizeOffline, resolveResourcePaths };
