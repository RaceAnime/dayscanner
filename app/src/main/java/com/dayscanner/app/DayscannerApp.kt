package com.dayscanner.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DayscannerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
    }
}
