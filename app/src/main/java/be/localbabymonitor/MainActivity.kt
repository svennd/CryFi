package be.localbabymonitor

import android.os.Bundle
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val setup = Setup(selected)
    val reset = { selected = setup.reset().role }
    BackHandler(enabled = selected != null, onBack = reset)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.inactive), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.preview))
            if (setup.role == null) Text(stringResource(R.string.choose))
            for (role in Role.entries) {
                if (setup.role != null && setup.role != role) continue
                val baby = role == Role.BABY
                val label = stringResource(if (baby) R.string.baby else R.string.parent)
                if (setup.role == null) {
                    Button(
                        onClick = { selected = setup.choose(role).role },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) { Text(label) }
                } else {
                    Text(label, style = MaterialTheme.typography.titleLarge)
                }
                Text(stringResource(if (baby) R.string.send else R.string.listen))
            }
            if (setup.role != null) {
                OutlinedButton(onClick = reset) { Text(stringResource(R.string.change)) }
            }
        }
    }
}
