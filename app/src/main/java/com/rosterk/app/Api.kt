package com.rosterk.app

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiError(message: String, val status: Int, val body: JSONObject?) : Exception(message)

/** Talks to the same Rosterk server the website uses (session cookie + X-Requested-With header). */
object Api {
    const val BASE = "https://app.rosterk.com"

    private lateinit var prefs: SharedPreferences
    var onLoggedOut: (() -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("rosterk", Context.MODE_PRIVATE)
    }

    var company: String
        get() = prefs.getString("company", "") ?: ""
        set(v) { prefs.edit().putString("company", v).apply() }

    var username: String
        get() = prefs.getString("username", "") ?: ""
        set(v) { prefs.edit().putString("username", v).apply() }

    var workspaceName: String
        get() = prefs.getString("wsName", "") ?: ""
        set(v) { prefs.edit().putString("wsName", v).apply() }

    /** Workspaces (companies) this person belongs to, saved after sign-in. Only more than one in multi-company mode. */
    var workspaces: List<Pair<String, String>>
        get() = try {
            val a = org.json.JSONArray(prefs.getString("ws", "[]"))
            (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("id") to o.getString("name") } }
        } catch (e: Exception) { emptyList() }
        set(v) {
            val a = org.json.JSONArray(); v.forEach { a.put(JSONObject().put("id", it.first).put("name", it.second)) }
            prefs.edit().putString("ws", a.toString()).apply()
        }

    // One saved sign-in per workspace, so switching back does not ask for the password again.
    private fun sidKey(co: String) = "sid_" + co
    private var session: String
        get() = prefs.getString(sidKey(company), "") ?: ""
        set(v) { prefs.edit().putString(sidKey(company), v).apply() }

    fun hasSessionFor(co: String) = (prefs.getString(sidKey(co), "") ?: "").isNotEmpty()
    fun forgetAll() {
        val e = prefs.edit(); prefs.all.keys.filter { it.startsWith("sid_") }.forEach { e.remove(it) }
        e.remove("ws").remove("wsName").apply()
    }

    val hasSession: Boolean get() = session.isNotEmpty()

    fun clearSession() { session = "" }

    /** Raw bytes of a picture (for example the profile photo). Null when there is none. */
    suspend fun bytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder().url(BASE + path).header("X-Requested-With", "hr")
            if (session.isNotEmpty()) b.header("Cookie", "hr_session=$session")
            client.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        } catch (e: Throwable) { null }
    }

    suspend fun call(method: String, path: String, body: JSONObject? = null, quiet401: Boolean = false): JSONObject =
        withContext(Dispatchers.IO) {
            val json = "application/json".toMediaType()
            val rb = if (method == "GET") null else (body?.toString() ?: "{}").toRequestBody(json)
            val b = Request.Builder().url(BASE + path).method(method, rb)
                .header("X-Requested-With", "hr")
                .header("Accept", "application/json")
            if (session.isNotEmpty()) b.header("Cookie", "hr_session=$session")
            var attempt = 0
            while (true) {
                try {
                    return@withContext client.newCall(b.build()).execute().use { r ->
                        val text = r.body?.string().orEmpty()
                        val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
                        if (path == "/api/login" && r.isSuccessful) {
                            for (h in r.headers("Set-Cookie")) {
                                val m = Regex("hr_session=([^;]+)").find(h)
                                if (m != null) session = m.groupValues[1]
                            }
                        }
                        if (r.code == 401 && path != "/api/login") {
                            clearSession()
                            if (!quiet401) onLoggedOut?.invoke()
                        }
                        if (!r.isSuccessful) {
                            throw ApiError(j.optString("error", "Something went wrong (${r.code}). Try again."), r.code, j)
                        }
                        j
                    }
                } catch (e: ApiError) {
                    throw e
                } catch (e: IOException) {
                    // the request never reached the server for these, so it is safe to try again; a plain read is always safe
                    val safe = method == "GET" || e is java.net.ConnectException || e is java.net.UnknownHostException
                    if (attempt < 2 && safe) { attempt++; kotlinx.coroutines.delay(700L * attempt); continue }
                    val why = (e.javaClass.simpleName + (e.message?.let { ": " + it.take(70) } ?: ""))
                    throw ApiError("No connection ($why). Check your internet and try again.", 0, null)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
}
