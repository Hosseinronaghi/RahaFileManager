package ir.raha.filemanager

import kotlinx.coroutines.launch
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var root by remember { mutableStateOf<DocumentFile?>(null) }
            var current by remember { mutableStateOf<DocumentFile?>(null) }
            var error by remember { mutableStateOf("") }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) {
                    try {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        root = DocumentFile.fromTreeUri(this, uri)
                        current = root
                        error = ""
                    } catch (e: Exception) { error = e.localizedMessage ?: "خطای دسترسی" }
                }
            }
            MaterialTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Raha File Manager", style = MaterialTheme.typography.headlineMedium)
                    Text("نسخه آزمایشی — مرور فایل‌های مجاز")
                    Button(onClick = { picker.launch(null) }) { Text("انتخاب پوشه با مجوز سیستم") }
                    AdbPanel()
                    Text("Android/data: دسترسی تضمین‌شده نیست.")
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                    val folder = current
                    if (folder != null) {
                        Text("پوشه: ${folder.name ?: "نامشخص"}")
                        if (folder.uri != root?.uri) TextButton(onClick = { current = root }) { Text("بازگشت به پوشه اصلی") }
                        val entries = remember(folder.uri) {
                            try { folder.listFiles().sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name }) }
                            catch (e: Exception) { emptyList() }
                        }
                        LazyColumn(Modifier.height(300.dp)) {
                            items(entries, key = { it.uri.toString() }) { file ->
                                ListItem(
                                    headlineContent = { Text(file.name ?: "بدون نام") },
                                    supportingContent = { Text(if (file.isDirectory) "پوشه" else "فایل — ${file.length()} بایت") },
                                    modifier = Modifier.clickable {
                                        if (file.isDirectory) current = file
                                        else {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(file.uri, file.type ?: "*/*")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                startActivity(Intent.createChooser(intent, "باز کردن فایل"))
                                            } catch (e: Exception) { error = e.localizedMessage ?: "برنامه‌ای برای باز کردن فایل وجود ندارد" }
                                        }
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdbPanel() {
    var pairingPort by remember { mutableStateOf("") }
    var debugPort by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("ADB: قطع") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var manager by remember { mutableStateOf(lazy { AdbDiagnostics() }) }
    DisposableEffect(Unit) { onDispose { if (manager.isInitialized()) runCatching { manager.value.close() } } }
    fun run(task: () -> String) {
        busy = true
        scope.launch {
            try { status = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { task() } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = "خطا: ${e.javaClass.simpleName}" }
            finally { busy = false }
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    PortDiscovery(context, !busy && !connected, { pairingPort = it.toString() }, { debugPort = it.toString() })
    OutlinedTextField(pairingPort, { pairingPort = it }, label = { Text("پورت Pairing") }, singleLine = true)
    OutlinedTextField(code, { code = it }, label = { Text("کد شش رقمی") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Button(enabled = !busy && !connected && (pairingPort.toIntOrNull() ?: 0) in 1..65535 && code.matches(Regex("[0-9]{6}")), onClick = { val c = code; val p = pairingPort; code = ""; run { "Pairing: ${manager.value.pairLocal(p.toInt(), c)}" } }) { Text("جفت‌سازی") }
    OutlinedTextField(debugPort, { debugPort = it }, label = { Text("پورت Wireless debugging") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy && !connected && (debugPort.toIntOrNull() ?: 0) in 1..65535, onClick = {
            val p = debugPort.toInt()
            busy = true
            scope.launch {
                try {
                    connected = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { manager.value.connectLocal(p) }
                    status = if (connected) "ADB: متصل" else "ADB: اتصال ناموفق"
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { status = "خطای اتصال: ${e.javaClass.simpleName}" }
                finally { busy = false }
            }
        }) { Text("اتصال") }
        Button(enabled = !busy && connected, onClick = { run { manager.value.probe() } }) { Text("آزمون خواندن") }
    }
    OutlinedButton(enabled = !busy && manager.isInitialized(), onClick = {
        busy = true
        scope.launch {
            try {
                val old = manager
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { old.value.close() }
                manager = lazy { AdbDiagnostics() }
                connected = false
                status = "ADB: قطع"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = "خطای قطع اتصال: ${e.javaClass.simpleName}" }
            finally { busy = false }
        }
    }) { Text("قطع اتصال") }
    Text(status, modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()))
    if (connected) AdbBrowser(manager.value, busy)
}

@Composable
private fun AdbBrowser(manager: AdbDiagnostics, connectionBusy: Boolean) {
    var path by remember { mutableStateOf("/sdcard/Android/data") }
    var entries by remember { mutableStateOf(emptyList<AdbDiagnostics.Entry>()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(manager, path, refresh, connectionBusy) {
        if (connectionBusy) return@LaunchedEffect
        loading = true
        entries = emptyList()
        error = ""
        try {
            entries = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                manager.listFolder(path).sortedWith(compareByDescending<AdbDiagnostics.Entry> { it.directory }.thenBy { it.name })
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = "خواندن پوشه ناموفق: ${e.javaClass.simpleName}" }
        finally { loading = false }
    }
    Row {
        TextButton(enabled = !loading && !connectionBusy, onClick = { path = "/sdcard/Android/data" }) { Text("Data") }
        TextButton(enabled = !loading && !connectionBusy, onClick = { path = "/sdcard/Android/obb" }) { Text("OBB") }
        TextButton(enabled = !loading && !connectionBusy, onClick = { refresh++ }) { Text("بازخوانی") }
    }
    Text(path)
    if (path.count { it == '/' } > 3) {
        TextButton(enabled = !loading && !connectionBusy, onClick = { path = path.substringBeforeLast('/') }) { Text("پوشه بالاتر") }
    }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    if (!loading && error.isEmpty() && entries.isEmpty()) Text("پوشه خالی است")
    LazyColumn(Modifier.height(260.dp)) {
        items(entries) { entry ->
            ListItem(headlineContent = { Text(entry.name) },
                supportingContent = { Text(if (entry.directory) "پوشه" else "فایل") },
                modifier = Modifier.clickable(enabled = entry.directory && !loading && !connectionBusy) {
                    path += "/" + entry.name
                })
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun PortDiscovery(context: android.content.Context, enabled: Boolean, onPair: (Int) -> Unit, onConnect: (Int) -> Unit) {
    var scanning by remember { mutableStateOf(false) }
    val pairCallback by rememberUpdatedState(onPair)
    val connectCallback by rememberUpdatedState(onConnect)
    DisposableEffect(scanning) {
        val nsd = context.getSystemService(android.net.nsd.NsdManager::class.java)
        val listeners = mutableListOf<android.net.nsd.NsdManager.DiscoveryListener>()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val active = java.util.concurrent.atomic.AtomicBoolean(true)
        if (scanning && nsd != null) {
            for (type in listOf("_adb-tls-pairing._tcp.", "_adb-tls-connect._tcp.")) {
                val listener = object : android.net.nsd.NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onServiceLost(serviceInfo: android.net.nsd.NsdServiceInfo) {}
                    override fun onServiceFound(serviceInfo: android.net.nsd.NsdServiceInfo) {
                        runCatching {
                            nsd.resolveService(serviceInfo, object : android.net.nsd.NsdManager.ResolveListener {
                                override fun onResolveFailed(info: android.net.nsd.NsdServiceInfo, errorCode: Int) {}
                                override fun onServiceResolved(info: android.net.nsd.NsdServiceInfo) {
                                    val host = info.host ?: return
                                    val local = host.isLoopbackAddress || runCatching {
                                        java.net.NetworkInterface.getByInetAddress(host) != null
                                    }.getOrDefault(false)
                                    if (local && info.port in 1..65535) handler.post {
                                        if (active.get()) {
                                            if (type.contains("pairing")) pairCallback(info.port) else connectCallback(info.port)
                                        }
                                    }
                                }
                            })
                        }
                    }
                }
                runCatching { nsd.discoverServices(type, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, listener) }
                    .onSuccess { listeners.add(listener) }
            }
            handler.postDelayed({ if (active.get()) scanning = false }, 15000)
        }
        onDispose {
            active.set(false)
            handler.removeCallbacksAndMessages(null)
            listeners.forEach { listener -> runCatching { nsd?.stopServiceDiscovery(listener) } }
        }
    }
    OutlinedButton(enabled = enabled, onClick = { scanning = !scanning }) {
        Text(if (scanning) "توقف جست‌وجو" else "شناسایی خودکار پورت‌ها")
    }
    if (scanning) Text("جست‌وجوی سرویس محلی؛ ورود دستی پورت نیز ممکن است.")
}
