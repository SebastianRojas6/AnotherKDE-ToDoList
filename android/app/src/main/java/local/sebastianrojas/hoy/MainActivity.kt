package local.sebastianrojas.hoy

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.sebastianrojas.hoy.ui.LocalLook
import local.sebastianrojas.hoy.ui.Look
import local.sebastianrojas.hoy.ui.HoyViewModel
import local.sebastianrojas.hoy.ui.MainScreen

class MainActivity : ComponentActivity() {
    private val vm: HoyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLook provides Look()) {
                MainScreen(vm)
            }
        }
        val sync = (application as HoyApp).sync
        // While the app is open, changes from the desktop show up within seconds.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.refreshToday()
                    if (sync.signedIn && !sync.sync()) sync.scheduleRetry()
                    delay(15_000)
                }
            }
        }
    }
}
