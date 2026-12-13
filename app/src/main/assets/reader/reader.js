/*
 * 墨阅 阅读引擎
 * EPUB: epub.js  |  TXT: 自研分页引擎（CSS 多栏 + 字符偏移映射）
 */
(function () {
  'use strict';

  var Native = window.InkNative || null;

  var elEpub, elTxt, elClip, elFlow, elTap, elLoading, elToast;

  /** DOM 引用与手势是否已初始化 */
  var inited = false;

  /* ========================= 状态 ========================= */

  var S = {
    fontSize: 18,
    lineHeight: 1.75,
    letterSpacing: 0.01,
    paraSpacing: 0.6,
    marginH: 22,
    marginV: 34,
    fontFamily: 'serif',
    textAlign: 'justify',
    // 首帧兜底值，随后由原生 applyStyle() 覆盖；纸张定义只存在于 Kotlin 的 ReaderThemes
    bg: '#F7F3EC',
    fg: '#2B2620',
    muted: '#9A9082',
    accent: '#8A6A4B',
    themeIndex: 0
  };

  var mode = null; // 'epub' | 'txt'

  var epubState = {
    book: null,
    rendition: null,
    toc: [],
    cfi: null,
    percent: 0,
    chapter: '',
    spineIndex: -1,
    locationsReady: false,
    rendering: false
  };

  var txtState = {
    bookId: '',
    totalChars: 0,
    chunkCount: 0,
    chunkIndex: -1,
    chunkStart: 0,
    chunkLen: 0,
    chunkTitle: '',
    pages: 1,
    page: 0,
    percent: 0
  };

  var reportTimer = null;
  var edgeTimer = null;

  /** 已渲染过的 EPUB iframe document，样式变更时需要重新注入 */
  var epubDocs = [];

  /* ========================= 工具 ========================= */

  function call(fn, arg) {
    try {
      if (Native && typeof Native[fn] === 'function') {
        if (arg === undefined) Native[fn]();
        else Native[fn](arg);
      }
    } catch (e) {
      /* ignore */
    }
  }

  function toast(msg) {
    if (!elToast) return;
    elToast.textContent = msg;
    elToast.classList.add('show');
    clearTimeout(elToast.__t);
    elToast.__t = setTimeout(function () {
      elToast.classList.remove('show');
    }, 1800);
  }

  function showLoading() {
    if (!elLoading) return;
    elLoading.style.display = 'flex';
    elLoading.classList.remove('gone');
  }

  function hideLoading() {
    if (!elLoading) return;
    elLoading.classList.add('gone');
    setTimeout(function () {
      if (elLoading) elLoading.style.display = 'none';
    }, 340);
  }

  function clamp(v, a, b) {
    return v < a ? a : v > b ? b : v;
  }

  function fontStack(name) {
    // 只用系统真有的族名，最后落到 generic family。
    // 楷体在 Android 上没有内置字体，所以不再暴露成选项（见 ReaderUi 的字体列表）。
    if (name === 'sans') {
      return '"Noto Sans CJK SC", "Source Han Sans SC", "Noto Sans SC", "PingFang SC", "Microsoft YaHei", sans-serif';
    }
    if (name === 'kai') {
      return '"Kaiti SC", "KaiTi", "STKaiti", "Noto Serif CJK SC", serif';
    }
    return '"Noto Serif CJK SC", "Source Han Serif SC", "Noto Serif SC", "Songti SC", "SimSun", serif';
  }

  /** 会改变分页结果的字段；只有它们变了才需要重新排版 */
  var LAYOUT_KEYS = [
    'fontSize', 'lineHeight', 'letterSpacing', 'paraSpacing',
    'marginH', 'marginV', 'fontFamily', 'textAlign'
  ];

  function layoutChanged(before, after) {
    for (var i = 0; i < LAYOUT_KEYS.length; i++) {
      var k = LAYOUT_KEYS[i];
      if (String(before[k]) !== String(after[k])) return true;
    }
    return false;
  }

  /* ========================= 样式 ========================= */

  function applyStyle(s) {
    ensureInit();
    // 原生侧通过 evaluateJavascript 传进来的是一段 JSON 字符串（JSONObject.quote），
    // 不是对象。以前直接 for-in 遍历字符串，只会把下标 "0","1","2"… 塞进 S，
    // 真正的 bg/fg/fontSize 一个都没生效，表现就是「换纸张没反应」。
    var patch = s;
    if (typeof patch === 'string') {
      try {
        patch = JSON.parse(patch);
      } catch (e) {
        patch = null;
      }
    }
    // 先留一份旧值，用来判断这次变更是否需要重新分页
    var prev = {};
    for (var pk in S) {
      if (Object.prototype.hasOwnProperty.call(S, pk)) prev[pk] = S[pk];
    }
    if (patch && typeof patch === 'object') {
      for (var k in patch) {
        if (Object.prototype.hasOwnProperty.call(patch, k) &&
            patch[k] !== null && patch[k] !== undefined) {
          S[k] = patch[k];
        }
      }
    }
    var relayout = layoutChanged(prev, S);
    var root = document.documentElement;
    root.style.setProperty('--bg', S.bg);
    root.style.setProperty('--fg', S.fg);
    root.style.setProperty('--muted', S.muted);
    root.style.setProperty('--accent', S.accent);
    root.style.setProperty('--fs', S.fontSize + 'px');
    root.style.setProperty('--lh', String(S.lineHeight));
    root.style.setProperty('--ls', S.letterSpacing + 'em');
    root.style.setProperty('--pad-h', S.marginH + 'px');
    root.style.setProperty('--pad-v', S.marginV + 'px');
    root.style.setProperty('--font', fontStack(S.fontFamily));
    root.style.setProperty('--safe-top', (S.safeTop || 0) + 'px');
    root.style.setProperty('--safe-bottom', (S.safeBottom || 0) + 'px');

    if (mode === 'epub') applyEpubStyle();
    if (mode === 'txt' && relayout) {
      // 只换颜色时不要重排：重排会让当前页重新定位，看起来就像「自己往回翻页」
      var keep = currentCharInChunk();
      layoutTxt(keep);
    }
  }

  function applyEpubStyle() {
    var r = epubState.rendition;
    if (!r) return;
    // epub.js 的 themes 只作用于 body，标题（h1/h2）自身声明的 line-height
    // 会覆盖继承值，书里若有极端行高就会出现标题重叠，所以详细排版改用注入样式表。
    try {
      r.themes.fontSize(S.fontSize + 'px');
      r.themes.override('color', S.fg);
      r.themes.override('background', S.bg);
    } catch (e) { /* ignore */ }
    for (var i = 0; i < epubDocs.length; i++) {
      injectEpubStyle(epubDocs[i]);
    }
  }

  function buildEpubCss() {
    var lh = S.lineHeight;
    return [
      'html { background: ' + S.bg + ' !important; }',
      'body {',
      '  background: ' + S.bg + ' !important;',
      '  color: ' + S.fg + ' !important;',
      '  font-family: ' + fontStack(S.fontFamily) + ' !important;',
      '  font-size: ' + S.fontSize + 'px !important;',
      '  line-height: ' + lh + ' !important;',
      '  margin: 0 !important;',
      '  padding: 0 !important;',
      '  text-align: ' + S.textAlign + ' !important;',
      '  letter-spacing: ' + S.letterSpacing + 'em !important;',
      '}',
      '/* 统一行高：书内 CSS 常有 line-height:0 / 0.9 之类的极端值 */',
      '* { line-height: ' + lh + ' !important; }',
      '/* 标题单独给足行高与上下间距，避免多行标题叠在一起 */',
      'h1, h2, h3, h4, h5, h6,',
      '.title, .chapter-title, .chapterTitle, .ctitle, .head, .heading {',
      '  line-height: 1.38 !important;',
      '  margin: 0.85em 0 0.5em 0 !important;',
      '  padding: 0 !important;',
      '  font-weight: 600 !important;',
      '  page-break-after: avoid !important;',
      '}',
      'h1 { font-size: 1.45em !important; }',
      'h2 { font-size: 1.28em !important; }',
      'h3 { font-size: 1.14em !important; }',
      'p {',
      '  line-height: ' + lh + ' !important;',
      '  margin: 0 0 ' + S.paraSpacing + 'em 0 !important;',
      '  text-indent: 2em !important;',
      '  text-align: ' + S.textAlign + ' !important;',
      '}',
      'img { max-width: 100% !important; height: auto !important; }',
      'a { color: ' + S.accent + ' !important; }'
    ].join('\n');
  }

  function injectEpubStyle(doc) {
    if (!doc) return;
    try {
      var id = '__ink_reader_style';
      var old = doc.getElementById(id);
      if (old && old.parentNode) old.parentNode.removeChild(old);
      var style = doc.createElement('style');
      style.id = id;
      style.appendChild(doc.createTextNode(buildEpubCss()));
      var head = doc.head || doc.documentElement;
      if (head) head.appendChild(style);
    } catch (e) { /* ignore */ }
  }

  /* ========================= EPUB ========================= */

  function openEpub(url, locatorJson) {
    ensureInit();
    mode = 'epub';
    epubDocs = [];
    elEpub.classList.remove('hidden');
    elTxt.classList.add('hidden');
    // 手势统一交给外层 tap-layer：
    // iframe 内部的 clientX / clientWidth 基准不可靠，会让中间区域也被判成左右。
    elTap.classList.remove('hidden');
    showLoading();

    var locator = null;
    try {
      locator = locatorJson ? (typeof locatorJson === 'string' ? JSON.parse(locatorJson) : locatorJson) : null;
    } catch (e) {
      locator = null;
    }

    try {
      epubState.book = ePub(url);
    } catch (e) {
      call('onError', '无法打开 EPUB：' + e.message);
      hideLoading();
      return;
    }

    var book = epubState.book;
    var settled = false;
    // epub.js 内部在类型判定失败时会让 book.ready 永远 pending（不 reject），
    // 所以必须自己加看门狗，否则界面会一直停在加载态。
    var watchdog = setTimeout(function () {
      if (settled) return;
      settled = true;
      hideLoading();
      call('onError', 'EPUB 打开超时，文件可能已损坏');
    }, 12000);

    function done() {
      if (settled) return false;
      settled = true;
      clearTimeout(watchdog);
      return true;
    }

    book.ready
      .then(function () {
        return book.loaded.navigation;
      })
      .then(function (nav) {
        epubState.toc = flattenToc(nav.toc || [], 0);
        call('onToc', JSON.stringify(epubState.toc));
        return book.loaded.metadata;
      })
      .then(function (meta) {
        call('onMeta', JSON.stringify({
          title: (meta && meta.title) || '',
          creator: (meta && meta.creator) || '',
          publisher: (meta && meta.publisher) || ''
        }));
        return buildRendition();
      })
      .then(function () {
        var target = locator && locator.cfi ? locator.cfi : undefined;
        return epubState.rendition.display(target).catch(function () {
          return epubState.rendition.display();
        });
      })
      .then(function () {
        if (!done()) return;
        hideLoading();
        emitReady();
        // 后台生成精确定位索引
        try {
          book.locations.generate(1650).then(function () {
            epubState.locationsReady = true;
            reportProgress(true);
          }).catch(function () {});
        } catch (e) { /* ignore */ }
      })
      .catch(function (err) {
        if (!done()) return;
        hideLoading();
        call('onError', 'EPUB 解析失败：' + (err && err.message ? err.message : err));
      });
  }

  function buildRendition() {
    var book = epubState.book;
    var r = book.renderTo(elEpub, {
      width: '100%',
      height: '100%',
      flow: 'paginated',
      spread: 'none',
      allowScriptedContent: false,
      manager: 'default'
    });

    r.hooks.content.register(function (contents) {
      var doc = contents.document;
      if (!doc) return;
      if (epubDocs.indexOf(doc) < 0) epubDocs.push(doc);
      injectEpubStyle(doc);
    });

    r.on('relocated', function (loc) {
      if (!loc || !loc.start) return;
      epubState.cfi = loc.start.cfi;
      if (typeof loc.start.index === 'number') {
        epubState.spineIndex = loc.start.index;
      }
      var pct = 0;
      if (epubState.locationsReady && book.locations && book.locations.length()) {
        try {
          pct = book.locations.percentageFromCfi(loc.start.cfi) || 0;
        } catch (e) {
          pct = loc.start.percentage || 0;
        }
      } else {
        pct = loc.start.percentage || 0;
      }
      epubState.percent = clamp(pct, 0, 1);
      epubState.chapter = chapterOfHref(loc.start.href);
      call('onChapter', epubState.chapter);
      reportProgress();
    });

    r.on('rendered', function () {
      applyEpubStyle();
    });

    r.on('unloaded', function (view) {
      try {
        var doc = view && view.document;
        var idx = epubDocs.indexOf(doc);
        if (idx >= 0) epubDocs.splice(idx, 1);
      } catch (e) { /* ignore */ }
    });

    epubState.rendition = r;
    applyEpubStyle();
    return Promise.resolve(r);
  }

  function flattenToc(items, level) {
    var out = [];
    for (var i = 0; i < items.length; i++) {
      var it = items[i];
      out.push({
        label: (it.label || '').trim(),
        href: it.href || '',
        level: level
      });
      if (it.subitems && it.subitems.length) {
        out = out.concat(flattenToc(it.subitems, level + 1));
      }
    }
    return out;
  }

  function chapterOfHref(href) {
    if (!href) return '';
    var clean = href.split('#')[0];
    var toc = epubState.toc;
    var found = '';
    for (var i = 0; i < toc.length; i++) {
      if (toc[i].href && toc[i].href.split('#')[0] === clean) found = toc[i].label;
    }
    return found;
  }

  /* ========================= TXT 引擎 ========================= */

  function openTxt(metaJson, locatorJson) {
    ensureInit();
    mode = 'txt';
    elEpub.classList.add('hidden');
    elTxt.classList.remove('hidden');
    elTap.classList.remove('hidden');
    showLoading();

    var meta = {};
    try {
      meta = typeof metaJson === 'string' ? JSON.parse(metaJson) : (metaJson || {});
    } catch (e) {
      meta = {};
    }
    var locator = null;
    try {
      locator = locatorJson ? (typeof locatorJson === 'string' ? JSON.parse(locatorJson) : locatorJson) : null;
    } catch (e) {
      locator = null;
    }

    txtState.bookId = meta.bookId || '';
    txtState.totalChars = meta.totalChars || 0;
    txtState.chunkCount = meta.chunkCount || 0;

    if (txtState.chunkCount <= 0) {
      hideLoading();
      elFlow.innerHTML = '<p class="heading">空文件</p>';
      call('onError', '文件内容为空');
      return;
    }

    var startChunk = locator && typeof locator.chunkIndex === 'number' ? locator.chunkIndex : 0;
    var startChar = locator && typeof locator.charInChunk === 'number' ? locator.charInChunk : 0;

    requestAnimationFrame(function () {
      var ok = loadChunk(clamp(startChunk, 0, txtState.chunkCount - 1), startChar);
      if (!ok) {
        hideLoading();
        call('onError', '文本解析失败，请重新导入');
        return;
      }
      hideLoading();
      emitReady();
      reportProgress(true);
    });
  }

  function loadChunk(index, charInChunk) {
    var raw;
    try {
      raw = Native && Native.getTxtChunk ? Native.getTxtChunk(index) : null;
    } catch (e) {
      raw = null;
    }
    if (!raw) {
      toast('章节加载失败');
      return false;
    }
    var data;
    try {
      data = JSON.parse(raw);
    } catch (e) {
      return false;
    }
    txtState.chunkIndex = index;
    txtState.chunkStart = data.charStart || 0;
    txtState.chunkLen = (data.text || '').length;
    txtState.chunkTitle = data.chapterTitle || '';
    renderChunk(data.text || '', data.heading || false);
    layoutTxt(charInChunk || 0);
    if (txtState.chunkTitle) call('onChapter', txtState.chunkTitle);
    return true;
  }

  function renderChunk(text, hasHeading) {
    var parts = text.split(/\r?\n/);
    var html = '';
    var off = 0;
    for (var i = 0; i < parts.length; i++) {
      var t = parts[i];
      var isHeading = hasHeading && i === 0 && t.trim().length > 0;
      if (t.length === 0) {
        html += '<p class="blank" data-off="' + off + '" data-len="0">\u200b</p>';
      } else {
        html += '<p' + (isHeading ? ' class="heading"' : '') + ' data-off="' + off + '" data-len="' + t.length + '">' +
          escapeHtml(t) + '</p>';
      }
      off += t.length + 1;
    }
    elFlow.innerHTML = html;
    elFlow.style.transform = 'translateX(0px)';
  }

  function escapeHtml(s) {
    return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }

  function layoutTxt(charInChunk) {
    var w = elClip.clientWidth;
    if (w <= 0) {
      // 容器还没完成布局，下一帧重试（最多 20 次，避免死循环）
      layoutTxt.retry = (layoutTxt.retry || 0) + 1;
      if (layoutTxt.retry < 20) {
        requestAnimationFrame(function () {
          layoutTxt(charInChunk);
        });
      }
      return;
    }
    layoutTxt.retry = 0;
    elFlow.style.columnWidth = w + 'px';
    elFlow.style.width = w + 'px';
    elFlow.classList.add('no-anim');
    // 强制重排
    void elFlow.offsetHeight;

    var sw = elFlow.scrollWidth;
    txtState.pages = Math.max(1, Math.round(sw / w));
    var page = findPageOfChar(charInChunk || 0);
    txtState.page = clamp(page, 0, txtState.pages - 1);
    elFlow.style.transform = 'translateX(' + (-txtState.page * w) + 'px)';
    requestAnimationFrame(function () {
      elFlow.classList.remove('no-anim');
    });
    updateTxtPercent();
  }

  function findPageOfChar(offset) {
    var w = elClip.clientWidth;
    if (w <= 0) return 0;
    var ps = elFlow.querySelectorAll('p');
    var flowRect = elFlow.getBoundingClientRect();
    for (var i = 0; i < ps.length; i++) {
      var p = ps[i];
      var base = parseInt(p.getAttribute('data-off') || '0', 10);
      var len = parseInt(p.getAttribute('data-len') || '0', 10);
      if (offset <= base + len) {
        var local = clamp(offset - base, 0, len);
        var node = p.firstChild;
        if (!node) {
          return Math.max(0, Math.floor((p.getBoundingClientRect().left - flowRect.left + 2) / w));
        }
        try {
          var range = document.createRange();
          range.setStart(node, Math.min(local, (node.nodeValue || '').length));
          range.setEnd(node, Math.min(local + 1, (node.nodeValue || '').length));
          var rect = range.getBoundingClientRect();
          var left = rect.left - flowRect.left;
          return Math.max(0, Math.floor((left + 2) / w));
        } catch (e) {
          return 0;
        }
      }
    }
    return 0;
  }

  function currentCharInChunk() {
    if (mode !== 'txt' || txtState.pages <= 0) return 0;
    var rect = elClip.getBoundingClientRect();
    if (rect.width <= 0) return 0;

    // caretRangeFromPoint 吃的是**视口坐标**。之前传的是 (page*w+4, 4)：
    // 既没算上 #txt-clip 的 pad-h / pad-v 偏移，又忘了当前页是靠 transform
    // 移到视口里的。结果永远取不到光标，只能走下面的比例估算，
    // 而估算值系统性偏早 → 每次重排、每次保存进度都会往回退一页。
    var x = rect.left + 3;
    var y = rect.top + 3;
    try {
      var range = document.caretRangeFromPoint(x, y);
      if (range && range.startContainer && range.startContainer.nodeType === 3) {
        var p = range.startContainer.parentElement;
        if (p && p.hasAttribute && p.hasAttribute('data-off')) {
          var base = parseInt(p.getAttribute('data-off'), 10);
          return base + range.startOffset;
        }
      }
    } catch (e) { /* ignore */ }

    // 回退：取当前页第一个可见段落的起始偏移。
    // 宁可回到段首，也不要用「按页比例」瞎估——那会稳定地退一页。
    var ps = elFlow.querySelectorAll('p');
    for (var i = 0; i < ps.length; i++) {
      var r = ps[i].getBoundingClientRect();
      if (r.width > 0 && r.right > rect.left + 1) {
        return parseInt(ps[i].getAttribute('data-off') || '0', 10);
      }
    }
    return 0;
  }

  function updateTxtPercent() {
    if (txtState.totalChars <= 0) {
      txtState.percent = 0;
      return;
    }
    var inChunk = txtState.pages > 0 ? (txtState.page / txtState.pages) * txtState.chunkLen : 0;
    var abs = txtState.chunkStart + inChunk;
    txtState.percent = clamp(abs / txtState.totalChars, 0, 1);
  }

  /* ========================= 翻页 ========================= */

  function nextPage() {
    if (mode === 'epub') {
      var r = epubState.rendition;
      var book = epubState.book;
      if (!r) return false;
      // epub.js 的 rendition.next() 返回 reportLocation 的结果（恒为 undefined），
      // 只能靠翻页前后 CFI 是否变化判断有没有真的翻动。
      var before = epubState.cfi;
      var beforeIdx = epubState.spineIndex;
      try {
        r.next();
      } catch (e) { /* ignore */ }
      clearTimeout(edgeTimer);
      edgeTimer = setTimeout(function () {
        if (epubState.cfi !== before) return;
        // 章内已到末页：epub.js 的 scrollLeft 越界会被 WebView 回弹成 0，
        // 表现就是「在同一章里循环」，所以这里手动跳到下一个 spine 项。
        if (book && book.spine) {
          var nextIdx = (typeof beforeIdx === 'number' ? beforeIdx : -1) + 1;
          if (nextIdx >= 0 && nextIdx < book.spine.length) {
            var item = book.spine.get(nextIdx);
            if (item && item.href) {
              r.display(item.href);
              return;
            }
          }
        }
        call('onEdge', 'end');
      }, 420);
      return true;
    }
    if (mode === 'txt') {
      if (txtState.page < txtState.pages - 1) {
        txtState.page++;
        slideTo(txtState.page);
        updateTxtPercent();
        reportProgress();
        return true;
      }
      if (txtState.chunkIndex < txtState.chunkCount - 1) {
        var ok = loadChunk(txtState.chunkIndex + 1, 0);
        if (ok) reportProgress(true);
        return ok;
      }
      call('onEdge', 'end');
      return false;
    }
    return false;
  }

  function prevPage() {
    if (mode === 'epub') {
      var r = epubState.rendition;
      var book = epubState.book;
      if (!r) return false;
      var before = epubState.cfi;
      var beforeIdx = epubState.spineIndex;
      try {
        r.prev();
      } catch (e) { /* ignore */ }
      clearTimeout(edgeTimer);
      edgeTimer = setTimeout(function () {
        if (epubState.cfi !== before) return;
        if (book && book.spine) {
          var prevIdx = (typeof beforeIdx === 'number' ? beforeIdx : 0) - 1;
          if (prevIdx >= 0 && prevIdx < book.spine.length) {
            var item = book.spine.get(prevIdx);
            if (item && item.href) {
              r.display(item.href);
              return;
            }
          }
        }
        call('onEdge', 'start');
      }, 420);
      return true;
    }
    if (mode === 'txt') {
      if (txtState.page > 0) {
        txtState.page--;
        slideTo(txtState.page);
        updateTxtPercent();
        reportProgress();
        return true;
      }
      if (txtState.chunkIndex > 0) {
        var idx = txtState.chunkIndex - 1;
        var raw = null;
        try {
          raw = Native.getTxtChunk(idx);
        } catch (e) { raw = null; }
        if (!raw) return false;
        var data = JSON.parse(raw);
        var endChar = (data.text || '').length;
        var ok = loadChunk(idx, endChar);
        if (ok) {
          txtState.page = txtState.pages - 1;
          slideTo(txtState.page);
          updateTxtPercent();
          reportProgress(true);
        }
        return ok;
      }
      call('onEdge', 'start');
      return false;
    }
    return false;
  }

  function slideTo(page) {
    var w = elClip.clientWidth;
    elFlow.style.transform = 'translateX(' + (-page * w) + 'px)';
  }

  /* ========================= 进度 ========================= */

  function reportProgress(immediate) {
    clearTimeout(reportTimer);
    var fire = function () {
      call('onProgress', JSON.stringify(getProgressObject()));
    };
    if (immediate) fire();
    else reportTimer = setTimeout(fire, 320);
  }

  function getProgressObject() {
    if (mode === 'epub') {
      return {
        type: 'epub',
        cfi: epubState.cfi || '',
        percent: epubState.percent || 0,
        chapter: epubState.chapter || '',
        page: 0,
        pages: 0,
        updatedAt: Date.now()
      };
    }
    if (mode === 'txt') {
      return {
        type: 'txt',
        chunkIndex: txtState.chunkIndex,
        charInChunk: currentCharInChunk(),
        percent: txtState.percent || 0,
        chapter: txtState.chunkTitle || '',
        page: txtState.page + 1,
        pages: txtState.pages,
        updatedAt: Date.now()
      };
    }
    return { type: 'none', percent: 0, updatedAt: Date.now() };
  }

  function getProgress() {
    return JSON.stringify(getProgressObject());
  }

  /**
   * 取当前「正在看的这一页」的纯文本，供语音朗读使用。
   * TXT：取与可视裁剪区相交的段落；EPUB：取当前 rendition 可见的 iframe 正文。
   * 返回 JSON 字符串：{ title, text }。
   */
  function getVisibleText() {
    var title = '';
    var text = '';
    try {
      if (mode === 'txt') {
        title = txtState.chunkTitle || '';
        var clipRect = elClip.getBoundingClientRect();
        var ps = elFlow.querySelectorAll('p');
        var picked = [];
        for (var i = 0; i < ps.length; i++) {
          var p = ps[i];
          var r = p.getBoundingClientRect();
          // CSS 多栏：只有落在当前可视横向窗口内的段落才算「当前页」
          if (r.width > 0 && r.right > clipRect.left + 1 && r.left < clipRect.right - 1) {
            var t = (p.textContent || '').replace(/\u200b/g, '').trim();
            if (t) picked.push(t);
          }
        }
        text = picked.join('\n');
      } else if (mode === 'epub') {
        title = epubState.chapter || '';
        var r = epubState.rendition;
        var doc = null;
        if (r && r.getRange) {
          try {
            var range = r.getRange();
            if (range && range.start && range.start.container) {
              var node = range.start.container;
              doc = (node.ownerDocument) || (node.nodeType === 9 ? node : null);
            }
          } catch (e) { /* ignore */ }
        }
        if (!doc && epubDocs.length) doc = epubDocs[epubDocs.length - 1];
        if (doc) {
          var body = doc.body || (doc.documentElement && doc.documentElement.querySelector('body'));
          if (body) {
            var blocks = body.querySelectorAll('p, h1, h2, h3, h4, li, blockquote');
            var parts = [];
            for (var j = 0; j < blocks.length; j++) {
              var s = (blocks[j].textContent || '').trim();
              if (s) parts.push(s);
            }
            text = parts.join('\n') || (body.textContent || '').trim();
          }
        }
      }
    } catch (e) {
      text = '';
    }
    return JSON.stringify({ title: title, text: text || '' });
  }

  /* ========================= 朗读高亮 ========================= */
  var speakingNodes = [];
  var SPEAK_COLOR = '#e0432b'; // 朗读中的段落文字变红

  function normalizeText(s) {
    return (s || '').replace(/\s+/g, '').replace(/\u200b/g, '');
  }

  function clearSpeakingText() {
    for (var i = 0; i < speakingNodes.length; i++) {
      var n = speakingNodes[i];
      if (n && n.style) {
        n.style.color = n.__speakPrevColor || '';
        n.style.fontWeight = n.__speakPrevWeight || '';
        try { delete n.__speakPrevColor; delete n.__speakPrevWeight; } catch (e) {}
      }
    }
    speakingNodes = [];
  }

  /** 把当前正在朗读的段落变红；text 为 null/空则清除高亮。 */
  function setSpeakingText(text) {
    clearSpeakingText();
    if (!text) return;
    var target = normalizeText(text);
    if (!target) return;
    var roots = [];
    if (mode === 'txt' && elFlow) roots.push(elFlow);
    if (mode === 'epub') {
      for (var d = 0; d < epubDocs.length; d++) {
        if (epubDocs[d] && epubDocs[d].body) roots.push(epubDocs[d].body);
      }
    }
    var sels = 'p, h1, h2, h3, h4, li, blockquote';
    for (var r = 0; r < roots.length; r++) {
      var nodes = roots[r].querySelectorAll(sels);
      for (var i = 0; i < nodes.length; i++) {
        var node = nodes[i];
        var nodeText = normalizeText(node.textContent || '');
        if (!nodeText) continue;
        // 段落即朗读段：完全相等或互为前缀（朗读分段可能比段落短）
        if (nodeText === target || nodeText.indexOf(target) === 0 || target.indexOf(nodeText) === 0) {
          if (!node.style) continue;
          node.__speakPrevColor = node.style.color;
          node.__speakPrevWeight = node.style.fontWeight;
          node.style.color = SPEAK_COLOR;
          node.style.fontWeight = '600';
          speakingNodes.push(node);
        }
      }
    }
  }

  function emitReady() {
    var p = getProgressObject();
    call('onReady', JSON.stringify({
      type: mode,
      chapter: p.chapter,
      page: p.page,
      pages: p.pages,
      percent: p.percent
    }));
  }

  /* ========================= 跳转 ========================= */

  function goTo(target) {
    var t = target;
    if (typeof t === 'string') {
      try {
        t = JSON.parse(t);
      } catch (e) {
        return false;
      }
    }
    if (!t) return false;

    if (mode === 'epub' && t.cfi) {
      if (epubState.rendition) epubState.rendition.display(t.cfi);
      return true;
    }
    if (mode === 'txt') {
      var ci = typeof t.chunkIndex === 'number' ? t.chunkIndex : 0;
      var cc = typeof t.charInChunk === 'number' ? t.charInChunk : 0;
      var ok = loadChunk(clamp(ci, 0, txtState.chunkCount - 1), cc);
      if (ok) reportProgress(true);
      return ok;
    }
    return false;
  }

  function goToPercent(pct) {
    var p = clamp(Number(pct) || 0, 0, 1);
    if (mode === 'epub') {
      if (epubState.book && epubState.locationsReady) {
        var cfi = epubState.book.locations.cfiFromPercentage(p);
        if (cfi) epubState.rendition.display(cfi);
        return;
      }
      var spine = epubState.book && epubState.book.spine;
      if (spine && spine.length) {
        var idx = Math.floor(p * spine.length);
        var item = spine.get(idx);
        if (item) epubState.rendition.display(item.href);
      }
      return;
    }
    if (mode === 'txt' && txtState.totalChars > 0) {
      var target = Math.floor(p * txtState.totalChars);
      var guess = Math.floor(p * txtState.chunkCount);
      // 从估算块附近二分查找目标块
      var idx = clamp(guess, 0, txtState.chunkCount - 1);
      for (var i = idx; i < txtState.chunkCount; i++) {
        var d = chunkInfo(i);
        if (d && target < d.charStart + (d.text ? d.text.length : 0)) {
          loadChunk(i, Math.max(0, target - d.charStart));
          return;
        }
      }
      loadChunk(txtState.chunkCount - 1, 0);
    }
  }

  function chunkInfo(i) {
    try {
      var raw = Native.getTxtChunk(i);
      return raw ? JSON.parse(raw) : null;
    } catch (e) {
      return null;
    }
  }

  /* ========================= 目录跳转 ========================= */

  function goToHref(href) {
    if (mode === 'epub' && epubState.rendition && href) {
      epubState.rendition.display(href);
    }
  }

  function getToc() {
    return JSON.stringify(epubState.toc || []);
  }

  /* ========================= 手势 ========================= */

  var touchStartX = 0, touchStartY = 0, touchTime = 0, swiping = false;

  function bindGestures() {
    var layer = elTap;
    layer.addEventListener('touchstart', function (e) {
      if (e.touches.length !== 1) return;
      touchStartX = e.touches[0].clientX;
      touchStartY = e.touches[0].clientY;
      touchTime = Date.now();
      swiping = false;
    }, { passive: true });

    layer.addEventListener('touchmove', function (e) {
      if (e.touches.length !== 1) return;
      var dx = e.touches[0].clientX - touchStartX;
      var dy = e.touches[0].clientY - touchStartY;
      if (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.4) swiping = true;
    }, { passive: true });

    layer.addEventListener('touchend', function (e) {
      var t = e.changedTouches[0];
      if (!t) return;
      var dx = t.clientX - touchStartX;
      var dy = t.clientY - touchStartY;
      var dt = Date.now() - touchTime;

      if (Math.abs(dx) > 46 && Math.abs(dx) > Math.abs(dy) * 1.2 && dt < 700) {
        if (dx < 0) nextPage();
        else prevPage();
        return;
      }
      if (swiping) return;
      if (Math.abs(dx) > 12 || Math.abs(dy) > 12) return;
      if (dt > 600) return;

      var w = window.innerWidth;
      var r = t.clientX / w;
      if (r < 0.3) call('onTap', 'left');
      else if (r > 0.7) call('onTap', 'right');
      else call('onTap', 'center');
    }, { passive: true });

    layer.addEventListener('click', function (e) {
      // 兜底：某些 WebView 不派发 touchend
      if (e.__handled) return;
    });
  }

  /* ========================= 生命周期 ========================= */

  function onResize() {
    if (mode === 'txt') {
      var keep = currentCharInChunk();
      layoutTxt(keep);
    } else if (mode === 'epub' && epubState.rendition) {
      try {
        epubState.rendition.resize(elEpub.clientWidth, elEpub.clientHeight);
      } catch (e) { /* ignore */ }
    }
  }

  function init(settingsJson) {
    if (inited) {
      if (settingsJson) applyStyle(settingsJson);
      return;
    }
    inited = true;

    elEpub = document.getElementById('epub-stage');
    elTxt = document.getElementById('txt-stage');
    elClip = document.getElementById('txt-clip');
    elFlow = document.getElementById('txt-flow');
    elTap = document.getElementById('tap-layer');
    elLoading = document.getElementById('loading');
    elToast = document.getElementById('toast');

    var s = null;
    try {
      s = settingsJson ? (typeof settingsJson === 'string' ? JSON.parse(settingsJson) : settingsJson) : null;
    } catch (e) { s = null; }
    if (s) {
      for (var k in s) {
        if (Object.prototype.hasOwnProperty.call(s, k) && s[k] !== null && s[k] !== undefined) S[k] = s[k];
      }
    }
    applyStyle();
    bindGestures();

    var rt = null;
    window.addEventListener('resize', function () {
      clearTimeout(rt);
      rt = setTimeout(onResize, 160);
    });
    window.addEventListener('orientationchange', function () {
      setTimeout(onResize, 320);
    });

    call('onEngineReady');
  }

  /** 任何入口被调用前都保证 DOM 引用与手势已就绪 */
  function ensureInit() {
    if (!inited) init(null);
  }

  window.InkReader = {
    init: init,
    openEpub: openEpub,
    openTxt: openTxt,
    applyStyle: applyStyle,
    nextPage: nextPage,
    prevPage: prevPage,
    goTo: goTo,
    goToPercent: goToPercent,
    goToHref: goToHref,
    getProgress: getProgress,
    getVisibleText: getVisibleText,
    setSpeakingText: setSpeakingText,
    clearSpeakingText: clearSpeakingText,
    getToc: getToc,
    toast: toast
  };

  // 自动启动：之前只把 init 挂在 window.InkReader 上却从未调用，
  // 导致 openEpub 里 elEpub 为 undefined 直接抛错，界面永远停在加载态。
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function () {
      init(null);
    });
  } else {
    init(null);
  }
})();
