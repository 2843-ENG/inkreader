package com.inkreader.app.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 系统内置 TTS 封装。
 *
 * 与云端引擎不同，Android TextToSpeech 直接「说」文本而不产出字节，
 * 因此单独封装成基于回调的队列播放器，供 [ReadAloudManager] 统一调度。
 */
class SystemTtsEngine(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var onDone: (() -> Unit)? = null
    private var errorCallback: ((String) -> Unit)? = null
    private var session = 0

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        val done = onDone
                        onDone = null
                        done?.invoke()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        val err = errorCallback
                        errorCallback = null
                        err?.invoke("系统朗读失败")
                    }
                })
            }
        }
    }

    val isReady: Boolean get() = ready

    /** 可用系统音色（中文优先）。 */
    fun voices(): List<TtsVoice> {
        val all: List<android.speech.tts.Voice> = tts?.voices?.toList() ?: emptyList()
        return all.map { v ->
            val name: String = v.name ?: ""
            TtsVoice(
                id = name,
                displayName = name,
                locale = v.locale?.toString() ?: "",
            )
        }.sortedByDescending { it.locale.startsWith("zh", ignoreCase = true) }
    }

    /** 设置音色。 */
    fun setVoice(voiceName: String) {
        val voice = tts?.voices?.firstOrNull { it.name == voiceName }
        if (voice != null) tts?.setVoice(voice)
        else tts?.setLanguage(Locale.CHINA)
    }

    /** 逐句朗读，全部完成后回调 onComplete。 */
    fun speak(
        segments: List<String>,
        speed: Float,
        pitch: Float,
        onComplete: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val engine = tts
        if (!ready || engine == null) {
            onError("系统朗读引擎未就绪，请检查系统语音数据")
            return
        }
        val currentSession = ++session
        engine.setSpeechRate(speed.coerceIn(0.1f, 4f))
        engine.setPitch(pitch.coerceIn(0.1f, 2f))
        onDone = null
        errorCallback = onError

        segments.forEachIndexed { i, text ->
            val id = "ink_${currentSession}_$i"
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = engine.speak(text, mode, null, id)
            if (result != TextToSpeech.SUCCESS) {
                onError("系统朗读启动失败")
                return
            }
        }
        // 最后一句播完触发完成回调
        if (segments.isNotEmpty()) {
            onDone = {
                if (currentSession == session) onComplete()
            }
        } else {
            onComplete()
        }
    }

    /** 朗读单段并挂起直到该段播完（供连续朗读逐段调度）。 */
    suspend fun speakOne(text: String, speed: Float, pitch: Float): Boolean {
        if (!ready || tts == null) return false
        return suspendCancellableCoroutine { cont ->
            val currentSession = ++session
            val engine = tts!!
            engine.setSpeechRate(speed.coerceIn(0.1f, 4f))
            engine.setPitch(pitch.coerceIn(0.1f, 2f))
            onDone = { if (currentSession == session && cont.isActive) cont.resume(true) }
            errorCallback = { msg -> if (currentSession == session && cont.isActive) cont.resume(false) }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ink_one_$currentSession")
            if (result != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
        }
    }

    /** 当前是否正在朗读。 */
    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    fun stop() {
        session++
        onDone = null
        errorCallback = null
        tts?.stop()
    }

    fun shutdown() {
        session++
        tts?.shutdown()
        tts = null
        ready = false
    }

    /** 挂起直到系统 TTS 初始化完成。 */
    suspend fun awaitReady(): Boolean {
        if (ready) return true
        return suspendCancellableCoroutine { cont ->
            // 简单轮询等待（TextToSpeech 没有公开的 init 挂起 API）
            val deadline = System.currentTimeMillis() + 5000
            val check = object : Runnable {
                override fun run() {
                    when {
                        ready -> if (cont.isActive) cont.resume(true)
                        System.currentTimeMillis() > deadline -> if (cont.isActive) cont.resume(false)
                        else -> android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this, 100)
                    }
                }
            }
            check.run()
        }
    }
}
