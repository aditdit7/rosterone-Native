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

    private var session: String
        get() = prefs.getString("sid", "") ?: ""
        set(v) { prefs.edit().putString("sid", v).apply() }

    val hasSession: Boolean get() = session.isNotEmpty()

    fun clearSession() { session = "" }

    suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val json = "application/json".toMediaType()
            val rb = if (method == "GET") null else (body?.toString() ?: "{}").toRequestBody(json)
            val b = Request.Builder().url(BASE + path).method(method, rb)
                .header("X-Requested-With", "hr")
                .header("Accept", "application/json")
            if (session.isNotEmpty()) b.header("Cookie", "hr_session=$session")
            try {
                client.newCall(b.build()).execute().use { r ->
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
                        onLoggedOut?.invoke()
                    }
                    if (!r.isSuccessful) {
                        throw ApiError(j.optString("error", "Something went wrong (${r.code}). Try again."), r.code, j)
                    }
                    j
                }
            } catch (e: ApiError) {
                throw e
            } catch (e: IOException) {
                throw ApiError("No connection. Check your internet and try again.", 0, null)
            }
        }
}
