package be.localbabymonitor

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import be.localbabymonitor.data.*
import be.localbabymonitor.security.*
import be.localbabymonitor.service.*
import kotlinx.coroutines.*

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
            val theme by remember { applicationContext.appearance }.collectAsState(Appearance.SYSTEM)
            val night = theme == Appearance.NIGHT || theme == Appearance.SYSTEM && isSystemInDarkTheme()
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window,view).apply {
                    isAppearanceLightStatusBars = !night
                    isAppearanceLightNavigationBars = !night
                }
            }
            MonitorTheme(night) { MonitorApp(this, theme) }
        }
    }
}

enum class Page(val title: Int) {
    MAIN(R.string.app_name), SETTINGS(R.string.prefs), APPEARANCE(R.string.appearance),
    LISTEN(R.string.options), POWER(R.string.alert_power), CHECKS(R.string.checks),
    DIAGNOSTICS(R.string.diagnostics), LOCAL(R.string.local_test), PAIR(R.string.pairing)
}

@Composable
private fun MonitorApp(activity: MainActivity, theme: Appearance) {
    var selected by rememberSaveable { mutableStateOf<Role?>(null) }
    val snapshot by Monitor.state.collectAsState()
    val controller = activity.setup
    val role = snapshot.role ?: controller.role ?: selected
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    var previous by rememberSaveable { mutableStateOf(Page.MAIN) }
    var checks by rememberSaveable(role) { mutableIntStateOf(0) }
    val active = snapshot.role != null
    val go: (Page) -> Unit = {
        previous = if (page == Page.SETTINGS) Page.SETTINGS else Page.MAIN
        page = it
    }
    val back: () -> Unit = {
        if (controller.busy) controller.cancel()
        else if (page != Page.MAIN) { page = previous; previous = Page.MAIN }
        else {
            controller.cancel()
            selected = null
            controller.role = null
        }
    }
    val canBack = page != Page.MAIN || (!active && role != null)
    BackHandler(enabled = canBack, onBack = back)
    val scroll = rememberScrollState()
    LaunchedEffect(role, active, page, controller.busy) { scroll.scrollTo(0) }
    LaunchedEffect(snapshot.alarm || snapshot.status().tone == Tone.CRITICAL) {
        if (active && (snapshot.alarm || snapshot.status().tone == Tone.CRITICAL)) {
            activity.window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            page = Page.MAIN
            scroll.scrollTo(0)
        }
    }
    LaunchedEffect(snapshot.phase) {
        if (active && snapshot.status().tone == Tone.CAUTION && page == Page.MAIN) scroll.scrollTo(0)
    }
    LaunchedEffect(active) {
        if ((active && page in listOf(Page.LOCAL,Page.PAIR)) || (!active && role == null && page == Page.LOCAL)) page = Page.MAIN
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().imePadding(),horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val title = if (page == Page.MAIN && role != null) role.label() else page.title
                AppHeader(title, if (canBack) back else null,
                    if (page == Page.MAIN && !controller.busy) ({ go(Page.SETTINGS) }) else null)
                if (active && page != Page.MAIN) MonitorStatusBanner(snapshot)
                when (page) {
                    Page.MAIN -> when {
                        active -> ActivePanel(snapshot,activity,go)
                        role == null -> {
                            val paired by produceState(emptySet<Role>()) {
                                value = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val vault = Vault(activity)
                                        Role.entries.filter { vault.read(if (it == Role.BABY) BABY else PARENT) != null }.toSet()
                                    }.getOrDefault(emptySet())
                                }
                            }
                            Home(paired) { selected = it }
                        }
                        else -> PairPanel(role,activity,back,go) { go(Page.LOCAL) }
                    }
                    Page.SETTINGS -> SettingsPage(role,theme,go)
                    Page.APPEARANCE -> AppearancePage(theme) { choice ->
                        activity.lifecycleScope.launch { activity.applicationContext.setAppearance(choice) }
                    }
                    Page.CHECKS -> Checklist(activity, role ?: Role.PARENT,snapshot,checks) { checks = it }
                    Page.DIAGNOSTICS -> Diagnostics(activity,snapshot,role)
                    Page.LOCAL -> if (!active && role != null) LocalAudioPanel(back)
                    Page.LISTEN -> Listening(snapshot, false)
                    Page.POWER -> Listening(snapshot, true)
                    Page.PAIR -> if (active) Text(stringResource(R.string.remove_locked))
                        else if (role != null) PairPanel(role,activity,{ controller.cancel(); selected = null; controller.role = null; page = Page.MAIN },go) { go(Page.LOCAL) }
                        else Home(emptySet()) { selected = it; page = Page.MAIN }
                }
            }
            if (active) Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp,vertical = 8.dp)) {
                StopButton { activity.stopService(Intent(activity,MonitorService::class.java)) }
            }
        }
    }
}

fun Role.label() = if (this == Role.BABY) R.string.baby else R.string.parent

@Composable
fun Home(paired: Set<Role>, select: (Role) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.home_title),style = MaterialTheme.typography.headlineLarge)
    Text(stringResource(R.string.home_intro),color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    for (role in Role.entries.sortedByDescending { it in paired }) {
        val baby = role == Role.BABY
        Surface(onClick = { select(role) },shape = cardShape, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.background(MaterialTheme.colorScheme.surfaceVariant,control).padding(12.dp)) {
                        Symbol(if (baby) Glyph.MIC else Glyph.SPEAKER, size = 28.dp)
                    }
                    Text(stringResource(role.label()),Modifier.weight(1f),style = MaterialTheme.typography.titleLarge)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint = MaterialTheme.colorScheme.primary)
                }
                Text(stringResource(if (baby) R.string.send else R.string.listen))
                if (role in paired) Text(stringResource(R.string.continue_role, stringResource(role.label())),
                    style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
            }
        }
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Default.Lock,null,Modifier.size(18.dp),tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Note(stringResource(R.string.home_private))
    }
}


@Composable
fun AppHeader(title: Int,back: (() -> Unit)?,settings: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
        } else Image(painterResource(R.drawable.monitor_mark),null,Modifier.size(40.dp))
        Text(stringResource(title), Modifier.weight(1f),style = MaterialTheme.typography.headlineMedium)
        if (settings != null) IconButton(onClick = settings) {
            Icon(Icons.Default.Settings,stringResource(R.string.prefs),tint = MaterialTheme.colorScheme.primary)
        }
    }
}
