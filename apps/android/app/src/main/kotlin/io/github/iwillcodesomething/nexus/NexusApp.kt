package io.github.iwillcodesomething.nexus

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import io.github.iwillcodesomething.nexus.identity.KeystoreIdentity
import io.github.iwillcodesomething.nexus.protocol.v1.DeviceKind
import io.github.iwillcodesomething.nexus.security.FilePeerStore
import io.github.iwillcodesomething.nexus.security.PeerRecord
import io.github.iwillcodesomething.nexus.transport.LocalDevice
import java.io.File

/** Uygulama geneli nesneler. */
class NexusApp : Application() {
    val identity by lazy { KeystoreIdentity.loadOrCreate() }
    val peers by lazy { FilePeerStore(File(filesDir, "peers.txt")) }
    val local by lazy {
        val name = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        LocalDevice(
            name = name,
            kind = if (tablet) DeviceKind.DEVICE_KIND_TABLET else DeviceKind.DEVICE_KIND_PHONE,
            appVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "0",
        )
    }

    /** Faz 1: tek bir eşleşmiş Mac. */
    val mac: PeerRecord? get() = peers.all().lastOrNull { it.kind == DeviceKind.DEVICE_KIND_MAC.value }

    /** Mac'in son bilinen adresi (keşif gelene kadar önce bu denenir). */
    fun rememberAddress(host: String, port: Int) {
        getSharedPreferences("nexus", Context.MODE_PRIVATE).edit().putString("host", host).putInt("port", port).apply()
    }

    fun lastAddress(): Pair<String, Int>? {
        val p = getSharedPreferences("nexus", Context.MODE_PRIVATE)
        val host = p.getString("host", null) ?: return null
        return host to p.getInt("port", 0)
    }

    companion object {
        fun of(context: Context) = context.applicationContext as NexusApp
    }
}
