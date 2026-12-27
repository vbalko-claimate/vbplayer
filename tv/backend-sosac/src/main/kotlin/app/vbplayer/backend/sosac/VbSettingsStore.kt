package app.vbplayer.backend.sosac

import android.content.Context
import app.vbplayer.contract.BackendError
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SourceEndpoints
import app.vbplayer.contract.SourceSettingsPort
import app.vbplayer.contract.VbLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Ukládá adresy API zdroje. Výchozí hodnoty jsou předvyplněné; prázdné nebo neplatné se odmítnou. */
class VbSettingsStore(context: Context, private val adapter: VbAdapter) : SourceSettingsPort {
    private val prefs = context.getSharedPreferences("vbplayer.sosac.endpoints", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    override val endpoints: StateFlow<SourceEndpoints> = state.asStateFlow()

    init { adapter.updateEndpoints(state.value.metadataUrl, state.value.resolverUrl) }

    private fun load(): SourceEndpoints {
        val metadata = prefs.getString(KEY_METADATA, null)?.takeIf(::valid) ?: VbAdapter.DEFAULT_METADATA
        val resolver = prefs.getString(KEY_RESOLVER, null)?.takeIf(::valid) ?: VbAdapter.DEFAULT_RESOLVER
        return SourceEndpoints(metadata.trimEnd('/'), resolver.trimEnd('/'))
    }

    override suspend fun update(value: SourceEndpoints): Outcome<Unit> {
        val metadata = value.metadataUrl.trim().trimEnd('/')
        val resolver = value.resolverUrl.trim().trimEnd('/')
        if (!valid(metadata) || !valid(resolver)) {
            VbLog.w("Settings", "endpoint rejected: invalid URL")
            return Outcome.Failed(BackendError(ErrorCode.INTERNAL, "invalid endpoint"))
        }
        withContext(Dispatchers.IO) {
            prefs.edit().putString(KEY_METADATA, metadata).putString(KEY_RESOLVER, resolver).apply()
        }
        adapter.updateEndpoints(metadata, resolver)
        state.value = SourceEndpoints(metadata, resolver)
        VbLog.i("Settings", "endpoints updated")
        return Outcome.Ok(Unit)
    }

    override suspend fun reset(): Outcome<Unit> =
        update(SourceEndpoints(VbAdapter.DEFAULT_METADATA, VbAdapter.DEFAULT_RESOLVER))

    private fun valid(value: String): Boolean =
        Regex("^https?://[^\\s/]+(/.*)?$").matches(value.trim())

    private companion object {
        const val KEY_METADATA = "metadata"
        const val KEY_RESOLVER = "resolver"
    }
}
