package com.homeboundlabs.trace

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Preview builds only: when the app crashes, the error is written to a file on the phone, and the
 * next launch shows it with a Share button. That way a crash on a friend's phone can be sent over
 * WhatsApp without a cable or Android Studio. Release builds don't install this.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"

    fun install(app: Application) {
        if (!BuildConfig.DEBUG) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { File(app.filesDir, FILE).writeText(report(thread, error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Shows the last crash, if there is one, and then forgets it. */
    fun showIfAny(activity: Activity) {
        if (!BuildConfig.DEBUG) return
        val file = File(activity.filesDir, FILE)
        val text = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() ?: return
        file.delete()
        AlertDialog.Builder(activity)
            .setTitle("Trace Preview crashed last time")
            .setMessage(text.take(4_000))
            .setPositiveButton("Share") { _, _ -> share(activity, text) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun share(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Trace Preview crash")
            .putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, "Share crash report"))
    }

    private fun report(thread: Thread, error: Throwable): String {
        val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("Trace ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) preview")
            appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("$time on thread ${thread.name}")
            appendLine()
            append(stack)
        }
    }
}
