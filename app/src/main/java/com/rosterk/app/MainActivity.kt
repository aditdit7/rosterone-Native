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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberCoroutineScope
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

fun fmtTime(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
} catch (e: Exception) { iso }

private fun fmtDayTime(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US))
} catch (e: Exception) { iso }

fun fmtDate(d: String): String = try {
    LocalDate.parse(d).format(DateTimeFormatter.ofPattern("EEE MMM d", Locale.US))
} catch (e: Exception) { d }

fun fmtHm(t: String): String = try {
    LocalTime.parse(t).format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
} catch (e: Exception) { t }

class AppVm : ViewModel() {
    var loggedIn by mutableStateOf(Api.hasSession)
    var busy by mutableStateOf(false)
    var msg by mutableStateOf("")
    var need2fa by mutableStateOf(false)
    var me by mutableStateOf<JSONObject?>(null)
    var live by mutableStateOf<JSONObject?>(null)
    var brandName by mutableStateOf("")
    var brandLogo by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    private var brandFor = "-"
    var showDar by mutableStateOf(false)
    var chatUnread by mutableStateOf(0)
    var liveMsg by mutableStateOf("")
    var liveBusy by mutableStateOf(false)

    init {
        Api.onLoggedOut = { loggedIn = false; me = null }
    }

    var wsName by mutableStateOf(Api.workspaceName)
    var choose by mutableStateOf<List<Pair<String, String>>?>(null)
    var showSwitch by mutableStateOf(false)
    var showProfile by mutableStateOf(false)
    var askPw by mutableStateOf<Pair<String, String>?>(null)
    private var pendUser = ""; private var pendPw = ""
    private var pendCo: Pair<String, String>? = null

    /** Sign in. The server says which workspace(s) this email belongs to; no company code is typed. */
    fun login(user: String, pw: String, code: String) {
        viewModelScope.launch {
            busy = true; msg = ""
            try {
                val p = pendCo
                if (p != null) { doLogin(p.first, p.second, Api.workspaces, user, pw, code); return@launch }
                val list: List<Pair<String, String>> = try {
                    val r = Api.call("POST", "/api/app/workspaces", JSONObject().put("username", user.trim()).put("password", pw))
                    if (!r.optBoolean("multi")) listOf("" to "")
                    else r.optJSONArray("list").objs().map { it.getString("id") to it.getString("name") }
                } catch (e: ApiError) {
                    if (e.status == 404) listOf("" to "") else throw e
                }
                if (list.size == 1) doLogin(list[0].first, list[0].second, list, user, pw, code)
                else { pendUser = user.trim(); pendPw = pw; Api.workspaces = list; choose = list }
            } catch (e: ApiError) {
                need2fa = e.body?.optBoolean("need2fa") == true
                msg = e.message ?: "Could not sign in."
            } finally { busy = false }
        }
    }

    fun pick(co: String, name: String) {
        viewModelScope.launch {
            busy = true; msg = ""
            try { doLogin(co, name, Api.workspaces, pendUser, pendPw, "") }
            catch (e: ApiError) { need2fa = e.body?.optBoolean("need2fa") == true; msg = e.message ?: "Could not sign in." }
            finally { busy = false }
        }
    }

    private suspend fun doLogin(co: String, name: String, all: List<Pair<String, String>>, user: String, pw: String, code: String) {
        val prev = Api.company
        Api.company = co
        try {
            val body = JSONObject().put("company", co).put("username", user.trim()).put("password", pw)
            if (code.isNotBlank()) body.put("code", code.trim())
            val j = Api.call("POST", "/api/login", body)
            if (j.optString("role") != "employee") {
                try { Api.call("POST", "/api/logout") } catch (e: Exception) { }
                Api.clearSession(); Api.company = prev
                msg = "This app is for employees. Managers and admins use app.rosterk.com in a browser."
                return
            }
            Api.username = user.trim(); Api.workspaceName = name; Api.workspaces = all
            wsName = name; need2fa = false; pendCo = null; choose = null; pendPw = ""; askPw = null
            loggedIn = true
        } catch (e: ApiError) {
            Api.company = prev
            if (e.body?.optBoolean("need2fa") == true) pendCo = co to name
            throw e
        }
    }

    /** Change workspace: only while clocked out. Uses the saved sign-in for that workspace, or asks for the password once. */
    fun switchTo(ctx: Context, co: String, name: String) {
        viewModelScope.launch {
            showSwitch = false; msg = ""
            if (co == Api.company) return@launch
            if (me?.optString("status", "out") != "out") { msg = "Clock out before you change workspace."; return@launch }
            val prev = Api.company
            Api.company = co
            if (Api.hasSession) {
                try {
                    val j = Api.call("GET", "/api/clock/me", quiet401 = true)
                    Api.workspaceName = name; wsName = name; me = j; live = null
                    GeoService.stop(ctx); refresh(ctx); return@launch
                } catch (e: ApiError) {
                    if (e.status != 401) { Api.company = prev; msg = e.message ?: "Could not change workspace."; return@launch }
                }
            }
            Api.company = prev
            askPw = co to name
        }
    }

    fun confirmPw(pw: String, code: String) {
        val a = askPw ?: return
        viewModelScope.launch {
            busy = true; msg = ""
            try {
                doLogin(a.first, a.second, Api.workspaces, Api.username, pw, code)
                me = null; live = null; refreshAsyncNow()
            } catch (e: ApiError) { need2fa = e.body?.optBoolean("need2fa") == true; msg = e.message ?: "Could not sign in." }
            finally { busy = false }
        }
    }

    private var ctxRef: Context? = null
    private suspend fun refreshAsyncNow() { ctxRef?.let { refresh(it) } }

    fun dismissNotice(ctx: Context, id: String) {
        viewModelScope.launch {
            try { Api.call("POST", "/api/clock/notice", JSONObject().put("id", id)); refresh(ctx) } catch (e: ApiError) { msg = e.message ?: "Could not clear." }
        }
    }

    fun confirmShift(ctx: Context, id: String) {
        viewModelScope.launch {
            busy = true; msg = ""
            try { Api.call("POST", "/api/clock/confirm", JSONObject().put("id", id)); msg = "Shift confirmed."; refresh(ctx) }
            catch (e: ApiError) { msg = e.message ?: "Could not confirm." }
            finally { busy = false }
        }
    }

    fun logout(ctx: Context) {
        viewModelScope.launch {
            try { Push.unregister(ctx); Api.call("POST", "/api/logout") } catch (e: Exception) { }
            Api.forgetAll(); GeoService.stop(ctx)
            loggedIn = false; me = null; msg = ""; wsName = ""; choose = null; pendCo = null; askPw = null
        }
    }

    suspend fun refresh(ctx: Context) {
        ctxRef = ctx
        try {
            val j = Api.call("GET", "/api/clock/me")
            me = j
            if (!j.optBoolean("linked", true)) msg = "Your login is not linked to an employee. Ask your manager."
            loadBrand()
            viewModelScope.launch { Push.register(ctx) }
            if (j.optString("status", "out") == "out") { GeoService.stop(ctx); live = null } else { GeoService.start(ctx); loadLive() }
        } catch (e: ApiError) {
            if (e.status != 401 && (me == null || e.status != 0)) msg = e.message ?: ""
        }
    }

    suspend fun loadBrand() {
        if (brandFor == Api.company + "|" + Api.username && (brandLogo != null || brandName.isNotEmpty())) return
        try {
            val j = Api.call("GET", "/api/clock/brand")
            brandName = j.optString("name")
            val src = j.optString("logo")
            brandLogo = null
            if (src.startsWith("data:image/") && src.contains(",")) {
                val bytes = android.util.Base64.decode(src.substringAfter(","), android.util.Base64.DEFAULT)
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1
                while (o.outWidth / s > 500 || o.outHeight / s > 500) s *= 2
                val bm = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })
                brandLogo = bm?.asImageBitmap()
            }
            brandFor = Api.company + "|" + Api.username
        } catch (e: Exception) { }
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

    fun punch(ctx: Context, kind: String, photo: String? = null) {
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
                if (kind == "chk") {
                    if (photo != null) body.put("photo", photo)
                    if (Loc.granted(ctx)) Loc.now(ctx)?.let { body.put("lat", it.latitude).put("lng", it.longitude).put("acc", it.accuracy.toDouble()) }
                }
                val r = Api.call("POST", "/api/clock/punch", body)
                msg = (if (kind == "chk") "Check-in" else LABEL[kind] ?: "Saved") + " recorded at " + fmtTime(r.getJSONObject("punch").getString("t")) + "."
                AlarmService.stop(ctx)
                refresh(ctx)
            } catch (e: ApiError) {
                if (e.body?.has("needDar") == true) { refresh(ctx); showDar = true; msg = "Write your DAR (Daily Activity Report) before you clock out." }
                else msg = e.message ?: "Something went wrong."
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
                    NotifGate { if (vm.loggedIn) HomeScreen(vm) else LoginScreen(vm) }
                }
            }
        }
    }
}

/** Notifications are required: until they are allowed the app shows only this screen. */
@Composable
private fun NotifGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    fun granted() = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    var ok by remember { mutableStateOf(granted()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = granted() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) ok = granted() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    LaunchedEffect(Unit) { if (!ok && Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    if (ok) { content(); return }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Text("Rosterk", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = NAVY)
        Spacer(Modifier.height(18.dp))
        Text("Alarm and notifications are required", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("Rosterk rings an alarm when you miss a clock in, a clock out or a break, or when you leave your work site. It also sends shift reminders and messages from your team. The alarm and notifications are required: the app cannot be used while they are turned off.", color = Color(0xFF5D677A))
        Spacer(Modifier.height(22.dp))
        if (Build.VERSION.SDK_INT >= 33) {
            Button(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Allow notifications", fontSize = 17.sp) }
            Spacer(Modifier.height(10.dp))
        }
        Button(onClick = {
            val i = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(i) } catch (e: Exception) { }
        }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Open notification settings", fontSize = 17.sp) }
    }
}

@Composable
private fun LoginScreen(vm: AppVm) {
    var user by remember { mutableStateOf(Api.username) }
    var pw by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Skyline(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp))) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { RosterkLogo(68.dp) }
        }
        Spacer(Modifier.height(10.dp))
        Text("Employee time clock", color = Color(0xFF5D677A))
        Spacer(Modifier.height(24.dp))
        val ch = vm.choose
        if (ch != null) {
            Text("Choose your workspace", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            for (w in ch) {
                Button(
                    onClick = { vm.pick(w.first, w.second) }, enabled = !vm.busy,
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(54.dp)
                ) { Text(w.second.ifEmpty { w.first }, fontSize = 17.sp) }
                Spacer(Modifier.height(8.dp))
            }
            if (vm.msg.isNotEmpty()) Text(vm.msg, color = RED)
            TextButton(onClick = { vm.choose = null; vm.msg = "" }) { Text("Back") }
            return@Column
        }
        OutlinedTextField(user, { user = it }, label = { Text("Email or username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
            onClick = { vm.login(user, pw, code) },
            enabled = !vm.busy && user.isNotBlank() && pw.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { if (vm.busy) CircularProgressIndicator(Modifier.height(22.dp), color = Color.White, strokeWidth = 2.dp) else Text("Sign in", fontSize = 17.sp) }
        Spacer(Modifier.height(12.dp))
        Text("Sign in with the email and password for your Rosterk account.", color = Color(0xFF5D677A), fontSize = 13.sp)
    }
}

private data class Btn(val kind: String, val label: String, val color: Color)

private fun buttonsFor(me: JSONObject): List<Btn> {
    return when (me.optString("status", "out")) {
        "out" -> listOf(Btn("in", "Clock in", GREEN))
        "in" -> {
            val l = mutableListOf<Btn>()
            val ck = me.optJSONObject("chk")
            if (ck != null && ck.optBoolean("on") && chkInWindow(ck)) l += Btn("chk", "Hourly check-in" + if (ck.optBoolean("photo")) " (with picture)" else "", Color(0xFF3F51B5))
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

private fun chkInWindow(k: JSONObject): Boolean {
    return try {
        fun hm(t: String): Int { val a = t.split(":"); return a[0].toInt() * 60 + a[1].toInt() }
        val n = java.time.LocalTime.now(); val mm = n.hour * 60 + n.minute
        val s = hm(k.optString("start")); val e = hm(k.optString("end"))
        if (s < e) mm in s until e else (mm >= s || mm < e)
    } catch (ex: Exception) { false }
}

@Composable
private fun HomeScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val me = vm.me
    var pending by remember { mutableStateOf<String?>(null) }
    var showDisc by remember { mutableStateOf(false) }
    var chkUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val chkCam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = chkUri
        if (ok && u != null) {
            val s = shrinkJpeg(ctx, u, 900, 420_000)
            if (s != null) vm.punch(ctx, "chk", s) else vm.msg = "The picture could not be used. Try again."
        }
    }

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

    if (vm.showProfile) ProfileDialog { vm.showProfile = false }

    if (vm.showSwitch) {
        AlertDialog(
            onDismissRequest = { vm.showSwitch = false },
            title = { Text("Change workspace") },
            text = {
                Column {
                    for (w in Api.workspaces) {
                        val cur = w.first == Api.company
                        TextButton(onClick = { vm.switchTo(ctx, w.first, w.second) }, modifier = Modifier.fillMaxWidth()) {
                            Text((if (cur) "✓  " else "") + w.second.ifEmpty { w.first }, fontSize = 17.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showSwitch = false }) { Text("Close") } }
        )
    }
    val ap = vm.askPw
    if (ap != null) {
        var pw2 by remember { mutableStateOf("") }
        var c2 by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.askPw = null; vm.msg = "" },
            title = { Text(ap.second.ifEmpty { "Workspace" }) },
            text = {
                Column {
                    Text("Enter your password to open this workspace.")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        pw2, { pw2 = it }, label = { Text("Password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    if (vm.need2fa) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(c2, { c2 = it }, label = { Text("6-digit code") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    if (vm.msg.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(vm.msg, color = RED) }
                }
            },
            confirmButton = { TextButton(onClick = { vm.confirmPw(pw2, c2) }, enabled = !vm.busy && pw2.isNotEmpty()) { Text("Open") } },
            dismissButton = { TextButton(onClick = { vm.askPw = null; vm.msg = "" }) { Text("Cancel") } }
        )
    }

    fun tap(kind: String) {
        val ob = me?.optBoolean("ob") == true
        if (kind == "out" && me?.optJSONObject("darNeed") != null) { vm.showDar = true; return }
        if (kind == "chk") {
            if (me?.optJSONObject("chk")?.optBoolean("photo") == true) {
                val f = java.io.File(ctx.cacheDir, "chk_" + System.currentTimeMillis() + ".jpg")
                val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                chkUri = u; chkCam.launch(u)
            } else vm.punch(ctx, "chk")
            return
        }
        val needLoc = kind == "in" || kind == "out" || ((kind == "pstart" || kind == "pend") && ob)
        if (needLoc && !Loc.granted(ctx)) { pending = kind; showDisc = true } else vm.punch(ctx, kind)
    }

    var tab by remember { mutableStateOf(0) }
    val ups0 = me?.optJSONArray("ups").objs()
    val alertCount = (me?.optJSONArray("notices").objs().size) + ups0.count { it.optString("cf") != "ok" }
    var menu by remember { mutableStateOf(false) }
    val darNeed = me?.optJSONObject("darNeed")
    if (vm.showDar && darNeed != null) DarFormDialog(
        need = darNeed, onClose = { vm.showDar = false },
        onSent = { vm.showDar = false; vm.msg = "DAR sent. Thank you. Now tap Clock out."; vm.refreshAsync(ctx) }
    )

    Column(Modifier.fillMaxSize().background(PAGE)) {
        Skyline(Modifier.fillMaxWidth()) {
          Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                RosterkLogo(42.dp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.refreshAsync(ctx) }) { Text("Refresh", color = Color.White, fontSize = 14.sp) }
            }
          }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (me == null) {
                Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                if (vm.msg.isNotEmpty()) Text(vm.msg, color = RED)
            } else when (tab) {
                1 -> SchedulerTab()
                2 -> AttendanceTab(me)
                3 -> AlertsTab(vm, me)
                4 -> WorkChatTab { vm.chatUnread = it }
                else -> HomeTab(vm, me) { k -> tap(k) }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Color.White).border(1.dp, LINE).navigationBarsPadding().height(62.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            @Composable
            fun NavBtn(i: Int, icon: String, label: String, badge: Int = 0, onClick: () -> Unit) {
                val on = tab == i && i < 5
                val col = if (on) BLUE else MUTED
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onClick() },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box {
                        Icon(svgIcon(icon), contentDescription = label, tint = col, modifier = Modifier.size(26.dp))
                        if (badge > 0) Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-3).dp).background(Color(0xFFD64545), RoundedCornerShape(9.dp)).padding(horizontal = 5.dp)
                        ) { Text("$badge", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                    Text(label, fontSize = 10.sp, color = col, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
            NavBtn(0, ICON_HOME, "Home") { tab = 0 }
            NavBtn(1, ICON_CAL, "Scheduler") { tab = 1 }
            NavBtn(2, ICON_CLOCK, "Attendance") { tab = 2 }
            NavBtn(3, ICON_BELL, "Alerts", alertCount) { tab = 3 }
            NavBtn(4, ICON_CHAT, "WorkChat", vm.chatUnread) { tab = 4 }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                NavBtn(5, ICON_MORE, "More") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Profile") }, onClick = { menu = false; vm.showProfile = true })
                    DropdownMenuItem(text = { Text("Refresh") }, onClick = { menu = false; vm.refreshAsync(ctx) })
                    if (Api.workspaces.size > 1) DropdownMenuItem(text = { Text("Change workspace") }, onClick = { menu = false; vm.showSwitch = true })
                    DropdownMenuItem(text = { Text("Sign out") }, onClick = { menu = false; vm.logout(ctx) })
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

private const val ICON_HOME = "M12 3l9 8h-3v9h-5v-6h-2v6H6v-9H3z"
private const val ICON_CLOCK = "M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 Z M13 7 L13 12.4 L17 14.7 L16.2 16 L11 13 L11 7 Z"
private const val ICON_BELL = "M12 2 A6 6 0 0 0 6 8 L6 12 L4 15 L4 16 L20 16 L20 15 L18 12 L18 8 A6 6 0 0 0 12 2 Z M10 19 A2 2 0 0 0 14 19 Z"
private const val ICON_CAL = "M7 2 L7 4 L17 4 L17 2 L19 2 L19 4 L21 4 L21 21 L3 21 L3 4 L5 4 L5 2 Z M5 9 L5 19 L19 19 L19 9 Z"
private const val ICON_CHAT = "M4 4 L20 4 A1 1 0 0 1 21 5 L21 16 A1 1 0 0 1 20 17 L8 17 L3 21 L3 5 A1 1 0 0 1 4 4 Z"
private const val ICON_MORE = "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z"

/** Draws a 24x24 SVG path (same icon shapes as the web app). */
private val iconCache = HashMap<String, androidx.compose.ui.graphics.vector.ImageVector>()
private fun svgIcon(d: String): androidx.compose.ui.graphics.vector.ImageVector = iconCache.getOrPut(d) {
    val b = androidx.compose.ui.graphics.vector.ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
    )
    try {
        b.addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(Color.White),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
        )
    } catch (e: Exception) { }
    b.build()
}

private val BLUE = Color(0xFF1C7EE0)
private val PAGE = Color(0xFFF3F6FA)
private val INK = Color(0xFF1B2430)
private val MUTED = Color(0xFF6B7686)
private val LINE = Color(0xFFDDE3EA)

@Composable
private fun WhiteCard(modifier: Modifier = Modifier, border: Color = LINE, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp))
            .border(1.dp, border, RoundedCornerShape(12.dp)).padding(14.dp),
        content = content
    )
}

@Composable
private fun HomeTab(vm: AppVm, me: JSONObject, tap: (String) -> Unit) {
    val status = me.optString("status", "out")
    WhiteCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val lg = vm.brandLogo
            if (lg != null) {
                androidx.compose.foundation.Image(
                    bitmap = lg, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.size(84.dp).clip(androidx.compose.foundation.shape.CircleShape)
                )
                Spacer(Modifier.width(14.dp))
            }
            Text(vm.brandName.ifEmpty { Api.workspaceName.ifEmpty { "Rosterk" } }, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = NAVY, modifier = Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(16.dp))
    Text("Hi, " + me.optString("name"), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = INK)
    Text("ID: " + me.optString("eid", Api.username), fontSize = 14.sp, color = MUTED)
    Spacer(Modifier.height(4.dp))
    Text(
        mapOf("in" to "You are clocked in", "out" to "You are clocked out", "break" to "You are on your unpaid break", "pbreak" to "You are on your paid break")[status] ?: "",
        fontSize = 16.sp, color = Color(0xFF4A5568)
    )
    Text(siteLine(me, status), fontSize = 13.sp, color = MUTED)
    Spacer(Modifier.height(14.dp))
    val btns = buttonsFor(me)
    for (b in btns.filter { it.kind != "in" && it.kind != "out" }) {
        Box(
            Modifier.fillMaxWidth().padding(bottom = 10.dp).background(Color.White, RoundedCornerShape(12.dp))
                .border(1.dp, LINE, RoundedCornerShape(12.dp)).clickable(enabled = !vm.busy) { tap(b.kind) }.padding(16.dp)
        ) { Text(b.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = INK) }
    }
    for (b in btns.filter { it.kind == "in" || it.kind == "out" }) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Button(
                onClick = { tap(b.kind) }, enabled = !vm.busy,
                colors = ButtonDefaults.buttonColors(containerColor = b.color),
                shape = RoundedCornerShape(6.dp), modifier = Modifier.width(230.dp).height(58.dp)
            ) { Text(b.label.uppercase(), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (vm.busy) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(vm.msg.ifEmpty { "Please wait\u2026" })
        }
    } else if (vm.msg.isNotEmpty()) {
        val bad = vm.msg.startsWith("Your location") || vm.msg.contains("must") || vm.msg.contains("too") ||
            vm.msg.contains("not") || vm.msg.contains("required") || vm.msg.contains("No ") || vm.msg.contains("Too early") || vm.msg.contains("Clock out")
        Text(vm.msg, color = if (bad) RED else GREEN, fontWeight = FontWeight.Medium)
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (me.optJSONObject("darNeed") != null) {
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp)).border(2.dp, Color(0xFFB32020), RoundedCornerShape(12.dp))
                .clickable { vm.showDar = true }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Write your DAR now", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB32020))
                Text("Your shift ends soon. You need the DAR to clock out.", fontSize = 14.sp, color = Color(0xFF4A5568))
            }
            Text("›", fontSize = 26.sp, color = MUTED)
        }
    }
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(12.dp))
            .border(2.dp, Color(0xFFB32020), RoundedCornerShape(12.dp))
            .clickable { scope.launch { val e = openIncidentForm(ctx); if (e != null) vm.msg = e } }.padding(16.dp)
    ) { Text("Report an incident", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB32020)) }
    LiveCard(vm)
    val ups = me.optJSONArray("ups").objs()
    if (ups.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        Text("UPCOMING SCHEDULE", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MUTED)
        Spacer(Modifier.height(6.dp))
        for (u in ups.take(6)) {
            WhiteCard(Modifier.padding(vertical = 4.dp)) {
                Text(u.optString("site").ifEmpty { "No location set" }, fontWeight = FontWeight.Bold, color = INK)
                Text(fmtDate(u.optString("date")) + "   " + fmtHm(u.optString("st")) + " \u2013 " + fmtHm(u.optString("en")), color = MUTED, fontSize = 14.sp)
                Text(if (u.optString("cf") == "ok") "Confirmed" else "Needs confirmation", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = if (u.optString("cf") == "ok") GREEN else Color(0xFFB36B00))
            }
        }
    }
}

@Composable
private fun AlertsTab(vm: AppVm, me: JSONObject) {
    val ctx = LocalContext.current
    val notices = me.optJSONArray("notices").objs()
    val toConfirm = me.optJSONArray("ups").objs().filter { it.optString("cf") != "ok" }
    if (notices.isEmpty() && toConfirm.isEmpty()) Text("You have no alerts.", color = MUTED)
    for (n in notices) {
        WhiteCard(Modifier.padding(vertical = 4.dp), border = Color(0xFFF0A8A8)) {
            Text(n.optString("text"), color = INK)
            Text(fmtDayTime(n.optString("at")), color = MUTED, fontSize = 12.sp)
            TextButton(onClick = { vm.dismissNotice(ctx, n.optString("id")) }) { Text("OK, clear") }
        }
    }
    if (toConfirm.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("SHIFTS TO CONFIRM (" + toConfirm.size + ")", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MUTED)
        for (u in toConfirm) {
            WhiteCard(Modifier.padding(vertical = 4.dp)) {
                Text(u.optString("site").ifEmpty { "No location set" }, fontWeight = FontWeight.Bold, color = INK)
                Text(fmtDate(u.optString("date")) + "   " + fmtHm(u.optString("st")) + " \u2013 " + fmtHm(u.optString("en")), color = MUTED, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.confirmShift(ctx, u.optString("id")) }, enabled = !vm.busy, shape = RoundedCornerShape(10.dp)) { Text("Confirm shift") }
            }
        }
    }
    if (vm.msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(vm.msg, color = if (vm.msg.contains("confirmed")) GREEN else RED) }
}

private fun siteLine(me: JSONObject, status: String): String {
    val cur = me.optJSONArray("cur")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    val sites = me.optJSONArray("sites").objs()
    if (status == "out" && cur.isEmpty()) return "No scheduled shift right now."
    if (sites.isEmpty()) return "No work location with a map position is set for you yet."
    val shown = sites.filter { cur.isEmpty() || cur.contains(it.optString("name")) }.ifEmpty { sites }
    return (if (cur.isNotEmpty() && status == "out") "Next work location: " else "Work location: ") + shown.joinToString(", ") { it.optString("name") }
}
