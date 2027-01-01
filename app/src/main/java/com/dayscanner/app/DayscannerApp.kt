package com.dayscanner.app

import android.app.Application
import com.dayscanner.app.engine.BgRemover
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DayscannerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        BgRemover.init(applicationContext)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            BgRemover.releaseModelMemory()
        }
    }
}
