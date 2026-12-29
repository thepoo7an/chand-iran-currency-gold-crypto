package ir.thepoo7an.chand.diagnostics

import android.content.Context
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs the handler that keeps the last crash on the device (see [CrashReportStore]).
 *
 * The handler is deliberately thin and does exactly one thing: write a small file, then hand the crash
 * to whatever handler was installed before us. That ordering matters:
 *
 * - **The platform keeps control.** Android's own handler still shows the crash dialog, still notifies
 *   the system crash tooling and still kills the process. Swallowing the exception here would make the
 *   app "close silently", which is worse than any missing log.
 * - **Our failure cannot become the user's failure.** Writing is wrapped so a full disk or a read-only
 *   data directory cannot throw out of the handler.
 * - **Installed once.** A second install would wrap our own handler and write twice.
 */
object CrashLogInstaller {

    private val installed = AtomicBoolean(false)

    /** Call from [android.app.Application.onCreate]; idempotent. */
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(handlerFor(appContext, previous))
    }

    /**
     * The handler, with the chain made explicit so it can be tested without touching the JVM-wide
     * default handler (a test that replaced it would affect every other test in the same worker).
     */
    internal fun handlerFor(
        context: Context,
        previous: Thread.UncaughtExceptionHandler?
    ): Thread.UncaughtExceptionHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
        runCatching {
            CrashReportStore.write(
                context = context,
                threadName = thread?.name ?: "unknown",
                throwable = throwable
            )
        }
        if (previous != null) {
            previous.uncaughtException(thread, throwable)
        } else {
            // No handler at all means nobody would print or terminate: reproduce what the VM does when
            // no default handler is installed, so a crash still crashes.
            runCatching { throwable.printStackTrace() }
            runCatching { Process.killProcess(Process.myPid()) }
        }
    }
}
