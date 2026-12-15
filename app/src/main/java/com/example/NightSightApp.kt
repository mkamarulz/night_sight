package com.example

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import org.opencv.android.OpenCVLoader

@HiltAndroidApp
class NightSightApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val openCvReady = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
        if (!openCvReady) {
            Log.w(TAG, "OpenCV native library failed to initialize; pure Kotlin/shader fallback active")
        }
    }

    companion object {
        private const val TAG = "NightSightApp"
    }
}
