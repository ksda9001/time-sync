package com.norns.timesync.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.norns.timesync.BuildConfig
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import rikka.shizuku.Shizuku

object ShizukuManager : PrivilegedTimeBackend {

    private const val PERMISSION_REQUEST_CODE = 40_123
    private const val SERVICE_TAG = "time-sync-privileged"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile
    private var serviceBinder: IBinder? = null

    @Volatile
    private var activeBind: CompletableDeferred<IPrivilegedTimeService>? = null

    fun status(): Status {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val permissionGranted = binderAlive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val backendUid = if (permissionGranted) runCatching { Shizuku.getUid() }.getOrNull() else null
        return Status(binderAlive, permissionGranted, backendUid)
    }

    suspend fun ensurePermission(interactive: Boolean): Boolean {
        val currentStatus = status()
        if (!currentStatus.binderAlive) {
            return false
        }
        if (currentStatus.permissionGranted) {
            return true
        }
        if (!interactive || runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)) {
            return false
        }
        return suspendCancellableCoroutine { continuation ->
            val listener = object : Shizuku.OnRequestPermissionResultListener {
                override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                    if (requestCode != PERMISSION_REQUEST_CODE) {
                        return
                    }
                    runCatching { Shizuku.removeRequestPermissionResultListener(this) }
                    if (continuation.isActive) {
                        continuation.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                    }
                }
            }
            Shizuku.addRequestPermissionResultListener(listener)
            continuation.invokeOnCancellation {
                runCatching { Shizuku.removeRequestPermissionResultListener(listener) }
            }
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
        }
    }

    override suspend fun setSystemTime(referenceTimeMillis: Long, referenceElapsedRealtimeMillis: Long): Boolean {
        return getService(null).setSystemTime(referenceTimeMillis, referenceElapsedRealtimeMillis)
    }

    suspend fun setSystemTime(context: Context, referenceTimeMillis: Long, referenceElapsedRealtimeMillis: Long): Boolean {
        return getService(context.applicationContext).setSystemTime(referenceTimeMillis, referenceElapsedRealtimeMillis)
    }

    override suspend fun setNtpServer(serverSpec: String): Boolean {
        return getService(null).setNtpServer(serverSpec)
    }

    suspend fun setNtpServer(context: Context, serverSpec: String): Boolean {
        return getService(context.applicationContext).setNtpServer(serverSpec)
    }

    override suspend fun restoreNtpServer(): Boolean {
        return getService(null).restoreNtpServer()
    }

    suspend fun restoreNtpServer(context: Context): Boolean {
        return getService(context.applicationContext).restoreNtpServer()
    }

    override suspend fun getCurrentNtpServerOverride(): String {
        return getService(null).currentNtpServerOverride
    }

    suspend fun getCurrentNtpServerOverride(context: Context): String {
        return getService(context.applicationContext).currentNtpServerOverride
    }

    override suspend fun refreshNetworkTime(): Boolean {
        return getService(null).refreshNetworkTime()
    }

    suspend fun refreshNetworkTime(context: Context): Boolean {
        return getService(context.applicationContext).refreshNetworkTime()
    }

    override suspend fun getGlobalSetting(key: String): String {
        return getService(null).getGlobalSetting(key)
    }

    suspend fun getGlobalSetting(context: Context, key: String): String {
        return getService(context.applicationContext).getGlobalSetting(key)
    }

    override suspend fun dumpNetworkTimeService(): String {
        return getService(null).dumpNetworkTimeService()
    }

    suspend fun dumpNetworkTimeService(context: Context): String {
        return getService(context.applicationContext).dumpNetworkTimeService()
    }

    private suspend fun getService(applicationContext: Context?): IPrivilegedTimeService {
        serviceBinder?.takeIf { it.pingBinder() }?.let { return IPrivilegedTimeService.Stub.asInterface(it) }
        val context = applicationContext ?: throw IllegalStateException("Context is required for the first Shizuku bind")
        val deferred = synchronized(lock) {
            serviceBinder?.takeIf { it.pingBinder() }?.let {
                return@synchronized CompletableDeferred(IPrivilegedTimeService.Stub.asInterface(it))
            }
            activeBind?.takeIf { it.isActive } ?: CompletableDeferred<IPrivilegedTimeService>().also { bindDeferred ->
                activeBind = bindDeferred
                mainHandler.post { bindUserService(context, bindDeferred) }
            }
        }
        return deferred.await()
    }

    private fun bindUserService(context: Context, deferred: CompletableDeferred<IPrivilegedTimeService>) {
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                synchronized(lock) {
                    activeBind = null
                }
                if (binder != null && binder.pingBinder()) {
                    serviceBinder = binder
                    deferred.complete(IPrivilegedTimeService.Stub.asInterface(binder))
                } else {
                    deferred.completeExceptionally(IllegalStateException("Shizuku user service binder is unavailable"))
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                serviceBinder = null
            }
        }

        val args = Shizuku.UserServiceArgs(ComponentName(context, PrivilegedTimeService::class.java))
            .daemon(false)
            .processNameSuffix("privileged")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
            .tag(SERVICE_TAG)

        try {
            Shizuku.bindUserService(args, connection)
        } catch (error: Throwable) {
            synchronized(lock) {
                activeBind = null
            }
            deferred.completeExceptionally(error)
        }
    }

    data class Status(
        val binderAlive: Boolean,
        val permissionGranted: Boolean,
        val backendUid: Int?,
    ) {
        val label: String
            get() = when {
                !binderAlive -> "Shizuku 未运行"
                !permissionGranted -> "等待授权"
                backendUid == 0 -> "Root 后端"
                backendUid == 2_000 -> "Shell 后端"
                backendUid != null -> "UID $backendUid"
                else -> "已连接"
            }
    }
}