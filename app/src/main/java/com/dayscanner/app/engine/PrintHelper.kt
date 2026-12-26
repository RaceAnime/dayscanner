package com.dayscanner.app.engine

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object PrintHelper {

    private fun findActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /**
     * Safely opens Android's Print dialog.
     * NOTE: PrintManager.print() REQUIRES a live Activity context — calling it with
     * Application context throws IllegalStateException ("Can print only from an activity").
     */
    fun printPdf(
        context: Context,
        pdfFile: File,
        jobName: String,
        mediaSize: PrintAttributes.MediaSize = PrintAttributes.MediaSize.ISO_A4
    ): Boolean {
        if (!pdfFile.exists() || pdfFile.length() == 0L) return false
        val activity = findActivity(context) ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false

        val manager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return false
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes?,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder(pdfFile.name)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                        return
                    }
                    FileInputStream(pdfFile).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message ?: "Write failed")
                }
            }
        }
        val attrs = PrintAttributes.Builder()
            .setMediaSize(mediaSize)
            .build()
        return runCatching {
            manager.print(jobName.ifBlank { "Dayscanner Document" }, adapter, attrs)
            true
        }.getOrDefault(false)
    }
}
