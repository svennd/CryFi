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
import be.localbabymonitor.monitoring.Phase
import be.localbabymonitor.security.*
import be.localbabymonitor.service.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

const val CONFIRM_STOP = "be.localbabymonitor.CONFIRM_STOP"

class MainActivity : ComponentActivity() {
    private var confirmStop by mutableStateOf(false)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        confirmStop = intent.action == CONFIRM_STOP
    }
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
        // The volume buttons always control the baby sound, never the ringtone.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        confirmStop = intent.action == CONFIRM_STOP && savedInstanceState == null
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
            MonitorTheme(night) {
                MonitorApp(this, theme)
                if (confirmStop) {
                    val session by Monitor.state.collectAsState()
                    if (session.role == null) SideEffect { confirmStop = false }
                    else Confirm(R.string.stop_title, if (session.role == Role.BABY) R.string.stop_baby else R.string.stop_parent,
                        R.string.stop_monitor,{ confirmStop = false }) {
                        confirmStop = false
                        stopService(Intent(this,MonitorService::class.java))
                    }
                }
            }
        }
    }
}

enum class Page(val title: Int, val parent: Page? = null) {
    MAIN(R.string.monitor_title), SETTINGS(R.string.prefs, MAIN),
    APPEARANCE(R.string.appearance, SETTINGS), LISTEN(R.string.options, SETTINGS),
    ALERTS(R.string.alert_power, SETTINGS), SOUNDS(R.string.alert_sounds, ALERTS), DEVICE(R.string.device, SETTINGS),
    ADVANCED(R.string.advanced, SETTINGS), AUDIO(R.string.audio, ADVANCED),
    HELP(R.string.help, SETTINGS), DIAGNOSTICS(R.string.diagnostics, HELP), CHECKS(R.string.checks, HELP),
    LOCAL(R.string.local_test, HELP), MANUAL(R.string.manual_title, ADVANCED), PAIR(R.string.pairing, DEVICE)
}

@Composable
private fun MonitorApp(activity: MainActivity, theme: Appearance) {
    val snapshot by Monitor.state.collectAsState()
    val options by Monitor.settings.collectAsState()
    val local by Monitor.localPower.collectAsState()
    val controller = activity.setup
    val context = activity.applicationContext
    val room by remember { context.roomName }.collectAsState("")
    val checked by remember { context.soundChecked }.collectAsState(true)
    var postponed by rememberSaveable { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(emptySet<Role>()) }
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    var fromMain by rememberSaveable { mutableStateOf(false) }
    val active = snapshot.role != null
    val role = snapshot.role ?: controller.role
    var checks by rememberSaveable(role) { mutableIntStateOf(0) }
    var ready by remember(role,active) { mutableStateOf(active) }
    fun choose(choice: Role, setup: Boolean) {
        controller.cancel()
        controller.role = choice
        page = if (setup) Page.PAIR else Page.MAIN
        fromMain = setup
        activity.lifecycleScope.launch { context.rememberRole(choice) }
    }
    LaunchedEffect(Unit) {
        if (Monitor.state.value.role == null) Monitor.settings.value = context.loadOptions()
        paired = withContext(Dispatchers.IO) {
            runCatching {
                val vault = Vault(activity)
                buildSet {
                    if (vault.phones().isNotEmpty()) add(Role.BABY)
                    if (vault.read(PARENT) != null) add(Role.PARENT)
                }
            }.getOrDefault(emptySet())
        }
        val saved = context.rememberedRole(paired)
        if (controller.role == null) {
            controller.role = snapshot.role ?: saved
            // Retain an inferred legacy role even if the user later removes that pairing.
            controller.role?.let { context.rememberRole(it) }
        }
        if (controller.role == null) page = Page.MAIN
        loaded = true
    }
    if (!loaded) return
    DisposableEffect(role, active) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, intent: Intent) { Monitor.localPower.value = intent.power() }
        }
        if (!active) context.registerReceiver(receiver,android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { if (!active) context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(role, active, page) {
        if (role != null && !active && page == Page.MAIN && !controller.busy) {
            try { controller.refresh(role); ready = true }
            catch (_: Exception) { controller.message = R.string.failed }
        }
    }
    val go: (Page) -> Unit = {
        if (it == Page.PAIR) fromMain = page == Page.MAIN
        page = it
    }
    val back: () -> Unit = {
        if (controller.busy) controller.cancel()
        else if (page == Page.PAIR && fromMain && !active && !controller.linked && !controller.pending) {
            // Nothing is paired in this role yet, so a wrong choice is undone here.
            controller.role = null
            page = Page.MAIN
            activity.lifecycleScope.launch { context.forgetRole() }
        }
        else page = if (page == Page.PAIR && fromMain) Page.MAIN else page.parent ?: Page.MAIN
    }
    val canBack = page != Page.MAIN
    BackHandler(enabled = canBack, onBack = back)
    val scroll = rememberScrollState()
    LaunchedEffect(role, active, page, controller.busy) { scroll.scrollTo(0) }
    LaunchedEffect(snapshot.status().tone) {
        if (active && snapshot.status().tone == Tone.CRITICAL) {
            if (page == Page.PAIR && controller.ticket != null) controller.cancel()
            activity.window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            page = Page.MAIN
            scroll.scrollTo(0)
        }
    }
    LaunchedEffect(active) {
        if (active && page in listOf(Page.LOCAL,Page.PAIR)) page = Page.MAIN
    }
    fun stop() { activity.stopService(Intent(activity,MonitorService::class.java)) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().imePadding(),contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppHeader(if (page == Page.PAIR && !controller.linked) R.string.pair_title else page.title, if (canBack) back else null,
                    if (!canBack && role != null && !controller.busy) ({ go(Page.SETTINGS) }) else null,
                    if (page == Page.MAIN) room else "", role.takeIf { page == Page.MAIN })
                if (active && page != Page.MAIN) MonitorStatusBanner(snapshot)
                when (page) {
                    Page.MAIN -> if (role == null) Home(paired) { choose(it,true) }
                    else if (!ready) {
                        if (controller.message != 0) Secondary(R.string.pending_setup) { go(Page.PAIR) }
                        else CircularProgressIndicator()
                    } else {
                        AccessWarning(activity,role,go)
                        val linked = controller.linked || controller.pending
                        Everyday(snapshot,role,options,now(),local,linked,{
                            if (!linked || activity.needed(role).isNotEmpty()) go(Page.PAIR)
                            else runCatching { controller.start(role) }.onFailure { controller.message = R.string.failed }
                        },::stop,if (role == Role.PARENT && snapshot.phase == Phase.LIVE && !checked && !postponed) ({
                            SoundCheck({ postponed = true },{
                                activity.lifecycleScope.launch { context.setSoundChecked(true) }
                            }) { played -> AlarmTest(activity,played) }
                        }) else null) { VolumeWarning() }
                        if (controller.message != 0) Text(stringResource(controller.message),color = Tone.CRITICAL.color())
                    }
                    Page.SETTINGS -> SettingsPage(role,theme,go)
                    Page.APPEARANCE -> AppearancePage(theme) { choice ->
                        activity.lifecycleScope.launch { context.setAppearance(choice) }
                    }
                    Page.DEVICE -> if (role != null) DevicePage(activity,role,room,go) {
                        activity.lifecycleScope.launch {
                            if (Monitor.state.value.role != null) {
                                stop()
                                Monitor.state.first { it.role == null }
                            }
                            choose(if (role == Role.PARENT) Role.BABY else Role.PARENT,false)
                        }
                    }
                    Page.ADVANCED -> Panel {
                        MenuRow(R.string.audio,Icons.Default.Edit) { go(Page.AUDIO) }
                        MenuRow(R.string.manual_title,Icons.Default.Settings) { go(Page.MANUAL) }
                    }
                    Page.MANUAL -> ManualConnection()
                    Page.HELP -> Panel {
                        MenuRow(R.string.checks,Icons.Default.CheckCircle,stringResource(R.string.help_checks)) { go(Page.CHECKS) }
                        if (!active) MenuRow(R.string.local_test,Icons.Default.PlayArrow,stringResource(R.string.audio_test_help)) { go(Page.LOCAL) }
                        MenuRow(R.string.diagnostics,Icons.Default.Info,stringResource(R.string.diagnostics_help)) { go(Page.DIAGNOSTICS) }
                    }
                    Page.CHECKS -> Checklist(activity, role ?: Role.PARENT,snapshot,checks) { checks = it }
                    Page.DIAGNOSTICS -> Diagnostics(activity,snapshot,role)
                    Page.LOCAL -> if (!active && role != null) LocalAudioPanel(back)
                    Page.LISTEN, Page.AUDIO -> Listening(snapshot,page)
                    Page.SOUNDS -> AlertSounds(activity,snapshot.alarm)
                    Page.ALERTS -> {
                        AlertControls(activity,snapshot,go)
                        Listening(snapshot,page)
                    }
                    Page.PAIR -> if (role != null) PairPanel(role,activity,go)
                }
            }
        }
    }
}

fun Role.label() = if (this == Role.BABY) R.string.baby else R.string.parent

@Composable
fun Home(paired: Set<Role>, select: (Role) -> Unit) {
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.home_title),style = MaterialTheme.typography.headlineLarge)
    WifiWarning()
    for (role in Role.entries.sortedByDescending { it in paired }) {
        val baby = role == Role.BABY
        Surface(onClick = { select(role) },shape = cardShape, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.background(role.color().copy(alpha = .14f),control).padding(12.dp)) {
                        Symbol(if (baby) Glyph.MIC else Glyph.SPEAKER, role.color(), 28.dp)
                    }
                    Text(stringResource(role.label()),Modifier.weight(1f),style = MaterialTheme.typography.titleLarge)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint = role.color())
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
fun AppHeader(title: Int,back: (() -> Unit)?,settings: (() -> Unit)?, name: String = "", role: Role? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
        } else Image(painterResource(R.drawable.monitor_mark),null,Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(name.ifBlank { stringResource(title) },style = MaterialTheme.typography.headlineMedium)
            if (role != null) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Symbol(if (role == Role.BABY) Glyph.MIC else Glyph.SPEAKER,role.color(),16.dp)
                Text(stringResource(role.label()),style = MaterialTheme.typography.titleMedium,color = role.color())
            }
        }
        if (settings != null) IconButton(onClick = settings) {
            Icon(Icons.Default.Settings,stringResource(R.string.prefs),tint = MaterialTheme.colorScheme.primary)
        }
    }
}
