package at.aaron.edgeglow

import android.app.Application
import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Schreibt jeden Absturz in eine Datei, damit die App ihn anzeigen kann. */
class EdgeGlowApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            CrashLog.write(this, "ABSTURZ", e)
            previous?.uncaughtException(t, e)
        }
    }
}

object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "fehler.txt")

    fun write(ctx: Context, where: String, e: Throwable) {
        try {
            val sw = StringWriter()
            e.printStackTrace(PrintWriter(sw))
            val time = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date())
            val entry = "[$time] $where\n$sw\n"
            val f = file(ctx)
            val old = if (f.exists()) f.readText().takeLast(6000) else ""
            f.writeText(entry + old)
        } catch (ignored: Throwable) {
        }
    }

    fun note(ctx: Context, msg: String) {
        try {
            val time = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date())
            val f = file(ctx)
            val old = if (f.exists()) f.readText().takeLast(6000) else ""
            f.writeText("[$time] $msg\n" + old)
        } catch (ignored: Throwable) {
        }
    }

    fun read(ctx: Context): String? {
        val f = file(ctx)
        return if (f.exists()) f.readText().ifBlank { null } else null
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
