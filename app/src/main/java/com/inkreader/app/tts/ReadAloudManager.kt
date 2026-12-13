package com.inkreader.app.tts

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 朗读状态。
 */
data class ReadAloudState(
    val playing: Boolean = false,
    val paused: Boolean = false,
    val synthesizing: Boolean = false,
    val buffered: Int = 0,
    val currentSegment: Int = 0,
    val totalSegments: Int = 0,
    val currentText: String = "",
    val title: String = "",
    val error: String? = null,
)

/**
 * 朗读管理器（单例，绑应用上下文）。
 *
 * 统一调度两条链路：
 *  - 系统引擎 → [SystemTtsEngine] 直接说文本
 *  - 云端/AI 引擎 → [TtsSynthesizer] 合成字节 → 缓存文件 → [MediaPlayer] 播放
 *
 * 支持：播放/暂停/继续/停止/上一段/下一段、语速、断点续读（记住段落索引）。
 */
class ReadAloudManager private constructor(private val appContext: Context) {

    private val store: TtsEngineStore by lazy { TtsEngineStore(appContext) }
    private val synthesizer: TtsSynthesizer by lazy { TtsSynthesizer(store) }
    private val systemTts: SystemTtsEngine by lazy { SystemTtsEngine(appContext) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var playJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var session = 0

    private val segments = mutableListOf<String>()
    private var cursor = 0
    /** 连续朗读：读完当前文本后，由外部翻页并提供下一页文本；返回 null 表示到书尾。 */
    private var pageSupplier: (suspend () -> String?)? = null
    /** 段落高亮回调：传入当前朗读段落文本，null 表示清除高亮。 */
    var onSpeakingText: ((String?) -> Unit)? = null
    private var chunkSize = 150
    private val cacheDir: File by lazy {
        File(appContext.cacheDir, "tts").apply { mkdirs() }
    }

    private val _state = MutableStateFlow(ReadAloudState())
    val state: StateFlow<ReadAloudState> = _state.asStateFlow()

    val isActive: Boolean get() = _state.value.playing || _state.value.paused

    fun engineStore(): TtsEngineStore = store
    fun synthesizer(): TtsSynthesizer = synthesizer
    fun systemVoices(): List<TtsVoice> = systemTts.voices()

    @Synchronized fun segmentCount(): Int = segments.size
    @Synchronized fun segmentAt(index: Int): String? = segments.getOrNull(index)
    @Synchronized fun appendSegments(parts: List<String>) { segments.addAll(parts) }

    /**
     * 开始朗读一段文本（自动分句）。
     * [nextPage] 非空时启用连续朗读：当前文本读完后自动翻页取下一页继续读。
     */
    fun start(text: String, title: String = "", nextPage: (suspend () -> String?)? = null) {
        if (text.isBlank()) return
        stopInternal(clearSegments = true)
        chunkSize = store.readAloud.value.readChunkSize
        pageSupplier = nextPage
        val parts = SpeechSegmenter.split(text, chunkSize)
        if (parts.isEmpty()) return
        segments.clear()
        segments.addAll(parts)
        cursor = 0
        playFromCursor(title)
    }

    /** 从当前断点继续。 */
    private fun playFromCursor(title: String = _state.value.title) {
        val mySession = ++session
        playJob?.cancel()
        // 同步先把 playing 置 true，避免前台服务订阅到默认 false/false 误判为播放结束而 stopSelf
        _state.value = ReadAloudState(
            playing = true, paused = false, currentSegment = cursor,
            totalSegments = segments.size, currentText = segments.getOrNull(cursor).orEmpty(),
            title = title
        )
        Log.d("InkTTS", "playFromCursor: session=$mySession, cursor=$cursor, total=${segments.size}")
        playJob = scope.launch {
            val prefs = store.readAloud.value
            val engine = store.engine(prefs.engineId)
            Log.d("InkTTS", "playFromCursor: engine=${engine?.provider?.label ?: "system"} id=${engine?.id}")
            if (engine == null || prefs.engineId == TtsEngineStore.SYSTEM_ENGINE_ID) {
                playWithSystem(mySession, prefs, title)
            } else {
                playWithCloud(mySession, engine, prefs, title)
            }
        }
    }

    private suspend fun playWithSystem(mySession: Int, prefs: ReadAloudPreferences, title: String) {
        if (!systemTts.awaitReady()) {
            _state.value = _state.value.copy(
                playing = false, error = "系统朗读引擎不可用，请在设置中安装语音数据或改用云端引擎"
            )
            return
        }
        systemTts.setVoice(prefs.voiceId)
        var noMore = false
        while (mySession == session && scope.isActive) {
            // 与云端一致：读完当前文本后翻页取下一页续读
            while (cursor >= segmentCount() && !noMore && mySession == session && scope.isActive) {
                val supplier = pageSupplier
                if (supplier == null) { noMore = true; break }
                val nextText = try { supplier() } catch (_: Throwable) { null }
                if (nextText.isNullOrBlank()) { noMore = true; break }
                appendSegments(SpeechSegmenter.split(nextText, chunkSize))
            }
            if (cursor >= segmentCount()) break
            val text = segmentAt(cursor) ?: break
            _state.value = _state.value.copy(
                playing = true, paused = false,
                currentSegment = cursor, totalSegments = segmentCount(),
                currentText = text, title = title, error = null,
            )
            onSpeakingText?.invoke(text)
            val ok = withContext(Dispatchers.Main) {
                systemTts.speakOne(text, prefs.speed, prefs.pitch)
            }
            if (!ok || mySession != session) break
            cursor++
        }
        if (mySession == session) {
            onSpeakingText?.invoke(null)
            _state.value = _state.value.copy(
                playing = false, currentSegment = segmentCount(),
                currentText = "", paused = false,
            )
        }
    }

    private suspend fun playWithCloud(
        mySession: Int,
        engine: TtsEngine,
        prefs: ReadAloudPreferences,
        title: String,
    ) {
        val ext = engine.provider.audioFormats.firstOrNull() ?: "mp3"
        // 缓冲池：1 条在播 + 最多 3 条已合成待播。生产者提前合成，消费者只管播放。
        val pool = java.util.concurrent.ConcurrentHashMap<Int, File>()
        val producerDone = java.util.concurrent.atomic.AtomicBoolean(false)
        val producerError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val noMorePages = java.util.concurrent.atomic.AtomicBoolean(false)

        try {
            coroutineScope {
                // 生产者：从当前断点往前合成，池子满时稍等，保证不无限占用内存/显存
                launch(Dispatchers.IO) {
                    var i = cursor
                    while (isActive && mySession == session) {
                        // 翻页预取：需要的新段还没生成时，提前翻页取文本接上去，
                        // 这样翻页处的首段也在池子里预先合成，不会卡等待。
                        while (i >= segmentCount() && !noMorePages.get() && isActive && mySession == session) {
                            val supplier = pageSupplier
                            if (supplier == null) { noMorePages.set(true); break }
                            val nextText = try { supplier() } catch (_: Throwable) { null }
                            if (nextText.isNullOrBlank()) { noMorePages.set(true); break }
                            appendSegments(SpeechSegmenter.split(nextText, chunkSize))
                        }
                        if (i >= segmentCount()) break
                        if (pool.containsKey(i)) { i++; continue }
                        while (pool.size >= PREFETCH && isActive && mySession == session) delay(80)
                        if (!isActive || mySession != session) break
                        val text = segmentAt(i) ?: break
                        val out = File(cacheDir, "seg_${mySession}_$i.$ext")
                        try {
                            val ok = synthesizer.synthesizeToFile(
                                engine = engine,
                                request = TtsSynthesisRequest(
                                    text = text,
                                    voiceId = prefs.voiceId.ifBlank { engine.voiceId },
                                    speed = prefs.speed,
                                    pitch = prefs.pitch,
                                    format = ext,
                                ),
                                output = out,
                            )
                            if (!ok) { out.delete(); break }
                            if (!isActive || mySession != session) { out.delete(); break }
                            pool[i] = out
                            _state.value = _state.value.copy(buffered = pool.size)
                        } catch (t: Throwable) {
                            out.delete()
                            producerError.set(t.message?.let { TtsError.sanitize(it) } ?: "合成失败")
                            break
                        }
                        i++
                    }
                    producerDone.set(true)
                }

                // 消费者：播完立刻取池子里已合成好的下一段，几乎无等待
                while (cursor < segmentCount() && mySession == session && isActive) {
                    val index = cursor
                    var file = pool.remove(index)
                    while (file == null && !producerDone.get() && mySession == session && isActive) {
                        _state.value = _state.value.copy(synthesizing = true, buffered = pool.size)
                        delay(60)
                        file = pool.remove(index)
                    }
                    _state.value = _state.value.copy(synthesizing = false, buffered = pool.size)
                    if (file == null) break // 合成失败或会话已切换
                    if (mySession != session || !isActive) { file.delete(); break }

                    val currentText = segmentAt(index).orEmpty()
                    _state.value = _state.value.copy(
                        playing = true, paused = false,
                        currentSegment = index, totalSegments = segmentCount(),
                        currentText = currentText, title = title, error = null,
                    )
                    onSpeakingText?.invoke(currentText)
                    playFile(mySession, file)
                    file.delete()
                    if (mySession != session) break
                    cursor = index + 1
                }
            }
            if (mySession == session) onSpeakingText?.invoke(null)
            if (producerError.get() != null && mySession == session && cursor >= segmentCount()) {
                _state.value = _state.value.copy(playing = false, error = producerError.get())
            } else if (mySession == session) {
                _state.value = _state.value.copy(
                    playing = false, currentSegment = segmentCount(),
                    currentText = "", paused = false, buffered = 0,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (mySession == session) {
                _state.value = _state.value.copy(
                    playing = false,
                    error = t.message?.let { TtsError.sanitize(it) } ?: "朗读失败",
                )
            }
        } finally {
            pool.values.forEach { it.delete() } // 清理未播的缓冲文件
            pool.clear()
            _state.value = _state.value.copy(synthesizing = false, buffered = 0)
        }
    }

    /** 用 MediaPlayer 播放单个音频文件，支持暂停/继续，返回是否被中断。 */
    private suspend fun playFile(mySession: Int, file: File) {
        withContext(Dispatchers.Main) {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener { /* 由 withContext 等待信号 */ }
            }
            mediaPlayer = player
            player.start()
            Log.d("InkTTS", "playFile: START dur=${player.duration}ms session=$mySession")
        }
        // 等待播放完成或暂停/停止
        while (mySession == session && scope.isActive) {
            val mp = withContext(Dispatchers.Main) { mediaPlayer }
            if (mp == null) break
            val done = withContext(Dispatchers.Main) {
                val duration = mp.duration
                duration > 0 && mp.currentPosition >= duration - 40
            }
            if (done) break
            // 暂停时停在这里
            while (_state.value.paused && mySession == session) delay(80)
            delay(60)
        }
        withContext(Dispatchers.Main) {
            mediaPlayer?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
            mediaPlayer = null
        }
    }

    fun pause() {
        Log.d("InkTTS", "pause: playing=${_state.value.playing} paused=${_state.value.paused}")
        if (!_state.value.playing) return
        _state.value = _state.value.copy(playing = false, paused = true)
        mediaPlayer?.pause()
        // 系统 TTS 无暂停，停止即视为暂停（继续时重读当前段）
        if (isSystemEngine()) systemTts.stop()
    }

    fun resume() {
        Log.d("InkTTS", "resume: playing=${_state.value.playing} paused=${_state.value.paused} buffered=${_state.value.buffered}")
        if (!_state.value.paused) return
        if (isSystemEngine()) {
            // 系统 TTS 从当前段重读
            playFromCursor(_state.value.title)
        } else {
            _state.value = _state.value.copy(playing = true, paused = false)
            mediaPlayer?.start()
        }
    }

    fun togglePlayPause() {
        Log.d("InkTTS", "toggle: playing=${_state.value.playing} paused=${_state.value.paused}")
        when {
            _state.value.playing -> pause()
            _state.value.paused -> resume()
        }
    }

    /** 下一段：停止当前，游标 +1 后重播。 */
    fun next() {
        if (cursor >= segments.size - 1) return
        cursor++
        playFromCursor(_state.value.title)
    }

    /** 上一段。 */
    fun prev() {
        if (cursor <= 0) return
        cursor--
        playFromCursor(_state.value.title)
    }

    fun stop() = stopInternal(clearSegments = true)

    private fun stopInternal(clearSegments: Boolean) {
        session++
        onSpeakingText?.invoke(null)
        playJob?.cancel()
        playJob = null
        systemTts.stop()
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) mp.stop()
                mp.release()
            } catch (_: Exception) {}
        }
        mediaPlayer = null
        if (clearSegments) {
            segments.clear()
            cursor = 0
            _state.value = ReadAloudState()
        }
    }

    private fun isSystemEngine(): Boolean {
        val id = store.readAloud.value.engineId
        return id == TtsEngineStore.SYSTEM_ENGINE_ID || store.engine(id) == null
    }

    fun dismissError() {
        _state.value = _state.value.copy(error = null)
    }

    fun release() {
        stopInternal(clearSegments = true)
        systemTts.shutdown()
        scope.cancel()
    }

    companion object {
        const val PREFETCH = 3

        @Volatile
        private var INSTANCE: ReadAloudManager? = null

        fun get(context: Context): ReadAloudManager =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: ReadAloudManager(context.applicationContext).also { INSTANCE = it }
            }
    }
}

/** 对外暴露的错误脱敏（复用 Provider 层实现）。 */
object TtsError {
    fun sanitize(raw: String): String =
        com.inkreader.app.tts.provider.TtsErrorSanitizer.sanitize(raw)
}
