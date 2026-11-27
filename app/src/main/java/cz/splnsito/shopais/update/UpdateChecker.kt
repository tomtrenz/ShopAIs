package cz.splnsito.shopais.update

import android.content.Context
import cz.splnsito.shopais.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val pageUrl: String)

/**
 * Kontrola aktualizací na stabilním kanálu = poslední „Latest“ release na GitHubu
 * (pre-release/beta verze GitHub do „latest“ nezahrnuje). Nic se neinstaluje samo –
 * aplikace jen nabídne stažení APK ze stálého odkazu.
 */
class UpdateChecker(context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available.asStateFlow()

    /** Ověří nejvýš jednou za [INTERVAL_MS], pokud [force] není true. Vrací nalezenou verzi. */
    suspend fun check(force: Boolean = false): UpdateInfo? {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST, 0) < INTERVAL_MS) return _available.value
        val info = withContext(Dispatchers.IO) { runCatching { fetchLatest() }.getOrNull() } ?: return _available.value
        prefs.edit().putLong(KEY_LAST, now).apply()
        _available.value = info.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
        return _available.value
    }

    fun dismiss() { _available.value = null }

    private fun fetchLatest(): UpdateInfo? {
        val conn = URL(API_URL).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "ShopAIs-Android")
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        try {
            if (conn.responseCode != 200) return null
            val json = Json.parseToJsonElement(conn.inputStream.bufferedReader().readText()).jsonObject
            if (json["prerelease"]?.jsonPrimitive?.boolean == true || json["draft"]?.jsonPrimitive?.boolean == true) return null
            val tag = json["tag_name"]?.jsonPrimitive?.content ?: return null
            val page = json["html_url"]?.jsonPrimitive?.content ?: RELEASES_URL
            return UpdateInfo(tag.removePrefix("v"), page)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val STABLE_APK_URL = "https://github.com/tomtrenz/ShopAIs/releases/latest/download/ShopAIs.apk"
        const val RELEASES_URL = "https://github.com/tomtrenz/ShopAIs/releases/latest"
        private const val API_URL = "https://api.github.com/repos/tomtrenz/ShopAIs/releases/latest"
        private const val KEY_LAST = "last_check"
        private const val INTERVAL_MS = 12 * 60 * 60 * 1000L

        /** Porovná verze typu 1.2.3 (případné přípony za pomlčkou ignoruje). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate); val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
