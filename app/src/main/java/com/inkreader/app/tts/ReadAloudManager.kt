package com.inkreader.app.tts

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 朗读单元：一个自然段 + 它在书里的定位锚点（JSON 字符串，由阅读引擎解释）。 */
data class ReadingUnit(val text: String, val anchor: String)

/** 一章的朗读单元；index 为 EPUB spine 下标或 TXT 分块下标。 */
data class ChapterUnits(val index: Int, val title: String, val units: List<ReadingUnit>)

/** 当前屏幕正在看的位置：从这一章的这一段开始读。 */
data class ViewStart(val chapterIndex: Int, val unitIndex: Int, val title: String)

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
    /** 用户手动翻页离开了朗读位置：屏幕归用户，自动翻页暂停。 */
    val detached: Boolean = false,
)

/** 朗读分段：一个自然段可能被按标点切成多句（共享同一段落锚点）。 */
private data class SpeechSeg(val unitIndex: Int, val anchor: String, val text: String)

/**
 * 朗读管理器（单例，绑应用上下文）。
 *
 * 统一调度两条链路：
 *  - 系统引擎 → [SystemTtsEngine] 直接说文本
 *  - 云端/AI 引擎 → [TtsSynthesizer] 合成字节 → 缓存文件 → [MediaPlayer] 播放
 *
 * 朗读位置与屏幕位置解耦：
 *  - 文本流按「章 → 自然段」加载，与视口无关；段落在流里是完整单元，不会被页边界切开；
 *  - 屏幕由 [ensureVisibleCb] 做绝对定位（幂等、可前可后），只在段落切换且不在可见页时才翻屏；
 *  - 用户手动翻页只改屏幕：检测到当前朗读段不在可见页就进入 detached，不再自动翻屏；
 *    用户翻回朗读页（或点「回到朗读」）自动恢复跟随，点「从本页开始读」则把朗读位置重设到当前页。
 */
class ReadAloudManager private constructor(private val appContext: Context) {

    private val store: TtsEngineStore by lazy { TtsEngineStore(appContext) }
    private val synthesizer: TtsSynthesizer by lazy { TtsSynthesizer(store) }
    private val systemTts: SystemTtsEngine by lazy { SystemTtsEngine(appContext) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var playJob: Job? = null
    private var startJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var session = 0

    /** 线性朗读分段（跨章连续追加）。 */
    private val segments = mutableListOf<SpeechSeg>()

    /** 已加载到第几章（-1 表示还没加载）。 */
    private var lastLoadedChapter = -1

    @Volatile
    private var endOfBook = false

    /** 串行化章节加载与分段追加。 */
    private val contentMutex = Mutex()

    /** 当前播放游标。生产者线程会读取它，需要 volatile。 */
    @Volatile
    private var cursor = 0

    /** 当前朗读段的锚点 / 文本（供视图变化时判断是否已回到朗读位置）。 */
    @Volatile
    private var currentAnchor = ""

    @Volatile
    private var currentText = ""

    /** 用户是否已手动翻离朗读位置。 */
    @Volatile
    private var detached = false

    /** 管理器自己正在翻屏，期间忽略视图变化回调，避免误判成用户翻页。 */
    @Volatile
    private var autoNavigating = false

    /* ---------- 阅读引擎宿主回调 ---------- */

    @Volatile
    private var loadChapterCb: (suspend (Int) -> ChapterUnits?)? = null

    @Volatile
    private var ensureVisibleCb: (suspend (String) -> Boolean)? = null

    @Volatile
    private var isVisibleCb: (suspend (String) -> Boolean)? = null

    @Volatile
    private var viewStartCb: (suspend () -> ViewStart?)? = null

    /** 段落高亮回调：(anchor, text)；anchor 为 null 表示清除高亮。 */
    @Volatile
    var onHighlight: ((String?, String?) -> Unit)? = null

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

    /** 绑定当前阅读页（Activity）提供的阅读引擎能力。 */
    fun bindHost(
        loadChapter: suspend (Int) -> ChapterUnits?,
        ensureVisible: suspend (String) -> Boolean,
        isVisible: suspend (String) -> Boolean,
        viewStart: suspend () -> ViewStart?,
        onHighlight: (String?, String?) -> Unit,
    ) {
        loadChapterCb = loadChapter
        ensureVisibleCb = ensureVisible
        isVisibleCb = isVisible
        viewStartCb = viewStart
        this.onHighlight = onHighlight
    }

    /** 阅读页销毁时解绑：已加载的分段会继续播完，但不再请求新章节 / 翻屏。 */
    fun clearHost() {
        loadChapterCb = null
        ensureVisibleCb = null
        isVisibleCb = null
        viewStartCb = null
        onHighlight = null
    }

    @Synchronized fun segmentCount(): Int = segments.size
    @Synchronized private fun segmentAt(index: Int): SpeechSeg? = segments.getOrNull(index)

    /** 调用方需持有 this 锁。 */
    private fun appendUnitsLocked(units: List<ReadingUnit>, from: Int) {
        for (ui in from until units.size) {
            val u = units[ui]
            val parts = SpeechSegmenter.split(u.text, chunkSize)
            for (p in parts) {
                if (p.isNotBlank()) segments.add(SpeechSeg(ui, u.anchor, p))
            }
        }
    }

    /**
     * 确保第 [index] 个分段已经加载：不够时按章往后追加（纯文本加载，不动屏幕）。
     * 返回 false 表示没有更多内容（书尾）或宿主不可用。
     */
    private suspend fun ensureSegments(index: Int): Boolean {
        if (index < segmentCount()) return true
        return contentMutex.withLock {
            if (index < segmentCount()) return@withLock true
            if (endOfBook) return@withLock false
            val loader = loadChapterCb
            if (loader == null) {
                endOfBook = true
                return@withLock false
            }
            var next = lastLoadedChapter + 1
            var guard = 0
            while (guard++ < 300) {
                val ch = try {
                    loader(next)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                if (ch == null) {
                    endOfBook = true
                    return@withLock false
                }
                synchronized(this) {
                    if (ch.units.isNotEmpty()) appendUnitsLocked(ch.units, 0)
                    lastLoadedChapter = next
                }
                if (index < segmentCount()) return@withLock true
                next = lastLoadedChapter + 1
            }
            endOfBook = true
            false
        }
    }

    /**
     * 从当前屏幕可见页的第一个自然段开始朗读。
     * 这是「朗读」按钮与「从本页开始读」的统一入口。
     */
    fun startFromView() {
        startJob?.cancel()
        stopInternal(clearSegments = true)
        val mySession = session
        // 同步置为播放态，避免前台服务在异步取文期间误判为播放结束而 stopSelf
        _state.value = ReadAloudState(playing = true, synthesizing = true)
        startJob = scope.launch {
            val getter = viewStartCb
            if (getter == null) {
                if (mySession == session) _state.value = ReadAloudState(error = "阅读引擎未就绪")
                return@launch
            }
            val vs = try {
                getter()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (mySession != session) return@launch
            if (vs == null) {
                _state.value = ReadAloudState(error = "无法定位当前页")
                return@launch
            }
            startAt(vs.chapterIndex, vs.unitIndex, vs.title, mySession)
        }
    }

    /** 从指定章节的指定自然段开始朗读。 */
    private suspend fun startAt(chapterIndex: Int, unitIndex: Int, titleHint: String, mySession: Int) {
        val loader = loadChapterCb
        if (loader == null) {
            if (mySession == session) _state.value = ReadAloudState(error = "阅读引擎未就绪")
            return
        }
        val ch = try {
            loader(chapterIndex)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
        if (mySession != session) return
        if (ch == null || ch.units.isEmpty()) {
            _state.value = ReadAloudState(error = "当前页没有可朗读的文字")
            return
        }
        chunkSize = store.readAloud.value.readChunkSize
        val from = unitIndex.coerceIn(0, ch.units.size - 1)
        synchronized(this) {
            segments.clear()
            appendUnitsLocked(ch.units, from)
            lastLoadedChapter = chapterIndex
            endOfBook = false
            cursor = 0
            val first = segments.firstOrNull()
            currentAnchor = first?.anchor.orEmpty()
            currentText = first?.text.orEmpty()
        }
        detached = false
        val title = titleHint.ifBlank { ch.title }.ifBlank { _state.value.title }
        playFromCursor(title)
    }

    /** 从当前断点继续。 */
    private fun playFromCursor(title: String = _state.value.title) {
        val mySession = ++session
        playJob?.cancel()
        val first = segmentAt(cursor)
        if (first != null) {
            currentAnchor = first.anchor
            currentText = first.text
        }
        // 同步先把 playing 置 true，避免前台服务订阅到默认 false/false 误判为播放结束而 stopSelf
        _state.value = ReadAloudState(
            playing = true, paused = false, currentSegment = cursor,
            totalSegments = segmentCount(), currentText = first?.text.orEmpty(),
            title = title, detached = detached
        )
        Log.d("InkTTS", "playFromCursor: session=$mySession, cursor=$cursor, total=${segmentCount()}, detached=$detached")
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

    /**
     * 开始播第 [index] 段：跟随模式下把屏幕绝对定位到该段锚点（已可见则不动），
     * 然后按可见性高亮并更新状态。返回 null 表示会话已切换。
     */
    private suspend fun beginSegment(mySession: Int, index: Int, title: String): SpeechSeg? {
        if (mySession != session) return null
        val seg = segmentAt(index) ?: return null
        currentAnchor = seg.anchor
        currentText = seg.text
        if (detached) {
            // 用户翻到了前面「剧透」：朗读追到用户正在看的这一页时自动恢复跟随
            val checker = isVisibleCb
            if (checker != null) {
                val vis = try {
                    checker(seg.anchor)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
                if (vis) setDetached(false)
            }
        }
        if (!detached) {
            val ev = ensureVisibleCb
            if (ev != null) {
                autoNavigating = true
                try {
                    ev(seg.anchor)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                } finally {
                    autoNavigating = false
                }
            }
        }
        if (mySession != session) return null
        onHighlight?.invoke(seg.anchor, seg.text)
        _state.value = _state.value.copy(
            playing = true, paused = false, currentSegment = index,
            totalSegments = segmentCount(), currentText = seg.text,
            title = title, error = null, detached = detached
        )
        return seg
    }

    private suspend fun playWithSystem(mySession: Int, prefs: ReadAloudPreferences, title: String) {
        if (!systemTts.awaitReady()) {
            _state.value = _state.value.copy(
                playing = false, error = "系统朗读引擎不可用，请在设置中安装语音数据或改用云端引擎"
            )
            return
        }
        systemTts.setVoice(prefs.voiceId)
        while (mySession == session && scope.isActive) {
            val index = cursor
            if (!ensureSegments(index)) {
                if (endOfBook) break
                delay(40)
                continue
            }
            val seg = beginSegment(mySession, index, title) ?: break
            val ok = withContext(Dispatchers.Main) {
                systemTts.speakOne(seg.text, prefs.speed, prefs.pitch)
            }
            if (!ok || mySession != session) break
            cursor = index + 1
        }
        if (mySession == session) {
            onHighlight?.invoke(null, null)
            _state.value = _state.value.copy(
                playing = false, currentSegment = segmentCount(),
                currentText = "", paused = false, synthesizing = false,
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
        // 缓冲池：1 条在播 + 最多 bufferSize 条已合成待播（可在朗读设置里调，3~10）。
        val pool = ConcurrentHashMap<Int, File>()
        val producerDone = AtomicBoolean(false)
        val producerError = AtomicReference<String?>(null)
        val finished = AtomicBoolean(false)

        try {
            coroutineScope {
                // 生产者：从当前断点往前合成；分段不够时按章加载纯文本（不动屏幕），
                // 所以缓冲池可以提前合成下一页、下一章的内容。
                val producerJob = launch(Dispatchers.IO) {
                    try {
                        var i = cursor
                        while (isActive && mySession == session && !finished.get()) {
                            if (i >= segmentCount()) {
                                if (!ensureSegments(i)) {
                                    if (endOfBook) break
                                    delay(40)
                                    continue
                                }
                            }
                            if (pool.containsKey(i)) { i++; continue }
                            val limit = store.readAloud.value.bufferSize
                                .coerceIn(ReadAloudPreferences.MIN_BUFFER_SIZE, ReadAloudPreferences.MAX_BUFFER_SIZE)
                            while (pool.size >= limit && isActive && mySession == session && !finished.get()) delay(40)
                            if (!isActive || mySession != session || finished.get()) break
                            val seg = segmentAt(i) ?: break
                            val out = File(cacheDir, "seg_${mySession}_$i.$ext")
                            try {
                                val ok = synthesizer.synthesizeToFile(
                                    engine = engine,
                                    request = TtsSynthesisRequest(
                                        text = seg.text,
                                        voiceId = prefs.voiceId.ifBlank { engine.voiceId },
                                        speed = prefs.speed,
                                        pitch = prefs.pitch,
                                        format = ext,
                                    ),
                                    output = out,
                                )
                                if (!ok) { out.delete(); break }
                                if (!isActive || mySession != session || finished.get()) { out.delete(); break }
                                pool[i] = out
                                _state.value = _state.value.copy(buffered = pool.size)
                            } catch (e: CancellationException) {
                                out.delete()
                                throw e
                            } catch (t: Throwable) {
                                out.delete()
                                producerError.set(t.message?.let { TtsError.sanitize(it) } ?: "合成失败")
                                break
                            }
                            i++
                        }
                    } finally {
                        producerDone.set(true)
                    }
                }

                // 消费者：等音频合成好 → 跟随翻屏/高亮 → 播放；播完立刻取池子里下一段
                try {
                    while (mySession == session && isActive && !finished.get()) {
                        val index = cursor
                        if (!ensureSegments(index)) {
                            if (endOfBook) break
                            delay(40)
                            continue
                        }
                        var file = pool.remove(index)
                        while (file == null && !producerDone.get() && mySession == session && isActive) {
                            _state.value = _state.value.copy(synthesizing = true, buffered = pool.size)
                            delay(40)
                            file = pool.remove(index)
                        }
                        _state.value = _state.value.copy(synthesizing = false, buffered = pool.size)
                        if (file == null) break // 合成失败或会话已切换
                        if (mySession != session || !isActive) { file.delete(); break }

                        beginSegment(mySession, index, title)
                        if (mySession != session) { file.delete(); break }
                        playFile(mySession, file)
                        file.delete()
                        if (mySession != session) break
                        cursor = index + 1
                    }
                } finally {
                    finished.set(true)
                    producerJob.cancel()
                }
            }
            if (mySession == session) onHighlight?.invoke(null, null)
            if (mySession == session) {
                val err = producerError.get()
                if (err != null) {
                    _state.value = _state.value.copy(
                        playing = false, paused = false, synthesizing = false,
                        error = err, buffered = 0,
                    )
                } else {
                    _state.value = _state.value.copy(
                        playing = false, currentSegment = segmentCount(),
                        currentText = "", paused = false, buffered = 0, synthesizing = false,
                    )
                }
            }
        } catch (e: CancellationException) {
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
                try {
                    if (mp.isPlaying) mp.stop()
                } catch (_: Exception) {}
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

    /** 下一段：已到已加载内容的末尾时由播放循环按章续载。 */
    fun next() {
        if (!isActive && segmentCount() == 0) return
        val title = _state.value.title
        if (endOfBook && cursor + 1 >= segmentCount()) return
        cursor = cursor + 1
        setDetached(false)
        playFromCursor(title)
    }

    /** 上一段。 */
    fun prev() {
        if (cursor <= 0) return
        cursor--
        setDetached(false)
        playFromCursor(_state.value.title)
    }

    private fun setDetached(value: Boolean) {
        if (detached == value) return
        detached = value
        _state.value = _state.value.copy(detached = value)
    }

    /**
     * 阅读页的可见内容发生变化（用户翻页/跳转，或引擎自动翻屏）时调用。
     * 据此判断用户是「翻回朗读页」还是「翻离朗读页」，自动切换跟随/自由浏览。
     */
    fun onViewChanged() {
        if (!isActive) return
        val a = currentAnchor
        if (a.isEmpty()) return
        if (autoNavigating) return
        scope.launch {
            delay(120) // 等翻页动画/布局稳定
            if (!isActive || autoNavigating) return@launch
            if (a != currentAnchor) return@launch
            val checker = isVisibleCb ?: return@launch
            val vis = try {
                checker(a)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return@launch
            }
            if (a != currentAnchor || autoNavigating) return@launch
            if (vis && detached) {
                setDetached(false)
                onHighlight?.invoke(a, currentText)
            } else if (!vis && !detached) {
                setDetached(true)
                if (store.readAloud.value.pauseOnManualTurn) pause()
            }
        }
    }

    /** 「回到朗读」：把屏幕跳回当前正在朗读的段落，并恢复自动跟随。 */
    fun followCurrent() {
        val a = currentAnchor
        if (a.isEmpty()) {
            setDetached(false)
            return
        }
        scope.launch {
            setDetached(false)
            val ev = ensureVisibleCb ?: return@launch
            autoNavigating = true
            try {
                ev(a)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                autoNavigating = false
            }
            if (a == currentAnchor) onHighlight?.invoke(a, currentText)
        }
    }

    fun stop() = stopInternal(clearSegments = true)

    private fun releaseMediaPlayer() {
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) mp.stop()
                mp.release()
            } catch (_: Exception) {}
        }
        mediaPlayer = null
    }

    private fun stopInternal(clearSegments: Boolean) {
        session++
        startJob?.cancel()
        startJob = null
        onHighlight?.invoke(null, null)
        playJob?.cancel()
        playJob = null
        systemTts.stop()
        releaseMediaPlayer()
        if (clearSegments) {
            synchronized(this) {
                segments.clear()
                lastLoadedChapter = -1
                endOfBook = false
                cursor = 0
                currentAnchor = ""
                currentText = ""
            }
            detached = false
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
        startJob?.cancel()
        stopInternal(clearSegments = true)
        clearHost()
        systemTts.shutdown()
        scope.cancel()
    }

    companion object {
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
