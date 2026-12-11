package top.xieea.musicdl

import android.app.Application
import com.chaquo.python.Python
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.core.bridge.PythonBridge
import top.xieea.musicdl.data.DependencyGraph
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent

class MusicDlApp : Application() {

    override fun onCreate() {
        super.onCreate()
        BilingualLog.init(this)
        BilingualLog.i(
            LogEvent.APP_START,
            "version" to BuildConfig.VERSION_NAME,
            "build" to BuildConfig.BUILD_TYPE,
            "python" to if (Python.isStarted()) "started" else "starting",
        )
        installCrashHandler()
        ServiceLocator.install(DependencyGraph.build(this))

        applicationScope.launch {
            BilingualLog.i(LogEvent.PYTHON_INIT)
            runCatching { PythonBridge.ensureStarted(this@MusicDlApp) }
                .onSuccess {
                    BilingualLog.i(LogEvent.PYTHON_READY, "version" to PythonBridge.pythonVersionName())
                }
                .onFailure { error ->
                    BilingualLog.exception(LogEvent.PYTHON_INIT_FAILED, error, "error" to (error.message ?: error.toString()))
                }

            val recovered = runCatching { ServiceLocator.downloads.recoverOnStartup() }.getOrDefault(0)
            if (recovered > 0) {
                BilingualLog.w(LogEvent.DOWNLOAD_RECOVERED, "count" to recovered.toString())
            }

            runCatching {
                val settings = ServiceLocator.settings.snapshot()
                BilingualLog.setLevel(settings.logLevel)
            }
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                BilingualLog.exception(
                    LogEvent.APP_CRASH,
                    throwable,
                    "thread" to thread.name,
                    "error" to (throwable.message ?: throwable.javaClass.simpleName),
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
