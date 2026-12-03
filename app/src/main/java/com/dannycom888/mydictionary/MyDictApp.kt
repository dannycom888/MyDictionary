package com.dannycom888.mydictionary

import android.app.Application
import android.os.Environment
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Installs a crash self-log (v1.0.3): any uncaught exception is appended
 * (timestamp + stack trace) to `crash-last.txt` in the app's external
 * files dir — and, when writable, also into /MyDictionary — then the
 * previous default handler runs as usual. Crashes are NEVER swallowed;
 * this only leaves evidence behind for diagnosis.
 *
 * v1.0.7 (diagnostic): the /MyDictionary copy is the one the user can
 * actually reach (Android blocks file managers from Android/data), so
 * the mirror write is best-effort hardened (parent folder created if
 * missing) and each entry now also records the app version and an
 * explicit exception class/message line.
 */
class MyDictApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                writeCrashLog(thread, error)
            } catch (t: Throwable) {
                // logging must never mask the original crash
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private fun writeCrashLog(thread: Thread, error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val version = try {
            val info = packageManager.getPackageInfo(packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        } catch (t: Throwable) {
            "unknown"
        }
        val text = buildString {
            append("=== crash ").append(stamp)
                .append(" thread=").append(thread.name)
                .append(" app=").append(version).append(" ===\n")
            append("exception: ").append(error.javaClass.name)
                .append(": ").append(error.message ?: "").append('\n')
            append(sw.toString()).append('\n')
        }
        val targets = ArrayList<File>()
        getExternalFilesDir(null)?.let { targets.add(File(it, CRASH_FILE)) }
        try {
            val root = File(Environment.getExternalStorageDirectory(), Storage.ROOT_NAME)
            if (!root.isDirectory) {
                try { root.mkdirs() } catch (t: Throwable) { /* best effort */ }
            }
            if (root.isDirectory) targets.add(File(root, CRASH_FILE))
        } catch (t: Throwable) {
            // folder may not exist / not writable — external files dir is enough
        }
        for (f in targets) {
            try {
                f.appendText(text)
            } catch (t: Throwable) {
                // best effort per target
            }
        }
    }

    companion object {
        const val CRASH_FILE = "crash-last.txt"
    }
}
