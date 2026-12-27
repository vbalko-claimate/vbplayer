package app.vbplayer

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.vbplayer.backend.direct.LocalStore
import app.vbplayer.contract.TvBackend
import app.vbplayer.contract.VbLog
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VbPlayer : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        VbLog.init(File(filesDir, "logs"))
        VbLog.i("App", "VBPlayer started")
        // Historie a účet se čtou z disku. Než systém vytvoří okno, ať je hotovo co nejvíc.
        scope.launch(Dispatchers.IO) { val library = backend.library; homeRow?.follow(library) }
    }

    internal val homeRow by lazy { WatchNext.on(this) }

    val backend: TvBackend by lazy { createBackend(applicationContext, LocalStore(File(filesDir, "local.json"), scope), ::online) }

    fun online(): Boolean {
        val net = getSystemService(ConnectivityManager::class.java)
        return net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}
