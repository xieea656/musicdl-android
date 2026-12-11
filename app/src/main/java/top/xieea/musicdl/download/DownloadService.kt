package top.xieea.musicdl.download

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Placeholder for the foreground download service (owned by the download
 * workstream). It is declared in AndroidManifest.xml already so the real
 * implementation only needs to replace this file.
 */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf()
        return START_NOT_STICKY
    }
}
