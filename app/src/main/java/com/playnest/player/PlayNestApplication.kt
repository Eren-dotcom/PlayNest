package com.playnest.player

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Crash guard: if the app ever closes unexpectedly, the reason is saved on-device
 * (Settings → Support → Last crash) instead of the user seeing a silent close
 * with no clue. Nothing is uploaded anywhere.
 */
class PlayNestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val dir = File(filesDir, "crash").apply { mkdirs() }
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                // Cap the log so it can never grow unbounded on-device.
                val capped = trace.take(16_000)
                File(dir, "latest.txt").writeText(
                    "Time: ${java.util.Date()}\nThread: ${thread.name}\n" +
                        "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} " +
                        "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n\n$capped",
                )
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }
}
