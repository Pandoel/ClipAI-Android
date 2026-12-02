package com.example.clipai

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

// Emulator: http://10.0.2.2:8000
// Physical Android phone: use your computer's LAN IP, e.g. http://192.168.1.10:8000
private const val API_BASE_URL = "http://10.0.2.2:8000"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ClipAIApp() }
    }
}

@Composable
fun ClipAIApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var clipLength by remember { mutableIntStateOf(45) }
    var subtitles by remember { mutableStateOf(true) }
    var vertical by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("Pilih video yang kamu miliki atau berhak edit.") }
    var busy by remember { mutableStateOf(false) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selectedUri = uri
        resultUri = null
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            status = "Video siap diproses."
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF9B7BFF), secondary = Color(0xFFB7A2FF),
        background = Color(0xFF090B10), surface = Color(0xFF171923)
    )) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF090B10)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF7149EA), modifier = Modifier.size(46.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.ContentCut, null, tint = Color.White) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("ClipAI", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        Text("AI VIDEO GENERATOR", color = Color(0xFF9296A5), fontSize = 10.sp, letterSpacing = 1.5.sp)
                    }
                    AssistChip(onClick = {}, label = { Text("BETA") })
                }

                Column(Modifier.fillMaxWidth().background(Color(0xFF171522), RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Long video.", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Short clips.", color = Color(0xFFA78BFA), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Ubah video panjang menjadi klip pendek dengan bantuan AI.", color = Color(0xFFB8B4C5), fontSize = 14.sp)
                }

                Text("Pilih video", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                    Icon(Icons.Default.VideoLibrary, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (selectedUri == null) "Pilih video dari perangkat" else "Ganti video")
                }
                Text(selectedUri?.lastPathSegment ?: "Belum ada video dipilih", color = Color(0xFF9DA2B2), fontSize = 12.sp)

                Text("Durasi klip", color = Color.White, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 45, 60).forEach { seconds ->
                        FilterChip(selected = clipLength == seconds, onClick = { clipLength = seconds }, label = { Text("$seconds detik") })
                    }
                }

                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF171923))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SettingRow("Subtitle otomatis", "Transkripsi dan caption dari audio", subtitles) { subtitles = it }
                        HorizontalDivider(color = Color(0xFF30313D))
                        SettingRow("Auto crop 9:16", "Format Shorts, Reels, dan TikTok", vertical) { vertical = it }
                        HorizontalDivider(color = Color(0xFF30313D))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("AI pilih momen terbaik", color = Color.White, fontWeight = FontWeight.Medium)
                                Text("Ranking momen dari isi percakapan", color = Color(0xFF9DA2B2), fontSize = 11.sp)
                            }
                            AssistChip(onClick = {}, label = { Text("ON") })
                        }
                    }
                }

                Button(
                    onClick = {
                        val uri = selectedUri ?: return@Button
                        busy = true
                        status = "Mengunggah dan memproses video…"
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { uploadVideo(context, uri, clipLength, subtitles, vertical) }
                                resultUri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".provider", file)
                                status = "Selesai! Arsip klip berhasil dibuat."
                            } catch (e: Exception) {
                                status = "Gagal: ${e.message ?: "Periksa koneksi dan alamat backend."}"
                            } finally { busy = false }
                        }
                    },
                    enabled = selectedUri != null && !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7149EA))
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(Icons.Default.AutoAwesome, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "Memproses…" else "Generate clips")
                }

                Text(status, color = Color(0xFFB8B4C5), fontSize = 13.sp)
                resultUri?.let { uri ->
                    OutlinedButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Bagikan hasil ClipAI"))
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Bagikan / simpan ZIP hasil")
                    }
                }
                Text("Catatan: ClipAI memproses file video lokal. Tempel link YouTube saja tidak mengunduh video. Gunakan file yang kamu miliki atau punya izin untuk edit.", color = Color(0xFF777D8D), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color(0xFF9DA2B2), fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun uploadVideo(
    context: android.content.Context, uri: Uri, seconds: Int, subtitles: Boolean, vertical: Boolean
): java.io.File {
    val boundary = "----ClipAI${UUID.randomUUID()}"
    val connection = (URL("$API_BASE_URL/api/process").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        doOutput = true
        connectTimeout = 30000
        readTimeout = 30 * 60 * 1000
        setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
    }
    val output = connection.outputStream
    fun field(name: String, value: String) {
        output.write("--$boundary\r\n".toByteArray())
        output.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
    }
    field("clip_seconds", seconds.toString())
    field("subtitles", subtitles.toString())
    field("vertical", vertical.toString())
    val mime = context.contentResolver.getType(uri) ?: "video/mp4"
    output.write("--$boundary\r\n".toByteArray())
    output.write("Content-Disposition: form-data; name=\"video\"; filename=\"source.mp4\"\r\n".toByteArray())
    output.write("Content-Type: $mime\r\n\r\n".toByteArray())
    context.contentResolver.openInputStream(uri)?.use { input -> input.copyTo(output) } ?: error("Tidak bisa membaca video")
    output.write("\r\n--$boundary--\r\n".toByteArray())
    output.flush()
    output.close()

    val code = connection.responseCode
    if (code !in 200..299) {
        val error = connection.errorStream?.bufferedReader()?.readText() ?: "HTTP $code"
        connection.disconnect()
        error(error)
    }
    val target = java.io.File(context.cacheDir, "clipai_results.zip")
    connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
    connection.disconnect()
    return target
}
