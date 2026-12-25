package be.localbabymonitor

import android.os.Bundle
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import be.localbabymonitor.service.Monitor
import be.localbabymonitor.data.loadOptions
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    val setup by lazy { PairController(this) }
    override fun onResume() {
        super.onResume()
        handleUsb()
    }
    override fun onDestroy() {
        setup.cancel()
        super.onDestroy()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        lifecycleScope.launch { Monitor.settings.value = applicationContext.loadOptions() }
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Color(0xFF9BC9FA), surface = Color(0xFF101722),
                    onSurface = Color(0xFFF1F4F8), onPrimary = Color(0xFF101722))
            } else {
                lightColorScheme(primary = Color(0xFF315D91), surface = Color(0xFFF6F8FB),
                    onSurface = Color(0xFF172435), onPrimary = Color.White)
            }
            MaterialTheme(colorScheme = colors) { SetupScreen() }
        }
    }
}

@Composable
private fun SetupScreen() {
    var selected by rememberSaveable { mutableStateOf<Role?>(null) }
    val snapshot by Monitor.state.collectAsState()
    val activity = androidx.activity.compose.LocalActivity.current as MainActivity
    val controller = activity.setup
    val role = snapshot.role ?: controller.role ?: selected
    var testing by remember { mutableStateOf(false) }
    val reset = {
        controller.cancel()
        selected = null
        controller.role = null
        testing = false
    }
    BackHandler(enabled = role != null && snapshot.role == null, onBack = reset)
    Surface(Modifier.fillMaxSize()) {
        key(role, snapshot.role, testing) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                when {
                    snapshot.role != null -> ActivePanel(snapshot, activity)
                    role == null -> {
                        Text(stringResource(R.string.select))
                        for (choice in Role.entries) {
                            val baby = choice == Role.BABY
                            Action(if (baby) R.string.baby else R.string.parent) { selected = choice }
                            Text(stringResource(if (baby) R.string.send else R.string.listen))
                        }
                    }
                    testing -> LocalAudioPanel(role, reset)
                    else -> PairPanel(role, activity, reset) { testing = true }
                }
            }
        }
    }
}
