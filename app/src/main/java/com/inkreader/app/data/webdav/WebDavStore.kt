package com.inkreader.app.data.webdav

import android.content.Context
import com.inkreader.app.util.SecretBox
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class WebDavAccount(
    val id: String,
    val name: String,
    val url: String,
    val username: String,
    val password: String
) {
    fun client(): WebDavClient = WebDavClient(url, username, password)
}

class WebDavStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("ink_webdav", Context.MODE_PRIVATE)

    fun list(): List<WebDavAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isEmpty()) continue
                    add(
                        WebDavAccount(
                            id = id,
                            name = o.optString("name", "WebDAV"),
                            url = o.optString("url"),
                            username = o.optString("username"),
                            password = SecretBox.decrypt(o.optString("password"))
                        )
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(account: WebDavAccount): WebDavAccount {
        val id = account.id.ifBlank { UUID.randomUUID().toString() }
        val saved = account.copy(id = id)
        val current = list().filterNot { it.id == id } + saved
        persist(current)
        if (activeId() == null) setActiveId(id)
        return saved
    }

    fun remove(id: String) {
        persist(list().filterNot { it.id == id })
        if (activeId() == id) {
            setActiveId(list().firstOrNull()?.id)
        }
    }

    fun find(id: String?): WebDavAccount? {
        if (id == null) return null
        return list().firstOrNull { it.id == id }
    }

    fun active(): WebDavAccount? = find(activeId()) ?: list().firstOrNull()

    fun activeId(): String? = prefs.getString(KEY_ACTIVE, null)

    fun setActiveId(id: String?) {
        prefs.edit().apply {
            if (id == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, id)
        }.apply()
    }

    fun lastSyncAt(): Long = prefs.getLong(KEY_LAST_SYNC, 0L)

    fun setLastSyncAt(time: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC, time).apply()
    }

    private fun persist(items: List<WebDavAccount>) {
        val arr = JSONArray()
        items.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("name", a.name)
                    put("url", a.url)
                    put("username", a.username)
                    put("password", SecretBox.encrypt(a.password))
                }
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_ACTIVE = "active_id"
        private const val KEY_LAST_SYNC = "last_sync"

        /**
         * 进度同步文件。直接放在用户配置的目录下（可见），
         * 不用 .inkreader 这种隐藏目录，否则很多 WebDAV 客户端里看不到。
         */
        const val PROGRESS_FILE = "inkreader-sync.json"
    }
}
