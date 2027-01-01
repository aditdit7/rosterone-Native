package com.rosterk.app

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

private val P_NAVY = Color(0xFF1F3864)
private val P_BLUE = Color(0xFF1C7EE0)
private val P_MUTED = Color(0xFF6B7686)
private val P_RED = Color(0xFFB32020)
private val P_LINE = Color(0xFFDDE3EA)

private val P_LABEL = mapOf("name" to "Full name", "email" to "Email", "phone" to "Phone", "photo" to "Face photo")
private val P_STATUS = mapOf("pending" to "Waiting for admin", "approved" to "Approved", "denied" to "Denied")

/** My profile: same as the web Profile. Name, email, phone and the face photo are locked; the employee sends a change request to the admin. */
@Composable
fun ProfileDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var j by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var reload by remember { mutableStateOf(0) }
    var reqField by remember { mutableStateOf("") }
    var reqValue by remember { mutableStateOf("") }
    var reqNote by remember { mutableStateOf("") }
    var reqPhoto by remember { mutableStateOf<String?>(null) }
    var reqErr by remember { mutableStateOf("") }
    var camMode by remember { mutableStateOf("") } // "add" (first photo) or "req" (change request)
    var camUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(reload) {
        try {
            val d = Api.call("GET", "/api/profile/me")
            j = d; err = ""
            photo = if (d.optBoolean("photo")) Api.bytes("/api/profile/photo?_=" + System.currentTimeMillis())?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } else null
        } catch (e: ApiError) { err = e.message ?: "Could not open your profile." }
    }

    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null) {
            val s = shrinkJpeg(ctx, u, 480, 400_000)
            if (s == null) { if (camMode == "add") err = "This photo could not be used." else reqErr = "This photo could not be used." }
            else if (camMode == "add") {
                busy = true; err = ""
                scope.launch {
                    try { Api.call("POST", "/api/profile/photo", JSONObject().put("photo", s)); reload++ }
                    catch (e: ApiError) { err = e.message ?: "Could not save the photo." }
                    finally { busy = false }
                }
            } else { reqPhoto = s; reqErr = "" }
        }
    }
    fun takePhoto(mode: String) {
        camMode = mode
        val f = File(ctx.cacheDir, "face_" + System.currentTimeMillis() + ".jpg")
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f); camUri = u; cam.launch(u)
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) {
        Column(Modifier.fillMaxSize().background(Color(0xFFF3F6FA)).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("My profile", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = P_NAVY, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Close") }
            }
            val d = j
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                if (d == null) { Text(if (err.isNotEmpty()) err else "Loading…", color = if (err.isNotEmpty()) P_RED else P_MUTED); return@Column }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val pb = photo
                    if (pb != null) Image(pb, null, modifier = Modifier.size(120.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    else Box(Modifier.size(120.dp).clip(CircleShape).background(Color(0xFFEAEFF5)), contentAlignment = Alignment.Center) { Text("No photo", color = P_MUTED, fontSize = 13.sp) }
                }
                if (!d.optBoolean("photo")) {
                    Spacer(Modifier.height(10.dp))
                    Text("A photo of your face is required.", color = P_RED, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { takePhoto("add") }, enabled = !busy, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(if (busy) "Saving…" else "Take a photo of your face", fontSize = 16.sp) }
                }
                if (err.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(err, color = P_RED, fontSize = 14.sp) }
                Spacer(Modifier.height(14.dp))
                Text("ID: " + d.optString("eid"), color = P_MUTED, fontSize = 14.sp)
                @Composable
                fun row(field: String, v: String) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((P_LABEL[field] ?: field) + "  \uD83D\uDD12", fontSize = 12.sp, color = P_MUTED)
                            Text(v.ifEmpty { "-" }, fontSize = 16.sp)
                        }
                        OutlinedButton(onClick = { reqField = field; reqValue = ""; reqNote = ""; reqPhoto = null; reqErr = "" }, shape = RoundedCornerShape(10.dp)) { Text("Request change", fontSize = 13.sp) }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(P_LINE))
                }
                row("name", d.optString("name")); row("email", d.optString("email")); row("phone", d.optString("phone"))
                if (d.optBoolean("photo")) row("photo", "Photo on file")
                Spacer(Modifier.height(8.dp))
                Text("These details are locked. To change one, send a request. Your admin will review it.", fontSize = 13.sp, color = P_MUTED)
                val rq = d.optJSONArray("reqs")
                if (rq != null && rq.length() > 0) {
                    Spacer(Modifier.height(14.dp))
                    Text("My requests", fontWeight = FontWeight.SemiBold)
                    for (i in 0 until rq.length()) {
                        val r = rq.getJSONObject(i)
                        val v = r.optString("value")
                        Text((P_LABEL[r.optString("field")] ?: r.optString("field")) + (if (v.isNotEmpty()) ": $v" else "") + "  ·  " + (P_STATUS[r.optString("status")] ?: r.optString("status")), fontSize = 14.sp, modifier = Modifier.padding(vertical = 5.dp))
                    }
                }
            }
        }
    }

    if (reqField.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { if (!busy) reqField = "" },
            title = { Text("Change request: " + (P_LABEL[reqField] ?: reqField)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (reqField == "photo") {
                        OutlinedButton(onClick = { takePhoto("req") }, modifier = Modifier.fillMaxWidth()) { Text(if (reqPhoto == null) "Take a new face photo" else "Photo taken. Retake") }
                    } else {
                        OutlinedTextField(value = reqValue, onValueChange = { reqValue = it }, label = { Text("New " + (P_LABEL[reqField] ?: "value").lowercase()) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = if (reqField == "email") KeyboardType.Email else if (reqField == "phone") KeyboardType.Phone else KeyboardType.Text))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = reqNote, onValueChange = { reqNote = it }, label = { Text("Reason for the change") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    if (reqErr.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(reqErr, color = P_RED, fontSize = 14.sp) }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true; reqErr = ""
                    scope.launch {
                        try {
                            val b = JSONObject().put("field", reqField).put("value", if (reqField == "photo") "" else reqValue).put("note", reqNote)
                            if (reqField == "photo") b.put("photo", reqPhoto ?: "")
                            Api.call("POST", "/api/profile/request", b)
                            reqField = ""; reload++
                        } catch (e: ApiError) { reqErr = e.message ?: "Could not send." }
                        finally { busy = false }
                    }
                }) { Text(if (busy) "Sending…" else "Send request") }
            },
            dismissButton = { TextButton(onClick = { reqField = "" }, enabled = !busy) { Text("Cancel") } }
        )
    }
}
