package com.dayscanner.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.dayscanner.app.data.ExportOptions
import com.dayscanner.app.data.PageSizePreset
import com.dayscanner.app.data.ScanDocument
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.min

object PdfEngine {

    /**
     * Builds a crisp PDF using Apache PDFBox with optional margins, page numbers,
     * diagonal watermark, and AES-128 password protection.
     */
    fun exportDocumentToPdf(
        doc: ScanDocument,
        options: ExportOptions,
        outputFile: File
    ): File {
        outputFile.parentFile?.mkdirs()
        val pdf = PDDocument()
        try {
            val total = doc.pages.size
            doc.pages.forEachIndexed { index, scanPage ->
                val srcFile = File(scanPage.processedPath)
                if (!srcFile.exists()) return@forEachIndexed

                // Check image dimensions without losing quality
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(srcFile.absolutePath, bounds)
                val imgW = bounds.outWidth
                val imgH = bounds.outHeight
                if (imgW <= 0 || imgH <= 0) return@forEachIndexed

                // Lossless JPEG pass-through when HIGH quality is selected and image
                // already fits within maxDim — eliminates double JPEG compression so
                // fine text stays razor sharp!
                val isJpeg = srcFile.extension.equals("jpg", ignoreCase = true) ||
                    srcFile.extension.equals("jpeg", ignoreCase = true)
                val passThrough = options.quality == com.dayscanner.app.data.ExportQuality.HIGH &&
                    isJpeg &&
                    maxOf(imgW, imgH) <= options.quality.maxDim

                val pdImg = if (passThrough) {
                    FileInputStream(srcFile).use { fis -> JPEGFactory.createFromStream(pdf, fis) }
                } else {
                    val bmp = ImageProcessor.decodeSampled(srcFile.absolutePath, options.quality.maxDim)
                        ?: return@forEachIndexed
                    val created = JPEGFactory.createFromImage(pdf, bmp, options.quality.jpegQuality / 100f)
                    bmp.recycle()
                    created
                }

                val rect = when (options.pageSize) {
                    PageSizePreset.FIT -> PDRectangle(pdImg.width.toFloat(), pdImg.height.toFloat())
                    else -> PDRectangle(options.pageSize.widthPt.toFloat(), options.pageSize.heightPt.toFloat())
                }
                val page = PDPage(rect)
                pdf.addPage(page)

                val margin = if (options.addMargin && options.pageSize != PageSizePreset.FIT) 22f else 0f
                val bottomReserve = if (options.addPageNumbers && options.pageSize != PageSizePreset.FIT) 18f else 0f
                val availW = rect.width - margin * 2
                val availH = rect.height - margin * 2 - bottomReserve
                val scale = min(availW / pdImg.width, availH / pdImg.height)
                val drawW = pdImg.width * scale
                val drawH = pdImg.height * scale
                val x = (rect.width - drawW) / 2f
                val y = bottomReserve + (availH - drawH) / 2f + margin

                PDPageContentStream(pdf, page).use { cs ->
                    cs.drawImage(pdImg, x, y, drawW, drawH)

                    if (options.watermarkText.isNotBlank()) {
                        val gs = PDExtendedGraphicsState().apply {
                            nonStrokingAlphaConstant = options.watermarkOpacity.coerceIn(0.08f, 0.7f)
                        }
                        cs.saveGraphicsState()
                        cs.setGraphicsStateParameters(gs)
                        cs.setNonStrokingColor(0, 137, 157)
                        val font = PDType1Font.HELVETICA_BOLD
                        val fontSize = min(rect.width, rect.height) * 0.08f
                        cs.setFont(font, fontSize)
                        val radians = Math.toRadians(options.watermarkAngle.toDouble())
                        val text = options.watermarkText.take(40)
                        val tw = font.getStringWidth(text) / 1000f * fontSize
                        cs.beginText()
                        val m = Matrix.getRotateInstance(radians, rect.width / 2f, rect.height / 2f)
                        cs.setTextMatrix(m)
                        cs.newLineAtOffset(-tw / 2f, 0f)
                        cs.showText(text)
                        cs.endText()
                        cs.restoreGraphicsState()
                    }

                    if (options.addPageNumbers) {
                        val label = "${index + 1} / $total"
                        val font = PDType1Font.HELVETICA
                        val fs = 9.5f
                        val lw = font.getStringWidth(label) / 1000f * fs
                        cs.setNonStrokingColor(90, 118, 128)
                        cs.beginText()
                        cs.setFont(font, fs)
                        cs.newLineAtOffset((rect.width - lw) / 2f, 14f)
                        cs.showText(label)
                        cs.endText()
                    }
                }
            }

            if (options.password.isNotBlank()) {
                val ap = AccessPermission()
                val policy = StandardProtectionPolicy(options.password, options.password, ap).apply {
                    encryptionKeyLength = 128
                }
                pdf.protect(policy)
            }
            pdf.save(outputFile)
        } finally {
            pdf.close()
        }
        return outputFile
    }

    /**
     * Merges multiple PDF URIs into one output PDF.
     */
    fun mergePdfs(context: Context, uris: List<Uri>, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        val tempFiles = mutableListOf<File>()
        try {
            val merger = PDFMergerUtility()
            merger.destinationFileName = outputFile.absolutePath
            uris.forEachIndexed { idx, uri ->
                val tf = File(context.cacheDir, "merge_$idx.pdf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tf).use { out -> input.copyTo(out) }
                }
                if (tf.exists() && tf.length() > 0) {
                    tempFiles += tf
                    merger.addSource(tf)
                }
            }
            merger.mergeDocuments(null)
        } finally {
            tempFiles.forEach { it.delete() }
        }
        return outputFile
    }

    /**
     * Extracts selected 0-based page indices from a PDF URI into a new PDF file.
     * Set [preserveOrder] = true for book duplex printing (e.g. reversed even pages).
     */
    fun splitPdf(
        context: Context,
        uri: Uri,
        pageIndices: List<Int>,
        outputFile: File,
        password: String = "",
        preserveOrder: Boolean = false
    ): File {
        outputFile.parentFile?.mkdirs()
        val temp = File(context.cacheDir, "split_src.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(temp).use { out -> input.copyTo(out) }
        }
        val src = PDDocument.load(temp)
        val out = PDDocument()
        try {
            val base = if (preserveOrder) pageIndices.distinct() else pageIndices.distinct().sorted()
            val valid = base.filter { it in 0 until src.numberOfPages }
            valid.forEach { out.addPage(src.getPage(it)) }
            if (password.isNotBlank()) {
                val policy = StandardProtectionPolicy(password, password, AccessPermission()).apply {
                    encryptionKeyLength = 128
                }
                out.protect(policy)
            }
            out.save(outputFile)
        } finally {
            out.close()
            src.close()
            temp.delete()
        }
        return outputFile
    }

    /**
     * Adds AES-128 password protection to an existing PDF URI.
     */
    fun protectPdf(context: Context, uri: Uri, password: String, outputFile: File): File {
        outputFile.parentFile?.mkdirs()
        val temp = File(context.cacheDir, "lock_src.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(temp).use { out -> input.copyTo(out) }
        }
        val pdf = PDDocument.load(temp)
        try {
            val policy = StandardProtectionPolicy(password, password, AccessPermission()).apply {
                encryptionKeyLength = 128
            }
            pdf.protect(policy)
            pdf.save(outputFile)
        } finally {
            pdf.close()
            temp.delete()
        }
        return outputFile
    }

    /**
     * Renders ALL pages of a PDF URI lazily one-by-one (no hardcoded page cap!).
     * Graceful per-page error handling ensures one bad page never aborts the whole book.
     */
    fun renderPdfPages(
        context: Context,
        uri: Uri,
        maxWidth: Int = 1600,
        maxPages: Int = Int.MAX_VALUE,
        onPageError: ((index: Int, total: Int, error: Throwable) -> Unit)? = null,
        onPage: (index: Int, total: Int, bitmap: Bitmap) -> Unit
    ): Int {
        val temp = File(context.cacheDir, "render_src_${System.currentTimeMillis()}.pdf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(temp).use { out -> input.copyTo(out) }
        }
        var count = 0
        try {
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    count = renderer.pageCount
                    val limit = min(count, maxPages)
                    for (i in 0 until limit) {
                        var bmp: Bitmap? = null
                        try {
                            renderer.openPage(i).use { page ->
                                val scale = maxWidth.toFloat() / page.width.coerceAtLeast(1)
                                val w = maxWidth
                                val h = (page.height * scale).toInt().coerceAtLeast(1)
                                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                                    it.eraseColor(Color.WHITE)
                                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                            bmp?.let { onPage(i, count, it) }
                        } catch (t: Throwable) {
                            bmp?.recycle()
                            onPageError?.invoke(i, count, t)
                        }
                    }
                }
            }
        } finally {
            temp.delete()
        }
        return count
    }

    fun getPdfPageCount(context: Context, uri: Uri): Int {
        val temp = File(context.cacheDir, "count_src_${System.currentTimeMillis()}.pdf")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { out -> input.copyTo(out) }
            } ?: return 0
            ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        } catch (_: Exception) {
            0
        } finally {
            temp.delete()
        }
    }

    /**
     * Saves any file into public Pictures/Dayscanner via MediaStore (scoped storage safe).
     */
    fun saveToGallery(context: Context, source: File, displayName: String, mimeType: String = "image/jpeg"): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Dayscanner")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Dayscanner"
                ).apply { mkdirs() }
                val dest = File(dir, displayName)
                source.copyTo(dest, overwrite = true)
                Uri.fromFile(dest)
            }
        }.getOrNull()
    }

    /**
     * Saves any file into public Downloads/Dayscanner via MediaStore (scoped storage safe).
     */
    fun saveToDownloads(context: Context, source: File, displayName: String, mimeType: String): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Dayscanner")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Dayscanner"
                ).apply { mkdirs() }
                val dest = File(dir, displayName)
                source.copyTo(dest, overwrite = true)
                Uri.fromFile(dest)
            }
        }.getOrNull()
    }
}
