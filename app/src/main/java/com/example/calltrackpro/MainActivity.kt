package com.example.calltrackpro

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

data class TrackedCall(
    val logId: Long,
    val number: String,
    val date: Long,
    val durationSeconds: Long,
    val status: String = "Not updated",
    val feedback: String = "",
    val followUp: Long? = null
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { CallTrackApp() } }
    }
}

private class CallStore(context: Context) {
    private val prefs = context.getSharedPreferences("calltrack_records", Context.MODE_PRIVATE)

    fun all(): List<TrackedCall> {
        val arr = JSONArray(prefs.getString("records", "[]"))
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                TrackedCall(
                    logId = o.getLong("id"),
                    number = o.getString("number"),
                    date = o.getLong("date"),
                    durationSeconds = o.getLong("duration"),
                    status = o.optString("status", "Not updated"),
                    feedback = o.optString("feedback", ""),
                    followUp = if (o.isNull("followUp")) null else o.optLong("followUp")
                )
            }.getOrNull()
        }.sortedByDescending { it.date }
    }

    fun save(calls: List<TrackedCall>) {
        val arr = JSONArray()
        calls.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.logId); put("number", c.number); put("date", c.date)
                put("duration", c.durationSeconds); put("status", c.status)
                put("feedback", c.feedback)
                put("followUp", c.followUp ?: JSONObject.NULL)
            })
        }
        prefs.edit().putString("records", arr.toString()).apply()
    }
}

private fun syncSuccessfulOutgoingCalls(context: Context, store: CallStore): Int {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG)
        != PackageManager.PERMISSION_GRANTED) return 0

    val existing = store.all().associateBy { it.logId }.toMutableMap()
    val projection = arrayOf(
        CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE,
        CallLog.Calls.DURATION, CallLog.Calls.TYPE
    )
    val cursor = context.contentResolver.query(
        CallLog.Calls.CONTENT_URI, projection, null, null,
        "${CallLog.Calls.DATE} DESC"
    ) ?: return 0

    var added = 0
    cursor.use {
        val idCol = it.getColumnIndexOrThrow(CallLog.Calls._ID)
        val numberCol = it.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
        val dateCol = it.getColumnIndexOrThrow(CallLog.Calls.DATE)
        val durationCol = it.getColumnIndexOrThrow(CallLog.Calls.DURATION)
        val typeCol = it.getColumnIndexOrThrow(CallLog.Calls.TYPE)
        while (it.moveToNext()) {
            val type = it.getInt(typeCol)
            val duration = it.getLong(durationCol)
            // Only completed outgoing calls with a positive connected duration.
            if (type == CallLog.Calls.OUTGOING_TYPE && duration > 0) {
                val id = it.getLong(idCol)
                if (!existing.containsKey(id)) {
                    existing[id] = TrackedCall(
                        id, it.getString(numberCol) ?: "Unknown",
                        it.getLong(dateCol), duration
                    )
                    added++
                }
            }
        }
    }
    store.save(existing.values.toList())
    return added
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallTrackApp() {
    val context = LocalContext.current
    val store = remember { CallStore(context) }
    var calls by remember { mutableStateOf(store.all()) }
    var number by remember { mutableStateOf("") }
    var permissionMessage by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<TrackedCall?>(null) }
    var status by remember { mutableStateOf("Interested") }
    var feedback by remember { mutableStateOf("") }
    var followUp by remember { mutableStateOf("") }

    fun refresh() {
        syncSuccessfulOutgoingCalls(context, store)
        calls = store.all()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.READ_CALL_LOG] == true) {
            permissionMessage = "Call-log access enabled."
            refresh()
        } else {
            permissionMessage = "Call-log permission is needed for automatic tracking."
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { out ->
                    out.write("Phone Number,Call Date,Duration Seconds,Response,Feedback,Follow-up Date\n")
                    calls.forEach { c ->
                        val safe = { s: String -> "\"" + s.replace("\"", "\"\"") + "\"" }
                        val follow = c.followUp?.let { DateFormat.getDateInstance().format(Date(it)) } ?: ""
                        out.write(listOf(
                            safe(c.number), safe(DateFormat.getDateTimeInstance().format(Date(c.date))),
                            c.durationSeconds.toString(), safe(c.status), safe(c.feedback), safe(follow)
                        ).joinToString(",") + "\n")
                    }
                }
                permissionMessage = "CSV export created."
            }.onFailure { permissionMessage = "Export failed: ${it.message}" }
        }
    }

    LaunchedEffect(Unit) {
        val readGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        if (readGranted) refresh()
        else permissionMessage = "Enable call-log permission to start automatic tracking."
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CallTrack Pro", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { refresh() }) { Icon(Icons.Default.Refresh, "Refresh") }
                    IconButton(onClick = { exportLauncher.launch("calltrack-export.csv") }) {
                        Icon(Icons.Default.Download, "Export CSV")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                if (permissionMessage.isNotBlank()) {
                    Text(permissionMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
                Button(onClick = {
                    permissionLauncher.launch(arrayOf(
                        Manifest.permission.READ_CALL_LOG,
                        Manifest.permission.CALL_PHONE
                    ))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant call permissions")
                }
            }
            item {
                val responded = calls.count { it.status != "Not updated" && it.status != "No response" }
                val feedbackCount = calls.count { it.feedback.isNotBlank() }
                val pending = calls.count { it.followUp != null && it.followUp!! >= dayStart() }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Calling dashboard", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Metric("Successful calls", calls.size.toString())
                            Metric("Responded", responded.toString())
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Metric("Feedback", feedbackCount.toString())
                            Metric("Follow-ups", pending.toString())
                        }
                    }
                }
            }
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Call from CallTrack", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = number, onValueChange = { number = it },
                            label = { Text("Phone number") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth(), singleLine = true
                        )
                        Button(
                            onClick = {
                                val clean = number.trim()
                                if (clean.isNotEmpty()) {
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                                        context.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:${Uri.encode(clean)}")))
                                    } else {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_CALL_LOG))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Call, null); Spacer(Modifier.width(8.dp)); Text("Call number")
                        }
                        Text("The call is logged after it ends and appears in Android's call history with a positive duration.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Successful calls", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { refresh() }) { Text("Sync now") }
                }
            }
            if (calls.isEmpty()) {
                item { Text("No successful outgoing calls found yet. Make a call, then sync after it ends.") }
            }
            items(calls, key = { it.logId }) { call ->
                Card(onClick = {
                    selected = call
                    status = call.status
                    feedback = call.feedback
                    followUp = call.followUp?.let { DateFormat.getDateInstance().format(Date(it)) } ?: ""
                }) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(call.number, fontWeight = FontWeight.Bold)
                            Text(call.status, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(DateFormat.getDateTimeInstance().format(Date(call.date)), style = MaterialTheme.typography.bodySmall)
                        Text("Connected duration: ${call.durationSeconds / 60}m ${call.durationSeconds % 60}s", style = MaterialTheme.typography.bodySmall)
                        if (call.feedback.isNotBlank()) Text("Feedback: ${call.feedback}", style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        call.followUp?.let { Text("Follow-up: ${DateFormat.getDateInstance().format(Date(it))}", style = MaterialTheme.typography.bodySmall) }
                        Text("Tap to update response and notes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }

    selected?.let { call ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Update ${call.number}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Response")
                    var expanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                        OutlinedTextField(
                            value = status, onValueChange = {}, readOnly = true,
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }
                        )
                        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            listOf("Interested", "Not interested", "Call back", "No response", "Customer", "Other").forEach { option ->
                                DropdownMenuItem(text = { Text(option) }, onClick = { status = option; expanded = false })
                            }
                        }
                    }
                    OutlinedTextField(
                        value = feedback, onValueChange = { feedback = it },
                        label = { Text("Feedback / notes") }, modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    OutlinedTextField(
                        value = followUp, onValueChange = { followUp = it },
                        label = { Text("Follow-up date (dd/MM/yyyy)") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = runCatching {
                        val parts = followUp.trim().split("/")
                        if (parts.size == 3) {
                            java.util.Calendar.getInstance().apply {
                                set(parts[2].toInt(), parts[1].toInt() - 1, parts[0].toInt(), 9, 0, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }.timeInMillis
                        } else null
                    }.getOrNull()
                    val updated = calls.map {
                        if (it.logId == call.logId) it.copy(status = status, feedback = feedback.trim(), followUp = parsed) else it
                    }
                    store.save(updated); calls = store.all(); selected = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
    }
}

private fun dayStart(): Long = java.util.Calendar.getInstance().apply {
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis
