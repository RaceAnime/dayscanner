<p align="center">
  <img src="assets/dayscanner-icon.png" width="112" alt="Dayscanner icon" />
</p>

<h1 align="center">Dayscanner</h1>

<p align="center">
  <strong>A modern, light glassmorphic, 100% offline document scanner for Android.</strong><br/>
  Zero ads · Zero watermarks · Zero cloud uploads · Zero internet permission.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-00899D?style=flat-square&logo=android" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20Glass%20M3-00C2D1?style=flat-square" />
  <img src="https://img.shields.io/badge/Privacy-No%20Internet%20Permission-0D9488?style=flat-square" />
  <img src="https://img.shields.io/badge/License-MIT-083344?style=flat-square" />
</p>

---

## Features

- **Smart Document Scanning** — Powered by Google ML Kit Document Scanner (live edge detection, auto-capture, shadow & stain removal, multi-page batch capture) with a graceful camera fallback.
- **Interactive 4-Point Perspective Crop** — Drag corner handles with true homography straightening, plus 90° rotation.
- **Pro Document Filters** — *Original, Magic Color, Vibrant, Crisp B&W (adaptive threshold), Soft Grayscale, Clear/Whiteboard, Invert*, plus Brightness & Contrast sliders and **Apply Filter to All Pages**.
- **Offline OCR (English & Hindi)** — Bundled on-device ML Kit text recognition for Latin and Devanagari scripts. Copy, share, save as `.txt`, or search directly inside extracted text.
- **Complete PDF Toolkit (Apache PDFBox)**
  - Export scans to PDF (*A4, Letter, Legal, Fit Image*) with quality presets, white margins, page numbers, diagonal **watermarks**, and **AES-128 password protection**
  - **Merge** multiple PDFs into one
  - **Split / Extract** selected pages from any PDF (with optional password)
  - **Lock** existing PDFs with AES-128 encryption
  - **Import PDF** as an editable multi-page Dayscanner document
- **Signature Studio** — Draw smooth reusable transparent e-signatures in multiple ink colors and stamp them onto any page.
- **ID Card & Collage Modes** — Front + back ISO ID card composer on A4 (with optional KYC watermark) and 2-in-1 / 4-in-1 printable collage sheets.
- **Folders, Starred & Search** — Organize scans with custom folders, star favorites, sort, toggle grid/list view, duplicate, rename, print directly (A4), or save to `Downloads/Dayscanner`.
- **Modern Light Cyan Glass UI** — Translucent frosted-white glass cards, luminous cyan ambient blooms, rounded floating navigation dock, and clean deep-teal typography.

## Privacy

Dayscanner **does not request `android.permission.INTERNET`**. Every operation — scanning, perspective cropping, enhancement filters, OCR, PDF export/merge/split/encryption, and signatures — executes entirely on your device.

## Download

Grab the latest signed APK from [**GitHub Releases**](../../releases/latest) (`Dayscanner-release.apk`) and verify with `SHA256SUMS`.

## Building

Dayscanner builds automatically via GitHub Actions on every push to `main` and publishes a signed GitHub Release on tags matching `v*`.

## License

Released under the [MIT License](LICENSE).
