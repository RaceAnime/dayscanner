# Dayscanner Desktop (Windows x64 / amd64)

Modern light glassmorphic, **100% offline** desktop port of [`RaceAnime/dayscanner`](https://github.com/RaceAnime/dayscanner) built with Electron, pure-JS PDF/Office/eBook engines, Canvas 2D image processing, and bundled offline Tesseract OCR (English & Hindi).

> **Architecture note:** `x64` and `amd64` are the same 64-bit Intel/AMD architecture on Windows.

## Features

- **Desktop Glassmorphic UI/UX**: Custom frameless titlebar, left frosted sidebar, global instant search (`Ctrl+K`), folder tree, Grid/List toggle, dark mode, drag-and-drop import, and 3-pane studio layouts.
- **3-Pane Document Editor**: Reorderable page filmstrip, interactive **4-point homography perspective crop**, **9 document filters** (`Original`, `Lighten`, `Magic`, `No Shadow`, `Vibrant`, `B&W`, `Gray`, `Clear`, `Invert`), brightness/contrast/sharpness (deblur), before/after compare, Laplacian blur score badge, signature stamping & flattening, and Apply to All Pages.
- **Offline OCR Studio**: Bundled English (`eng`) + Hindi/Devanagari (`hin`) Tesseract traineddata — copy, edit, export `.txt`, or save directly onto any document page.
- **PDF Toolkit**: Import PDF as editable scans, Merge PDFs, visual Split/Extract pages, **Book Print Odd & Even split** (with Reverse Even for manual duplex), and real PDF password encryption (`@cantoo/pdf-lib`).
- **Passport Photo Studio**: Exact-millimeter 300 DPI sheets (A4, 4×6 in, Letter, Legal), presets (India 35×45, US/Visa 51×51, PAN 25×35, Stamp 20×25, China 33×48, Custom), offline background removal with color swatches, crop marks/cutting lines, and 50 mm verification ruler.
- **ID Card & Collage Studio**: True ISO ID-1 (85.6 × 54 mm) Front & Back on A4, 8 grid templates, plus interactive drag-and-resize **Freeform** sheet composer.
- **Signature Vault**: Smooth canvas drawing or photo import with automatic white-paper background removal.
- **File Converter**: Offline conversion for Images, SVG, DOCX, XLSX, CSV, Markdown, HTML, JSON, TXT, and EPUB (including HTML → vector PDF via Chromium `printToPDF`).
- **eBook & PDF Reader**: Offline EPUB & PDF reader with `OpenDyslexic` font toggle, Light/Sepia/Dark themes, font size controls, and chapter TOC sidebar.
- **100% Offline Privacy**: Outbound HTTP/HTTPS network requests are blocked at the Electron session level.

## Build Windows x64 / amd64 Installers

```powershell
cd desktop
npm install
npm run ico
npm run dist
```

Outputs in `release/`:
- `Dayscanner-6.1.0-x64-amd64-Setup.exe` (NSIS Installer)
- `Dayscanner-6.1.0-x64-amd64-Portable.exe` (Standalone portable executable)
- `Dayscanner-6.1.0-x64-amd64.msi` (Windows Installer MSI)
