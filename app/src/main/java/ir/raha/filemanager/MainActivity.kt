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
                    Text("نسخه آزمایشی 0.2.0 — مرور فایل‌های مجاز")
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
    val scope = rememberCoroutineScope()
    val manager = remember { lazy { AdbDiagnostics() } }
    DisposableEffect(Unit) { onDispose { if (manager.isInitialized()) runCatching { manager.value.close() } } }
    fun run(task: () -> String) {
        busy = true
        scope.launch {
            try { status = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { task() } }
            catch (e: Exception) { status = "خطا: ${e.javaClass.simpleName}: ${e.message}" }
            finally { busy = false }
        }
    }
    OutlinedTextField(pairingPort, { pairingPort = it }, label = { Text("پورت Pairing") }, singleLine = true)
    OutlinedTextField(code, { code = it }, label = { Text("کد شش رقمی") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    Button(enabled = !busy, onClick = { val c = code; val p = pairingPort; code = ""; run { "Pairing: ${manager.value.pairLocal(p.toInt(), c)}" } }) { Text("جفت‌سازی") }
    OutlinedTextField(debugPort, { debugPort = it }, label = { Text("پورت Wireless debugging") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy, onClick = { val p = debugPort; run { "Connection: ${manager.value.connectLocal(p.toInt())}" } }) { Text("اتصال") }
        Button(enabled = !busy, onClick = { run { manager.value.probe() } }) { Text("آزمون خواندن") }
    }
    Text(status, modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()))
}
