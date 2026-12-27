package app.vbplayer

import android.content.Context
import app.vbplayer.backend.direct.CatalogCache
import app.vbplayer.backend.direct.DirectBackend
import app.vbplayer.backend.direct.LocalStore
import app.vbplayer.backend.sosac.VbAccount
import app.vbplayer.backend.sosac.VbAdapter
import app.vbplayer.backend.sosac.VbSettingsStore
import app.vbplayer.contract.TvBackend
import java.io.File
import kotlinx.coroutines.Dispatchers

/** Jediné místo, kde se vybírá zdroj obsahu a skládá backend. */
internal fun createBackend(context: Context, store: LocalStore, online: () -> Boolean): TvBackend {
    val appContext = context.applicationContext
    val adapter = VbAdapter()
    return DirectBackend(
        adapter, store, online,
        account = VbAccount(appContext, adapter),
        settings = VbSettingsStore(appContext, adapter),
        work = Dispatchers.Default,
        cache = CatalogCache(File(appContext.cacheDir, "catalog")),
    )
}
