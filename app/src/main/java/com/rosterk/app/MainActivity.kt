package com.rosterk.app

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val NAVY = Color(0xFF1F3864)
private val GREEN = Color(0xFF1F8A4C)
private val RED = Color(0xFFC0392B)
private val ORANGE = Color(0xFFC77700)
private val TEAL = Color(0xFF2E7D9A)

private val LABEL = mapOf(
    "in" to "Clock in", "out" to "Clock out", "bstart" to "Break start", "bend" to "Break end",
    "pstart" to "Paid break start", "pend" to "Paid break end", "chk" to "Check-in"
)

private fun JSONArray?.objs(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun fmtTime(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
} catch (e: Exception) { iso }

private fun fmtDayTime(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US))
} catch (e: Exception) { iso }

private fun fmtDate(d: String): String = try {
    LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
} catch (e: Exception) { d }

private fun fmtHm(t: String): String = try {
    LocalTime.parse(t).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
} catch (e: Exception) { t }

class AppVm : ViewModel() {
    var loggedIn by mutableStateOf(Api.hasSession)
    var busy by mutableStateOf(false)
    var msg by mutableStateOf("")
    var need2fa by mutableStateOf(false)
    var me by mutableStateOf<JSONObject?>(null)
    var live by mutableStateOf<JSONObject?>(null)
    var liveMsg by mutableStateOf("")
    var liveBusy by mutableStateOf(false)

    init {
        Api.onLoggedOut = { loggedIn = false; me = null }
    }

    fun login(company: String, user: String, pw: String, code: String) {
        viewModelScope.launch {
            busy = true; msg = ""
            try {
                val body = JSONObject().put("company", company.trim().lowercase()).put("username", user.trim()).put("password", pw)
                if (code.isNotBlank()) body.put("code", code.trim())
                val j = Api.call("POST", "/api/login", body)
                if (j.optString("role") != "employee") {
                    try { Api.call("POST", "/api/logout") } catch (e: Exception) { }
                    Api.clearSession()
                    msg = "This app is for employees. Managers and admins use app.rosterk.com in a browser."
                } else {
                    Api.company = company.trim().lowercase(); Api.username = user.trim()
                    need2fa = false; loggedIn = true
                }
            } catch (e: ApiError) {
                need2fa = e.body?.optBoolean("need2fa") == true
                msg = e.message ?: "Could not sign in."
            } finally { busy = false }
        }
    }

    fun logout(ctx: Context) {
        viewModelScope.launch {
            try { Api.call("POST", "/api/logout") } catch (e: Exception) { }
            Api.clearSession(); GeoService.stop(ctx)
            loggedIn = false; me = null; msg = ""
        }
    }

    suspend fun refresh(ctx: Context) {
        try {
            val j = Api.call("GET", "/api/clock/me")
            me = j
            if (!j.optBoolean("linked", true)) msg = "Your login is not linked to an employee. Ask your manager."
            if (j.optString("status", "out") == "out") { GeoService.stop(ctx); live = null } else { GeoService.start(ctx); loadLive() }
        } catch (e: ApiError) {
            if (e.status != 401) msg = e.message ?: ""
        }
    }

    suspend fun loadLive() {
        try { live = Api.call("GET", "/api/clock/live") } catch (e: ApiError) { }
    }

    fun sendLive(path: String, text: String, ok: String, onDone: () -> Unit) {
        viewModelScope.launch {
            liveBusy = true; liveMsg = ""
            try {
                live = Api.call("POST", path, JSONObject().put("text", text))
                liveMsg = ok; onDone()
            } catch (e: ApiError) {
                liveMsg = e.message ?: "Could not send. Try again."
            } finally { liveBusy = false }
        }
    }

    fun refreshAsync(ctx: Context) { viewModelScope.launch { refresh(ctx) } }

    fun punch(ctx: Context, kind: String) {
        viewModelScope.launch {
            busy = true; msg = ""
            try {
                val ob = me?.optBoolean("ob") == true
                val body = JSONObject().put("kind", kind).put("ld", LocalDate.now().toString())
                if (kind == "in" || kind == "out" || ((kind == "pstart" || kind == "pend") && ob)) {
                    msg = "Checking your location…"
                    val l = Loc.now(ctx) ?: throw ApiError(
                        "Your location was not received. Turn on location (GPS), allow it for Rosterk, and try again.", 0, null
                    )
                    body.put("lat", l.latitude).put("lng", l.longitude).put("acc", l.accuracy.toDouble())
                }
                val r = Api.call("POST", "/api/clock/punch", body)
                msg = (LABEL[kind] ?: "Saved") + " recorded at " + fmtTime(r.getJSONObject("punch").getString("t")) + "."
                refresh(ctx)
            } catch (e: ApiError) {
                msg = if (e.body?.has("needDar") == true)
                    "Your end-of-shift DAR (Daily Activity Report) is required before you clock out. The full DAR form is not in the app yet: open app.rosterk.com in your browser, submit it, then clock out here."
                else e.message ?: "Something went wrong."
            } finally { busy = false }
        }
    }
}

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = NAVY)) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFFF5F6F8)) {
                    if (vm.loggedIn) HomeScreen(vm) else LoginScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(vm: AppVm) {
    var company by remember { mutableStateOf(Api.company) }
    var user by remember { mutableStateOf(Api.username) }
    var pw by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Rosterk", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = NAVY)
        Text("Employee time clock", color = Color(0xFF5D677A))
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(company, { company = it }, label = { Text("Company code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            pw, { pw = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.need2fa) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                code, { code = it }, label = { Text("6-digit code") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
            )
        }
        if (vm.msg.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(vm.msg, color = RED)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.login(company, user, pw, code) },
            enabled = !vm.busy && company.isNotBlank() && user.isNotBlank() && pw.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { if (vm.busy) CircularProgressIndicator(Modifier.height(22.dp), color = Color.White, strokeWidth = 2.dp) else Text("Sign in", fontSize = 17.sp) }
        Spacer(Modifier.height(12.dp))
        Text("Your employer gives you the company code, username and password.", color = Color(0xFF5D677A), fontSize = 13.sp)
    }
}

private data class Btn(val kind: String, val label: String, val color: Color)

private fun buttonsFor(me: JSONObject): List<Btn> {
    return when (me.optString("status", "out")) {
        "out" -> listOf(Btn("in", "Clock in", GREEN))
        "in" -> {
            val l = mutableListOf<Btn>()
            val ob = me.optBoolean("ob")
            val brk = me.optJSONObject("brk")
            val showP = if (ob) me.optInt("obn") > me.optInt("obu") else brk?.optBoolean("pon") == true
            if (showP) l += Btn("pstart", "Start paid break" + if (ob) " (30 min, on site)" else "", TEAL)
            if (!(me.optBoolean("exempt") || me.optBoolean("noub"))) l += Btn("bstart", "Start unpaid break", ORANGE)
            l += Btn("out", "Clock out", RED)
            l
        }
        "pbreak" -> listOf(Btn("pend", "End paid break", GREEN))
        else -> listOf(Btn("bend", "End break", GREEN))
    }
}

@Composable
private fun HomeScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val me = vm.me
    var pending by remember { mutableStateOf<String?>(null) }
    var showDisc by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val k = pending; pending = null
        if (k != null) {
            if (Loc.granted(ctx)) vm.punch(ctx, k)
            else vm.msg = "Location is needed to clock in or out. Allow it for Rosterk in your phone settings."
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) vm.refreshAsync(ctx) }
        owner.lifecycle.addObserver(ob)
        onDispose { owner.lifecycle.removeObserver(ob) }
    }
    LaunchedEffect(Unit) { while (true) { delay(30_000); vm.refresh(ctx) } }

    if (showDisc) {
        AlertDialog(
            onDismissRequest = { showDisc = false; pending = null },
            title = { Text("Location") },
            text = {
                Text(
                    "Rosterk uses your phone's precise location when you clock in or out, and while you are clocked in, " +
                        "to confirm you are at your assigned work site. Your employer can see it. " +
                        "It is not collected when you are clocked out."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisc = false
                    val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                    launcher.launch(perms.toTypedArray())
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { showDisc = false; pending = null }) { Text("Not now") } }
        )
    }

    fun tap(kind: String) {
        val ob = me?.optBoolean("ob") == true
        val needLoc = kind == "in" || kind == "out" || ((kind == "pstart" || kind == "pend") && ob)
        if (needLoc && !Loc.granted(ctx)) { pending = kind; showDisc = true } else vm.punch(ctx, kind)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(NAVY).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Rosterk", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.logout(ctx) }) { Text("Log out", color = Color.White) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (me == null) {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                if (vm.msg.isNotEmpty()) Text(vm.msg, color = RED)
            } else {
                val status = me.optString("status", "out")
                Text("Hi, " + me.optString("name"), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(14.dp)).padding(16.dp)) {
                    Text(
                        mapOf(
                            "in" to "You are clocked in.", "out" to "You are clocked out.",
                            "break" to "You are on your break.", "pbreak" to "You are on your paid break."
                        )[status] ?: "",
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        color = if (status == "out") Color(0xFF44506A) else GREEN
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(siteLine(me, status), color = Color(0xFF5D677A))
                }
                Spacer(Modifier.height(14.dp))
                for (b in buttonsFor(me)) {
                    Button(
                        onClick = { tap(b.kind) }, enabled = !vm.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = b.color),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(60.dp)
                    ) { Text(b.label, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(10.dp))
                }
                if (vm.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.height(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.padding(4.dp))
                        Text(vm.msg.ifEmpty { "Please wait…" })
                    }
                } else if (vm.msg.isNotEmpty()) {
                    val bad = vm.msg.startsWith("Your location") || vm.msg.contains("must") || vm.msg.contains("too") ||
                        vm.msg.contains("not") || vm.msg.contains("Write your DAR") || vm.msg.contains("No ") || vm.msg.contains("Too early")
                    Text(vm.msg, color = if (bad) RED else GREEN, fontWeight = FontWeight.Medium)
                }
                LiveCard(vm)
                Spacer(Modifier.height(18.dp))
                val ups = me.optJSONArray("ups").objs()
                if (ups.isNotEmpty()) {
                    Text("Upcoming shifts", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    for (u in ups) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(12.dp)) {
                            Text(fmtDate(u.optString("date")) + "  " + fmtHm(u.optString("st")) + " – " + fmtHm(u.optString("en")), fontWeight = FontWeight.SemiBold)
                            if (u.optString("site").isNotEmpty()) Text(u.optString("site"), color = Color(0xFF5D677A))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                val punches = me.optJSONObject("hist")?.optJSONArray("punches").objs().takeLast(8).reversed()
                if (punches.isNotEmpty()) {
                    Text("Recent activity", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    for (p in punches) {
                        Text((LABEL[p.optString("kind")] ?: p.optString("kind")) + "  ·  " + fmtDayTime(p.optString("t")), color = Color(0xFF44506A), modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveCard(vm: AppVm) {
    val lv = vm.live ?: return
    val on = lv.optBoolean("on")
    val chat = lv.optJSONArray("chat").objs()
    if (!on && chat.isEmpty()) return
    var dar by remember { mutableStateOf("") }
    var cm by remember { mutableStateOf("") }
    val entries = lv.optJSONArray("entries").objs().reversed()
    val due = lv.optBoolean("due")
    val brk = lv.optBoolean("brk")
    val next = lv.optInt("nextIn")
    if (on) {
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(14.dp)).padding(16.dp)) {
            Text("Hourly DAR entry", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    brk -> "You are on a break. The timer waits for you."
                    due -> "Your hourly entry is due now."
                    else -> "Next entry due in about $next min."
                },
                color = if (due && !brk) RED else Color(0xFF5D677A), fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = dar, onValueChange = { if (it.length <= 300) dar = it },
                label = { Text("What did you do or see? (20+ characters)") },
                modifier = Modifier.fillMaxWidth(), minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { vm.sendLive("/api/clock/live", dar.trim(), "Entry saved.") { dar = "" } },
                enabled = !vm.liveBusy && dar.trim().length >= 20,
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text("Save entry", fontWeight = FontWeight.Bold) }
            if (entries.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                for (e in entries.take(6)) {
                    Text(fmtTime(e.optString("at")) + "  " + e.optString("text"), color = Color(0xFF44506A), modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }
    if (chat.isNotEmpty() || on) {
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(14.dp)).padding(16.dp)) {
            Text("Messages", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (chat.isEmpty()) Text("No messages yet.", color = Color(0xFF5D677A))
            for (c in chat.takeLast(12)) {
                val mine = c.optString("from") == "o"
                Text(
                    (if (mine) "You" else c.optString("who").ifEmpty { "Supervisor" }) + "  " + fmtTime(c.optString("at")),
                    fontSize = 12.sp, color = Color(0xFF5D677A)
                )
                Text(c.optString("text"), color = if (mine) Color(0xFF1F3A68) else Color(0xFF11151F), modifier = Modifier.padding(bottom = 6.dp))
            }
            if (on) {
                OutlinedTextField(
                    value = cm, onValueChange = { if (it.length <= 300) cm = it },
                    label = { Text("Message to your supervisor") }, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.sendLive("/api/clock/live/chat", cm.trim(), "Message sent.") { cm = "" } },
                    enabled = !vm.liveBusy && cm.isNotBlank(),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(46.dp)
                ) { Text("Send", fontWeight = FontWeight.Bold) }
            }
        }
    }
    if (vm.liveMsg.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        val good = vm.liveMsg == "Entry saved." || vm.liveMsg == "Message sent."
        Text(vm.liveMsg, color = if (good) GREEN else RED, fontWeight = FontWeight.Medium)
    }
}

private fun siteLine(me: JSONObject, status: String): String {
    val cur = me.optJSONArray("cur")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    val sites = me.optJSONArray("sites").objs()
    if (status == "out" && cur.isEmpty()) return "No scheduled shift right now."
    if (sites.isEmpty()) return "No work location with a map position is set for you yet."
    val shown = sites.filter { cur.isEmpty() || cur.contains(it.optString("name")) }.ifEmpty { sites }
    return (if (cur.isNotEmpty() && status == "out") "Next work location: " else "Work location: ") + shown.joinToString(", ") { it.optString("name") }
}
