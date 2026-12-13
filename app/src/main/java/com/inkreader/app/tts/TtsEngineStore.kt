package com.inkreader.app.tts

import android.content.Context
import com.inkreader.app.util.SecretBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * TTS 引擎与朗读偏好的持久化存储。
 *
 * 存在 SharedPreferences（JSON）里，API Key/Secret 用 [SecretBox] 加密后落盘，
 * 与 Legado 的「密钥不落明文」策略一致。
 */
class TtsEngineStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("ink_tts", Context.MODE_PRIVATE)

    private val _engines = MutableStateFlow(loadEngines())
    val engines: StateFlow<List<TtsEngine>> = _engines.asStateFlow()

    private val _prefs = MutableStateFlow(
        ReadAloudPreferences.fromJson(prefs.getString(PREF_READ_ALOUD, "{}") ?: "{}")
    )
    val readAloud: StateFlow<ReadAloudPreferences> = _prefs.asStateFlow()

    fun engine(id: String): TtsEngine? = _engines.value.firstOrNull { it.id == id }

    fun upsert(engine: TtsEngine) {
        val next = _engines.value.toMutableList()
        val idx = next.indexOfFirst { it.id == engine.id }
        if (idx >= 0) next[idx] = engine else next.add(engine)
        persistEngines(next)
    }

    fun remove(id: String) {
        persistEngines(_engines.value.filterNot { it.id == id })
    }

    fun setEnabled(id: String, enabled: Boolean) {
        engine(id)?.copy(enabled = enabled, updatedAt = System.currentTimeMillis())
            ?.let { upsert(it) }
    }

    /** 取引擎时解密密钥字段，供 Provider 使用。 */
    fun decrypted(engine: TtsEngine): TtsEngine = engine.copy(
        apiKey = SecretBox.decrypt(engine.apiKey),
        secretKey = SecretBox.decrypt(engine.secretKey)
    )

    fun updateReadAloud(transform: (ReadAloudPreferences) -> ReadAloudPreferences) {
        val next = transform(_prefs.value)
        prefs.edit().putString(PREF_READ_ALOUD, next.toJson()).apply()
        _prefs.value = next
    }

    private fun persistEngines(list: List<TtsEngine>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("name", e.name)
                put("provider", e.provider.storageValue)
                put("baseUrl", e.baseUrl)
                put("apiKey", SecretBox.encrypt(e.apiKey))
                put("secretKey", SecretBox.encrypt(e.secretKey))
                put("region", e.region)
                put("appId", e.appId)
                put("model", e.model)
                put("voiceId", e.voiceId)
                put("optionsJson", e.optionsJson)
                put("enabled", e.enabled)
                put("createdAt", e.createdAt)
                put("updatedAt", e.updatedAt)
            })
        }
        prefs.edit().putString(PREF_ENGINES, arr.toString()).apply()
        _engines.value = list
    }

    private fun loadEngines(): List<TtsEngine> {
        val raw = prefs.getString(PREF_ENGINES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        TtsEngine(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            provider = TtsProviderType.fromStorage(o.optString("provider")),
                            baseUrl = o.optString("baseUrl", ""),
                            apiKey = SecretBox.decrypt(o.optString("apiKey", "")),
                            secretKey = SecretBox.decrypt(o.optString("secretKey", "")),
                            region = o.optString("region", ""),
                            appId = o.optString("appId", ""),
                            model = o.optString("model", ""),
                            voiceId = o.optString("voiceId", ""),
                            optionsJson = o.optString("optionsJson", "{}"),
                            enabled = o.optBoolean("enabled", true),
                            createdAt = o.optLong("createdAt", 0L),
                            updatedAt = o.optLong("updatedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val SYSTEM_ENGINE_ID = "__system__"
        private const val PREF_ENGINES = "tts_engines"
        private const val PREF_READ_ALOUD = "read_aloud_prefs"
    }
}
