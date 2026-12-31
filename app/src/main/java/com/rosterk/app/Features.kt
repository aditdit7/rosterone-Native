package com.rosterk.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val F_BLUE = Color(0xFF1C7EE0)
private val F_NAVY = Color(0xFF1F3864)
private val F_INK = Color(0xFF1B2430)
private val F_MUTED = Color(0xFF6B7686)
private val F_LINE = Color(0xFFDDE3EA)
private val F_RED = Color(0xFFB32020)
private val F_GREEN = Color(0xFF0A6B3A)

private fun JSONArray?.items(): List<JSONObject> {
    val a = this ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

/** "Report an incident": the server makes a one-time link to the incident form; it opens in the browser, like on the web. */
suspend fun openIncidentForm(ctx: Context): String? {
    return try {
        val j = Api.call("POST", "/api/clock/incident-link", JSONObject())
        val link = j.optString("link")
        if (link.isEmpty()) return "Could not open the incident form."
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(Api.BASE + link)))
        null
    } catch (e: ApiError) { e.message ?: "Could not open the incident form." }
    catch (e: Exception) { "Could not open the incident form." }
}

// ───────────────────────── WorkChat ─────────────────────────

@Composable
fun WorkChatTab(onUnread: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var msgs by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var canPost by remember { mutableStateOf(true) }
    var newOpen by remember { mutableStateOf(false) }

    suspend fun loadState() {
        try { state = Api.call("GET", "/api/chat/state", null, true); onUnread(state?.optInt("total") ?: 0); err = "" }
        catch (e: ApiError) { err = e.message ?: "Could not load WorkChat." }
        catch (e: Exception) { err = "Could not load WorkChat." }
    }
    suspend fun loadMsgs() {
        val c = cur ?: return
        try {
            val j = Api.call("GET", "/api/chat/msgs?c=" + Uri.encode(c), null, true)
            title = j.optString("title"); msgs = j.optJSONArray("msgs").items()
        } catch (e: Exception) { }
    }

    LaunchedEffect(cur) {
        while (true) {
            if (cur == null) loadState() else { loadMsgs(); loadState() }
            delay(if (cur == null) 12000 else 6000)
        }
    }

    val st = state
    if (st == null) {
        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            if (err.isEmpty()) CircularProgressIndicator() else Text(err, color = F_RED)
        }
        return
    }
    val me = st.optJSONObject("me")?.optString("username") ?: ""

    if (cur == null) {
        Text("WorkChat", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = F_INK)
        Spacer(Modifier.height(10.dp))
        val convs = st.optJSONArray("convs").items()
        if (convs.isEmpty()) Text("No conversations yet.", color = F_MUTED)
        for (c in convs) {
            val unread = c.optInt("unread")
            val last = c.optJSONObject("last")
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp).background(Color.White, RoundedCornerShape(12.dp))
                    .border(1.dp, F_LINE, RoundedCornerShape(12.dp))
                    .clickable { cur = c.optString("key"); msgs = emptyList(); canPost = c.optBoolean("canPost", true); title = c.optString("title") }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text((if (c.optString("kind") == "channel") "# " else "") + c.optString("title"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = F_INK)
                    if (last != null) Text(
                        (last.optString("by").takeIf { it.isNotEmpty() }?.let { "$it: " } ?: "") + last.optString("text"),
                        fontSize = 14.sp, color = F_MUTED, maxLines = 1
                    ) else Text("No messages yet", fontSize = 14.sp, color = F_MUTED)
                }
                if (unread > 0) Box(Modifier.background(Color(0xFFD64545), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("$unread", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        val contacts = st.optJSONArray("contacts").items()
        if (st.optBoolean("canSendAny") && contacts.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { newOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("New message") }
            if (newOpen) AlertDialog(
                onDismissRequest = { newOpen = false },
                title = { Text("Message to") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        for (c in contacts) Text(
                            c.optString("name") + "  ·  " + c.optString("role"),
                            fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable {
                                newOpen = false; cur = "dm:" + c.optString("username"); msgs = emptyList(); canPost = true; title = c.optString("name")
                            }.padding(vertical = 12.dp)
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { newOpen = false }) { Text("Cancel") } }
            )
        }
        if (!st.optBoolean("canSendAny")) {
            Spacer(Modifier.height(10.dp))
            Text("Sending messages is turned off for employees. You can read what your company posts here.", fontSize = 13.sp, color = F_MUTED)
        }
        return
    }

    // conversation
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { cur = null; scope.launch { loadState() } }) { Text("‹ Back", fontSize = 16.sp) }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = F_INK, modifier = Modifier.weight(1f), maxLines = 1)
    }
    Spacer(Modifier.height(6.dp))
    if (msgs.isEmpty()) Text("No messages yet.", color = F_MUTED)
    for (m in msgs) {
        val mine = m.optString("from") == me
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Column(
                Modifier.widthIn(max = 300.dp).background(if (mine) Color(0xFFDFF0E4) else Color.White, RoundedCornerShape(12.dp))
                    .border(1.dp, if (mine) Color(0xFFDFF0E4) else F_LINE, RoundedCornerShape(12.dp)).padding(10.dp)
            ) {
                Text((if (mine) "You" else m.optString("by")) + " · " + fmtTime(Instant.ofEpochMilli(m.optLong("t")).toString()), fontSize = 12.sp, color = F_MUTED)
                Text(m.optString("text"), fontSize = 16.sp, color = F_INK)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (err.isNotEmpty()) Text(err, color = F_RED, fontSize = 14.sp)
    if (canPost) Row(verticalAlignment = Alignment.Bottom) {
        OutlinedTextField(
            value = input, onValueChange = { if (it.length <= 1000) input = it }, modifier = Modifier.weight(1f),
            placeholder = { Text("Write a message…") }, maxLines = 4
        )
        Spacer(Modifier.width(8.dp))
        Button(
            enabled = !sending && input.isNotBlank(), onClick = {
                val t = input.trim(); sending = true; err = ""
                scope.launch {
                    try {
                        Api.call("POST", "/api/chat/send", JSONObject().put("c", cur).put("text", t))
                        input = ""; loadMsgs(); loadState()
                    } catch (e: ApiError) { err = e.message ?: "Could not send." }
                    catch (e: Exception) { err = "Could not send." }
                    sending = false
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = F_BLUE)
        ) { Text("Send") }
    } else Text("You cannot post here.", fontSize = 13.sp, color = F_MUTED)
}

// ───────────────────────── DAR (end of shift) ─────────────────────────

private class DarRow(val required: Boolean, time: String, text: String) {
    var time by mutableStateOf(time)
    var text by mutableStateOf(text)
}

private fun parseInstant(s: String): Long = try { Instant.parse(s).toEpochMilli() } catch (e: Exception) { 0L }
private fun hhmm(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "%02d:%02d".format(t.hour, t.minute)
}
private fun h12(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "${if (t.hour % 12 == 0) 12 else t.hour % 12}:%02d %s".format(t.minute, if (t.hour < 12) "AM" else "PM")
}

fun shrinkJpeg(ctx: Context, uri: Uri, maxDim: Int = 1280, maxBytes: Int = 1_100_000): String? {
    return try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / s > 2560 || o.outHeight / s > 2560) s *= 2
        val bm0 = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return null
        // respect the photo's rotation
        val rot = try {
            ctx.contentResolver.openInputStream(uri)?.use {
                when (androidx.exifinterface.media.ExifInterface(it).getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
                }
            } ?: 0f
        } catch (e: Throwable) { 0f }
        var bm: Bitmap = bm0
        val sc = minOf(1f, maxDim.toFloat() / maxOf(bm.width, bm.height))
        val m = android.graphics.Matrix(); m.postScale(sc, sc); if (rot != 0f) m.postRotate(rot)
        bm = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
        var q = 75
        var bytes: ByteArray
        do {
            val bo = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.JPEG, q, bo); bytes = bo.toByteArray(); q -= 10
        } while (bytes.size > maxBytes && q > 25)
        "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    } catch (e: Throwable) { null }
}

@Composable
fun DarFormDialog(need: JSONObject, onClose: () -> Unit, onSent: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val shiftId = need.optString("id")
    val inT = need.optString("inT")
    val startMs = if (inT.isNotEmpty() && inT != "null") parseInstant(inT) else try {
        LocalDate.parse(need.optString("date")).atTime(LocalTime.parse(need.optString("st"))).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (e: Exception) { System.currentTimeMillis() }
    val endMs = System.currentTimeMillis()

    // break intervals inside the shift
    val brk = need.optJSONArray("brk").items()
    val iv = ArrayList<LongArray>()
    run {
        var op = -1L
        for (p in brk) {
            val t = parseInstant(p.optString("t"))
            when (p.optString("k")) {
                "bstart", "pstart" -> op = t
                "bend", "pend" -> if (op >= 0) { iv.add(longArrayOf(op, t)); op = -1 }
            }
        }
        if (op >= 0) iv.add(longArrayOf(op, endMs))
    }
    val brkIn = iv.map { longArrayOf(maxOf(it[0], startMs), minOf(it[1], endMs)) }.filter { it[1] > it[0] }
    val workMin = maxOf(1L, Math.round((endMs - startMs - brkIn.sumOf { it[1] - it[0] }) / 60000.0))
    val nh = maxOf(1, Math.ceil(workMin / 60.0).toInt())
    fun realAt(w: Int): Long {
        var cur = startMs; var rem = w * 60000L
        for (v in brkIn) {
            if (cur >= v[1]) continue
            if (cur + rem <= v[0]) break
            rem -= maxOf(0L, v[0] - cur); cur = v[1]
        }
        return cur + rem
    }
    val rowTimes = remember { (0 until nh).map { realAt(it * 60) } }
    val rows = remember { mutableStateListOf<DarRow>().also { l -> rowTimes.forEach { l.add(DarRow(true, hhmm(it), "")) } } }
    var note by remember { mutableStateOf("") }
    val pics = remember { mutableStateListOf<String>() }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // pre-fill from the entries written during the shift and from the breaks
    LaunchedEffect(Unit) {
        val ent = ArrayList<Pair<Long, String>>()
        try {
            val j = Api.call("GET", "/api/clock/live", null, true)
            j.optJSONArray("entries").items().forEach { ent.add(parseInstant(it.optString("at")) to it.optString("text")) }
        } catch (e: Exception) { }
        val BL = mapOf("bstart" to "Started meal break.", "bend" to "Ended meal break.", "pstart" to "Started paid break.", "pend" to "Ended paid break.")
        brk.forEach { p -> BL[p.optString("k")]?.let { ent.add(parseInstant(p.optString("t")) to it) } }
        if (ent.isEmpty()) return@LaunchedEffect
        ent.sortBy { it.first }
        val by = HashMap<Int, MutableList<String>>()
        for ((at, tx) in ent) {
            var k = 0; rowTimes.forEachIndexed { i, v -> if (v <= at) k = i }
            by.getOrPut(k) { ArrayList() }.add(h12(at) + " - " + tx)
        }
        by.forEach { (k, l) -> if (k < rows.size && rows[k].text.isBlank()) rows[k].text = l.joinToString(" ") }
        note = "Your entries and breaks from this shift were filled in for you. Check them and add anything missing."
    }

    var camUri by remember { mutableStateOf<Uri?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        scope.launch {
            for (u in uris) {
                if (pics.size >= 5) { err = "Up to 5 photos."; break }
                val s = shrinkJpeg(ctx, u); if (s != null) pics.add(s) else err = "This photo could not be opened."
            }
        }
    }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = camUri
        if (ok && u != null && pics.size < 5) { val s = shrinkJpeg(ctx, u); if (s != null) pics.add(s) else err = "This photo could not be used." }
    }

    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) {
        Column(Modifier.fillMaxSize().background(Color(0xFFF3F6FA)).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("Daily Activity Report", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = F_INK)
                Text(
                    fmtDate(need.optString("date")) + "  " + fmtHm(need.optString("st")) + " – " + fmtHm(need.optString("en")) +
                        (need.optString("site").takeIf { it.isNotEmpty() && it != "null" }?.let { "\n$it" } ?: ""),
                    fontSize = 14.sp, color = F_MUTED
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Write what you did every hour of work (break time does not count), from " + h12(startMs) + " until now (" + nh +
                        " rows). Each line needs at least 20 characters. Add extra rows if something else happened. " + note,
                    fontSize = 13.sp, color = Color(0xFF5D677A)
                )
                Spacer(Modifier.height(8.dp))
                rows.forEachIndexed { i, r ->
                    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                        OutlinedTextField(
                            value = r.time, onValueChange = { if (!r.required && it.length <= 5) r.time = it }, readOnly = r.required,
                            modifier = Modifier.width(92.dp), singleLine = true, label = { Text("Time") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        Spacer(Modifier.width(6.dp))
                        OutlinedTextField(
                            value = r.text, onValueChange = { if (it.length <= 600) r.text = it }, modifier = Modifier.weight(1f),
                            label = { Text("Activity / observation") }, minLines = 2, maxLines = 6
                        )
                        if (!r.required) TextButton(onClick = { rows.removeAt(i) }) { Text("×", fontSize = 22.sp, color = F_RED) }
                    }
                }
                OutlinedButton(onClick = { rows.add(DarRow(false, "", "")) }) { Text("+ Add row") }
                Spacer(Modifier.height(14.dp))
                Text("Examples (tap to use)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = F_BLUE)
                val EX = listOf(
                    "Conducted routine foot patrol around the property.", "Monitored parking lot and building entrances.",
                    "Observed customer and employee activity.", "Checked emergency exits and restricted areas.",
                    "Maintained a visible security presence.", "Assisted store management with security-related matters."
                )
                for (e in EX) Text(
                    e, fontSize = 15.sp, color = F_INK,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).background(Color(0xFFE9EEF5), RoundedCornerShape(8.dp))
                        .clickable {
                            val r = rows.firstOrNull { it.text.isBlank() } ?: DarRow(false, "", "").also { rows.add(it) }
                            r.text = e; if (r.time.isBlank()) r.time = hhmm(System.currentTimeMillis())
                        }.padding(10.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text("Photos (up to 5, optional)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = F_INK)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                    pics.forEachIndexed { i, p ->
                        val bm = remember(p) {
                            val b = Base64.decode(p.substringAfter(","), Base64.DEFAULT)
                            BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap()
                        }
                        Box(Modifier.padding(end = 8.dp)) {
                            if (bm != null) Image(bm, null, contentScale = ContentScale.Crop, modifier = Modifier.size(76.dp).clip(RoundedCornerShape(8.dp)))
                            Box(
                                Modifier.align(Alignment.TopEnd).size(24.dp).background(F_RED, RoundedCornerShape(12.dp)).clickable { pics.removeAt(i) },
                                contentAlignment = Alignment.Center
                            ) { Text("×", color = Color.White, fontSize = 15.sp) }
                        }
                    }
                }
                if (pics.size < 5) Row {
                    OutlinedButton(onClick = {
                        val f = File(ctx.cacheDir, "dar_" + System.currentTimeMillis() + ".jpg")
                        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f); camUri = u; cam.launch(u)
                    }) { Text("Take photo") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { pick.launch("image/*") }) { Text("From gallery") }
                }
                if (err.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(err, color = F_RED, fontSize = 14.sp) }
            }
            Row(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
                OutlinedButton(onClick = onClose, enabled = !busy, modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
                Spacer(Modifier.width(10.dp))
                Button(
                    enabled = !busy, modifier = Modifier.weight(2f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = F_BLUE),
                    onClick = {
                        err = ""
                        val miss = rows.filter { it.required && it.text.isBlank() }
                        if (miss.isNotEmpty()) {
                            err = "Please write what you did at " + miss[0].time + (if (miss.size > 1) " and ${miss.size - 1} more hour" + (if (miss.size > 2) "s" else "") else "") + ". Every hour of your shift needs a line."
                            return@Button
                        }
                        val rw = rows.map { it.time.trim() to it.text.replace(Regex("\\s+"), " ").trim() }.filter { it.second.isNotEmpty() }
                        if (rw.any { !Regex("^([01]?\\d|2[0-3]):[0-5]\\d$").matches(it.first) }) { err = "Every row needs a time like 14:30."; return@Button }
                        val fixed = rw.map { (if (it.first.length == 4) "0" + it.first else it.first) to it.second }
                        val brkRe = Regex("^(started|ended) (meal|paid) break\\.?$", RegexOption.IGNORE_CASE)
                        val short = fixed.firstOrNull { !brkRe.matches(it.second) && it.second.length < 20 }
                        if (short != null) { err = "Each line needs at least 20 characters. The line at ${short.first} has ${short.second.length}."; return@Button }
                        val text = fixed.joinToString("\n") { it.first + " — " + it.second }
                        if (text.count { it.isLetter() } < 30) { err = "Please describe your shift in more detail (at least 30 letters)."; return@Button }
                        busy = true; err = "Sending…"
                        scope.launch {
                            try {
                                val body = JSONObject().put("shiftId", shiftId).put("text", text).put("pics", JSONArray(pics.toList()))
                                Api.call("POST", "/api/dar/submit", body)
                                onSent()
                            } catch (e: ApiError) { err = e.message ?: "Could not send."; busy = false }
                            catch (e: Exception) { err = "Could not send. Check your connection and try again."; busy = false }
                        }
                    }
                ) { Text(if (busy) "Sending…" else "Send DAR", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
