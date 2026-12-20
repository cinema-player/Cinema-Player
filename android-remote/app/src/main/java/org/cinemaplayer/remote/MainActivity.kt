package org.cinemaplayer.remote

import android.os.Bundle
import android.widget.Toast
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = PairingStore(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var pairing by remember { mutableStateOf(store.load()) }
                var status by remember { mutableStateOf<JSONObject?>(null) }
                var error by rememberSaveable { mutableStateOf("") }
                var manual by remember { mutableStateOf(false) }
                var address by remember { mutableStateOf("") }
                var scanGeneration by remember { mutableIntStateOf(0) }
                var playlist by remember { mutableStateOf(false) }
                var busy by remember { mutableStateOf(false) }
                var confirmation by remember { mutableStateOf<(() -> Unit)?>(null) }
                val api = remember(pairing, scanGeneration) { pairing?.let(::RemoteApi) }
                val scope = rememberCoroutineScope()
                fun acceptAddress(raw: String) {
                    try {
                        pairing = Pairing.parse(raw)
                        status = null
                        error = "QR-Code / Adresse erkannt – Verbindung wird aufgebaut …"
                        scanGeneration++
                        Toast.makeText(this@MainActivity, "Adresse erkannt", Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                        error = "Ungültige Cinema-Player-Adresse"
                    }
                }
                val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
                    val raw = result.contents
                    if (raw.isNullOrBlank()) {
                        error = "Scanner beendet – kein QR-Inhalt zurückgegeben"
                        Toast.makeText(this@MainActivity, error, Toast.LENGTH_LONG).show()
                    } else acceptAddress(raw)
                }
                LaunchedEffect(api) {
                    if (api != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                        while (true) {
                            if (!busy) {
                                try {
                                    status = api.request()
                                    error = ""
                                    try { pairing?.let { store.save(it) } } catch (_: Exception) { error = "Verbunden – Koppelung konnte nicht gespeichert werden" }
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { status = null; error = when (e) {
                                    is SecurityException -> "Koppelung ungültig (HTTP 401) – neuen QR-Code scannen"
                                    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Zeitüberschreitung – Cinema-Player antwortet nicht"
                                    is java.net.ConnectException -> "Verbindung verweigert oder Server nicht erreichbar"
                                    is java.net.UnknownHostException -> "Serveradresse nicht auflösbar"
                                    is org.json.JSONException -> "Server liefert keine gültige JSON-Antwort"
                                    is IllegalArgumentException -> when (e.message) {
                                        "API-Adresse ungültig", "Token enthält unzulässige HTTP-Header-Zeichen", "HTTP-Anfrage konnte nicht erstellt werden" -> e.message.orEmpty()
                                        else -> "Ungültiger Parameter beim HTTP-Verbindungsaufbau"
                                    }
                                    is IllegalStateException -> "Cinema-Player meldet einen API-Fehler"
                                    else -> "Verbindungsfehler: ${e.javaClass.simpleName}"
                                } }
                            }
                            delay(500)
                        }
                    }
                }
                fun command(path: String, method: String = "POST", body: JSONObject? = null) {
                    if (api == null || status == null || busy) return
                    busy = true
                    scope.launch {
                        try { api.request(path, method, body); status = api.request(); error = "" }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = null; error = "Befehl fehlgeschlagen: ${e.message}" }
                        finally { busy = false }
                    }
                }
                val data = status
                val actions = data?.optJSONObject("actions") ?: JSONObject()
                val enabled = data != null && !busy
                val clip = data?.optJSONObject("clip") ?: JSONObject()
                val times = data?.optJSONObject("times") ?: JSONObject()
                val lights = data?.optJSONObject("lights") ?: JSONObject()
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (playlist) "Playlist" else "Cinema Player", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            TextButton(onClick = { playlist = !playlist }) { Text(if (playlist) "Zurück" else "Playlist") }
                        }
                        if (data == null) {
                            Text("Diagnose 0.1.2")
                            Text(error.ifBlank { if (pairing == null) "Nicht verbunden" else "Verbindung wird aufgebaut …" })
                            pairing?.let { Text("Server: ${it.origin}") }
                            Button(onClick = {
                                error = "Scanner gestartet – warte auf Ergebnis"
                                scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setOrientationLocked(false).setPrompt("Cinema Player QR-Code scannen").setBeepEnabled(true))
                            }) { Text("QR-Code scannen") }
                            TextButton(onClick = { manual = !manual }) { Text("Adresse manuell eingeben") }
                            if (manual) {
                                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Vollständiger Link aus Chrome") }, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                Button(onClick = { acceptAddress(address); address = ""; manual = false }) { Text("Verbinden") }
                            }
                        } else if (playlist) {
                            val rows = data.optJSONArray("playlist")
                            LazyColumn {
                                items((0 until (rows?.length() ?: 0)).mapNotNull { rows?.optJSONObject(it) }) { row ->
                                    TextButton(enabled = enabled && actions.optBoolean("set_program") && !row.optBoolean("missing") && !row.optBoolean("current"), onClick = {
                                        confirmation = { command("/api/program", body = JSONObject().put("index", row.optInt("index"))) }
                                    }) { Text("${row.optInt("index")+1} · ${row.optString("filename")}  ${row.optString("duration_label")}" + if (row.optBoolean("current")) " ▶" else if (row.optBoolean("played")) " ✓" else "") }
                                }
                            }
                        } else {
                            Text(clip.optString("filename", "Kein Film"), style = MaterialTheme.typography.headlineSmall)
                            LinearProgressIndicator(progress = { times.optDouble("progress", 0.0).toFloat().coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${times.optString("elapsed","--:--")} / ${times.optString("total","--:--")}")
                            Text("Rest: ${times.optString("remaining","--:--")} · Ende: ${times.optString("end","--:--")}")
                            Button(enabled = enabled && actions.optBoolean("resume"), onClick = { command("/api/resume") }, modifier = Modifier.fillMaxWidth()) { Text(if (data.optString("state") == "OFF") "Start" else "Weiter") }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("pause" to "Pause", "still" to "Standbild", "stop" to "Stop").forEach { (key, label) ->
                                    OutlinedButton(modifier = Modifier.weight(1f), enabled = enabled && actions.optBoolean(key), onClick = {
                                        if (actions.optBoolean("confirm_transport", true)) confirmation = { command("/api/$key") } else command("/api/$key")
                                    }) { Text(label) }
                                }
                            }
                            if (!clip.optBoolean("is_image") && actions.optBoolean("volume", true)) {
                                var draft by remember { mutableStateOf<Float?>(null) }
                                val volume = draft ?: data.optDouble("volume", 0.0).toFloat()
                                Text("Lautstärke: ${volume.toInt()}")
                                Slider(value = volume.coerceIn(0f,100f), onValueChange = { draft = it }, valueRange = 0f..100f, enabled = enabled, onValueChangeFinished = {
                                    draft?.let { command("/api/volume", "PUT", JSONObject().put("volume", it.toInt())) }; draft = null
                                })
                            }
                            if (lights.optBoolean("enabled")) {
                                Text("Lichtsteuerung")
                                val scenes = lights.optJSONArray("scenes")
                                for (i in 0 until (scenes?.length() ?: 0)) {
                                    val scene = scenes?.optJSONObject(i) ?: continue
                                    val id = scene.optString("id")
                                    OutlinedButton(enabled = enabled, onClick = { command("/api/lights", body = JSONObject().put("preset", id)) }, modifier = Modifier.fillMaxWidth()) {
                                        Text(scene.optString("name") + if (id == lights.optString("preset")) if (lights.optBoolean("fading")) " …" else " ✓" else "")
                                    }
                                }
                            }
                        }
                    }
                }
                confirmation?.let { action ->
                    AlertDialog(onDismissRequest = { confirmation = null }, title = { Text("Aktion bestätigen") }, confirmButton = { TextButton(onClick = { confirmation = null; action() }) { Text("Ja") } }, dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Nein") } })
                }
            }
        }
    }
}
