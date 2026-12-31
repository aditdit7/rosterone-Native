package com.rosterk.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val S_BLUE = Color(0xFF1C7EE0)
private val S_INK = Color(0xFF1B2430)
private val S_MUTED = Color(0xFF6B7686)
private val S_LINE = Color(0xFFDDE3EA)
private val S_RED = Color(0xFFB32020)
private val S_GREEN = Color(0xFF1F8A4C)
private val S_BAND = Color(0xFFE6EBF2)

private fun JSONArray?.list(): List<JSONObject> {
    val a = this ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

private fun isoMs(s: String): Long = try { Instant.parse(s).toEpochMilli() } catch (e: Exception) { 0L }
private val ZONE: ZoneId get() = ZoneId.systemDefault()

/** 14:05 -> 2:05p, 00:00 -> 12:00a */
private fun hm12(t: String): String = try {
    val h = t.substring(0, 2).toInt(); val m = t.substring(3, 5)
    "${if (h % 12 == 0) 12 else h % 12}:$m${if (h < 12) "a" else "p"}"
} catch (e: Exception) { t }

private fun ms12(ms: Long): String {
    val t = Instant.ofEpochMilli(ms).atZone(ZONE)
    return "${if (t.hour % 12 == 0) 12 else t.hour % 12}:%02d${if (t.hour < 12) "a" else "p"}".format(t.minute)
}

private fun dayLabel(d: String): String = try {
    LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)).uppercase()
} catch (e: Exception) { d }

private fun shortRange(a: String, z: String): String = try {
    val f = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    LocalDate.parse(a).format(f) + " – " + LocalDate.parse(z).format(f)
} catch (e: Exception) { "$a – $z" }

// ───────────────────────── Attendance (pay period Thursday to Wednesday) ─────────────────────────

private class Brk(val paid: Boolean, val s: Long, var e: Long?)
private class Sess(val inMs: Long, var outMs: Long?) {
    val brk = ArrayList<Brk>()
    val chk = ArrayList<Long>()
}

private fun buildSessions(punches: List<JSONObject>): List<Sess> {
    val l = punches.map { it.optString("kind") to isoMs(it.optString("t")) }.sortedBy { it.second }
    val out = ArrayList<Sess>(); var cur: Sess? = null
    for ((k, t) in l) when (k) {
        "in" -> { cur?.let { out.add(it) }; cur = Sess(t, null) }
        "out" -> cur?.let { it.outMs = t; out.add(it); cur = null }
        "bstart" -> cur?.brk?.add(Brk(false, t, null))
        "pstart" -> cur?.brk?.add(Brk(true, t, null))
        "bend" -> cur?.brk?.lastOrNull { !it.paid && it.e == null }?.e = t
        "pend" -> cur?.brk?.lastOrNull { it.paid && it.e == null }?.e = t
        "chk" -> cur?.chk?.add(t)
    }
    cur?.let { out.add(it) }
    return out
}

private fun sessHours(s: Sess, now: Long): Double {
    val end = s.outMs ?: now
    var ms = end - s.inMs
    for (b in s.brk) if (!b.paid) ms -= ((b.e ?: end) - b.s).coerceAtLeast(0)
    return (ms.coerceAtLeast(0)) / 3600000.0
}

@Composable
fun AttendanceTab(me: JSONObject) {
    // 0 = last pay period, 1 = this one, 2 = next one
    var which by remember { mutableStateOf(1) }
    val weeks = me.optJSONObject("hist")?.optJSONObject("prev")
    val cur = me.optJSONArray("weeks").list().getOrNull(0)
    val nxt = me.optJSONArray("weeks").list().getOrNull(1)
    val per = when (which) { 0 -> weeks; 2 -> nxt; else -> cur }
    val start = per?.optString("start").orEmpty()
    val end = per?.optString("end").orEmpty()

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { if (which > 0) which-- }, enabled = which > 0 && (which - 1 != 0 || weeks != null)) { Text("‹", fontSize = 26.sp) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Pay period", fontSize = 12.sp, color = S_MUTED)
            Text(if (start.isEmpty()) "—" else shortRange(start, end), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
            Text(when (which) { 0 -> "Last period"; 2 -> "Next period (schedule only)"; else -> "This period" }, fontSize = 12.sp, color = S_MUTED)
        }
        TextButton(onClick = { if (which < 2) which++ }, enabled = which < 2 && (which + 1 != 2 || nxt != null)) { Text("›", fontSize = 26.sp) }
    }
    if (per == null || start.isEmpty()) { Text("No data for this period.", color = S_MUTED); return }

    val shifts = per.optJSONArray("shifts").list()
    val all = me.optJSONObject("hist")?.optJSONArray("punches").list()
    val now = System.currentTimeMillis()
    val sess = if (which == 2) emptyList() else buildSessions(all)
    val days = (0..6).map { LocalDate.parse(start).plusDays(it.toLong()).toString() }
    var total = 0.0

    Spacer(Modifier.height(6.dp))
    for (d in days) {
        val dShifts = shifts.filter { it.optString("date") == d }
        val dSess = sess.filter { Instant.ofEpochMilli(it.inMs).atZone(ZONE).toLocalDate().toString() == d }
        val hrs = dSess.sumOf { sessHours(it, now) }
        total += hrs
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).background(S_BAND, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(dayLabel(d), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = S_MUTED, modifier = Modifier.weight(1f))
            if (which != 2) Text("%.2f".format(hrs), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = S_MUTED)
        }
        if (dShifts.isEmpty() && dSess.isEmpty()) Text("Nothing scheduled", fontSize = 13.sp, color = S_MUTED, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
        for (s in dShifts) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(Color.White, RoundedCornerShape(12.dp)).border(1.dp, S_LINE, RoundedCornerShape(12.dp)).padding(12.dp)) {
                Text(hm12(s.optString("st")) + " – " + hm12(s.optString("en")), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
                Text("Scheduled" + (s.optString("site").takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""), fontSize = 14.sp, color = S_MUTED)
            }
        }
        for (s in dSess) {
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp).background(Color(0xFFF1F9F4), RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFFBFDCC9), RoundedCornerShape(12.dp)).padding(12.dp)
            ) {
                val title = if (s.outMs == null) "Clocked in at " + ms12(s.inMs) else ms12(s.inMs) + " – " + ms12(s.outMs!!)
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
                Text("Worked %.2f h".format(sessHours(s, now)) + if (s.outMs == null) " so far" else "", fontSize = 14.sp, color = S_GREEN, fontWeight = FontWeight.SemiBold)
                for (b in s.brk) Text(
                    (if (b.paid) "Paid break " else "Meal break ") + ms12(b.s) + (b.e?.let { " – " + ms12(it) + " (" + Math.round((it - b.s) / 60000.0) + " min)" } ?: " – not ended"),
                    fontSize = 13.sp, color = S_MUTED
                )
                if (s.chk.isNotEmpty()) Text("Check-ins: " + s.chk.joinToString(", ") { ms12(it) }, fontSize = 13.sp, color = S_MUTED)
            }
        }
    }
    if (which != 2) {
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().background(S_BAND, RoundedCornerShape(10.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Total paid hours", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = S_INK, modifier = Modifier.weight(1f))
            Text("%.2f".format(total), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
        }
        Text(
            "Hours are counted from your clock punches (unpaid meal breaks are taken out). Your manager's final timesheet is what payroll uses.",
            fontSize = 12.sp, color = S_MUTED, modifier = Modifier.padding(top = 6.dp)
        )
    }
}

// ───────────────────────── Scheduler ─────────────────────────

private fun thursdayOf(d: LocalDate): LocalDate = d.minusDays(((d.dayOfWeek.value + 3) % 7).toLong())

@Composable
fun SchedulerTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ws by remember { mutableStateOf(thursdayOf(LocalDate.now()).toString()) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf("") } // officer filter (eid), "" = all
    var pickMenu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    suspend fun load() {
        try { data = Api.call("GET", "/api/app/schedule?ws=$ws", null, true); err = "" }
        catch (e: ApiError) { err = e.message ?: "Could not load the schedule." }
        catch (e: Exception) { err = "Could not load the schedule." }
    }
    LaunchedEffect(ws) { data = null; load() }

    val d = data
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = { ws = LocalDate.parse(ws).minusDays(7).toString() }) { Text("‹", fontSize = 26.sp) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (d == null) "…" else shortRange(d.optString("start"), d.optString("end")), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
            Text(if (ws == thursdayOf(LocalDate.now()).toString()) "This pay period (Thu – Wed)" else "Pay period (Thu – Wed)", fontSize = 12.sp, color = S_MUTED)
        }
        TextButton(onClick = { ws = LocalDate.parse(ws).plusDays(7).toString() }) { Text("›", fontSize = 26.sp) }
    }
    if (ws != thursdayOf(LocalDate.now()).toString())
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextButton(onClick = { ws = thursdayOf(LocalDate.now()).toString() }) { Text("Back to this period") }
        }

    if (d == null) {
        Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
            if (err.isEmpty()) CircularProgressIndicator() else Text(err, color = S_RED)
        }
        return
    }

    val manage = d.optBoolean("canManage")
    val team = d.optJSONArray("team").list()
    val selfO = d.optJSONObject("self")
    val filterList = if (selfO != null && team.none { it.optString("eid") == selfO.optString("eid") }) listOf(selfO) + team else team
    fun labelOf(t: JSONObject) = t.optString("name") + (if (selfO != null && t.optString("eid") == selfO.optString("eid")) " (me)" else "")
    val shifts = d.optJSONArray("shifts").list().filter { pick.isEmpty() || it.optString("eid") == pick }

    if (manage) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { pickMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(filterList.firstOrNull { it.optString("eid") == pick }?.let { labelOf(it) } ?: "All officers", maxLines = 1)
                }
                DropdownMenu(expanded = pickMenu, onDismissRequest = { pickMenu = false }) {
                    DropdownMenuItem(text = { Text("All officers") }, onClick = { pick = ""; pickMenu = false })
                    for (t in filterList) DropdownMenuItem(text = { Text(labelOf(t)) }, onClick = { pick = t.optString("eid"); pickMenu = false })
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { adding = true }, colors = ButtonDefaults.buttonColors(containerColor = S_BLUE), enabled = team.isNotEmpty()) { Text("+ Add shift") }
        }
        if (d.optInt("unpub") > 0) {
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val r = Api.call("POST", "/api/app/shifts/publish", JSONObject().put("ws", ws))
                            note = r.optInt("n").toString() + " shift(s) published. Your officers can see them now."
                        } catch (e: ApiError) { note = e.message ?: "Could not publish." } catch (e: Exception) { note = "Could not publish." }
                        busy = false; load()
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = S_GREEN)
            ) { Text("Publish (${d.optInt("unpub")}) — officers cannot see drafts until you publish") }
        }
        if (d.optBoolean("noLink")) Text("Your login is not linked to an employee record, so you see everyone.", fontSize = 12.sp, color = S_MUTED, modifier = Modifier.padding(top = 4.dp))
        if (team.isEmpty()) Text("No officers are assigned under you yet. Ask an admin to set your name as their manager.", fontSize = 14.sp, color = S_RED, modifier = Modifier.padding(top = 8.dp))
    }
    if (note.isNotEmpty()) Text(note, fontSize = 14.sp, color = S_GREEN, modifier = Modifier.padding(vertical = 4.dp))
    if (err.isNotEmpty()) Text(err, fontSize = 14.sp, color = S_RED)

    val start = LocalDate.parse(d.optString("start"))
    var hoursTotal = 0.0
    for (i in 0..6) {
        val day = start.plusDays(i.toLong()).toString()
        val L = shifts.filter { it.optString("date") == day }
        L.forEach {
            try {
                val a = it.optString("st"); val z = it.optString("en")
                var m = (z.substring(0, 2).toInt() * 60 + z.substring(3, 5).toInt()) - (a.substring(0, 2).toInt() * 60 + a.substring(3, 5).toInt())
                if (m <= 0) m += 1440; hoursTotal += m / 60.0
            } catch (e: Exception) { }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).background(S_BAND, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(dayLabel(day), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = S_MUTED, modifier = Modifier.weight(1f))
            if (day == LocalDate.now().toString()) Text("TODAY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = S_BLUE)
        }
        if (L.isEmpty()) Text("No shifts", fontSize = 13.sp, color = S_MUTED, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
        for (s in L) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).background(Color.White, RoundedCornerShape(12.dp)).border(1.dp, if (s.optBoolean("pub")) S_LINE else Color(0xFFE0B04A), RoundedCornerShape(12.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(hm12(s.optString("st")) + " – " + hm12(s.optString("en")), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = S_INK, modifier = Modifier.weight(1f))
                    if (!s.optBoolean("pub")) Text("DRAFT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A5A00), modifier = Modifier.background(Color(0xFFFFE9A8), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
                if (manage) Text(s.optString("name"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = S_INK)
                Text(s.optString("site").ifEmpty { "No assignment" }, fontSize = 14.sp, color = S_MUTED)
                if (s.optString("note").isNotEmpty()) Text("Note: " + s.optString("note"), fontSize = 13.sp, color = S_MUTED)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth().background(S_BAND, RoundedCornerShape(10.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Scheduled hours", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = S_INK, modifier = Modifier.weight(1f))
        Text("%.2f".format(hoursTotal), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = S_INK)
    }

    if (adding) AddShiftDialog(
        team = team, sites = (0 until (d.optJSONArray("sites")?.length() ?: 0)).map { d.optJSONArray("sites")!!.optString(it) },
        defaultEid = pick, defaultDate = start.toString(),
        onClose = { adding = false },
        onSaved = { adding = false; note = "Shift added as a draft. Tap Publish when you are ready."; scope.launch { load() } }
    )
}

@Composable
private fun AddShiftDialog(team: List<JSONObject>, sites: List<String>, defaultEid: String, defaultDate: String, onClose: () -> Unit, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var eid by remember { mutableStateOf(defaultEid.ifEmpty { team.firstOrNull()?.optString("eid").orEmpty() }) }
    var date by remember { mutableStateOf(defaultDate) }
    var st by remember { mutableStateOf("08:00") }
    var en by remember { mutableStateOf("16:00") }
    var site by remember { mutableStateOf(sites.firstOrNull().orEmpty()) }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var m1 by remember { mutableStateOf(false) }
    var m2 by remember { mutableStateOf(false) }

    fun timePick(cur: String, set: (String) -> Unit) {
        val h = cur.substring(0, 2).toInt(); val m = cur.substring(3, 5).toInt()
        android.app.TimePickerDialog(ctx, { _, hh, mm -> set("%02d:%02d".format(hh, mm)) }, h, m, false).show()
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Add a shift") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Officer", fontSize = 13.sp, color = S_MUTED)
                Box {
                    OutlinedButton(onClick = { m1 = true }, modifier = Modifier.fillMaxWidth()) { Text(team.firstOrNull { it.optString("eid") == eid }?.optString("name") ?: "Choose", maxLines = 1) }
                    DropdownMenu(expanded = m1, onDismissRequest = { m1 = false }) {
                        for (t in team) DropdownMenuItem(text = { Text(t.optString("name")) }, onClick = { eid = t.optString("eid"); m1 = false })
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Date", fontSize = 13.sp, color = S_MUTED)
                OutlinedButton(onClick = {
                    val d0 = LocalDate.parse(date)
                    android.app.DatePickerDialog(ctx, { _, y, m, dd -> date = LocalDate.of(y, m + 1, dd).toString() }, d0.year, d0.monthValue - 1, d0.dayOfMonth).show()
                }, modifier = Modifier.fillMaxWidth()) { Text(dayLabel(date)) }
                Spacer(Modifier.height(8.dp))
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Start", fontSize = 13.sp, color = S_MUTED)
                        OutlinedButton(onClick = { timePick(st) { st = it } }, modifier = Modifier.fillMaxWidth()) { Text(hm12(st)) }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("End", fontSize = 13.sp, color = S_MUTED)
                        OutlinedButton(onClick = { timePick(en) { en = it } }, modifier = Modifier.fillMaxWidth()) { Text(hm12(en)) }
                    }
                }
                if (sites.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Assignment (work location)", fontSize = 13.sp, color = S_MUTED)
                    Box {
                        OutlinedButton(onClick = { m2 = true }, modifier = Modifier.fillMaxWidth()) { Text(site.ifEmpty { "Choose" }, maxLines = 1) }
                        DropdownMenu(expanded = m2, onDismissRequest = { m2 = false }) {
                            for (s in sites) DropdownMenuItem(text = { Text(s) }, onClick = { site = s; m2 = false })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = note, onValueChange = { if (it.length <= 200) note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                Text("An overnight shift is fine: set the end time earlier than the start time.", fontSize = 12.sp, color = S_MUTED, modifier = Modifier.padding(top = 6.dp))
                if (err.isNotEmpty()) Text(err, color = S_RED, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && eid.isNotEmpty(), onClick = {
                busy = true; err = ""
                scope.launch {
                    try {
                        Api.call("POST", "/api/app/shift", JSONObject().put("eid", eid).put("date", date).put("st", st).put("en", en).put("site", site).put("note", note))
                        onSaved()
                    } catch (e: ApiError) { err = e.message ?: "Could not add the shift."; busy = false }
                    catch (e: Exception) { err = "Could not add the shift. Check your connection."; busy = false }
                }
            }) { Text(if (busy) "Saving…" else "Add shift") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("Cancel") } }
    )
}
