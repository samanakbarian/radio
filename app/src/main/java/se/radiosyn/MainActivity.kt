package se.radiosyn

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import se.radiosyn.data.Prefs
import se.radiosyn.guard.GuardService
import se.radiosyn.ui.*

val startTab = MutableStateFlow<String?>(null)

object Perms {
    val needed: Array<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT) }
        if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.NEARBY_WIFI_DEVICES); add(Manifest.permission.POST_NOTIFICATIONS) }
    }.toTypedArray()

    fun missing(ctx: Context) = needed.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startTab.value = intent?.getStringExtra("tab")
        setContent { RadiosynTheme { App() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startTab.value = intent.getStringExtra("tab")
    }

    override fun onStart() {
        super.onStart()
        Hub.start(this)
        if (Prefs.guardOn(this) && !GuardService.running.value) runCatching { GuardService.start(this) }
    }
    override fun onStop() { super.onStop(); Hub.stop() }
}

private val tabs = listOf("📡 Radar", "🛡️ Skydd", "📶 WiFi", "🔵 Bluetooth", "🗼 Mobilnät", "🛰️ Satelliter", "🔒 Trafik", "📈 Historik", "🧲 Fält")

@Composable
fun App() {
    val ctx = LocalContext.current
    var missing by remember { mutableStateOf(Perms.missing(ctx)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        missing = Perms.missing(ctx)
        Hub.restart(ctx)
    }
    LaunchedEffect(Unit) { if (missing.isNotEmpty()) permLauncher.launch(Perms.needed) }

    var locationOn by remember { mutableStateOf(true) }
    var btOn by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            locationOn = ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: true
            btOn = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled ?: true
            delay(3000)
        }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    val wanted by startTab.collectAsState()
    LaunchedEffect(wanted) { if (wanted == "skydd") { tab = 1; startTab.value = null } }
    Column(Modifier.fillMaxSize().background(Pal.bg).systemBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, top = 10.dp, end = 16.dp), verticalAlignment = Alignment.Bottom) {
            Text("Radiosyn", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Pal.text)
            Spacer(Modifier.width(8.dp))
            Text("det osynliga runt dig", fontSize = 13.sp, color = Pal.dim, modifier = Modifier.padding(bottom = 3.dp))
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Pal.bg, contentColor = Pal.text) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        if (missing.isNotEmpty()) Banner("Appen behöver behörigheter för att kunna lyssna på signalerna.", "Ge behörighet") {
            permLauncher.launch(Perms.needed)
        }
        if (!locationOn) Banner("Plats är avstängd. Android kräver den för att visa WiFi, master och satelliter (ingen position sparas eller skickas).", "Slå på") {
            ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
        if (!btOn) Banner("Bluetooth är avstängt.", "Slå på") {
            try { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) } catch (_: SecurityException) {
                ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> RadarScreen()
                1 -> ProtectScreen()
                2 -> WifiScreen()
                3 -> BluetoothScreen()
                4 -> CellScreen()
                5 -> GnssScreen()
                6 -> TrafficScreen()
                7 -> HistoryScreen()
                else -> FieldScreen()
            }
        }
    }
    DetailsLayer()
}

@Composable
private fun DetailsLayer() {
    DetailHost()
    CrashReport()
}

/** Visar felrapporten från förra kraschen, med en knapp för att kopiera den. */
@Composable
private fun CrashReport() {
    val ctx = LocalContext.current
    val file = remember { RadiosynApp.crashFile(ctx) }
    var text by remember { mutableStateOf(runCatching { if (file.exists()) file.readText() else null }.getOrNull()) }
    val t = text ?: return
    fun close() { runCatching { file.delete() }; text = null }
    AlertDialog(
        onDismissRequest = { close() },
        title = { Text("Appen kraschade förra gången") },
        text = {
            Column {
                Text("Kopiera felrapporten och skicka den till utvecklaren, så går felet att rätta.", fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    t, fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, lineHeight = 13.sp,
                    modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).background(Pal.surface).padding(8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Radiosyn felrapport", t))
                close()
            }) { Text("Kopiera") }
        },
        dismissButton = { TextButton(onClick = { close() }) { Text("Stäng") } },
    )
}

@Composable
private fun Banner(text: String, action: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Pal.dns.copy(alpha = 0.15f)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, fontSize = 13.sp, color = Pal.text, modifier = Modifier.weight(1f))
        TextButton(onClick = onClick) { Text(action, color = Pal.dns) }
    }
}
