package com.paketinstaller.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class InstallResult(val sessionId: Int, val status: Int, val confirmation: Intent?, val message: String? = null)

object InstallResults {
    private val current = MutableStateFlow<InstallResult?>(null)
    val updates = current.asStateFlow()

    fun report(result: InstallResult) {
        current.value = result
    }

    fun consume(result: InstallResult) {
        current.compareAndSet(result, null)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != RESULT_ACTION) return
        val confirmation = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
        }
        InstallResults.report(InstallResult(
            intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
            confirmation,
            intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(4096),
        ))
    }
}

private const val RESULT_ACTION = "com.paketinstaller.app.INSTALL_RESULT"

class PackageInstall(private val context: Context) {
    private val installer get() = context.packageManager.packageInstaller

    suspend fun newSession(payload: PreparedPackage): Int = withContext(Dispatchers.IO) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            throw PackageInputException(R.string.permission_unavailable)
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(payload.base.packageName)
            setSize(payload.size)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        installer.createSession(params)
    }

    suspend fun submit(sessionId: Int, payload: PreparedPackage) =
        withContext(Dispatchers.IO) {
            installer.openSession(sessionId).use { session ->
                val buffer = ByteArray(256 * 1024)
                var transferred = 0L
                var previous = -1
                payload.parts.forEachIndexed { index, part ->
                    val fileName = if (index == 0) "base.apk" else "split_$index.apk"
                    session.openWrite(fileName, 0, part.file.length()).use { output ->
                        part.file.inputStream().use { input ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                transferred += read
                                val progress = (transferred.toDouble() / payload.size.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
                                val stepped = (progress * 50).toInt()
                                if (stepped != previous) {
                                    previous = stepped
                                    session.setStagingProgress(progress)
                                }
                            }
                        }
                        session.fsync(output)
                    }
                }
                val destination = Intent(context, InstallResultReceiver::class.java).setAction(RESULT_ACTION)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(context, sessionId, destination, flags)
                session.commit(pending.intentSender)
            }
        }

    suspend fun abandon(sessionId: Int) = withContext(Dispatchers.IO) {
        runCatching { installer.abandonSession(sessionId) }
    }
}

fun installMessage(status: Int): Int = when (status) {
    PackageInstaller.STATUS_SUCCESS -> R.string.install_success
    PackageInstaller.STATUS_FAILURE_ABORTED -> R.string.install_cancelled
    PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.install_blocked
    PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.install_conflict
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.install_incompatible
    PackageInstaller.STATUS_FAILURE_INVALID -> R.string.install_invalid
    PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.install_storage
    else -> R.string.install_failed
}
