package com.eduvista.max

import android.app.Application
import androidx.work.Configuration
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class EduVistaApp : Application(), Configuration.Provider {
    override fun onCreate() { super.onCreate(); PDFBoxResourceLoader.init(this) }
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.INFO).build()
}
