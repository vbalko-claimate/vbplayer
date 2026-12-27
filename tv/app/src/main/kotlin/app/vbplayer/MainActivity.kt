package app.vbplayer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.vbplayer.contract.TitleId
import app.vbplayer.ui.VbPlayerApp
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Titul vybraný na domovské obrazovce televize. */
    private val wanted = MutableStateFlow<TitleId?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Na telefonu přes celou obrazovku, lišty systému se vrátí potažením od kraje. Televize žádné nemá.
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        }
        val app = application as VbPlayer
        // Po obnovení okna systémem je v záměru pořád ten starý, titul by se pustil podruhé.
        if (savedInstanceState == null) wanted.value = WatchNext.titleOf(intent)
        setContent { VbPlayerApp(app.backend, app::online, app.homeRow, wanted) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        WatchNext.titleOf(intent)?.let { wanted.value = it }
    }
}
