# 墨阅 (inkreader) 语音朗读功能

参照 Legado with MD3 的 TTS 体系，为 inkreader 实现了完整的多引擎语音朗读能力。代码位于 `app/src/main/java/com/inkreader/app/tts/`，**已通过 `assembleDebug` 编译验证**。

## 支持的引擎（10 种）

| 类型 | Provider | 说明 |
|------|----------|------|
| 系统内置 | System | Android TextToSpeech，离线可用，中文音色优先 |
| 自定义 HTTP | HttpCustom | 书源式 JSON 规则，任意 TTS HTTP 接口 |
| OpenAI | OpenAiSpeech | gpt-4o-mini-tts / tts-1，支持 instructions 情感控制 |
| Google | GeminiTts | 多说话人预览模型，PCM→WAV |
| Fish Audio | FishAudio | 声音克隆 / 情感语音，支持自定义音色 |
| Azure | AzureSpeech | SSML，含粤语/台湾普通话音色 |
| 阿里云 | AlibabaCloud | DashScope qwen-tts（OpenAI 兼容端点） |
| AWS | AwsPolly | SigV4 签名的原生实现 |
| 火山引擎 | Volcengine | 大模型语音合成 |
| MiMo / Breeze | Mimo / BreezeTts | 多角色智能朗读，OpenAI 兼容 |

AI 引擎均支持：自定义接口地址(Base URL)、API Key、模型、音色、区域、App ID 和高级 JSON 参数；密钥用 AndroidKeyStore(AES-GCM) 加密落盘，错误信息自动脱敏（不会泄漏 sk-/api-key）。

## 使用方式

1. **配置引擎**：打开书籍 → 底部「设置」面板 → 「语音朗读」→ 添加云端/AI 引擎 → 选择服务商、填接口/密钥等 → 保存
2. **阅读时朗读**：底部菜单点「朗读」→ 弹出底部面板，上半是控件（播放/暂停、上一段、下一段、停止），下半是简单设置（语速、每段字数、进入朗读设置），同时开始朗读当前页
3. **自动连续朗读**：按「章 → 自然段」的文本流连续朗读，一路读到书尾（EPUB 自动跨章、TXT 自动跨分块）。
   跨页自然段在文本流里就是一个完整单元，整段读完才翻页；缓冲池可提前合成下一页、下一章的音频。
   屏幕由朗读管理器按段落锚点**绝对定位**（幂等、可前可后），不再依赖「相对当前屏幕翻一页」。无需任何开关
4. **手动翻页与朗读互不干扰**：朗读时手动翻页/跳目录/拖进度条只改变屏幕，不会改变朗读位置；
   屏幕离开正在朗读的段落后进入「自由浏览」（顶部出现「朗读在其他页」提示条），自动翻屏暂停；
   翻回朗读段所在页会自动恢复跟随，也可点「回到朗读」或「从本页读」（把朗读位置重设到当前页）。
   朗读设置里可开启「手动翻页时暂停朗读」，回顾前文时自动暂停
4. **后台播放**：朗读以前台服务运行，通知栏提供播放控制；锁屏/切 App 后继续播放
4. **完整设置**：底部面板里的「朗读设置」进入引擎管理等

注：朗读设置入口已统一放在阅读器内，不再出现在全局设置；独立的「音色」选择入口已移除
（音色由引擎/接口决定，例如自定义 HTTP 由 url 里的 voice 变量指定；OpenAI 等 AI 引擎在引擎配置里填默认音色 ID）。

## 自定义 HTTP 朗读接口（字段一比一对齐 legado-with-MD3）

添加引擎时服务商选「自定义 HTTP 接口」。字段严格照抄上游 `HapeLee/legado-with-MD3` 的
`HttpTTS` 实体 / `HttpTtsEditorSheet`，**没有多余的输入框**：

| 界面字段 | 对应 HttpTTS 字段 | 说明 |
|---|---|---|
| 名称（自定义） | `name` | 仅用于区分引擎 |
| URL * | `url` | 带变量的接口地址，必填 |
| 源级语速 | `speed` | 0~80，默认 5；`{{speakSpeed}}` = 此值 + 5，实际倍速 =(值+5)/10 |
| Content-Type | `contentType` | 期望的响应音频 MIME，如 `audio/mpeg`；也用于识别音频格式 |
| 并发率（concurrentRate） | `concurrentRate` | 与 Legado 同源字段对齐（本端单线程播放，暂存备用） |
| 请求头（header） | `header` | JSON 字符串，如 `{"Authorization":"Bearer xxx"}` |
| 登录 URL（loginUrl） | `loginUrl` | 需要登录的源用，对齐字段 |
| 登录 UI（loginUi） | `loginUi` | 对齐字段 |
| 登录检查 JS（loginCheckJs） | `loginCheckJs` | 对齐字段 |
| jsLib | `jsLib` | 对齐字段 |

**变量 / 内嵌表达式**：`{{speakText}}` 与 `{{java.encodeURI(speakText)}}`（URL 编码后的文字，等价）、`{{speakTextRaw}}`（原文）、`{{speakSpeed}}`（源级语速+5）。这些都按 Legado 的 `{{...}}` 语法解析；其它未识别的表达式会被替换为空，不会把占位符原样发给 TTS。

URL 支持 Legado 的「URL + 逗号后选项 JSON」写法来指定方法与 body，例如：

```
https://api.example.com/tts,{"method":"POST","headers":{"Content-Type":"application/json"},"body":{"text":"{{speakText}}","speed":"{{speakSpeed}}"}}
```

响应若是 `application/json` 或 `text/*`，按 Legado 规则当作服务器报错并把正文显示出来（密钥已脱敏）。
加密的登录会话（CookieJar / WebView 登录）本端尚未实现，相关字段仅做配置对齐与保存。

## 关于按段切分（不会把整篇文章一次发出去）

朗读是**先按章取自然段、再逐段分句合成**的：

- 阅读引擎（`reader.js`）提供 `requestChapterUnits(chapterIndex)`：把一章按**自然段**切成朗读单元，
  每个单元带一个稳定的锚点（EPUB 用段落起始处的 CFI，TXT 用分块下标 + 字符偏移）。
  文本源与视口无关，所以取下一章文本不会移动屏幕，跨页段落也不会被页边界切开；
- `ReadAloudManager` 把单元交给 `SpeechSegmenter.split(text, readChunkSize)`：**按自然段切分**，
  超长段落才按标点二次切分（多句共享同一段落锚点）。每段字数默认 150，设置页可调（40~300）；
- `playWithCloud()` 用**预合成缓冲池**（流水线）：1 条在播 + 最多 N 条已合成待播。
  后台生产者按章续载文本、提前合成后面几段放进池子，播放器播完立刻取下一段，几乎无等待——只有开头第一段要等合成。
  缓冲池大小 N 可在「朗读设置 → 缓冲池大小」里自由调节，范围 3~10（默认 3）；
- 播放端在**段落切换**时调用 `ensureAnchorVisible(anchor)` 做绝对定位：该段已在可见页则不动，
  否则按多栏几何滚到它所在页（EPUB 同章直接滚动容器，跨章先 `display(href)` 加载再从章首滚到目标页）。
  因此每段都是完整读完再翻页，红字高亮按锚点定位到段落节点，同一段落多句朗读时保持整段红字；
- 阅读页可见内容变化时通过 `InkNative.onViewChanged` 通知原生：管理器检查当前朗读段是否仍在可见页，
  不在就进入 detached（自由浏览）并停止自动翻屏，翻回朗读段所在页则自动恢复跟随。

缓冲池的意义：本地 TTS（如 GPT-SoVITS）合成慢，但实测合成速度仍快于朗读速度
（本机实测：60 字≈3 秒、120 字≈5.6 秒、240 字≈10.2 秒；朗读同样字数要 15~60 秒）。
只要池子里常备 3 段，播放速度就跟得上，不会出现"显卡狂转却没声音"。
朗读控制条会显示「正在合成第 N 段…（已缓存 M 段）」方便观察。

所以每次发给 HTTP 接口的 `{{speakText}}` 只是一个自然段，不是整篇文章。

## 架构

```
朗读文本流(reader.js 按章提供自然段+锚点，requestChapterUnits)
      ↓                         ↑ 绝对定位/可见性/高亮(ensureAnchorVisible / requestIsAnchorVisible / setSpeakingAnchor)
ReadAloudService (前台服务/通知栏控制)
      ↓
ReadAloudManager (分段、跟随/自由浏览、调度、播放、缓冲池)
      ├── 系统引擎 → SystemTtsEngine (TextToSpeech)
      └── AI 引擎  → TtsSynthesizer → ProviderRegistry → 具体 Provider
```

- `TtsModels.kt` — 引擎/音色/请求/音频/偏好数据模型
- `TtsEngineStore.kt` — 引擎配置持久化（密钥加密）
- `provider/` — Provider 接口、注册表、10 个具体实现、脱敏/WAV 工具
- `TtsSynthesizer.kt` — 合成门面 + 长文本分句
- `ReadAloudManager.kt` — 播放调度（支持暂停/续播/上下段）
- `ReadAloudService.kt` — 前台服务与通知控制
- `ui/` — 设置页与朗读悬浮控制条

## 编译

```bash
# 需要 JDK 17/21 + Android SDK（android-35）
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

> 注：仓库原先没有 gradlew，本次已补全 Gradle 8.9 wrapper。
