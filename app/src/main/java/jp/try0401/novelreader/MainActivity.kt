package jp.try0401.novelreader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.provider.OpenableColumns
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.ListView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.text.TextWatcher
import android.text.Editable
import android.text.Spannable
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.text.BreakIterator
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech
    private lateinit var speechEngine: NovelSpeechEngine
    private lateinit var urlInput: EditText
    private lateinit var novelInput: EditText
    private lateinit var statusText: TextView
    private lateinit var speedLabel: TextView
    private lateinit var sizeLabel: TextView
    private lateinit var speedSeekBar: SeekBar
    private lateinit var sizeSeekBar: SeekBar
    private lateinit var timeAnnouncementCheck: CheckBox
    private lateinit var hiddenWebView: WebView
    private lateinit var readerWebView: WebView
    private lateinit var layoutDirectionButton: Button
    private lateinit var playStopButton: Button
    private lateinit var pauseResumeButton: Button
    private lateinit var readerSlot: FrameLayout
    private lateinit var fullscreenOverlay: LinearLayout
    private lateinit var fullscreenControls: LinearLayout
    private lateinit var fullscreenControlToggle: Button
    private lateinit var fullscreenPreviousButton: Button
    private lateinit var fullscreenPlaybackButton: Button
    private lateinit var fullscreenNextButton: Button
    private var readerOnlyMode = false
    private var readerSlotOriginalIndex = 0
    private var readerSlotOriginalParams: ViewGroup.LayoutParams? = null
    private var lastBodyTapAt = 0L
    private var bodyDownX = 0f
    private var bodyDownY = 0f
    private var bodyDownOnSelection = false

    private var readingInProgress = false
    private var ttsReady = false
    private var chunks: List<String> = emptyList()
    private var chunkIndex = 0
    private var chunkOffset = 0
    private var paused = false
    private var speed = 1.0f
    private var textSizeSp = 20f
    private var verticalWritingEnabled = false
    private var fullscreenEnabled = false
    private var rubyDisplayEnabled = true
    private var fontFamilyName = "sans-serif"
    private var lineSpacingMultiplier = 1.2f
    private var readerMarginDp = 12
    private var announceTimeOnPause = false
    private var speechTextOverride: String? = null
    private var sourceRubyRules: List<PronunciationRule> = emptyList()
    // Kuromojiが誤読しやすい既知語。表示ルビと音声変換の両方で同じ読みを使う。
    private val builtInPronunciationRules = listOf(PronunciationRule("獣人", "じゅうじん"))
    @Volatile private var autoRubyAnnotations: List<InferredRuby> = emptyList()
    private var utteranceCounter = 0
    private val speechHandler = Handler(Looper.getMainLooper())
    private val sleepTimerHandler = Handler(Looper.getMainLooper())
    private var sleepTimerRunnable: Runnable? = null
    private var highlightEnabledForCurrentText = false
    private var activeHighlightSpan: android.text.style.BackgroundColorSpan? = null
    private val longPauseToken = "__NOVEL_READER_LONG_PAUSE__"
    private val prefs by lazy { getSharedPreferences("novel_reader", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        speechEngine = AndroidTextToSpeechEngine(tts)
        buildScreen()
        restoreSettings()
        updateLayoutDirectionButton()
        updatePlaybackButtons()
        setupWebView()
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    /**
     * Receives a novel URL shared from a browser or opened through an HTTP(S) link.
     * Only a URL is imported; arbitrary shared text is never placed into the novel body.
     */
    private fun handleIncomingShareIntent(incoming: Intent?) {
        if (incoming == null) return
        val sharedText = when (incoming.action) {
            Intent.ACTION_SEND -> incoming.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            Intent.ACTION_VIEW -> incoming.dataString.orEmpty()
            else -> return
        }
        val urlPattern = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        val sharedUrl = urlPattern.find(sharedText)?.value
            ?.trimEnd('.', ',', ';', ')', ']', '}', '、', '。')
            ?: return
        if (!android.util.Patterns.WEB_URL.matcher(sharedUrl).matches()) return

        urlInput.setText(sharedUrl)
        statusText.text = "ブラウザから共有されたURLを受け取りました。ページを読み込みます…"
        hiddenWebView.post { loadPage() }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(0xFFF5F5F5.toInt())
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fullscreenOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        root.addView(fullscreenOverlay, LinearLayout.LayoutParams(-1, -1))

        content.addView(TextView(this).apply {
            text = "Novel Reader"
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF222222.toInt())
        }, marginParams(bottom = 6))
        layoutDirectionButton = Button(this).apply {
            setOnClickListener {
                verticalWritingEnabled = !verticalWritingEnabled
                applyReaderDisplaySettings()
                saveSettings()
                updateLayoutDirectionButton()
                statusText.text = if (verticalWritingEnabled) "縦書き表示に切り替えました。" else "横書き表示に切り替えました。"
            }
        }
        content.addView(layoutDirectionButton, marginParams(bottom = 10))

        content.addView(sectionLabel("Web小説のURL"))
        urlInput = EditText(this).apply {
            hint = "https://example.com/novel/..."
            textSize = 16f
            maxLines = 1
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        content.addView(urlInput, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "ページを読み込む"
            setOnClickListener { loadPage() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "HTMLファイルを読み込む"
            setOnClickListener { chooseHtmlFile() }
        }, marginParams(bottom = 8))

        statusText = TextView(this).apply {
            text = "URLを読み込むか、本文を下に貼り付けてください。"
            textSize = 13f
            setTextColor(0xFF555555.toInt())
        }
        content.addView(statusText, marginParams(bottom = 12))

        content.addView(sectionLabel("本文"))
        novelInput = EditText(this).apply {
            hint = "ここに小説本文を貼り付けられます。"
            textSize = textSizeSp
            gravity = Gravity.TOP or Gravity.START
            minLines = 12
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0xFFFFFFFF.toInt())
            // 本文欄内のスワイプを本文欄自身で処理し、
            // 外側の画面スクロールとの操作競合を防ぐ。
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isLongClickable = true
            isCursorVisible = false
            movementMethod = LinkMovementMethod.getInstance()
            setOnLongClickListener { view ->
                val offset = getOffsetForPosition(bodyDownX, bodyDownY).coerceIn(0, text.length)
                val content = text.toString()
                if (content.isEmpty() || offset >= content.length || content[offset].isWhitespace()) {
                    // 空白上の長押しでは選択・カーソルを出さない。
                    clearFocus()
                    isCursorVisible = false
                    true
                } else {
                    val knownWords = (
                        builtInPronunciationRules.map { it.word } +
                            sourceRubyRules.map { it.word } +
                            loadPronunciationEntries().map { it.word } +
                            autoRubyAnnotations.map { it.word }
                        ).filter { it.length > 1 }.distinct()
                    val knownRange = knownWords.mapNotNull { word ->
                        val start = content.lastIndexOf(word, offset)
                        if (start >= 0 && offset in start until (start + word.length)) {
                            start to (start + word.length)
                        } else null
                    }.maxByOrNull { it.second - it.first }
                    val iterator = BreakIterator.getWordInstance(Locale.JAPAN)
                    iterator.setText(content)
                    var start = knownRange?.first
                        ?: iterator.preceding((offset + 1).coerceAtMost(content.length))
                    var end = knownRange?.second ?: iterator.following(offset)
                    if (start == BreakIterator.DONE) start = offset
                    if (end == BreakIterator.DONE) end = (offset + 1).coerceAtMost(content.length)
                    while (start < end && !content[start].isLetterOrDigit()) start++
                    while (end > start && !content[end - 1].isLetterOrDigit()) end--
                    if (start >= end || content.substring(start, end).none { it.isLetterOrDigit() }) {
                        isCursorVisible = false
                        true
                    } else {
                        isCursorVisible = true
                        setSelection(start, end)
                        lastBodyTapAt = 0L
                        true
                    }
                }
            }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        bodyDownX = event.x
                        bodyDownY = event.y
                        bodyDownOnSelection = selectionStart != selectionEnd
                        view.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        view.parent.requestDisallowInterceptTouchEvent(true)
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        view.parent.requestDisallowInterceptTouchEvent(false)
                        val moved = kotlin.math.abs(event.x - bodyDownX) > dp(10) ||
                            kotlin.math.abs(event.y - bodyDownY) > dp(10)
                        if (!moved && System.currentTimeMillis() - lastBodyTapAt < 350L) {
                            val selectionStart = selectionStart.coerceAtLeast(0)
                            val selectionEnd = selectionEnd.coerceAtLeast(0)
                            if (selectionStart != selectionEnd) {
                                val selected = text.subSequence(
                                    minOf(selectionStart, selectionEnd),
                                    maxOf(selectionStart, selectionEnd)
                                ).toString().trim()
                                if (selected.isNotBlank()) openRubyEditorForWord(selected)
                            } else {
                                isCursorVisible = !isCursorVisible
                                if (isCursorVisible) {
                                    val offset = getOffsetForPosition(event.x, event.y)
                                    setSelection(offset.coerceIn(0, text.length))
                                }
                            }
                            lastBodyTapAt = 0L
                        } else if (!moved) {
                            lastBodyTapAt = System.currentTimeMillis()
                        } else {
                            lastBodyTapAt = 0L
                        }
                    }
                    android.view.MotionEvent.ACTION_CANCEL ->
                        view.parent.requestDisallowInterceptTouchEvent(false)
                }
                bodyDownOnSelection
            }
        }
        readerWebView = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true
            setBackgroundColor(0xFFFFFFFF.toInt())
            isLongClickable = false
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN,
                    android.view.MotionEvent.ACTION_MOVE ->
                        view.parent.requestDisallowInterceptTouchEvent(true)
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL ->
                        view.parent.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
        readerSlot = FrameLayout(this).apply {
            addView(novelInput, FrameLayout.LayoutParams(-1, -1))
            addView(readerWebView, FrameLayout.LayoutParams(-1, -1))
            layoutParams = LinearLayout.LayoutParams(-1, dp(300)).apply {
                bottomMargin = dp(12)
            }
        }
        content.addView(readerSlot)
        content.addView(Button(this).apply {
            text = "本文を全画面で読む"
            setOnClickListener { enterReaderOnlyMode() }
        }, marginParams(bottom = 12))
        novelInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (readingInProgress || paused) stopReading()
                chunks = emptyList()
                chunkIndex = 0
                chunkOffset = 0
                chunkDisplayStartOffsets = emptyList()
                updatePlaybackButtons()
                updateFullscreenPlaybackButton()
                speechTextOverride = null
                sourceRubyRules = emptyList()
                autoRubyAnnotations = emptyList()
                currentStoryId = null
                currentEpisodeId = null
                prefs.edit().remove("current_story_id").remove("current_episode_id").apply()
            }
            override fun afterTextChanged(s: Editable?) {
                novelInput.post {
                    applyRubyAnnotations()
                    if (verticalWritingEnabled) applyReaderDisplaySettings()
                }
            }
        })

        content.addView(sectionLabel("読み上げ"))
        val playbackRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        playStopButton = actionButton("再生") {
            if (readingInProgress || paused) stopReading() else startReading(false)
        }
        pauseResumeButton = actionButton("一時停止") {
            if (paused) startReading(true) else pauseReading()
        }
        playbackRow.addView(playStopButton, weightedParams())
        playbackRow.addView(pauseResumeButton, weightedParams())
        content.addView(playbackRow, marginParams(bottom = 8))
        updatePlaybackButtons()

        val navigationRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        navigationRow.addView(actionButton("前の文") { moveSentence(-1) }, weightedParams())
        navigationRow.addView(actionButton("次の文") { moveSentence(1) }, weightedParams())
        content.addView(navigationRow, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "スリープタイマー"
            setOnClickListener { showSleepTimerDialog() }
        }, marginParams(bottom = 8))

        timeAnnouncementCheck = CheckBox(this).apply {
            text = "一時停止時に現在時刻を読み上げる"
            textSize = 14f
            isChecked = announceTimeOnPause
            setOnCheckedChangeListener { _, checked ->
                announceTimeOnPause = checked
                saveSettings()
            }
        }
        content.addView(timeAnnouncementCheck, marginParams(bottom = 12))

        speedLabel = sectionLabel("読み上げ速度：1.0倍")
        content.addView(speedLabel)
        speedSeekBar = SeekBar(this).apply {
            max = 15
            progress = 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    speed = 0.5f + progress * 0.1f
                    speedLabel.text = "読み上げ速度：%.1f倍".format(Locale.JAPAN, speed)
                    if (ttsReady) speechEngine.setSpeechRate(speed)
                    saveSettings()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        content.addView(speedSeekBar, marginParams(bottom = 12))

        sizeLabel = sectionLabel("本文の文字サイズ：20")
        content.addView(sizeLabel)
        sizeSeekBar = SeekBar(this).apply {
            max = 24
            progress = 8
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    textSizeSp = (12 + progress).toFloat()
                    novelInput.textSize = textSizeSp
                    sizeLabel.text = "本文の文字サイズ：${textSizeSp.toInt()}"
                    if (verticalWritingEnabled) applyReaderDisplaySettings()
                    saveSettings()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        content.addView(sizeSeekBar, marginParams(bottom = 12))

        val libraryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        libraryRow.addView(actionButton("小説を端末に保存") { showSaveStoryDialog() }, weightedParams())
        libraryRow.addView(actionButton("本棚を開く") { showBookshelfDialog() }, weightedParams())
        content.addView(libraryRow, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "保存した小説を管理（名前変更・削除）"
            setOnClickListener { showManageSavedStoriesDialog() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "本棚を管理"
            setOnClickListener { showBookshelfDialog() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "シリーズ・作品・エピソード管理"
            setOnClickListener { showNovelCollectionsDialog() }
        }, marginParams(bottom = 8))
        val quickAccessRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quickAccessRow.addView(actionButton("お気に入り作品") { showFavoriteWorksDialog() }, weightedParams())
        quickAccessRow.addView(actionButton("閲覧履歴") { showReadingHistoryDialog() }, weightedParams())
        content.addView(quickAccessRow, marginParams(bottom = 4))
        content.addView(Button(this).apply {
            text = "アーカイブ"
            setOnClickListener { showAllArchivedEpisodesDialog() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "目次（現在の作品）"
            setOnClickListener { showCurrentWorkContents() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "読書表示設定"
            setOnClickListener { showReaderSettingsDialog() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "ルビ表示：ON/OFF"
            setOnClickListener {
                rubyDisplayEnabled = !rubyDisplayEnabled
                applyRubyAnnotations()
                if (verticalWritingEnabled) applyReaderDisplaySettings()
                saveSettings()
                statusText.text = if (rubyDisplayEnabled) "ルビを表示します。" else "ルビを非表示にしました。"
            }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "読み辞書を管理"
            setOnClickListener { showDictionaryDialog() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "自動ルビを推測"
            setOnClickListener { inferRubyForCurrentText() }
        }, marginParams(bottom = 8))
        content.addView(Button(this).apply {
            text = "本文と設定を保存"
            setOnClickListener {
                saveSettings()
                statusText.text = "本文と設定を保存しました。"
            }
        }, marginParams(bottom = 16))

        hiddenWebView = WebView(this).apply { visibility = View.GONE }
        root.addView(hiddenWebView, LinearLayout.LayoutParams(1, 1))
        fullscreenPreviousButton = actionButton("|◀") { moveSentence(-1) }
        fullscreenPlaybackButton = actionButton("▶") {
            when {
                paused -> startReading(true)
                readingInProgress -> pauseReading()
                else -> startReading(chunks.isNotEmpty())
            }
            updateFullscreenPlaybackButton()
        }
        fullscreenNextButton = actionButton("▶|") { moveSentence(1) }
        fullscreenControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xEE222222.toInt())
            addView(fullscreenPreviousButton, weightedParams())
            addView(fullscreenPlaybackButton, weightedParams())
            addView(fullscreenNextButton, weightedParams())
        }
        fullscreenControlToggle = Button(this).apply {
            text = "操作を隠す"
            setOnClickListener {
                fullscreenControls.visibility = if (fullscreenControls.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                text = if (fullscreenControls.visibility == View.VISIBLE) "操作を隠す" else "操作を表示"
            }
        }
        setContentView(root)
        updateLayoutDirectionButton()
        updatePlaybackButtons()
    }

    private fun enterReaderOnlyMode() {
        if (readerOnlyMode || !::readerSlot.isInitialized) return
        val parent = readerSlot.parent as? ViewGroup ?: return
        readerSlotOriginalIndex = parent.indexOfChild(readerSlot).coerceAtLeast(0)
        readerSlotOriginalParams = readerSlot.layoutParams
        parent.removeView(readerSlot)
        fullscreenOverlay.removeAllViews()
        fullscreenOverlay.addView(readerSlot, LinearLayout.LayoutParams(-1, 0, 1f))
        fullscreenPreviousButton.apply {
            isEnabled = true
            isClickable = true
            setOnClickListener { moveSentence(-1) }
        }
        fullscreenPlaybackButton.apply {
            isClickable = true
            setOnClickListener {
                when {
                    paused -> startReading(true)
                    readingInProgress -> pauseReading()
                    else -> startReading(chunks.isNotEmpty())
                }
                updateFullscreenPlaybackButton()
            }
        }
        fullscreenNextButton.apply {
            isEnabled = true
            isClickable = true
            setOnClickListener { moveSentence(1) }
        }
        fullscreenOverlay.addView(fullscreenControls, LinearLayout.LayoutParams(-1, dp(58)))
        fullscreenOverlay.addView(fullscreenControlToggle, LinearLayout.LayoutParams(-1, dp(44)))
        fullscreenOverlay.addView(Button(this).apply {
            text = "全画面を終了"
            setOnClickListener { exitReaderOnlyMode() }
        }, LinearLayout.LayoutParams(-1, dp(44)))
        fullscreenOverlay.visibility = View.VISIBLE
        val root = fullscreenOverlay.parent as? ViewGroup
        (root?.getChildAt(0) as? ScrollView)?.visibility = View.GONE
        readerOnlyMode = true
        applyReaderDisplaySettings()
        updateFullscreenPlaybackButton()
    }

    private fun exitReaderOnlyMode() {
        if (!readerOnlyMode || !::readerSlot.isInitialized) return
        fullscreenOverlay.removeView(readerSlot)
        val scroll = (fullscreenOverlay.parent as? ViewGroup)?.getChildAt(0) as? ScrollView
        val content = scroll?.getChildAt(0) as? ViewGroup
        if (content != null) {
            val params = readerSlotOriginalParams ?: LinearLayout.LayoutParams(-1, dp(300))
            content.addView(readerSlot, readerSlotOriginalIndex.coerceIn(0, content.childCount), params)
            // The reader's launch button follows the reader area.
        }
        fullscreenOverlay.visibility = View.GONE
        scroll?.visibility = View.VISIBLE
        readerOnlyMode = false
        applyReaderDisplaySettings()
    }

    private fun updateFullscreenPlaybackButton() {
        if (::fullscreenPlaybackButton.isInitialized) {
            fullscreenPlaybackButton.text = if (readingInProgress && !paused) "Ⅱ" else "▶"
            // Keep the control tappable even while TTS is initializing; startReading shows the appropriate status.
            fullscreenPlaybackButton.isEnabled = true
            fullscreenPlaybackButton.isClickable = true
            fullscreenPlaybackButton.alpha = 1f
            if (::fullscreenPreviousButton.isInitialized) fullscreenPreviousButton.isEnabled = true
            if (::fullscreenNextButton.isInitialized) fullscreenNextButton.isEnabled = true
        }
    }

    private fun updateLayoutDirectionButton() {
        if (!::layoutDirectionButton.isInitialized) return
        layoutDirectionButton.text = if (verticalWritingEnabled) {
            "表示方向：縦書き（タップで横書き）"
        } else {
            "表示方向：横書き（タップで縦書き）"
        }
    }

    private fun updatePlaybackButtons() {
        if (::playStopButton.isInitialized) {
            playStopButton.text = if (readingInProgress || paused) "停止" else "再生"
        }
        if (::pauseResumeButton.isInitialized) {
            pauseResumeButton.text = if (paused) "再開" else "一時停止"
            pauseResumeButton.isEnabled = readingInProgress || paused
            pauseResumeButton.alpha = if (pauseResumeButton.isEnabled) 1f else 0.45f
        }
    }

    private fun setupWebView() {
        readerWebView.addJavascriptInterface(ReaderRubyBridge(), "NovelReaderBridge")
        hiddenWebView.settings.javaScriptEnabled = true
        hiddenWebView.settings.domStorageEnabled = true
        hiddenWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val extractionScript = """
                    (function() {
                      if (!document.body) return JSON.stringify(["", "", "ページ内容がありません。"]);
                      const body = document.body;
                      const host = location.hostname;
                      const isNarou = host === "ncode.syosetu.com" || host === "novel18.syosetu.com";
                      const isAozora = host.endsWith("aozora.gr.jp") ||
                        !!document.querySelector("#card, #bibliographical_information, .bibliographical_information");
                      const extractRubyMappings = root => Array.from(root.querySelectorAll("ruby")).map(ruby => {
                        const base = Array.from(ruby.childNodes)
                          .filter(node => !(node.nodeType === 1 && /^(RT|RP)$/.test(node.tagName)))
                          .map(node => node.textContent || "").join("").trim();
                        const reading = Array.from(ruby.querySelectorAll("rt"))
                          .map(node => (node.innerText || node.textContent || "").trim())
                          .join("").trim();
                        return { word: base, reading: reading };
                      }).filter(item => item.word && item.reading);

                      // 小説家になろうの作品トップ（/nコード/）は本文ではなく話一覧として扱う。
                      if (isNarou) {
                        const pathParts = location.pathname.split("/").filter(Boolean);
                        const isNarouTop = pathParts.length === 1 && /^n[a-z0-9]+$/i.test(pathParts[0]);
                        if (isNarouTop) {
                          const titleNode = document.querySelector("h1.p-novel__title, .p-novel__title, #novel_title, h1");
                          const authorNode = document.querySelector(".p-novel__author a, .p-novel__author, #novel_writername, .novel_writername");
                          const title = titleNode ? (titleNode.innerText || titleNode.textContent || "").trim() : "";
                          const author = authorNode
                            ? (authorNode.innerText || authorNode.textContent || "").replace(/^作者：\s*/, "").trim()
                            : "";
                          const slug = pathParts[0];
                          const anchors = Array.from(document.querySelectorAll("a[href]"));
                          const seenUrls = new Set();
                          const episodes = anchors.map((anchor, index) => {
                            const episodeUrl = new URL(anchor.getAttribute("href"), location.href);
                            const match = episodeUrl.pathname.match(new RegExp("/" + slug + "/(\\d+)/?$", "i"));
                            if (!match || seenUrls.has(episodeUrl.href)) return null;
                            seenUrls.add(episodeUrl.href);
                            const number = parseInt(match[1], 10);
                            const subtitle = (anchor.innerText || anchor.textContent || "").trim().replace(/\s+/g, " ");
                            return {
                              number: Number.isFinite(number) ? number : index + 1,
                              title: subtitle || ("第" + (index + 1) + "話"),
                              url: episodeUrl.href
                            };
                          }).filter(Boolean);
                          if (!title || episodes.length === 0) {
                            return JSON.stringify(["", "", "小説家になろうの話一覧を取得できませんでした。ページ構成が変更された可能性があります。"]);
                          }
                          const metadata = {
                            type: "narou_series",
                            title: title,
                            author: author,
                            url: location.origin + "/" + slug + "/",
                            pageUrl: location.href,
                            nextUrl: (() => {
                              const links = Array.from(document.querySelectorAll("a[href]"));
                              const next = links.find(a => (a.innerText || a.textContent || "").trim().includes("次へ"));
                              if (!next) return "";
                              const candidate = new URL(next.getAttribute("href"), location.href);
                              return candidate.pathname === location.pathname ? candidate.href : "";
                            })(),
                            episodes: episodes
                          };
                          return JSON.stringify(["", "", "小説家になろうの作品トップを認識しました。話一覧をシリーズとして登録します。", JSON.stringify(metadata)]);
                        }

                        const titleNode = document.querySelector("h1.p-novel__title, .p-novel__title");
                        const authorNode = document.querySelector(".p-novel__author a, .p-novel__author");
                        const title = titleNode ? (titleNode.innerText || titleNode.textContent || "").trim() : "";
                        const author = authorNode
                          ? (authorNode.innerText || authorNode.textContent || "").replace(/^作者：\s*/, "").trim()
                          : "";

                        let bodyNodes = Array.from(document.querySelectorAll(
                          ".js-novel-text.p-novel__text:not(.p-novel__text--preface):not(.p-novel__text--afterword), " +
                          ".p-novel__text:not(.p-novel__text--preface):not(.p-novel__text--afterword)"
                        ));
                        if (bodyNodes.length === 0) {
                          const legacyBody = document.querySelector("#novel_honbun");
                          if (legacyBody) bodyNodes = [legacyBody];
                        }

                        const bodyParts = bodyNodes.map(node => {
                          const displayClone = node.cloneNode(true);
                          displayClone.querySelectorAll("script, style, rt, rp").forEach(child => child.remove());
                          const display = (displayClone.innerText || displayClone.textContent || "").trim();

                          const speechClone = node.cloneNode(true);
                          speechClone.querySelectorAll("script, style, rp").forEach(child => child.remove());
                          speechClone.querySelectorAll("ruby").forEach(ruby => {
                            const rt = ruby.querySelector("rt");
                            const reading = rt ? (rt.innerText || rt.textContent || "").trim() : (ruby.textContent || "");
                            ruby.replaceWith(document.createTextNode(reading));
                          });
                          const speech = (speechClone.innerText || speechClone.textContent || "").trim();
                          return { display, speech };
                        }).filter(part => part.display.length > 0);

                        if (bodyParts.length === 0) {
                          return JSON.stringify(["", "", "小説本文を見つけられませんでした。ページ形式が変更された可能性があります。"]);
                        }
                        const displayParts = [];
                        const speechParts = [];
                        if (title) {
                          displayParts.push(title);
                          speechParts.push(title);
                        }
                        if (author) {
                          displayParts.push("作者：" + author);
                          speechParts.push("作者：" + author);
                        }
                        displayParts.push(bodyParts.map(part => part.display).join("\n\n"));
                        speechParts.push(bodyParts.map(part => part.speech).join("\n\n"));
                        return JSON.stringify([
                          displayParts.join("\n\n"),
                          speechParts.join("\n\n"),
                          "小説家になろう：漢字の原文を表示用に保持し、ルビの読みを読み上げ用に分離しました。",
                          "",
                          JSON.stringify(bodyNodes.flatMap(node => extractRubyMappings(node)))
                        ]);
                      }


                      const isKakuyomu = host === "kakuyomu.jp";
                      const isAlphapolis = host.endsWith("alphapolis.co.jp");
                      const isHameln = host === "syosetu.org" || host.endsWith(".syosetu.org");

                      // サイトごとに本文コンテナを限定し、ページ全体へのフォールバックは行わない。
                      let siteTitle = "";
                      let siteAuthor = "";
                      let siteBody = null;
                      let siteLabel = "";

                      if (isKakuyomu) {
                        siteTitle = (document.querySelector("h1")?.innerText || "").trim();
                        siteAuthor = (document.querySelector('a[href*="/users/"]')?.innerText || "").trim();
                        siteBody = document.querySelector(".widget-episodeBody");
                        siteLabel = "カクヨム";
                      } else if (isAlphapolis) {
                        siteTitle = (document.querySelector(".novel_title, .title, h1")?.innerText || "").trim();
                        siteAuthor = (document.querySelector(".novel_author, .author")?.innerText || "").trim();
                        siteBody = document.querySelector(".episode_text, .novel_contents, #novel_text");
                        siteLabel = "アルファポリス";
                      } else if (isHameln) {
                        siteTitle = (document.querySelector("#title, .novel_title, h1")?.innerText || "").trim();
                        siteAuthor = (document.querySelector("#writer, .writer, .author")?.innerText || "").trim();
                        siteBody = document.querySelector("#honbun, .honbun, #novel_view");
                        siteLabel = "ハーメルン";
                      }

                      if (isKakuyomu || isAlphapolis || isHameln) {
                        if (!siteBody) {
                          return JSON.stringify(["", "", siteLabel + "：小説本文の領域を特定できませんでした。ページ全体は読み上げません。"]);
                        }
                        const siteDisplayClone = siteBody.cloneNode(true);
                        siteDisplayClone.querySelectorAll("script, style, nav, button, .広告, .ad, .advertisement, rt, rp").forEach(node => node.remove());
                        const siteDisplay = (siteDisplayClone.innerText || siteDisplayClone.textContent || "").trim();

                        const siteSpeechClone = siteBody.cloneNode(true);
                        siteSpeechClone.querySelectorAll("script, style, nav, button, .広告, .ad, .advertisement, rp").forEach(node => node.remove());
                        siteSpeechClone.querySelectorAll("ruby").forEach(ruby => {
                          const rt = ruby.querySelector("rt");
                          const reading = rt ? (rt.innerText || rt.textContent || "").trim() : (ruby.textContent || "");
                          ruby.replaceWith(document.createTextNode(reading));
                        });
                        const siteSpeech = (siteSpeechClone.innerText || siteSpeechClone.textContent || "").trim();
                        if (!siteDisplay) return JSON.stringify(["", "", siteLabel + "：本文が空でした。"]);
                        const displayPieces = [];
                        const speechPieces = [];
                        if (siteTitle) {
                          displayPieces.push(siteTitle);
                          speechPieces.push(siteTitle);
                        }
                        if (siteAuthor) {
                          displayPieces.push("作者：" + siteAuthor);
                          speechPieces.push("作者：" + siteAuthor);
                        }
                        displayPieces.push(siteDisplay);
                        speechPieces.push(siteSpeech);
                        return JSON.stringify([
                          displayPieces.join("\n\n"),
                          speechPieces.join("\n\n"),
                          siteLabel + "：原文とルビ読みを分離して抽出しました。",
                          "",
                          JSON.stringify(extractRubyMappings(siteBody))
                        ]);
                      }

                      // 未対応サイト向けの汎用抽出。
                      // ページ全体を無条件に読むことは避け、本文らしさを数値評価して候補を選ぶ。
                      if (!isAozora) {
                        const genericTitle =
                          (document.querySelector('meta[property="og:title"]')?.content || "").trim() ||
                          (document.querySelector("h1")?.innerText || "").trim();
                        const genericAuthor =
                          (document.querySelector('meta[name="author"]')?.content || "").trim() ||
                          (document.querySelector('[rel="author"], .author, .byline, [itemprop="author"]')?.innerText || "").trim();

                        const candidateSelectors = [
                          '[itemprop="articleBody"]', "article", "main", '[role="main"]',
                          ".novel-body", ".novel_body", ".novel_text", ".noveltext",
                          ".episode-body", ".episode_body", ".entry-content", ".post-content",
                          ".article-body", ".article_content", "#novel_text", "#content", "#main"
                        ];
                        const candidates = [];
                        const seenCandidates = new Set();
                        candidateSelectors.forEach(selector => {
                          document.querySelectorAll(selector).forEach(node => {
                            if (!seenCandidates.has(node)) {
                              seenCandidates.add(node);
                              candidates.push(node);
                            }
                          });
                        });

                        const removeSelectors = [
                          "script", "style", "noscript", "nav", "header", "footer",
                          "button", "form", "aside", "iframe", "svg",
                          ".ad", ".ads", ".advertisement", ".banner", ".share",
                          ".social", ".sns", ".breadcrumb", ".pagination",
                          ".table-of-contents", ".toc", ".navigation",
                          "[aria-hidden='true']"
                        ];

                        const scoredCandidates = candidates.map(node => {
                          const clone = node.cloneNode(true);
                          clone.querySelectorAll(removeSelectors.join(",")).forEach(child => child.remove());
                          clone.querySelectorAll("rt, rp").forEach(child => child.remove());
                          const text = (clone.innerText || clone.textContent || "").trim();
                          const paragraphs = clone.querySelectorAll("p").length;
                          const links = Array.from(clone.querySelectorAll("a"))
                            .reduce((sum, link) => sum + (link.innerText || link.textContent || "").trim().length, 0);
                          const linkRatio = text.length ? Math.min(1, links / text.length) : 1;
                          const lengthScore = Math.min(text.length, 12000);
                          const paragraphScore = Math.min(paragraphs, 80) * 35;
                          const linkPenalty = linkRatio * 1800;
                          const score = lengthScore + paragraphScore - linkPenalty;
                          return { node, text, score, paragraphs, linkRatio };
                        }).filter(item =>
                          item.text.length >= 200 &&
                          (item.paragraphs >= 3 || item.text.length >= 600) &&
                          item.linkRatio < 0.35
                        ).sort((a, b) => b.score - a.score);

                        if (scoredCandidates.length === 0) {
                          return JSON.stringify(["", "", "このページから小説本文らしい領域を特定できませんでした。ページ全体は読み上げません。対応サイトの追加またはHTMLファイルの読み込みを検討してください。"]);
                        }

                        const selected = scoredCandidates[0].node.cloneNode(true);
                        selected.querySelectorAll(removeSelectors.join(",")).forEach(child => child.remove());
                        const displayClone = selected.cloneNode(true);
                        displayClone.querySelectorAll("rt, rp").forEach(child => child.remove());
                        const displayStory = (displayClone.innerText || displayClone.textContent || "").trim();
                        selected.querySelectorAll("ruby").forEach(ruby => {
                          const rt = ruby.querySelector("rt");
                          const reading = rt
                            ? (rt.innerText || rt.textContent || "").trim()
                            : (ruby.textContent || "");
                          ruby.replaceWith(document.createTextNode(reading));
                        });
                        const speechStory = (selected.innerText || selected.textContent || "").trim();
                        if (!displayStory || !speechStory) {
                          return JSON.stringify(["", "", "本文候補は見つかりましたが、文章を抽出できませんでした。"]);
                        }
                        const displayParts = [];
                        const speechParts = [];
                        if (genericTitle) {
                          displayParts.push(genericTitle);
                          speechParts.push(genericTitle);
                        }
                        if (genericAuthor) {
                          const authorLine = "作者：" + genericAuthor;
                          displayParts.push(authorLine);
                          speechParts.push(authorLine);
                        }
                        displayParts.push(displayStory);
                        speechParts.push(speechStory);
                        return JSON.stringify([
                          displayParts.join("\n\n"),
                          speechParts.join("\n\n"),
                          "汎用抽出：本文らしい領域を判定して抽出しました。サイトによっては本文の一部が欠けたり、余分な文章が含まれる場合があります。",
                          "",
                          JSON.stringify(extractRubyMappings(scoredCandidates[0].node)),
                          JSON.stringify({ title: genericTitle, author: genericAuthor, url: location.href })
                        ]);
                      }

                      const mainText = body.querySelector(".main_text");
                      const source = isAozora ? (mainText || body) : body;
                      const displayClone = source.cloneNode(true);
                      const speechClone = source.cloneNode(true);
                      let headingText = "";
                      if (isAozora && mainText) {
                        const headings = Array.from(body.querySelectorAll("h1, h2, .title, .author"));
                        const seen = new Set();
                        headingText = headings
                          .filter(node => (node.compareDocumentPosition(mainText) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0)
                          .map(node => (node.innerText || node.textContent || "").trim())
                          .filter(value => value && !seen.has(value) && seen.add(value))
                          .join("\n");
                      }
                      const cleanupSelector = "#contents, .contents, .toc, .table_of_contents, .navigation, nav, script, style, #bibliographical_information, .bibliographical_information, .bibliographical-information";
                      displayClone.querySelectorAll(cleanupSelector + ", rt, rp").forEach(node => node.remove());
                      speechClone.querySelectorAll(cleanupSelector + ", rp").forEach(node => node.remove());
                      speechClone.querySelectorAll("ruby").forEach(ruby => {
                        const rt = ruby.querySelector("rt");
                        const reading = rt ? (rt.innerText || rt.textContent || "").trim() : (ruby.textContent || "");
                        ruby.replaceWith(document.createTextNode(reading));
                      });
                      let displayStory = (displayClone.innerText || displayClone.textContent || "").trim();
                      let speechStory = (speechClone.innerText || speechClone.textContent || "").trim();
                      // 青空文庫の底本・入力者等の書誌情報は本文から除外する。
                      const bibliographyPattern = /(?:^|\n)底本[：:]/;
                      const displayBibliographyIndex = displayStory.search(bibliographyPattern);
                      if (displayBibliographyIndex >= 0) displayStory = displayStory.substring(0, displayBibliographyIndex).trim();
                      const speechBibliographyIndex = speechStory.search(bibliographyPattern);
                      if (speechBibliographyIndex >= 0) speechStory = speechStory.substring(0, speechBibliographyIndex).trim();
                      const displayText = [headingText, displayStory].filter(Boolean).join("\n\n");
                      const speechText = [headingText, speechStory].filter(Boolean).join("\n\n");
                      return JSON.stringify([
                        displayText,
                        speechText,
                        isAozora ? "青空文庫：原文とルビ読みを分離し、書誌情報を除外しました。" : "ページ本文を読み込みました。",
                        "",
                        JSON.stringify(extractRubyMappings(source)),
                        JSON.stringify({
                          title: headingText.split("\n").filter(Boolean)[0] || document.title || "",
                          author: headingText.split("\n").filter(Boolean)[1] || "",
                          url: location.href
                        })
                      ]);
                    })();
                """.trimIndent()
                view.evaluateJavascript(extractionScript) { result ->
                    try {
                        val encoded = JSONArray("[$result]").getString(0)
                        val extracted = JSONArray(encoded)
                        val pageText = extracted.optString(0).trim()
                        val readingText = extracted.optString(1).trim()
                        val sourceRubyJson = extracted.optString(4)
                        val metadataJson = extracted.optString(3)
                        val pageMetadataJson = extracted.optString(5).ifBlank { metadataJson }
                        if (pageMetadataJson.isNotBlank()) {
                            try {
                                val pageMetadata = JSONObject(pageMetadataJson)
                                pendingImportTitle = pageMetadata.optString("title").trim()
                                pendingImportAuthor = pageMetadata.optString("author").trim()
                                pendingImportUrl = pageMetadata.optString("url").trim().ifBlank { url }
                            } catch (_: Exception) {
                                // Metadata is optional; body extraction must still succeed.
                            }
                        }
                        if (metadataJson.isNotBlank()) {
                            val metadata = JSONObject(metadataJson)
                            if (metadata.optString("type") == "narou_series") {
                                val baseUrl = metadata.optString("url")
                                val pageUrl = metadata.optString("pageUrl")
                                var accumulated = pendingNarouSeriesMetadata
                                if (accumulated == null || accumulated.optString("url") != baseUrl) {
                                    accumulated = JSONObject(metadata.toString())
                                    accumulated.put("episodes", JSONArray())
                                    pendingNarouSeriesMetadata = accumulated
                                    pendingNarouVisitedPages.clear()
                                }
                                if (pageUrl.isNotBlank()) pendingNarouVisitedPages.add(pageUrl)
                                val allEpisodes = accumulated.optJSONArray("episodes") ?: JSONArray()
                                val pageEpisodes = metadata.optJSONArray("episodes") ?: JSONArray()
                                val knownUrls = (0 until allEpisodes.length()).mapNotNull { allEpisodes.optJSONObject(it)?.optString("url") }.toMutableSet()
                                for (index in 0 until pageEpisodes.length()) {
                                    val episode = pageEpisodes.optJSONObject(index) ?: continue
                                    val episodeUrl = episode.optString("url")
                                    if (episodeUrl.isNotBlank() && knownUrls.add(episodeUrl)) {
                                        allEpisodes.put(episode)
                                    }
                                }
                                accumulated.put("episodes", allEpisodes)

                                val nextUrl = metadata.optString("nextUrl")
                                if (nextUrl.isNotBlank() && nextUrl !in pendingNarouVisitedPages) {
                                    statusText.text = "小説家になろうの話一覧を取得中… 現在${allEpisodes.length()}話"
                                    view.loadUrl(nextUrl)
                                    return@evaluateJavascript
                                }

                                val importedEpisodes = (0 until allEpisodes.length()).mapNotNull { index ->
                                    val item = allEpisodes.optJSONObject(index) ?: return@mapNotNull null
                                    val episodeTitle = item.optString("title").trim()
                                    val episodeUrl = item.optString("url").trim()
                                    if (episodeTitle.isBlank() || episodeUrl.isBlank()) null
                                    else NovelEpisodeImport(item.optInt("number", index + 1), episodeTitle, episodeUrl)
                                }
                                val added = collectionStore().importNarouSeries(
                                    accumulated.optString("title"),
                                    accumulated.optString("author"),
                                    baseUrl,
                                    importedEpisodes
                                )
                                pendingNarouSeriesMetadata = null
                                pendingNarouVisitedPages.clear()
                                pendingEpisodeDownloadId = null
                                statusText.text = when {
                                    added < 0 -> "作品情報を取得しましたが、シリーズ登録に失敗しました。"
                                    added == 0 -> "「${metadata.optString("title")}」は登録済みです。新しい話はありませんでした。"
                                    else -> "「${metadata.optString("title")}」をシリーズ登録しました。全${importedEpisodes.size}話中、${added}話を追加しました。"
                                }
                            } else {
                                statusText.text = extracted.optString(2)
                            }
                        } else if (pageText.isNotBlank()) {
                            if (batchDownloadActive && batchCurrentEpisodeId != null) {
                                handleBatchEpisodePage(pageText, readingText, sourceRubyJson)
                            } else {
                                novelInput.setText(pageText)
                                sourceRubyRules = parseSourceRubyRules(sourceRubyJson)
                                speechTextOverride = readingText.takeIf { it.isNotBlank() }
                                statusText.text = extracted.optString(2).ifBlank { "ページ本文を読み込みました。ルビは読み上げ用の読み仮名に置き換えてあります。" }
                                saveSettings()
                                val pendingId = pendingEpisodeDownloadId
                                pendingEpisodeDownloadId = null
                                if (pendingId != null) {
                                    val episode = collectionStore().load().episodes.firstOrNull { it.id == pendingId }
                                    if (episode != null) saveCurrentTextToEpisode(episode)
                                    else statusText.text = "本文は取得しましたが、対象エピソードが見つかりません。"
                                }
                                applyRubyAnnotations()
                            }
                        } else {
                            pendingEpisodeDownloadId = null
                            if (batchDownloadActive) finishBatchEpisode(false)
                            else statusText.text = "本文を取得できませんでした。このサイトは読み込みに対応していない可能性があります。"
                        }
                    } catch (_: Exception) {
                        pendingEpisodeDownloadId = null
                        if (batchDownloadActive) finishBatchEpisode(false)
                        else statusText.text = "本文の取得に失敗しました。本文を手動で貼り付けてください。"
                    }
                }
            }
        }
    }

    private fun chooseHtmlFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQUEST_HTML_FILE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_HTML_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val fileName = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) cursor.getString(nameIndex) else null
            }.orEmpty()
            val mimeType = contentResolver.getType(uri).orEmpty()
            val isHtmlFile = fileName.endsWith(".html", true) ||
                fileName.endsWith(".htm", true) ||
                mimeType.contains("html", true)
            if (!isHtmlFile) {
                statusText.text = "HTMLまたはHTM形式のファイルを選択してください。"
                return
            }
            val html = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalStateException("ファイルを読み込めませんでした")
            if (html.isBlank()) {
                statusText.text = "選択したHTMLファイルに内容がありません。"
                return
            }
            stopReading()
            urlInput.setText("")
            speechTextOverride = null
            statusText.text = "HTMLファイルを解析しています…"
            hiddenWebView.loadDataWithBaseURL(
                "https://novelreader-local.invalid/",
                html,
                "text/html",
                "UTF-8",
                null
            )
        } catch (e: Exception) {
            statusText.text = "HTMLファイルを読み込めませんでした。別のファイルを選択してください。"
        }
    }

    private fun loadPage(episodeId: String? = null) {
        pendingEpisodeDownloadId = episodeId
        if (episodeId == null) {
            pendingNarouSeriesMetadata = null
            pendingNarouVisitedPages.clear()
            pendingImportTitle = ""
            pendingImportAuthor = ""
            pendingImportUrl = ""
        }
        val address = urlInput.text.toString().trim()
        if (!address.startsWith("https://") && !address.startsWith("http://")) {
            pendingEpisodeDownloadId = null
            statusText.text = "http:// または https:// から始まるURLを入力してください。"
            return
        }
        if (episodeId == null) pendingImportUrl = address
        stopReading()
        statusText.text = "ページを読み込んでいます…"
        hiddenWebView.loadUrl(address)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = speechEngine.setLanguage(Locale.JAPAN)
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                speechEngine.setSpeechRate(speed)
                statusText.text = "音声合成の準備ができました。本文を再生できます。"
            } else {
                statusText.text = "日本語音声データがありません。端末のテキスト読み上げ設定を確認してください。"
            }
        } else {
            statusText.text = "音声合成エンジンを初期化できませんでした。"
        }
        updatePlaybackButtons()
        updateFullscreenPlaybackButton()

        speechEngine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId?.startsWith("novel_") == true) {
                    runOnUiThread {
                        if (utteranceId == activeNovelUtteranceId) {
                            val utteranceChunk = activeUtteranceChunkIndex
                            if (utteranceChunk !in chunks.indices) return@runOnUiThread
                            chunkOffset = (activeUtteranceStartOffset + end)
                                .coerceIn(0, chunks[utteranceChunk].length)
                            if (highlightEnabledForCurrentText) {
                                val highlightStart = activeUtteranceDisplayStartOffset + start
                                val highlightEnd = activeUtteranceDisplayStartOffset + end
                                if (verticalWritingEnabled && readerWebView.visibility == View.VISIBLE) {
                                    updateVerticalReadingHighlight(highlightStart, highlightEnd)
                                } else {
                                    updateReadingHighlight(highlightStart, highlightEnd)
                                }
                            }
                            saveCurrentStoryPosition()
                        }
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    if (utteranceId == activeNovelUtteranceId && !paused && chunkIndex < chunks.size) {
                        clearReadingHighlight()
                        chunkIndex++
                        chunkOffset = 0
                        saveCurrentStoryPosition()
                        saveCurrentEpisodePosition()
                        speakCurrentChunk()
                        updateFullscreenPlaybackButton()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    if (utteranceId == activeNovelUtteranceId) {
                        statusText.text = "読み上げ中にエラーが発生しました。"
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onError(utteranceId)
            }
        })
    }

    private var activeNovelUtteranceId: String? = null
    private var activeUtteranceStartOffset = 0
    private var activeUtteranceDisplayStartOffset = 0
    private var activeUtteranceChunkIndex = -1
    private var chunkDisplayStartOffsets: List<Int> = emptyList()
    private var currentStoryId: String? = null
    private var currentEpisodeId: String? = null
    private var pendingEpisodeDownloadId: String? = null
    private var pendingImportTitle: String = ""
    private var pendingImportAuthor: String = ""
    private var pendingImportUrl: String = ""
    private val batchEpisodeQueue = mutableListOf<String>()
    private var batchCurrentEpisodeId: String? = null
    private var batchTargetCharacters: Int = 0
    private var batchAccumulatedCharacters: Int = 0
    private var batchWorkTitle: String = ""
    private var batchWorkAuthor: String = ""
    private var batchDownloadActive: Boolean = false
    private var pendingNarouSeriesMetadata: JSONObject? = null
    private val pendingNarouVisitedPages = mutableSetOf<String>()

    // 画面表示用の原文と、音声合成へ渡す文章を別々に扱う。
    // ルビなどの読み上げ用変換を行っても、表示用の原文は保持する。
    private fun currentTextDocument(): NovelTextDocument {
        val displayedText = novelInput.text.toString()
        val speechText = speechTextOverride ?: displayedText
        return NovelTextDocument.from(displayedText, speechText)
    }

    private fun startReading(resume: Boolean) {
        if (!ttsReady) {
            statusText.text = "音声合成の準備中です。少し待ってから再生してください。"
            return
        }
        val originalText = currentTextDocument().speechText.trim()
        val text = applyPronunciationDictionary(originalText)
        highlightEnabledForCurrentText = text == currentTextDocument().displayText.trim()
        if (text.isBlank()) {
            statusText.text = "読み上げる本文がありません。"
            return
        }
        if (!resume) {
            chunks = splitText(text)
            chunkDisplayStartOffsets = buildChunkDisplayStartOffsets(currentTextDocument().displayText.trim(), chunks)
            chunkIndex = 0
            chunkOffset = 0
            saveCurrentStoryPosition()
            saveCurrentEpisodePosition()
        } else if (chunks.isEmpty()) {
            chunks = splitText(text)
            chunkDisplayStartOffsets = buildChunkDisplayStartOffsets(currentTextDocument().displayText.trim(), chunks)
            val savedPosition = findCurrentStoryRecord()
            val savedEpisode = currentEpisodeId?.let { id ->
                collectionStore().load().episodes.firstOrNull { it.id == id }
            }
            chunkIndex = savedEpisode?.lastChunkIndex
                ?: savedPosition?.optInt("lastChunkIndex", 0) ?: 0
            chunkOffset = savedEpisode?.lastChunkOffset
                ?: savedPosition?.optInt("lastChunkOffset", 0) ?: 0
            chunkIndex = chunkIndex.coerceIn(0, chunks.size)
            if (chunkIndex < chunks.size) {
                chunkOffset = chunkOffset.coerceIn(0, chunks[chunkIndex].length)
            } else {
                chunkOffset = 0
            }
        } else if (!paused && chunkIndex >= chunks.size) {
            chunkIndex = 0
            chunkOffset = 0
        }
        if (chunkDisplayStartOffsets.size != chunks.size) {
            chunkDisplayStartOffsets = buildChunkDisplayStartOffsets(currentTextDocument().displayText.trim(), chunks)
        }
        paused = false
        readingInProgress = true
        updatePlaybackButtons()
        updateFullscreenPlaybackButton()
        speechEngine.setSpeechRate(speed)
        speakCurrentChunk()
    }

    private fun speakCurrentChunk() {
        if (chunkIndex < chunks.size) {
            val marker = chunks[chunkIndex].trim()
            val pauseMatch = Regex("__NOVEL_READER_PAUSE_(\\d+)__").matchEntire(marker)
            if (marker == longPauseToken || pauseMatch != null) {
                chunkIndex++
                chunkOffset = 0
                val pauseDuration = pauseMatch?.groupValues?.get(1)?.toLongOrNull() ?: 2500L
                statusText.text = "空白行の間を空けています…"
                speechHandler.postDelayed({ if (!paused) speakCurrentChunk() }, pauseDuration)
                return
            }
        }
        if (chunkIndex >= chunks.size) {
            clearReadingHighlight()
            statusText.text = "読み上げが終了しました。"
            paused = false
            chunkOffset = 0
            saveCurrentStoryPosition()
            saveCurrentEpisodePosition()
            activeNovelUtteranceId = null
            readingInProgress = false
            updatePlaybackButtons()
            updateFullscreenPlaybackButton()
            return
        }
        val chunk = chunks[chunkIndex]
        val offset = chunkOffset.coerceIn(0, chunk.length)
        val remaining = chunk.substring(offset)
        if (remaining.isBlank()) {
            chunkIndex++
            chunkOffset = 0
            speakCurrentChunk()
            return
        }
        statusText.text = "読み上げ中… (${chunkIndex + 1}/${chunks.size})"
        val id = "novel_${chunkIndex}_${utteranceCounter++}"
        activeNovelUtteranceId = id
        activeUtteranceStartOffset = offset
        activeUtteranceChunkIndex = chunkIndex
        val displayChunkStart = chunkDisplayStartOffsets.getOrNull(chunkIndex)?.takeIf { it >= 0 } ?: 0
        activeUtteranceDisplayStartOffset = displayChunkStart + offset
        speechEngine.speak(remaining, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun pauseReading() {
        // 発話中だけでなく、空行の待機中・文の切替直後も一時停止できるようにする。
        if (ttsReady && chunks.isNotEmpty() && readingInProgress && !paused) {
            paused = true
            speechHandler.removeCallbacksAndMessages(null)
            speechEngine.stop()
            saveCurrentStoryPosition()
            saveCurrentEpisodePosition()
            statusText.text = "一時停止しました。再開ボタンで続きから再生します。"
            updatePlaybackButtons()
            updateFullscreenPlaybackButton()
            if (announceTimeOnPause) {
                val timeText = SimpleDateFormat("H時 mm分", Locale.JAPAN).format(Date())
                speechEngine.speak("${timeText}です。", TextToSpeech.QUEUE_FLUSH, null, "time_announcement")
            }
        }
    }

    private fun stopReading() {
        saveCurrentEpisodePosition()
        speechHandler.removeCallbacksAndMessages(null)
        cancelSleepTimer()
        clearReadingHighlight()
        if (ttsReady) speechEngine.stop()
        paused = false
        readingInProgress = false
        chunks = emptyList()
        chunkIndex = 0
        chunkOffset = 0
        activeNovelUtteranceId = null
        updatePlaybackButtons()
        updateFullscreenPlaybackButton()
        if (::statusText.isInitialized) statusText.text = "停止しました。"
    }

    private fun showCurrentWorkContents() {
        val episodeId = currentEpisodeId
        val episode = episodeId?.let { id ->
            collectionStore().load().episodes.firstOrNull { it.id == id }
        }
        if (episode == null) {
            statusText.text = "作品の目次を表示するには、作品のエピソードを開いてください。"
        } else {
            showWorkTableOfContentsDialog(episode.workId)
        }
    }

    private fun showWorkTableOfContentsDialog(workId: String) {
        val work = collectionStore().load().works.firstOrNull { it.id == workId } ?: return
        val episodes = collectionStore().load().episodes
            .filter { it.workId == workId && it.archivedAt == null }
            .sortedBy { it.orderIndex }
        if (episodes.isEmpty()) {
            statusText.text = "目次に表示できるエピソードがありません。"
            return
        }
        val labels = episodes.map { episode ->
            val marker = if (episode.isRead) "✓" else "○"
            "${marker} ${episode.orderIndex + 1}. ${episode.title}"
        }
        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_list_item_1,
            labels
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                row.setTextColor(
                    if (episodes[position].isRead) 0xFF888888.toInt()
                    else 0xFF222222.toInt()
                )
                return row
            }
        }
        AlertDialog.Builder(this)
            .setTitle("目次：${work.title}")
            .setAdapter(adapter) { _, which ->
                episodes.getOrNull(which)?.let { episode ->
                    if (episode.downloadState == EpisodeDownloadState.DOWNLOADED) {
                        openEpisodeContent(episode)
                    } else {
                        showEpisodeDetailsDialog(episode)
                    }
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showReaderSettingsDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val verticalCheck = CheckBox(this).apply {
            text = "縦書き表示"
            isChecked = verticalWritingEnabled
        }
        val fullscreenCheck = CheckBox(this).apply {
            text = "全画面表示（ステータスバー・ナビゲーションバーを隠す）"
            isChecked = fullscreenEnabled
        }
        val rubyCheck = CheckBox(this).apply {
            text = "ルビを表示"
            isChecked = rubyDisplayEnabled
        }
        val fontLabel = TextView(this).apply { text = "フォント" }
        val fonts = listOf("sans-serif", "serif", "monospace", "default")
        val fontSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                fonts
            )
            setSelection(fonts.indexOf(fontFamilyName).coerceAtLeast(0))
        }
        val lineLabel = TextView(this).apply {
            text = "行間：%.1f".format(Locale.JAPAN, lineSpacingMultiplier)
        }
        val lineSeek = SeekBar(this).apply {
            max = 10
            progress = ((lineSpacingMultiplier - 1f) * 10f).toInt().coerceIn(0, 10)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    lineLabel.text = "行間：%.1f".format(Locale.JAPAN, 1f + progress * 0.1f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val marginLabel = TextView(this).apply { text = "本文の余白：${readerMarginDp}dp" }
        val marginSeek = SeekBar(this).apply {
            max = 28
            progress = (readerMarginDp - 4).coerceIn(0, 28)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    marginLabel.text = "本文の余白：${progress + 4}dp"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        panel.addView(verticalCheck)
        panel.addView(fullscreenCheck)
        panel.addView(rubyCheck)
        panel.addView(fontLabel)
        panel.addView(fontSpinner)
        panel.addView(lineLabel)
        panel.addView(lineSeek)
        panel.addView(marginLabel)
        panel.addView(marginSeek)
        AlertDialog.Builder(this)
            .setTitle("読書表示設定")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("適用") { _, _ ->
                verticalWritingEnabled = verticalCheck.isChecked
                fullscreenEnabled = fullscreenCheck.isChecked
                rubyDisplayEnabled = rubyCheck.isChecked
                fontFamilyName = fonts[fontSpinner.selectedItemPosition]
                lineSpacingMultiplier = 1f + lineSeek.progress * 0.1f
                readerMarginDp = marginSeek.progress + 4
                applyReaderDisplaySettings()
                applyRubyAnnotations()
                updateLayoutDirectionButton()
                saveSettings()
                statusText.text = "読書表示設定を保存しました。"
            }
            .show()
    }

    private fun applyReaderDisplaySettings() {
        if (!::novelInput.isInitialized || !::readerWebView.isInitialized) return
        val typeface = when (fontFamilyName) {
            "serif" -> Typeface.SERIF
            "monospace" -> Typeface.MONOSPACE
            "default" -> Typeface.DEFAULT
            else -> Typeface.SANS_SERIF
        }
        novelInput.typeface = typeface
        novelInput.textSize = textSizeSp
        novelInput.setLineSpacing(dp(1).toFloat(), lineSpacingMultiplier)
        novelInput.setPadding(
            dp(readerMarginDp), dp(readerMarginDp),
            dp(readerMarginDp), dp(readerMarginDp)
        )
        if (verticalWritingEnabled) {
            novelInput.visibility = View.GONE
            readerWebView.visibility = View.VISIBLE
            val document = currentTextDocument().displayText
            var displayHtml = android.text.Html.escapeHtml(document)
            if (rubyDisplayEnabled && document.isNotEmpty()) {
                data class DisplayRuby(val start: Int, val end: Int, val reading: String)
                val ranges = mutableListOf<DisplayRuby>()
                val occupied = BooleanArray(document.length)
                val rules = LinkedHashMap<String, String>()
                sourceRubyRules.forEach { rules[it.word] = it.reading }
                builtInPronunciationRules.forEach { rules[it.word] = it.reading }
                val workId = currentDictionaryWorkId()
                val entries = loadPronunciationEntries()
                entries.filter { it.workId == null }.forEach { rules[it.word] = it.reading }
                if (workId != null) {
                    entries.filter { it.workId == workId }.forEach { rules[it.word] = it.reading }
                }
                // 原文ルビ・辞書ルビを先に確保し、Kuromojiの推測ルビは重ならない範囲だけ追加する。
                for ((word, reading) in rules.entries.sortedByDescending { it.key.length }) {
                    if (word.isBlank() || reading.isBlank()) continue
                    val part = rubyPart(word, reading) ?: continue
                    for (match in Regex(Regex.escape(word)).findAll(document)) {
                        val start = match.range.first + part.first
                        val end = match.range.first + part.second
                        if ((start until end).any { occupied[it] }) continue
                        (start until end).forEach { occupied[it] = true }
                        ranges.add(DisplayRuby(start, end, part.third))
                    }
                }
                for (annotation in autoRubyAnnotations) {
                    if (annotation.start < 0 || annotation.end > document.length ||
                        annotation.start >= annotation.end ||
                        (annotation.start until annotation.end).any { occupied[it] }) continue
                    if (document.substring(annotation.start, annotation.end) != annotation.word) continue
                    val part = rubyPart(annotation.word, annotation.reading) ?: continue
                    val start = annotation.start + part.first
                    val end = annotation.start + part.second
                    if ((start until end).any { occupied[it] }) continue
                    (start until end).forEach { occupied[it] = true }
                    ranges.add(DisplayRuby(start, end, part.third))
                }
                val html = StringBuilder()
                var cursor = 0
                for (ruby in ranges.sortedBy { it.start }) {
                    if (ruby.start < cursor) continue
                    html.append(android.text.Html.escapeHtml(document.substring(cursor, ruby.start)))
                    html.append("<ruby>")
                    html.append(android.text.Html.escapeHtml(document.substring(ruby.start, ruby.end)))
                    html.append("<rt>")
                    html.append(android.text.Html.escapeHtml(ruby.reading))
                    html.append("</rt></ruby>")
                    cursor = ruby.end
                }
                html.append(android.text.Html.escapeHtml(document.substring(cursor)))
                displayHtml = html.toString()
            }
            val writingMode = if (verticalWritingEnabled) "vertical-rl" else "horizontal-tb"
            val cssFontFamily = if (fontFamilyName == "default") "sans-serif" else fontFamilyName
            val html = """
                <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
                <style>
                html, body { margin: 0; padding: 0; background: #ffffff; color: #222222; }
                body { box-sizing: border-box; padding: ${readerMarginDp}px; font-family: '${cssFontFamily}';
                       font-size: ${textSizeSp}px; line-height: ${lineSpacingMultiplier};
                       writing-mode: $writingMode; text-orientation: mixed; white-space: pre-wrap; }
                ruby { ruby-position: over; }
                rt { font-size: 0.5em; }
                body, body * { -webkit-user-select: text; user-select: text; }
                </style></head><body>$displayHtml
                <script>
                (function() {
                  var lastTap = 0, startX = 0, startY = 0, startAt = 0, moved = false;
                  document.addEventListener('touchstart', function(event) {
                    if (!event.touches || event.touches.length !== 1) return;
                    startX = event.touches[0].clientX;
                    startY = event.touches[0].clientY;
                    startAt = Date.now();
                    moved = false;
                  }, { passive: true });
                  document.addEventListener('touchmove', function(event) {
                    if (!event.touches || event.touches.length !== 1) return;
                    var touch = event.touches[0];
                    if (Math.abs(touch.clientX - startX) > 10 ||
                        Math.abs(touch.clientY - startY) > 10) moved = true;
                  }, { passive: true });
                  document.addEventListener('touchend', function(event) {
                    if (!event.changedTouches || event.changedTouches.length !== 1) return;
                    var touch = event.changedTouches[0];
                    var now = Date.now();
                    if (moved || now - startAt > 300) {
                      lastTap = 0;
                      return;
                    }
                    if (now - lastTap < 350) {
                      var range = document.caretRangeFromPoint(touch.clientX, touch.clientY);
                      if (range) {
                        var selection = window.getSelection();
                        selection.removeAllRanges();
                        selection.addRange(range);
                        if (selection.modify) {
                          selection.modify('move', 'backward', 'word');
                          selection.modify('extend', 'forward', 'word');
                        }
                        var selectedWord = selection.toString().trim();
                        if (selectedWord && window.NovelReaderBridge) {
                          window.NovelReaderBridge.editRuby(selectedWord);
                        }
                      }
                      lastTap = 0;
                    } else {
                      lastTap = now;
                    }
                  }, { passive: true });
                  document.addEventListener('contextmenu', function(event) {
                    event.preventDefault();
                  });
                })();
                </script></body></html>
            """.trimIndent()
            readerWebView.loadDataWithBaseURL("https://novelreader.local/", html, "text/html", "UTF-8", null)
        } else {
            readerWebView.visibility = View.GONE
            novelInput.visibility = View.VISIBLE
            readerWebView.loadUrl("about:blank")
        }
        if (fullscreenEnabled || readerOnlyMode) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.hide(
                    android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars()
                )
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
            }
        } else {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.show(
                    android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars()
                )
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    private fun showSleepTimerDialog() {
        val minutesInput = EditText(this).apply {
            hint = "分数（1〜240、0で解除）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("スリープタイマー")
            .setMessage("指定した時間が経過すると読み上げを停止します。")
            .setView(minutesInput)
            .setNegativeButton("キャンセル", null)
            .setNeutralButton("解除") { _, _ ->
                cancelSleepTimer()
                statusText.text = "スリープタイマーを解除しました。"
            }
            .setPositiveButton("開始") { _, _ ->
                val minutes = minutesInput.text.toString().toIntOrNull()
                if (minutes == null || minutes !in 1..240) {
                    statusText.text = "1〜240分の範囲で指定してください。"
                } else {
                    cancelSleepTimer()
                    val task = Runnable {
                        stopReading()
                        statusText.text = "スリープタイマーにより読み上げを停止しました。"
                    }
                    sleepTimerRunnable = task
                    sleepTimerHandler.postDelayed(task, minutes * 60_000L)
                    statusText.text = "スリープタイマーを${minutes}分に設定しました。"
                }
            }
            .show()
    }

    private fun cancelSleepTimer() {
        sleepTimerRunnable?.let { sleepTimerHandler.removeCallbacks(it) }
        sleepTimerRunnable = null
    }

    private fun skipReading(direction: Int) {
        if (chunks.isEmpty() || chunkIndex !in chunks.indices) {
            statusText.text = "読み上げ中の本文がありません。"
            return
        }
        val chunk = chunks[chunkIndex]
        val current = chunkOffset.coerceIn(0, chunk.length)
        val boundaries = charArrayOf('。', '！', '？', '!', '?', '\n')
        if (direction < 0 && current == 0 && chunkIndex > 0) {
            val previousIndex = chunkIndex - 1
            val previous = chunks[previousIndex]
            val lastBoundary = previous.lastIndexOfAny(boundaries)
            val sentenceStart = if (lastBoundary >= 0) {
                previous.lastIndexOfAny(boundaries, (lastBoundary - 1).coerceAtLeast(0)).let {
                    if (it >= 0) it + 1 else 0
                }
            } else 0
            moveToSpeechPosition(previousIndex, sentenceStart)
            return
        }
        if (direction > 0 && current >= chunk.length && chunkIndex < chunks.lastIndex) {
            moveToSpeechPosition(chunkIndex + 1, 0)
            return
        }
        val target = if (direction > 0) {
            val minimum = (current + 160).coerceAtMost(chunk.length)
            val boundary = chunk.indexOfAny(boundaries, minimum)
            if (boundary >= 0) boundary + 1 else minimum
        } else {
            val maximum = (current - 160).coerceAtLeast(0)
            val boundary = chunk.lastIndexOfAny(boundaries, maximum)
            if (boundary >= 0) boundary + 1 else maximum
        }
        moveToSpeechPosition(chunkIndex, target)
    }

    private fun moveSentence(direction: Int) {
        if (chunks.isEmpty()) {
            val source = applyPronunciationDictionary(currentTextDocument().speechText.trim())
            if (source.isBlank()) {
                statusText.text = "本文がありません。"
                return
            }
            chunks = splitText(source)
            chunkDisplayStartOffsets = buildChunkDisplayStartOffsets(currentTextDocument().displayText.trim(), chunks)
            chunkIndex = 0
            chunkOffset = 0
        }
        if (chunkIndex !in chunks.indices) {
            chunkIndex = if (direction > 0) 0 else chunks.lastIndex
            chunkOffset = if (direction > 0) 0 else chunks[chunkIndex].length
        }
        val boundaries = charArrayOf('。', '！', '？', '!', '?', '\n')
        val chunk = chunks[chunkIndex]
        val cursor = chunkOffset.coerceIn(0, chunk.length)

        fun sentenceStart(text: String, position: Int): Int {
            val boundary = if (position <= 0) -1 else text.lastIndexOfAny(boundaries, position - 1)
            var start = if (boundary >= 0) boundary + 1 else 0
            while (start < text.length && text[start].isWhitespace()) start++
            return start
        }

        if (direction > 0) {
            val boundary = chunk.indexOfAny(boundaries, cursor)
            if (boundary >= 0) {
                moveToSpeechPosition(chunkIndex, sentenceStart(chunk, boundary + 1))
            } else if (chunkIndex < chunks.lastIndex) {
                moveToSpeechPosition(chunkIndex + 1, sentenceStart(chunks[chunkIndex + 1], 0))
            } else {
                statusText.text = "本文の最後です。"
            }
            return
        }

        val currentStart = sentenceStart(chunk, cursor)
        // 文の途中なら現在の文頭へ。文頭なら一つ前の文頭へ移動する。
        if (cursor > currentStart) {
            moveToSpeechPosition(chunkIndex, currentStart)
        } else if (currentStart > 0) {
            val previousBoundary = chunk.lastIndexOfAny(boundaries, (currentStart - 1).coerceAtLeast(0))
            moveToSpeechPosition(chunkIndex, sentenceStart(chunk, if (previousBoundary >= 0) previousBoundary + 1 else 0))
        } else if (chunkIndex > 0) {
            val previousIndex = chunkIndex - 1
            val previous = chunks[previousIndex]
            val lastBoundary = previous.lastIndexOfAny(boundaries)
            moveToSpeechPosition(previousIndex, sentenceStart(previous, if (lastBoundary >= 0) lastBoundary + 1 else 0))
        } else {
            moveToSpeechPosition(0, 0)
        }
    }

    private fun moveToSpeechPosition(index: Int, offset: Int) {
        val wasPlaying = readingInProgress || paused
        if (wasPlaying) {
            speechHandler.removeCallbacksAndMessages(null)
            speechEngine.stop()
        }
        chunkIndex = index.coerceIn(0, chunks.lastIndex)
        chunkOffset = offset.coerceIn(0, chunks[chunkIndex].length)
        paused = false
        clearReadingHighlight()
        saveCurrentStoryPosition()
        saveCurrentEpisodePosition()
        if (wasPlaying) {
            readingInProgress = true
            speakCurrentChunk()
        } else {
            val displayOffset = (chunkDisplayStartOffsets.getOrNull(chunkIndex) ?: 0) + chunkOffset
            if (verticalWritingEnabled && readerWebView.visibility == View.VISIBLE) {
                readerWebView.evaluateJavascript(
                    "(function(){var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,{acceptNode:function(n){return n.parentElement&&n.parentElement.closest('rt')?NodeFilter.FILTER_REJECT:NodeFilter.FILTER_ACCEPT;}});var p=$displayOffset;while(w.nextNode()){var n=w.currentNode;if(p<=n.length){var r=document.createRange();r.setStart(n,p);r.collapse(true);var b=r.getBoundingClientRect();window.scrollBy({left:b.left-window.innerWidth/2,top:b.top-window.innerHeight/3,behavior:'smooth'});return;}p-=n.length;}})();",
                    null
                )
            } else if (::novelInput.isInitialized) {
                val safe = displayOffset.coerceIn(0, novelInput.text.length)
                novelInput.setSelection(safe)
                novelInput.post { novelInput.bringPointIntoView(safe) }
            }
            statusText.text = "本文の位置を移動しました。"
        }
        updatePlaybackButtons()
        updateFullscreenPlaybackButton()
    }

    private fun updateReadingHighlight(start: Int, end: Int) {
        val editable = novelInput.text
        clearReadingHighlight()
        val safeStart = start.coerceIn(0, editable.length)
        val safeEnd = end.coerceIn(safeStart, editable.length)
        if (safeEnd <= safeStart) return
        val span = android.text.style.BackgroundColorSpan(0xFFFFE082.toInt())
        activeHighlightSpan = span
        editable.setSpan(span, safeStart, safeEnd, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        novelInput.post { novelInput.bringPointIntoView(safeStart) }
    }

    private fun updateVerticalReadingHighlight(start: Int, end: Int) {
        if (!::readerWebView.isInitialized || end <= start) return
        val script = """
            (function() {
              document.querySelectorAll('.tts-highlight-overlay').forEach(function(node) { node.remove(); });
              const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
                acceptNode: function(node) {
                  return node.parentElement && node.parentElement.closest("rt")
                    ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT;
                }
              });
              let remainingStart = $start;
              let remainingEnd = $end;
              let startNode = null, endNode = null, startOffset = 0, endOffset = 0;
              while (walker.nextNode()) {
                const node = walker.currentNode;
                const length = node.nodeValue.length;
                if (!startNode) {
                  if (remainingStart < length) {
                    startNode = node;
                    startOffset = remainingStart;
                  } else {
                    remainingStart -= length;
                  }
                }
                if (!endNode) {
                  if (remainingEnd <= length) {
                    endNode = node;
                    endOffset = remainingEnd;
                    break;
                  }
                  remainingEnd -= length;
                }
              }
              if (!startNode || !endNode) return;
              const range = document.createRange();
              range.setStart(startNode, Math.min(startOffset, startNode.length));
              range.setEnd(endNode, Math.min(endOffset, endNode.length));
              const rect = range.getBoundingClientRect();
              window.scrollBy({ left: rect.left - window.innerWidth / 2,
                                top: rect.top - window.innerHeight / 3,
                                behavior: "instant" });
              requestAnimationFrame(function() {
                Array.from(range.getClientRects()).forEach(function(box) {
                  const mark = document.createElement('div');
                  mark.className = 'tts-highlight-overlay';
                  mark.style.cssText = 'position:fixed;pointer-events:none;z-index:9999;' +
                    'background:rgba(255,224,130,0.72);left:' + box.left + 'px;top:' + box.top +
                    'px;width:' + Math.max(2, box.width) + 'px;height:' + Math.max(2, box.height) + 'px;';
                  document.body.appendChild(mark);
                });
              });
            })();
        """.trimIndent()
        readerWebView.evaluateJavascript(script, null)
    }
    private fun clearReadingHighlight() {
        activeHighlightSpan?.let { span ->
            if (::novelInput.isInitialized) novelInput.text.removeSpan(span)
        }
        activeHighlightSpan = null
        if (::readerWebView.isInitialized && verticalWritingEnabled) {
            readerWebView.evaluateJavascript(
                "document.querySelectorAll('.tts-highlight-overlay').forEach(function(node) { node.remove(); });",
                null
            )
        }
    }

    private fun buildChunkDisplayStartOffsets(displayText: String, speechChunks: List<String>): List<Int> {
        var searchFrom = 0
        val inverseRules = LinkedHashMap<String, String>()
        sourceRubyRules.forEach { if (it.reading.isNotBlank()) inverseRules[it.reading] = it.word }
        autoRubyAnnotations.groupBy { it.word }.forEach { (word, annotations) ->
            val readings = annotations.map { it.reading }.distinct()
            if (readings.size == 1) inverseRules[readings.first()] = word
        }
        builtInPronunciationRules.forEach { inverseRules[it.reading] = it.word }
        val workId = currentDictionaryWorkId()
        loadPronunciationEntries()
            .filter { it.workId == null || it.workId == workId }
            .forEach { if (it.reading.isNotBlank()) inverseRules[it.reading] = it.word }
        val orderedInverseRules = inverseRules.entries.sortedByDescending { it.key.length }

        return speechChunks.map { chunk ->
            if (chunk == longPauseToken || chunk.startsWith("__NOVEL_READER_PAUSE_")) {
                -1
            } else {
                val exact = displayText.indexOf(chunk, searchFrom)
                var found = exact
                if (found < 0) {
                    var displayCandidate = chunk
                    for ((reading, word) in orderedInverseRules) {
                        displayCandidate = displayCandidate.replace(reading, word)
                    }
                    found = displayText.indexOf(displayCandidate, searchFrom)
                }
                if (found < 0) {
                    // 変換語がチャンク境界で分割された場合は、後続の一致部分を位置の手掛かりにする。
                    val anchor = chunk.take(12).takeIf { it.length >= 3 }
                    if (anchor != null) found = displayText.indexOf(anchor, searchFrom)
                }
                if (found >= 0) {
                    searchFrom = found + (chunk.length.coerceAtMost(displayText.length - found))
                    found
                } else {
                    searchFrom.coerceAtMost(displayText.length)
                }
            }
        }
    }

    private fun splitText(text: String): List<String> {
        val result = mutableListOf<String>()

        fun addSpeechText(segment: String) {
            val current = StringBuilder()
            val sentences = segment.split(Regex("(?<=[。！？!?])|(?<=\\n)"))
            for (sentence in sentences) {
                var remaining = sentence
                while (remaining.isNotEmpty()) {
                    val room = 3200 - current.length
                    if (remaining.length <= room) {
                        current.append(remaining)
                        remaining = ""
                    } else {
                        if (room > 0) current.append(remaining.substring(0, room))
                        if (current.isNotEmpty()) result.add(current.toString())
                        current.clear()
                        remaining = remaining.substring(room.coerceAtLeast(1))
                    }
                    if (current.length >= 2800) {
                        result.add(current.toString())
                        current.clear()
                    }
                }
            }
            if (current.isNotEmpty()) result.add(current.toString())
        }

        // 青空文庫の長い区切り記号は、前後の空白行とまとめて専用待機にする。
        val normalizedText = text.replace(
            Regex("\\n[ \\t]*\\n*__NOVEL_READER_LONG_PAUSE__\\n[ \\t]*\\n*"),
            longPauseToken
        )
        // 2行以上の連続改行を空白行として扱い、空白行1行につき1.2秒待つ。
        val pausePattern = Regex("__NOVEL_READER_LONG_PAUSE__|\\n[ \\t]*\\n+")
        var lastIndex = 0
        for (match in pausePattern.findAll(normalizedText)) {
            addSpeechText(normalizedText.substring(lastIndex, match.range.first))
            if (match.value == longPauseToken) {
                result.add(longPauseToken)
            } else {
                val blankLines = (match.value.count { it == '\n' } - 1).coerceAtLeast(1)
                result.add("__NOVEL_READER_PAUSE_${blankLines * 1200L}__")
            }
            lastIndex = match.range.last + 1
        }
        addSpeechText(normalizedText.substring(lastIndex))

        return result.filter { it.isNotBlank() }
    }

    private fun showSaveStoryDialog() {
        val document = currentTextDocument()
        val displayText = document.displayText.trim()
        val speechText = document.speechText.trim()
        if (displayText.isBlank()) {
            statusText.text = "保存する本文がありません。"
            return
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val extractedLines = displayText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val extractedTitle = extractedLines.firstOrNull()
            ?.takeIf { !it.startsWith("作者：") && it.length <= 160 }
        val extractedAuthor = extractedLines.firstOrNull { it.startsWith("作者：") }
            ?.removePrefix("作者：")?.trim().orEmpty()
        val titleInput = EditText(this).apply {
            hint = "作品名"
            setText(
                extractedTitle
                    ?: urlInput.text.toString().substringAfterLast('/').substringBefore('?')
                        .takeIf { it.isNotBlank() }
                    ?: "無題の小説"
            )
        }
        val authorInput = EditText(this).apply {
            hint = "作者名（任意）"
            setText(extractedAuthor)
        }
        panel.addView(titleInput)
        panel.addView(authorInput)

        AlertDialog.Builder(this)
            .setTitle("小説を端末に保存")
            .setMessage("本文をプレーンテキストとして保存します。")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("保存") { _, _ ->
                val title = titleInput.text.toString().trim().ifBlank { "無題の小説" }
                val author = authorInput.text.toString().trim()
                try {
                    val directory = java.io.File(filesDir, "novels")
                    if (!directory.exists() && !directory.mkdirs()) {
                        throw IllegalStateException("保存先を作成できません")
                    }
                    val id = "story_${System.currentTimeMillis()}"
                    val textFile = java.io.File(directory, "$id.txt")
                    textFile.writeText(displayText, Charsets.UTF_8)
                    val speechFile = if (speechText != displayText) {
                        java.io.File(directory, "$id-speech.txt").apply {
                            writeText(speechText, Charsets.UTF_8)
                        }
                    } else null

                    val records = loadStoryRecords()
                    records.put(JSONObject().apply {
                        put("id", id)
                        put("title", title)
                        put("author", author)
                        put("sourceUrl", urlInput.text.toString().trim())
                        put("savedAt", System.currentTimeMillis())
                        put("fileName", textFile.name)
                        if (speechFile != null) put("speechFileName", speechFile.name)
                        put("lastChunkIndex", 0)
                        put("lastChunkOffset", 0)
                        put("lastReadAt", 0L)
                        put("sourceRubyRules", PronunciationDictionary.encode(sourceRubyRules))
                    })
                    prefs.edit()
                        .putString("saved_stories", records.toString())
                        .putString("current_story_id", id)
                        .apply()
                    currentStoryId = id
                    statusText.text = "「$title」を端末に保存しました。"
                } catch (_: Exception) {
                    statusText.text = "小説を保存できませんでした。端末の空き容量を確認してください。"
                }
            }
            .show()
    }

    private fun loadStoryRecords(): JSONArray {
        return try {
            JSONArray(prefs.getString("saved_stories", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun showSavedStoriesDialog() {
        showLibrarySortDialog(null)
    }

    private fun showManageSavedStoriesDialog() {
        val records = loadStoryRecords()
        if (records.length() == 0) {
            statusText.text = "管理できる保存済み小説がありません。"
            return
        }

        val labels = Array(records.length()) { index ->
            val item = records.optJSONObject(index) ?: JSONObject()
            val title = item.optString("title", "無題の小説")
            val author = item.optString("author")
            if (author.isBlank()) title else "$title — $author"
        }
        AlertDialog.Builder(this)
            .setTitle("管理する小説を選択")
            .setItems(labels) { _, which ->
                showStoryManagementOptions(which)
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showStoryManagementOptions(index: Int) {
        val records = loadStoryRecords()
        val item = records.optJSONObject(index) ?: return
        val title = item.optString("title", "無題の小説")
        val options = mutableListOf("作品名・作者名を変更", "本棚を変更")
        options.add(if (item.optBoolean("isFavorite", false)) "お気に入りを解除" else "お気に入りに追加")
        if (currentStoryId == item.optString("id") && chunks.isNotEmpty()) {
            options.add("現在位置をしおりに保存")
        }
        if (item.has("bookmarkChunkIndex")) {
            options.add("しおりから再開")
            options.add("しおりを削除")
        }
        options.add("この小説を削除")
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(options.toTypedArray()) { _, choice ->
                when (options[choice]) {
                    "作品名・作者名を変更" -> renameSavedStory(index)
                    "本棚を変更" -> chooseShelfForStory(index)
                    "お気に入りを追加" -> {
                        item.put("isFavorite", true)
                        prefs.edit().putString("saved_stories", records.toString()).apply()
                        statusText.text = "お気に入りに追加しました。"
                    }
                    "お気に入りを解除" -> {
                        item.put("isFavorite", false)
                        prefs.edit().putString("saved_stories", records.toString()).apply()
                        statusText.text = "お気に入りを解除しました。"
                    }
                    "現在位置をしおりに保存" -> saveStoryBookmark(index)
                    "しおりから再開" -> resumeStoryBookmark(item)
                    "しおりを削除" -> {
                        item.remove("bookmarkChunkIndex")
                        item.remove("bookmarkChunkOffset")
                        item.remove("bookmarkLabel")
                        prefs.edit().putString("saved_stories", records.toString()).apply()
                        statusText.text = "しおりを削除しました。"
                    }
                    "この小説を削除" -> confirmDeleteSavedStory(index)
                }
            }
            .setNegativeButton("戻る") { _, _ -> showManageSavedStoriesDialog() }
            .show()
    }

    private fun saveStoryBookmark(index: Int) {
        val records = loadStoryRecords()
        val item = records.optJSONObject(index) ?: return
        if (currentStoryId != item.optString("id")) {
            statusText.text = "しおりを保存する小説を開いてください。"
            return
        }
        item.put("bookmarkChunkIndex", chunkIndex)
        item.put("bookmarkChunkOffset", chunkOffset)
        item.put("bookmarkLabel", "しおり")
        prefs.edit().putString("saved_stories", records.toString()).apply()
        statusText.text = "しおりを保存しました。"
    }

    private fun resumeStoryBookmark(item: JSONObject) {
        val bookmarkIndex = item.optInt("bookmarkChunkIndex", -1)
        if (bookmarkIndex < 0) return
        openSavedStory(item)
        val text = applyPronunciationDictionary(currentTextDocument().speechText.trim())
        chunks = splitText(text)
        chunkIndex = bookmarkIndex.coerceIn(0, chunks.size)
        chunkOffset = if (chunkIndex < chunks.size) {
            item.optInt("bookmarkChunkOffset", 0).coerceIn(0, chunks[chunkIndex].length)
        } else 0
        paused = false
        if (ttsReady) {
            speechEngine.setSpeechRate(speed)
            speakCurrentChunk()
        } else {
            statusText.text = "音声合成の準備中です。"
        }
    }

    private fun renameSavedStory(index: Int) {
        val records = loadStoryRecords()
        val item = records.optJSONObject(index) ?: return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val titleInput = EditText(this).apply {
            hint = "作品名"
            setText(item.optString("title"))
        }
        val authorInput = EditText(this).apply {
            hint = "作者名"
            setText(item.optString("author"))
        }
        panel.addView(titleInput)
        panel.addView(authorInput)

        AlertDialog.Builder(this)
            .setTitle("作品情報を変更")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("保存") { _, _ ->
                item.put("title", titleInput.text.toString().trim().ifBlank { "無題の小説" })
                item.put("author", authorInput.text.toString().trim())
                prefs.edit().putString("saved_stories", records.toString()).apply()
                statusText.text = "作品情報を変更しました。"
            }
            .show()
    }

    private fun confirmDeleteSavedStory(index: Int) {
        val records = loadStoryRecords()
        val item = records.optJSONObject(index) ?: return
        val title = item.optString("title", "無題の小説")
        AlertDialog.Builder(this)
            .setTitle("小説を削除しますか？")
            .setMessage("「$title」と保存された本文ファイルを端末から削除します。この操作は取り消せません。")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("削除") { _, _ ->
                try {
                    val file = java.io.File(
                        java.io.File(filesDir, "novels"),
                        item.optString("fileName")
                    )
                    if (file.exists() && !file.delete()) {
                        throw IllegalStateException("本文ファイルを削除できません")
                    }
                    val speechFileName = item.optString("speechFileName")
                    if (speechFileName.isNotBlank()) {
                        val speechFile = java.io.File(java.io.File(filesDir, "novels"), speechFileName)
                        if (speechFile.exists() && !speechFile.delete()) {
                            throw IllegalStateException("読み上げ用ファイルを削除できません")
                        }
                    }
                    val updated = JSONArray()
                    for (i in 0 until records.length()) {
                        if (i != index) {
                            records.optJSONObject(i)?.let { updated.put(it) }
                        }
                    }
                    prefs.edit().putString("saved_stories", updated.toString()).apply()
                    statusText.text = "「$title」を削除しました。"
                } catch (_: Exception) {
                    statusText.text = "小説を削除できませんでした。"
                }
            }
            .show()
    }

    private fun loadShelves(): JSONArray {
        return try { JSONArray(prefs.getString("bookshelves", "[]")) } catch (_: Exception) { JSONArray() }
    }

    private fun saveShelves(shelves: JSONArray) {
        prefs.edit().putString("bookshelves", shelves.toString()).apply()
    }

    private fun showBookshelfDialog() {
        val shelves = loadShelves()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabRow)
        }
        panel.addView(tabScroll, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))

        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val listView = ListView(this).apply {
            this.adapter = adapter
            dividerHeight = dp(1)
        }
        panel.addView(listView, LinearLayout.LayoutParams(-1, dp(380)))
        listView.setOnItemClickListener { _, _, position, _ ->
            if (position in actions.indices) actions[position]()
        }

        fun showTab(shelfId: String?) {
            labels.clear()
            actions.clear()
            val records = loadStoryRecords()
            val savedItems = (0 until records.length()).mapNotNull { records.optJSONObject(it) }
                .filter { shelfId == null || it.optString("shelfId") == shelfId }
                .sortedByDescending { it.optLong("savedAt", 0L) }
            savedItems.forEach { item ->
                val title = item.optString("title", "無題の小説")
                val author = item.optString("author")
                labels.add(if (author.isBlank()) title else "$title — $author")
                val storyId = item.optString("id")
                actions.add {
                    val latest = loadStoryRecords()
                    val target = (0 until latest.length()).mapNotNull { latest.optJSONObject(it) }
                        .firstOrNull { it.optString("id") == storyId }
                    if (target != null) openSavedStory(target)
                }
            }

            // 新しいシリーズ管理側の作品も「すべて」タブに表示する。
            val collection = collectionStore().load()
            collection.works
                .filter { shelfId == null || it.shelfId == shelfId }
                .sortedByDescending { it.createdAt }
                .forEach { work ->
                    val episodeCount = collection.episodes.count { it.workId == work.id }
                    val label = if (work.author.isBlank()) work.title else "${work.title} — ${work.author}"
                    labels.add("$label（話数：$episodeCount）")
                    actions.add { showWorkEpisodesDialog(work.id) }
                }
            if (labels.isEmpty()) labels.add(if (shelfId == null) "保存した小説はありません" else "この本棚に小説はありません")
            adapter.notifyDataSetChanged()
        }

        fun addTab(label: String, shelfId: String?) {
            tabRow.addView(Button(this).apply {
                text = label
                textSize = 12f
                setOnClickListener { showTab(shelfId) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            })
        }
        addTab("すべて", null)
        for (index in 0 until shelves.length()) {
            val shelf = shelves.optJSONObject(index) ?: continue
            addTab(shelf.optString("name", "名称未設定"), shelf.optString("id"))
        }
        showTab(null)

        AlertDialog.Builder(this)
            .setTitle("本棚")
            .setView(panel)
            .setNeutralButton("本棚を編集") { _, _ -> showShelfManagementDialog() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showShelfManagementDialog() {
        val shelves = loadShelves()
        val labels = Array(shelves.length()) { i -> shelves.optJSONObject(i)?.optString("name", "名称未設定") ?: "名称未設定" }
        AlertDialog.Builder(this).setTitle("本棚の管理")
            .setItems(labels) { _, which -> showShelfOptions(which) }
            .setPositiveButton("新しい本棚を作成") { _, _ -> promptShelfName(null) }
            .setNegativeButton("閉じる", null).show()
    }

    private fun showShelfOptions(index: Int) {
        val shelf = loadShelves().optJSONObject(index) ?: return
        AlertDialog.Builder(this).setTitle(shelf.optString("name"))
            .setItems(arrayOf("名前を変更", "本棚を削除")) { _, choice ->
                if (choice == 0) promptShelfName(index) else confirmDeleteShelf(index)
            }
            .setNegativeButton("戻る") { _, _ -> showShelfManagementDialog() }.show()
    }

    private fun promptShelfName(index: Int?) {
        val shelves = loadShelves()
        val input = EditText(this).apply {
            hint = "本棚の名前"
            if (index != null) setText(shelves.optJSONObject(index)?.optString("name"))
        }
        AlertDialog.Builder(this).setTitle(if (index == null) "本棚を作成" else "本棚名を変更")
            .setView(input).setNegativeButton("キャンセル", null)
            .setPositiveButton("保存") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) statusText.text = "本棚名を入力してください。"
                else {
                    if (index == null) shelves.put(JSONObject().apply {
                        put("id", "shelf_" + System.currentTimeMillis())
                        put("name", name)
                    }) else shelves.optJSONObject(index)?.put("name", name)
                    saveShelves(shelves)
                    statusText.text = "本棚を保存しました。"
                }
            }.show()
    }

    private fun confirmDeleteShelf(index: Int) {
        val shelves = loadShelves()
        val shelf = shelves.optJSONObject(index) ?: return
        val shelfId = shelf.optString("id")
        AlertDialog.Builder(this).setTitle("本棚を削除しますか？")
            .setMessage("本棚だけを削除します。中の小説は削除せず「未分類」に戻します。")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("削除") { _, _ ->
                val updatedShelves = JSONArray()
                for (i in 0 until shelves.length()) if (i != index) shelves.optJSONObject(i)?.let { updatedShelves.put(it) }
                saveShelves(updatedShelves)
                val stories = loadStoryRecords()
                for (i in 0 until stories.length()) stories.optJSONObject(i)?.let {
                    if (it.optString("shelfId") == shelfId) it.remove("shelfId")
                }
                prefs.edit().putString("saved_stories", stories.toString()).apply()
                statusText.text = "本棚を削除しました。小説は未分類に戻しました。"
            }.show()
    }

    private fun chooseShelfForStory(index: Int) {
        val stories = loadStoryRecords()
        val story = stories.optJSONObject(index) ?: return
        val shelves = loadShelves()
        val labels = Array(shelves.length() + 1) { i ->
            if (i == 0) "未分類" else shelves.optJSONObject(i - 1)?.optString("name", "名称未設定") ?: "名称未設定"
        }
        val currentId = story.optString("shelfId")
        val selected = (0 until shelves.length()).firstOrNull { shelves.optJSONObject(it)?.optString("id") == currentId }?.plus(1) ?: 0
        AlertDialog.Builder(this).setTitle("「${story.optString("title")}」の本棚")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                if (which == 0) story.remove("shelfId") else story.put("shelfId", shelves.optJSONObject(which - 1)?.optString("id"))
                prefs.edit().putString("saved_stories", stories.toString()).apply()
                statusText.text = "本棚を変更しました。"
                dialog.dismiss()
            }.setNegativeButton("キャンセル", null).show()
    }

    private fun showLibrarySortDialog(shelfId: String?) {
        val labels = arrayOf("保存日が新しい順", "作品名順", "作者名順", "最終読書日時が新しい順")
        AlertDialog.Builder(this).setTitle("小説の並べ替え")
            .setItems(labels) { _, which -> showSortedStories(shelfId, which) }
            .setNegativeButton("閉じる", null).show()
    }

    private fun showSortedStories(shelfId: String?, sortMode: Int) {
        val records = loadStoryRecords()
        val items = (0 until records.length()).mapNotNull { records.optJSONObject(it) }
            .filter { shelfId == null || it.optString("shelfId") == shelfId }
            .sortedWith(when (sortMode) {
                1 -> compareBy<JSONObject> { it.optString("title").lowercase(Locale.ROOT) }
                2 -> compareBy<JSONObject> { it.optString("author").lowercase(Locale.ROOT) }
                3 -> compareByDescending<JSONObject> { it.optLong("lastReadAt", 0L) }
                else -> compareByDescending<JSONObject> { it.optLong("savedAt", 0L) }
            })
        if (items.isEmpty()) { statusText.text = "この本棚に小説はありません。"; return }
        val labels = items.map {
            val author = it.optString("author")
            if (author.isBlank()) it.optString("title") else it.optString("title") + " — " + author
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("小説一覧")
            .setItems(labels) { _, which ->
                val id = items[which].optString("id")
                val current = loadStoryRecords()
                val item = (0 until current.length()).mapNotNull { current.optJSONObject(it) }.firstOrNull { it.optString("id") == id }
                if (item != null) openSavedStory(item)
            }.setNegativeButton("閉じる", null).show()
    }

    private fun openSavedStory(item: JSONObject) {
        try {
            val file = java.io.File(java.io.File(filesDir, "novels"), item.optString("fileName"))
            if (!file.isFile) throw IllegalStateException("保存ファイルがありません")
            stopReading()
            novelInput.setText(file.readText(Charsets.UTF_8))
            val speechFileName = item.optString("speechFileName").takeIf { it.isNotBlank() }
            val speechFile = speechFileName?.let {
                java.io.File(java.io.File(filesDir, "novels"), it)
            }
            speechTextOverride = speechFile?.takeIf { it.isFile }
                ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            sourceRubyRules = PronunciationDictionary.decode(item.optString("sourceRubyRules"))
            urlInput.setText(item.optString("sourceUrl"))
            currentStoryId = item.optString("id").takeIf { it.isNotBlank() }
            currentEpisodeId = null
            applyRubyAnnotations()
            prefs.edit().putString("current_story_id", currentStoryId)
                .remove("current_episode_id").apply()
            statusText.text = "「${item.optString("title")}」を開きました。再開ボタンで前回の続きから読めます。"
            saveSettings()
        } catch (_: Exception) { statusText.text = "保存した小説を開けませんでした。" }
    }


    // シリーズ → 作品 → エピソードの階層を管理する画面。
    // 既存の保存済み小説・本棚データとは分離して保存する。
    private fun collectionStore() = NovelCollectionStore(this)

    private fun showNovelCollectionsDialog() {
        val collection = collectionStore().load()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val scroll = ScrollView(this)
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rows)
        collection.series.forEach { series ->
            val count = collection.works.count { it.seriesId == series.id }
            rows.addView(TextView(this).apply {
                text = "シリーズ：${series.title}（作品 ${count} 件）"
                textSize = 16f
                setTextColor(0xFF222222.toInt())
                setPadding(dp(8), dp(12), dp(8), dp(12))
                setOnClickListener { showSeriesWorksDialog(series.id) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        collection.works.filter { it.seriesId == null }.forEach { work ->
            val episodeCount = collection.episodes.count { it.workId == work.id }
            addFavoriteWorkRow(
                rows, work.id, work.title, "エピソード ${episodeCount} 件", work.isFavorite
            ) { showWorkEpisodesDialog(work.id) }
        }
        if (collection.series.isEmpty() && collection.works.isEmpty()) {
            rows.addView(TextView(this).apply {
                text = "まだ登録されていません"
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, dp(360)))
        AlertDialog.Builder(this)
            .setTitle("シリーズ・作品管理")
            .setView(panel)
            .setPositiveButton("シリーズを作成") { _, _ -> promptCreateSeries() }
            .setNeutralButton("作品を追加") { _, _ -> promptCreateWork(null) }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun addFavoriteWorkRow(
        parent: LinearLayout,
        workId: String,
        title: String,
        subtitle: String,
        initiallyFavorite: Boolean,
        onOpen: () -> Unit
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val titleView = TextView(this).apply {
            text = if (subtitle.isBlank()) title else "$title\n$subtitle"
            textSize = 15f
            setTextColor(0xFF222222.toInt())
            setPadding(dp(6), dp(8), dp(6), dp(8))
            setOnClickListener { onOpen() }
        }
        row.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        val favoriteCheck = CheckBox(this).apply {
            contentDescription = "お気に入り"
            isChecked = initiallyFavorite
            var reverting = false
            setOnCheckedChangeListener { _, checked ->
                if (reverting) return@setOnCheckedChangeListener
                val saved = collectionStore().setFavorite(workId, checked)
                statusText.text = when {
                    !saved -> "お気に入り状態を保存できませんでした。"
                    checked -> "「$title」をお気に入りに追加しました。"
                    else -> "「$title」のお気に入りを解除しました。"
                }
                if (!saved) {
                    reverting = true
                    isChecked = !checked
                    reverting = false
                }
            }
        }
        row.addView(favoriteCheck, LinearLayout.LayoutParams(-2, -2))
        row.setOnClickListener { onOpen() }
        parent.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(4)
        })
    }
    private fun promptCreateSeries() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val title = EditText(this).apply { hint = "シリーズ名（必須）" }
        val author = EditText(this).apply { hint = "作者名（任意）" }
        panel.addView(title)
        panel.addView(author)
        AlertDialog.Builder(this)
            .setTitle("シリーズを作成")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("作成") { _, _ ->
                val created = collectionStore().createSeries(
                    title.text.toString(),
                    author.text.toString()
                )
                statusText.text = if (created != null) {
                    "シリーズ「${created.title}」を作成しました。"
                } else {
                    "シリーズ名を入力してください。"
                }
            }
            .show()
    }

    private fun showSeriesWorksDialog(seriesId: String) {
        val store = collectionStore()
        val collection = store.load()
        val series = collection.series.firstOrNull { it.id == seriesId } ?: return
        val works = collection.works.filter { it.seriesId == seriesId }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val scroll = ScrollView(this)
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(rows)
        works.forEach { work ->
            val count = collection.episodes.count { it.workId == work.id }
            addFavoriteWorkRow(
                rows, work.id, work.title, "エピソード ${count} 件", work.isFavorite
            ) { showWorkEpisodesDialog(work.id) }
        }
        if (works.isEmpty()) {
            rows.addView(TextView(this).apply {
                text = "作品はまだ登録されていません"
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, dp(360)))
        AlertDialog.Builder(this)
            .setTitle("シリーズ：${series.title}")
            .setView(panel)
            .setPositiveButton("このシリーズに作品を追加") { _, _ ->
                promptCreateWork(seriesId)
            }
            .setNeutralButton("シリーズを削除") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("シリーズを削除しますか？")
                    .setMessage("シリーズの分類だけを削除します。作品とエピソードは残り、未分類に移動します。")
                    .setNegativeButton("キャンセル", null)
                    .setPositiveButton("削除") { _, _ ->
                        if (store.deleteSeries(seriesId)) {
                            statusText.text = "シリーズを削除し、作品を未分類に移動しました。"
                        } else {
                            statusText.text = "シリーズを削除できませんでした。"
                        }
                    }.show()
            }
            .setNegativeButton("戻る") { _, _ -> showNovelCollectionsDialog() }
            .show()
    }

    private fun promptCreateWork(seriesId: String?) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val pageLines = novelInput.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }
        val detectedTitle = pendingImportTitle.ifBlank {
            pageLines.firstOrNull()
                ?.takeIf { !it.startsWith("作者：") && it.length <= 160 }.orEmpty()
        }
        val detectedAuthor = pendingImportAuthor.ifBlank {
            pageLines.firstOrNull { it.startsWith("作者：") }
                ?.removePrefix("作者：")?.trim().orEmpty()
        }
        val title = EditText(this).apply {
            hint = "作品名（必須）"
            setText(detectedTitle)
        }
        val author = EditText(this).apply {
            hint = "作者名（任意）"
            setText(detectedAuthor)
        }
        val url = EditText(this).apply {
            hint = "作品ページのURL（任意）"
            maxLines = 2
            setText(pendingImportUrl.ifBlank { urlInput.text.toString().trim() })
        }
        panel.addView(title)
        panel.addView(author)
        panel.addView(url)
        AlertDialog.Builder(this)
            .setTitle("作品を追加")
            .setMessage("作品はシリーズにまとめることも、未分類で登録することもできます。")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("追加") { _, _ ->
                val created = collectionStore().createWork(
                    title.text.toString(),
                    author.text.toString(),
                    url.text.toString(),
                    seriesId
                )
                statusText.text = if (created != null) {
                    "作品「${created.title}」を登録しました。"
                } else {
                    "作品名を入力してください。"
                }
            }
            .show()
    }

    private fun showWorkEpisodesDialog(workId: String) {
        val collection = collectionStore().load()
        val work = collection.works.firstOrNull { it.id == workId } ?: return
        val episodes = collection.episodes
            .filter { it.workId == workId }
            .sortedBy { it.orderIndex }
        val visibleEpisodes = episodes.filter { it.archivedAt == null }
        val labels = visibleEpisodes.map { episode ->
            val state = when (episode.downloadState) {
                EpisodeDownloadState.DOWNLOADED -> "保存済み"
                EpisodeDownloadState.DOWNLOADING -> "取得中"
                EpisodeDownloadState.FAILED -> "失敗"
                EpisodeDownloadState.NOT_DOWNLOADED -> "未保存"
            }
            val readState = if (episode.isRead) "✓既読" else "未読"
            "${episode.orderIndex + 1}. ${episode.title} — ${readState}・${state}"
        } + listOf(
            "アーカイブを表示",
            "本棚を変更",
            if (work.isFavorite) "お気に入りを解除" else "お気に入りに追加"
        )
        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_list_item_1,
            labels
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                if (position < visibleEpisodes.size) {
                    row.setTextColor(
                        if (visibleEpisodes[position].isRead) 0xFF888888.toInt()
                        else 0xFF222222.toInt()
                    )
                } else {
                    row.setTextColor(0xFF222222.toInt())
                }
                return row
            }
        }
        AlertDialog.Builder(this)
            .setTitle("作品：${work.title}")
            .setAdapter(adapter) { _, which ->
                when {
                    which < visibleEpisodes.size -> showEpisodeDetailsDialog(visibleEpisodes[which])
                    which == visibleEpisodes.size -> showArchivedEpisodesDialog(workId)
                    which == visibleEpisodes.size + 1 -> promptChooseShelfForWork(workId)
                    else -> {
                        val next = !work.isFavorite
                        statusText.text = if (collectionStore().setFavorite(workId, next)) {
                            if (next) "お気に入りに追加しました。" else "お気に入りを解除しました。"
                        } else "お気に入り状態を変更できませんでした。"
                    }
                }
            }
            .setPositiveButton("本文をまとめて保存") { _, _ ->
                showBatchDownloadDialog(workId)
            }
            .setNeutralButton("エピソードを追加") { _, _ ->
                promptCreateEpisode(workId)
            }
            .setNegativeButton("戻る") { _, _ ->
                if (work.seriesId != null) showSeriesWorksDialog(work.seriesId)
                else showNovelCollectionsDialog()
            }
            .show()
    }

    private fun showArchivedEpisodesDialog(workId: String) {
        val work = collectionStore().load().works.firstOrNull { it.id == workId } ?: return
        val archived = collectionStore().load().episodes
            .filter { it.workId == workId && it.archivedAt != null }
            .sortedBy { it.orderIndex }
        val labels = archived.map { "${it.orderIndex + 1}. ${it.title} — 既読・アーカイブ" }
        if (archived.isEmpty()) {
            statusText.text = "アーカイブされたエピソードはありません。"
            return
        }
        AlertDialog.Builder(this)
            .setTitle("アーカイブ：${work.title}")
            .setItems(labels.toTypedArray()) { _, which ->
                archived.getOrNull(which)?.let { showEpisodeDetailsDialog(it) }
            }
            .setNegativeButton("戻る") { _, _ -> showWorkEpisodesDialog(workId) }
            .show()
    }

    private fun showAllArchivedEpisodesDialog() {
        val collection = collectionStore().load()
        val workById = collection.works.associateBy { it.id }
        val archived = collection.episodes
            .filter { it.archivedAt != null }
            .sortedByDescending { it.archivedAt ?: 0L }
        if (archived.isEmpty()) {
            statusText.text = "アーカイブされたエピソードはありません。"
            return
        }
        val labels = archived.map { episode ->
            "${workById[episode.workId]?.title ?: "作品不明"} / ${episode.title}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("アーカイブ")
            .setItems(labels) { _, which ->
                archived.getOrNull(which)?.let { showEpisodeDetailsDialog(it) }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showFavoriteWorksDialog() {
        data class FavoriteItem(
            val label: String,
            val workId: String? = null,
            val savedStory: JSONObject? = null
        )
        val workFavorites = collectionStore().load().works
            .filter { it.isFavorite }
            .map { FavoriteItem("${it.title} — ${it.author}", workId = it.id) }
        val records = loadStoryRecords()
        val storyFavorites = (0 until records.length()).mapNotNull { index ->
            val item = records.optJSONObject(index) ?: return@mapNotNull null
            if (!item.optBoolean("isFavorite", false)) null
            else FavoriteItem(
                "${item.optString("title", "無題の小説")}（保存した小説）",
                savedStory = JSONObject(item.toString())
            )
        }
        val favorites = workFavorites + storyFavorites
        val labels = favorites.map { it.label }.toTypedArray()
        if (favorites.isEmpty()) {
            statusText.text = "お気に入りに登録した作品はありません。"
            return
        }
        AlertDialog.Builder(this)
            .setTitle("お気に入り作品")
            .setItems(labels) { _, which ->
                favorites.getOrNull(which)?.let { item ->
                    when {
                        item.workId != null -> showWorkEpisodesDialog(item.workId)
                        item.savedStory != null -> openSavedStory(item.savedStory)
                    }
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showReadingHistoryDialog() {
        data class HistoryItem(
            val label: String,
            val lastReadAt: Long,
            val episode: NovelEpisode? = null,
            val savedStory: JSONObject? = null
        )
        val collection = collectionStore().load()
        val workById = collection.works.associateBy { it.id }
        val episodeHistory = collection.episodes
            .filter { it.lastReadAt > 0L && it.downloadState == EpisodeDownloadState.DOWNLOADED }
            .map { episode ->
                val workTitle = workById[episode.workId]?.title ?: "作品不明"
                HistoryItem("${workTitle} / ${episode.title}", episode.lastReadAt, episode = episode)
            }
        val savedStoryHistory = (0 until loadStoryRecords().length()).mapNotNull { index ->
            val item = loadStoryRecords().optJSONObject(index) ?: return@mapNotNull null
            val lastReadAt = item.optLong("lastReadAt", 0L)
            if (lastReadAt <= 0L) null
            else HistoryItem(
                "${item.optString("title", "無題の小説")}（保存した小説）",
                lastReadAt,
                savedStory = JSONObject(item.toString())
            )
        }
        val history = (episodeHistory + savedStoryHistory).sortedByDescending { it.lastReadAt }
        val labels = history.map { it.label }.toTypedArray()
        if (history.isEmpty()) {
            statusText.text = "閲覧履歴はまだありません。"
            return
        }
        AlertDialog.Builder(this)
            .setTitle("閲覧履歴")
            .setItems(labels) { _, which ->
                history.getOrNull(which)?.let { item ->
                    when {
                        item.episode != null -> openEpisodeContent(item.episode)
                        item.savedStory != null -> openSavedStory(item.savedStory)
                    }
                }
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun promptChooseShelfForWork(workId: String) {
        val work = collectionStore().load().works.firstOrNull { it.id == workId } ?: return
        val shelves = loadShelves()
        val labels = Array(shelves.length() + 1) { index ->
            if (index == 0) "未分類"
            else shelves.optJSONObject(index - 1)?.optString("name", "名称未設定") ?: "名称未設定"
        }
        val selected = (0 until shelves.length())
            .firstOrNull { shelves.optJSONObject(it)?.optString("id") == work.shelfId }
            ?.plus(1) ?: 0
        AlertDialog.Builder(this)
            .setTitle("「${work.title}」の本棚")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                val shelfId = if (which == 0) null else shelves.optJSONObject(which - 1)?.optString("id")
                val saved = collectionStore().updateWork(work.copy(shelfId = shelfId))
                statusText.text = if (saved) "本棚を変更しました。" else "本棚を変更できませんでした。"
                dialog.dismiss()
            }
            .setNegativeButton("キャンセル", null)
            .show()
    }

    private fun promptCreateEpisode(workId: String) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val title = EditText(this).apply { hint = "エピソード名（必須）" }
        val url = EditText(this).apply {
            hint = "エピソードのURL（任意）"
            maxLines = 2
        }
        panel.addView(title)
        panel.addView(url)
        AlertDialog.Builder(this)
            .setTitle("エピソードを追加")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("追加") { _, _ ->
                val collection = collectionStore().load()
                val nextOrder = (collection.episodes
                    .filter { it.workId == workId }
                    .maxOfOrNull { it.orderIndex } ?: -1) + 1
                val created = collectionStore().addEpisode(
                    workId,
                    title.text.toString(),
                    url.text.toString(),
                    nextOrder
                )
                statusText.text = if (created != null) {
                    "エピソード「${created.title}」を登録しました。"
                } else {
                    "エピソード名を入力してください。"
                }
            }
            .show()
    }

    private fun showBatchDownloadDialog(workId: String) {
        val collection = collectionStore().load()
        val work = collection.works.firstOrNull { it.id == workId } ?: return
        val episodes = collection.episodes.filter { it.workId == workId }.sortedBy { it.orderIndex }
        if (episodes.isEmpty()) {
            statusText.text = "保存できるエピソードがありません。"
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val help = TextView(this).apply {
            text = "保存する話を選択してください。文字数を指定した場合、合計が指定値に達するまで話を追加し、超過した話も最後まで保存します。0なら選択した話をすべて保存します。"
            textSize = 13f
        }
        panel.addView(help, marginParams(bottom = 8))
        val characterLimit = EditText(this).apply {
            hint = "合計文字数（例：10000、0＝全話）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText("10000")
        }
        panel.addView(characterLimit, marginParams(bottom = 8))
        val checks = episodes.map { episode ->
            CheckBox(this).apply {
                val state = when (episode.downloadState) {
                    EpisodeDownloadState.DOWNLOADED -> "保存済み"
                    EpisodeDownloadState.DOWNLOADING -> "取得中"
                    EpisodeDownloadState.FAILED -> "失敗"
                    EpisodeDownloadState.NOT_DOWNLOADED -> "未保存"
                }
                text = "${episode.orderIndex + 1}. ${episode.title}（${state}）"
                isChecked = episode.downloadState != EpisodeDownloadState.DOWNLOADED &&
                    episode.downloadState != EpisodeDownloadState.DOWNLOADING
                isEnabled = episode.downloadState != EpisodeDownloadState.DOWNLOADING
            }
        }
        val checkAll = Button(this).apply {
            text = "未保存・失敗の話をすべて選択"
            setOnClickListener {
                checks.forEach { if (it.isEnabled) it.isChecked = true }
            }
        }
        panel.addView(checkAll, marginParams(bottom = 4))
        checks.forEach { panel.addView(it) }
        val scroll = ScrollView(this).apply {
            addView(panel)
        }
        AlertDialog.Builder(this)
            .setTitle("本文をまとめて保存")
            .setView(scroll)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("取得開始") { _, _ ->
                val selected = episodes.filterIndexed { index, _ -> checks[index].isChecked }
                val limit = characterLimit.text.toString().toIntOrNull()
                if (selected.isEmpty()) {
                    statusText.text = "保存する話を選択してください。"
                } else if (limit == null || limit < 0) {
                    statusText.text = "合計文字数は0以上の整数で指定してください。"
                } else {
                    startBatchDownload(work, selected, limit)
                }
            }
            .show()
    }

    private fun startBatchDownload(work: NovelWork, selected: List<NovelEpisode>, targetCharacters: Int) {
        if (batchDownloadActive) {
            statusText.text = "別の一括取得が進行中です。"
            return
        }
        batchEpisodeQueue.clear()
        batchEpisodeQueue.addAll(selected.sortedBy { it.orderIndex }.map { it.id })
        batchTargetCharacters = targetCharacters
        batchAccumulatedCharacters = 0
        batchWorkTitle = work.title
        batchWorkAuthor = work.author
        batchDownloadActive = true
        downloadNextBatchEpisode()
    }

    private fun downloadNextBatchEpisode() {
        if (!batchDownloadActive) return
        if (batchEpisodeQueue.isEmpty() ||
            (batchTargetCharacters > 0 && batchAccumulatedCharacters >= batchTargetCharacters)
        ) {
            batchDownloadActive = false
            batchCurrentEpisodeId = null
            statusText.text = "一括保存が完了しました。取得文字数：${batchAccumulatedCharacters}文字"
            return
        }
        val id = batchEpisodeQueue.removeAt(0)
        val episode = collectionStore().load().episodes.firstOrNull { it.id == id }
        if (episode == null || episode.url.isBlank()) {
            statusText.text = "URLがない話をスキップしました。"
            downloadNextBatchEpisode()
            return
        }
        batchCurrentEpisodeId = id
        collectionStore().updateEpisode(episode.copy(downloadState = EpisodeDownloadState.DOWNLOADING))
        statusText.text = "本文を取得中：第${episode.orderIndex + 1}話（累計${batchAccumulatedCharacters}文字）"
        urlInput.setText(episode.url)
        loadPage()
    }

    private fun handleBatchEpisodePage(pageText: String, readingText: String, sourceRubyJson: String) {
        val id = batchCurrentEpisodeId ?: return
        val episode = collectionStore().load().episodes.firstOrNull { it.id == id }
        if (episode == null) {
            finishBatchEpisode(false)
            return
        }
        // なろうの各話ページでは先頭に作品名・作者名が含まれるため、本文と分離する。
        fun stripHeader(value: String): String {
            val lines = value.trim().lines().toMutableList()
            if (lines.isNotEmpty() && lines.first().trim() == batchWorkTitle.trim()) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            if (lines.isNotEmpty() && lines.first().trim().startsWith("作者：")) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            return lines.joinToString("\n").trim()
        }
        val bodyDisplay = stripHeader(pageText)
        val bodySpeech = stripHeader(readingText.ifBlank { pageText })
        if (bodyDisplay.isBlank()) {
            finishBatchEpisode(false)
            return
        }
        val displayText = bodyDisplay
        val speechText = if (episode.orderIndex == 0) {
            listOf(batchWorkTitle, batchWorkAuthor.takeIf { it.isNotBlank() }?.let { "作者：$it" }, bodySpeech)
                .filterNotNull().filter { it.isNotBlank() }.joinToString("\n\n")
        } else bodySpeech
        try {
            val files = episodeContentStore().save(episode.id, displayText, speechText)
            val updated = episode.copy(
                downloadState = EpisodeDownloadState.DOWNLOADED,
                fileName = files.fileName,
                characterCount = displayText.length,
                lastChunkIndex = 0,
                lastChunkOffset = 0,
                lastReadAt = 0L
            )
            if (!collectionStore().updateEpisode(updated)) {
                episodeContentStore().delete(episode.id)
                finishBatchEpisode(false)
                return
            }
            batchAccumulatedCharacters += displayText.length
            novelInput.setText(displayText)
            speechTextOverride = speechText.takeIf { it != displayText }
            currentEpisodeId = episode.id
            sourceRubyRules = parseSourceRubyRules(sourceRubyJson)
            saveSourceRubyRulesForEpisode(episode.id)
            applyRubyAnnotations()
            saveSettings()
            finishBatchEpisode(true)
        } catch (_: Exception) {
            finishBatchEpisode(false)
        }
    }

    private fun finishBatchEpisode(success: Boolean) {
        val id = batchCurrentEpisodeId
        if (id != null && !success) {
            val episode = collectionStore().load().episodes.firstOrNull { it.id == id }
            if (episode != null) {
                collectionStore().updateEpisode(episode.copy(downloadState = EpisodeDownloadState.FAILED))
            }
        }
        batchCurrentEpisodeId = null
        if (batchDownloadActive) {
            if (success) statusText.text = "話を保存しました。累計${batchAccumulatedCharacters}文字"
            downloadNextBatchEpisode()
        }
    }

    private fun showEpisodeDetailsDialog(episode: NovelEpisode) {
        val state = when (episode.downloadState) {
            EpisodeDownloadState.DOWNLOADED -> "保存済み"
            EpisodeDownloadState.DOWNLOADING -> "ダウンロード中"
            EpisodeDownloadState.FAILED -> "失敗"
            EpisodeDownloadState.NOT_DOWNLOADED -> "未保存"
        }
        val message = buildString {
            append("URL：")
            append(episode.url.ifBlank { "未登録" })
            append("\n保存状態：")
            append(state)
            append("\n本文文字数：")
            append(episode.characterCount)
            append(" 文字")
            append("\n読書状態：")
            append(if (episode.isRead) "既読" else "未読")
            if (episode.archivedAt != null) append("（アーカイブ）")
            append("\nしおり：")
            append(if (episode.bookmarkChunkIndex != null) "設定済み" else "未設定")
        }
        val siblings = collectionStore().load().episodes
            .filter { it.workId == episode.workId }
            .sortedBy { it.orderIndex }
        val position = siblings.indexOfFirst { it.id == episode.id }
        val options = mutableListOf<String>()
        if (episode.downloadState != EpisodeDownloadState.DOWNLOADING) {
            if (episode.downloadState == EpisodeDownloadState.DOWNLOADED) {
                options.add("保存した本文を開く")
                options.add(if (episode.isRead) "未読に戻す" else "既読にする")
                if (episode.isRead && episode.archivedAt == null) options.add("アーカイブへ移動")
                if (episode.archivedAt != null) options.add("アーカイブから戻す")
                if (currentEpisodeId == episode.id && chunks.isNotEmpty()) {
                    options.add("現在位置をしおりに保存")
                }
                if (episode.bookmarkChunkIndex != null) {
                    options.add("しおりから再開")
                    options.add("しおりを削除")
                }
            } else {
                options.add("URLから本文を取得して保存")
                options.add("現在の本文をこのエピソードに保存")
            }
            options.add("タイトル・URLを編集")
            if (position > 0) options.add("一つ上へ移動")
            if (position >= 0 && position < siblings.lastIndex) options.add("一つ下へ移動")
            if (NovelEpisodeDeletionPolicy.canDelete(episode)) options.add("削除")
        }
        options.add("閉じる")
        AlertDialog.Builder(this)
            .setTitle(episode.title)
            .setMessage(message)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "URLから本文を取得して保存" -> {
                        if (episode.url.isBlank()) {
                            statusText.text = "このエピソードにはURLが登録されていません。"
                        } else {
                            urlInput.setText(episode.url)
                            loadPage(episode.id)
                        }
                    }
                    "現在の本文をこのエピソードに保存" -> saveCurrentTextToEpisode(episode)
                    "保存した本文を開く" -> openEpisodeContent(episode)
                    "既読にする" -> {
                        statusText.text = if (collectionStore().setEpisodeRead(episode.id, true)) "既読にしました。" else "既読状態を変更できませんでした。"
                    }
                    "未読に戻す" -> {
                        statusText.text = if (collectionStore().setEpisodeRead(episode.id, false)) "未読に戻しました。" else "未読状態を変更できませんでした。"
                    }
                    "アーカイブへ移動" -> {
                        statusText.text = if (collectionStore().archiveEpisode(episode.id)) "アーカイブへ移動しました。" else "アーカイブできませんでした。"
                    }
                    "アーカイブから戻す" -> {
                        statusText.text = if (collectionStore().restoreArchivedEpisode(episode.id)) "本棚に戻しました。" else "復元できませんでした。"
                    }
                    "現在位置をしおりに保存" -> {
                        statusText.text = if (collectionStore().saveBookmark(episode.id, chunkIndex, chunkOffset, "しおり")) "しおりを保存しました。" else "しおりを保存できませんでした。"
                    }
                    "しおりから再開" -> resumeFromBookmark(episode)
                    "しおりを削除" -> {
                        statusText.text = if (collectionStore().clearBookmark(episode.id)) "しおりを削除しました。" else "しおりを削除できませんでした。"
                    }
                    "タイトル・URLを編集" -> promptEditEpisode(episode)
                    "一つ上へ移動" -> {
                        statusText.text = if (collectionStore().moveEpisode(episode.id, -1)) {
                            "エピソードの順番を変更しました。"
                        } else "順番を変更できませんでした。"
                    }
                    "一つ下へ移動" -> {
                        statusText.text = if (collectionStore().moveEpisode(episode.id, 1)) {
                            "エピソードの順番を変更しました。"
                        } else "順番を変更できませんでした。"
                    }
                    "削除" -> confirmDeleteEpisode(episode)
                }
            }
            .show()
    }

    private fun resumeFromBookmark(episode: NovelEpisode) {
        val bookmarkIndex = episode.bookmarkChunkIndex ?: return
        if (!ttsReady) {
            statusText.text = "音声合成の準備中です。"
            return
        }
        openEpisodeContent(episode)
        val text = applyPronunciationDictionary(currentTextDocument().speechText.trim())
        chunks = splitText(text)
        chunkIndex = bookmarkIndex.coerceIn(0, chunks.size)
        chunkOffset = if (chunkIndex < chunks.size) {
            (episode.bookmarkChunkOffset ?: 0).coerceIn(0, chunks[chunkIndex].length)
        } else 0
        paused = false
        speechEngine.setSpeechRate(speed)
        speakCurrentChunk()
    }

    private fun episodeContentStore() = EpisodeContentStore(java.io.File(filesDir, "episodes"))

    private fun saveCurrentTextToEpisode(episode: NovelEpisode) {
        val document = currentTextDocument()
        val work = collectionStore().load().works.firstOrNull { it.id == episode.workId }
        fun stripEpisodeHeader(value: String): String {
            val lines = value.trim().lines().toMutableList()
            if (work != null && lines.isNotEmpty() && lines.first().trim() == work.title.trim()) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            if (lines.isNotEmpty() && lines.first().trim().startsWith("作者：")) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            return lines.joinToString("\n").trim()
        }
        val displayText = stripEpisodeHeader(document.displayText)
        val bodySpeech = stripEpisodeHeader(document.speechText)
        val speechText = if (episode.orderIndex == 0 && work != null) {
            listOf(work.title, work.author.takeIf { it.isNotBlank() }?.let { "作者：$it" }, bodySpeech)
                .filterNotNull().filter { it.isNotBlank() }.joinToString("\n\n")
        } else bodySpeech
        if (displayText.isBlank()) {
            statusText.text = "保存する本文がありません。"
            return
        }
        try {
            val files = episodeContentStore().save(episode.id, displayText, speechText)
            saveSourceRubyRulesForEpisode(episode.id)
            val updated = episode.copy(
                downloadState = EpisodeDownloadState.DOWNLOADED,
                fileName = files.fileName,
                characterCount = displayText.length,
                lastChunkIndex = 0,
                lastChunkOffset = 0,
                lastReadAt = 0L
            )
            if (!collectionStore().updateEpisode(updated)) {
                episodeContentStore().delete(episode.id)
                statusText.text = "本文情報を保存できませんでした。"
                return
            }
            currentEpisodeId = episode.id
            saveSettings()
            statusText.text = "「${episode.title}」の本文を保存しました。"
        } catch (_: Exception) {
            statusText.text = "エピソード本文を保存できませんでした。"
        }
    }

    private fun openEpisodeContent(episode: NovelEpisode) {
        try {
            val content = episodeContentStore().load(episode.id)
                ?: throw IllegalStateException("保存本文がありません")
            stopReading()
            val work = collectionStore().load().works.firstOrNull { it.id == episode.workId }
            fun stripSavedHeader(value: String): String {
                val lines = value.trim().lines().toMutableList()
                if (work != null && lines.isNotEmpty() && lines.first().trim() == work.title.trim()) lines.removeAt(0)
                while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
                if (lines.isNotEmpty() && lines.first().trim().startsWith("作者：")) lines.removeAt(0)
                while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
                return lines.joinToString("\n").trim()
            }
            val displayBody = stripSavedHeader(content.displayText)
            val speechBody = stripSavedHeader(content.speechText)
            val normalizedSpeech = if (episode.orderIndex == 0 && work != null) {
                listOf(work.title, work.author.takeIf { it.isNotBlank() }?.let { "作者：$it" }, speechBody)
                    .filterNotNull().filter { it.isNotBlank() }.joinToString("\n\n")
            } else speechBody
            novelInput.setText(displayBody)
            speechTextOverride = normalizedSpeech.takeIf { it != displayBody }
            currentStoryId = null
            currentEpisodeId = episode.id
            sourceRubyRules = loadSourceRubyRulesForEpisode(episode.id)
            applyRubyAnnotations()
            urlInput.setText(episode.url)
            prefs.edit().remove("current_story_id").apply()
            statusText.text = "「${episode.title}」を開きました。再生ボタンで最初から、再開ボタンで保存位置から読めます。"
            saveSettings()
        } catch (_: Exception) {
            statusText.text = "保存したエピソード本文を開けませんでした。"
        }
    }

    private fun promptEditEpisode(episode: NovelEpisode) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val title = EditText(this).apply {
            hint = "エピソード名（必須）"
            setText(episode.title)
        }
        val url = EditText(this).apply {
            hint = "エピソードのURL"
            setText(episode.url)
            maxLines = 3
        }
        panel.addView(title)
        panel.addView(url)
        AlertDialog.Builder(this)
            .setTitle("エピソードを編集")
            .setView(panel)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("保存") { _, _ ->
                val updated = episode.copy(
                    title = title.text.toString().trim(),
                    url = url.text.toString().trim()
                )
                val saved = collectionStore().updateEpisode(updated)
                statusText.text = when {
                    updated.title.isBlank() -> "エピソード名を入力してください。"
                    saved -> "エピソード情報を更新しました。"
                    else -> "エピソード情報を保存できませんでした。"
                }
            }
            .show()
    }

    private fun confirmDeleteEpisode(episode: NovelEpisode) {
        if (episode.downloadState != EpisodeDownloadState.NOT_DOWNLOADED) {
            statusText.text = "保存済み・処理中・失敗状態のエピソードは、安全のため削除できません。"
            return
        }
        AlertDialog.Builder(this)
            .setTitle("エピソードを削除しますか？")
            .setMessage("「${episode.title}」の登録情報を削除します。この操作は取り消せません。")
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("削除") { _, _ ->
                val deleted = collectionStore().deleteEpisode(episode.id)
                statusText.text = if (deleted) {
                    "エピソードを削除しました。"
                } else {
                    "エピソードを削除できませんでした。"
                }
            }
            .show()
    }

    private fun loadPronunciationEntries(): List<PronunciationRule> =
        PronunciationDictionary.decode(prefs.getString("pronunciation_dictionary", "[]"))

    private fun currentDictionaryWorkId(): String? {
        val episodeId = currentEpisodeId ?: return null
        return collectionStore().load().episodes.firstOrNull { it.id == episodeId }?.workId
    }

    private fun showDictionaryDialog() {
        val entries = loadPronunciationEntries()
        val currentWorkId = currentDictionaryWorkId()
        val visibleEntries = entries.withIndex().filter { (_, entry) ->
            entry.workId == null || (currentWorkId != null && entry.workId == currentWorkId)
        }
        val labels = visibleEntries.map { (_, entry) ->
            val scope = if (entry.workId == null) "共通" else "この作品"
            "${entry.word} → ${entry.reading}（${scope}）"
        }.toTypedArray()
        val currentWork = currentWorkId?.let { id ->
            collectionStore().load().works.firstOrNull { it.id == id }
        }
        val title = currentWork?.let { "読み辞書：${it.title}" } ?: "読み辞書：共通"
        AlertDialog.Builder(this).setTitle(title)
            .setItems(labels) { _, which ->
                visibleEntries.getOrNull(which)?.let { showDictionaryEntryOptions(it.index) }
            }
            .setPositiveButton("単語を登録") { _, _ -> promptDictionaryEntry(null) }
            .setNegativeButton("閉じる", null).show()
    }

    private fun showDictionaryEntryOptions(index: Int) {
        val entries = loadPronunciationEntries()
        val entry = entries.getOrNull(index) ?: return
        AlertDialog.Builder(this).setTitle(entry.word)
            .setItems(arrayOf("読みを編集", "登録を削除")) { _, choice ->
                if (choice == 0) promptDictionaryEntry(index) else {
                    val updated = entries.filterIndexed { i, _ -> i != index }
                    prefs.edit().putString("pronunciation_dictionary", PronunciationDictionary.encode(updated)).apply()
                    applyRubyAnnotations()
                    statusText.text = "読み辞書の登録を削除しました。"
                }
            }.setNegativeButton("戻る") { _, _ -> showDictionaryDialog() }.show()
    }

    private fun promptDictionaryEntry(
        index: Int?,
        initialWord: String? = null,
        initialReading: String? = null
    ) {
        val entries = loadPronunciationEntries()
        val old = index?.let { entries.getOrNull(it) }
        val currentWorkId = currentDictionaryWorkId()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val word = EditText(this).apply {
            hint = "本文中の単語・表記"
            setText(old?.word ?: initialWord.orEmpty())
        }
        val reading = EditText(this).apply {
            hint = "読み仮名（ひらがな推奨）"
            setText(old?.reading ?: initialReading.orEmpty())
        }
        val workOnly = CheckBox(this).apply {
            text = "この作品専用の辞書に登録"
            // 新規登録ではOFFが初期値。既存の作品別登録を編集する場合は現在値を保持。
            isChecked = old?.workId != null
        }
        val scopeHint = TextView(this).apply {
            text = if (currentWorkId != null) {
                "チェックを入れると、現在開いている作品だけに適用されます。"
            } else {
                "チェックを入れる場合は、対象作品のエピソードを開いてから登録してください。"
            }
            textSize = 12f
        }
        panel.addView(word)
        panel.addView(reading)
        panel.addView(workOnly)
        panel.addView(scopeHint)
        AlertDialog.Builder(this).setTitle(if (index == null) "読みを登録" else "読みを編集")
            .setView(panel).setNegativeButton("キャンセル", null)
            .setPositiveButton("保存") { _, _ ->
                val w = word.text.toString().trim()
                val r = reading.text.toString().trim()
                val targetWorkId = if (workOnly.isChecked) old?.workId ?: currentWorkId else null
                if (w.isBlank() || r.isBlank()) {
                    statusText.text = "単語と読みの両方を入力してください。"
                } else if (workOnly.isChecked && targetWorkId == null) {
                    statusText.text = "作品別辞書に登録するには、対象作品のエピソードを開いてください。"
                } else {
                    val updated = entries.toMutableList()
                    if (index != null && index in updated.indices) updated.removeAt(index)
                    updated.add(PronunciationRule(w, r, targetWorkId))
                    prefs.edit().putString("pronunciation_dictionary", PronunciationDictionary.encode(updated)).apply()
                    applyRubyAnnotations()
                    statusText.text = if (targetWorkId == null) {
                        "「${w}」を共通辞書に登録しました。"
                    } else {
                        "「${w}」をこの作品専用の辞書に登録しました。"
                    }
                }
            }.show()
    }

    inner class ReaderRubyBridge {
        @JavascriptInterface
        fun editRuby(word: String) {
            runOnUiThread { openRubyEditorForWord(word) }
        }
    }

    private fun openRubyEditorForWord(rawWord: String) {
        val word = rawWord.trim().take(80)
        if (word.isBlank()) return
        val dictionary = loadPronunciationEntries()
        val existing = dictionary.lastOrNull { it.word == word && (it.workId == null || it.workId == currentDictionaryWorkId()) }
        val source = sourceRubyRules.lastOrNull { it.word == word }
        val inferred = autoRubyAnnotations.lastOrNull { it.word == word }
        val reading = existing?.reading ?: source?.reading ?: inferred?.reading ?: ""
        promptDictionaryEntry(null, word, reading)
    }

    private fun applyPronunciationDictionary(source: String): String {
        val effective = LinkedHashMap<String, PronunciationRule>()
        autoRubyAnnotations.groupBy { it.word }.forEach { (word, annotations) ->
            val readings = annotations.map { it.reading }.distinct()
            if (readings.size == 1) effective[word] = PronunciationRule(word, readings.first())
        }
        val workId = currentDictionaryWorkId()
        sourceRubyRules.forEach { effective[it.word] = it }
        builtInPronunciationRules.forEach { effective[it.word] = it }
        loadPronunciationEntries().filter { it.workId == null || it.workId == workId }
            .forEach { effective[it.word] = it }
        return PronunciationDictionary.apply(source, effective.values.toList(), null)
    }

    /** 送り仮名など、表記中に含まれるひらがなにはルビを付けず漢字部分だけを返す。 */
    private fun rubyPart(word: String, reading: String): Triple<Int, Int, String>? {
        var baseStart = 0
        var readingStart = 0
        while (baseStart < word.length && readingStart < reading.length &&
            isKana(word[baseStart]) && word[baseStart] == reading[readingStart]) {
            baseStart++
            readingStart++
        }
        var baseEnd = word.length
        var readingEnd = reading.length
        while (baseEnd > baseStart && readingEnd > readingStart &&
            isKana(word[baseEnd - 1]) && word[baseEnd - 1] == reading[readingEnd - 1]) {
            baseEnd--
            readingEnd--
        }
        if (baseStart >= baseEnd || readingStart >= readingEnd) return null
        val base = word.substring(baseStart, baseEnd)
        if (!base.any { it in '\u4E00'..'\u9FFF' || it == '々' || it == '〆' }) return null
        return Triple(baseStart, baseEnd, reading.substring(readingStart, readingEnd))
    }

    private fun isKana(char: Char): Boolean =
        char in '\u3041'..'\u3096' || char in '\u30A1'..'\u30F6'

    private fun parseSourceRubyRules(json: String): List<PronunciationRule> {
        return try {
            val array = JSONArray(json)
            val parsed = (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val word = item.optString("word").trim()
                val reading = item.optString("reading").trim()
                if (word.isBlank() || reading.isBlank()) null
                else PronunciationRule(word, reading)
            }
            // 同じ表記に複数の読みがある場合、位置情報なしで一つに決めると誤表示になるため除外する。
            parsed.groupBy { it.word }.values.mapNotNull { sameWordRules ->
                val readings = sameWordRules.map { it.reading }.distinct()
                if (readings.size == 1) sameWordRules.first() else null
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveSourceRubyRulesForEpisode(episodeId: String) {
        prefs.edit().putString(
            "source_ruby_episode_$episodeId",
            PronunciationDictionary.encode(sourceRubyRules)
        ).apply()
    }

    private fun loadSourceRubyRulesForEpisode(episodeId: String): List<PronunciationRule> =
        PronunciationDictionary.decode(prefs.getString("source_ruby_episode_$episodeId", null))

    private fun inferRubyForCurrentText() {
        val source = novelInput.text.toString()
        if (source.isBlank()) {
            statusText.text = "先に小説本文を読み込んでください。"
            return
        }
        if (source.length > 200_000) {
            statusText.text = "本文が長すぎるため、自動ルビ推測は20万文字以内で実行してください。"
            return
        }
        statusText.text = "Kuromojiで読み方を解析しています..."
        Thread {
            try {
                val inferred = KuromojiPronunciationAnalyzer.analyze(source)
                runOnUiThread {
                    if (novelInput.text.toString() != source) {
                        statusText.text = "解析中に本文が変更されたため、結果を適用しませんでした。"
                        return@runOnUiThread
                    }
                    autoRubyAnnotations = inferred
                    applyRubyAnnotations()
                    if (verticalWritingEnabled) applyReaderDisplaySettings()
                    statusText.text = "自動推測したルビを " + inferred.size +
                        " 件表示しました。推測結果なので、必要に応じてタップして辞書に登録・修正してください。"
                }
            } catch (_: Throwable) {
                runOnUiThread {
                    autoRubyAnnotations = emptyList()
                    applyRubyAnnotations()
                    statusText.text = "Kuromojiの初期化または解析に失敗しました。既存の読み上げ機能はそのまま利用できます。"
                }
            }
        }.start()
    }

    private fun applyRubyAnnotations() {
        if (!::novelInput.isInitialized) return
        val editable = novelInput.text as? Spannable ?: return
        val existing = editable.getSpans(0, editable.length, RubyTextSpan::class.java)
        existing.forEach { editable.removeSpan(it) }
        val clickable = editable.getSpans(0, editable.length, ClickableSpan::class.java)
        clickable.forEach { editable.removeSpan(it) }

        val workId = currentDictionaryWorkId()
        val effective = LinkedHashMap<String, PronunciationRule>()
        sourceRubyRules.forEach { effective[it.word] = it }
        builtInPronunciationRules.forEach { effective[it.word] = it }
        val entries = loadPronunciationEntries()
        entries.filter { it.workId == null }.forEach { effective[it.word] = it }
        if (workId != null) {
            entries.filter { it.workId == workId }.forEach { effective[it.word] = it }
        }
        if (!rubyDisplayEnabled) return
        val text = editable.toString()
        val occupied = BooleanArray(text.length)
        val rules = effective.values.sortedWith(
            compareByDescending<PronunciationRule> { it.word.length }.thenBy { it.word }
        )
        for (rule in rules) {
            if (rule.word.isBlank() || rule.reading.isBlank()) continue
            val pattern = Regex(Regex.escape(rule.word))
            for (match in pattern.findAll(text)) {
                val start = match.range.first
                val endExclusive = match.range.last + 1
                val part = rubyPart(rule.word, rule.reading) ?: continue
                val rubyStart = start + part.first
                val rubyEnd = start + part.second
                if ((rubyStart until rubyEnd).any { occupied[it] }) continue
                (rubyStart until rubyEnd).forEach { occupied[it] = true }
                editable.setSpan(
                    RubyTextSpan(part.third),
                    rubyStart,
                    rubyEnd,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                editable.setSpan(
                    object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            val latest = loadPronunciationEntries()
                            val index = latest.indexOfFirst {
                                it.word == rule.word && it.workId == rule.workId
                            }
                            if (index >= 0) promptDictionaryEntry(index)
                            else promptDictionaryEntry(null, rule.word, rule.reading)
                        }

                        override fun updateDrawState(ds: TextPaint) {
                            ds.isUnderlineText = false
                        }
                    },
                    rubyStart,
                    rubyEnd,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        // Kuromojiの推測は既存のルビ・ユーザー辞書の範囲を上書きしない。
        for (annotation in autoRubyAnnotations) {
            if (annotation.start < 0 || annotation.end > text.length ||
                annotation.start >= annotation.end ||
                (annotation.start until annotation.end).any { occupied[it] }) continue
            val part = rubyPart(annotation.word, annotation.reading) ?: continue
            val rubyStart = annotation.start + part.first
            val rubyEnd = annotation.start + part.second
            if ((rubyStart until rubyEnd).any { occupied[it] }) continue
            (rubyStart until rubyEnd).forEach { occupied[it] = true }
            editable.setSpan(
                RubyTextSpan(part.third),
                rubyStart,
                rubyEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            editable.setSpan(
                object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        promptDictionaryEntry(null, annotation.word, annotation.reading)
                    }
                    override fun updateDrawState(ds: TextPaint) {
                        ds.isUnderlineText = false
                    }
                },
                rubyStart,
                rubyEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun findCurrentStoryRecord(): JSONObject? {
        val storyId = currentStoryId ?: return null
        val records = loadStoryRecords()
        for (index in 0 until records.length()) {
            val item = records.optJSONObject(index) ?: continue
            if (item.optString("id") == storyId) return item
        }
        return null
    }

    private fun saveCurrentEpisodePosition() {
        val episodeId = currentEpisodeId ?: return
        val store = collectionStore()
        val episode = store.load().episodes.firstOrNull { it.id == episodeId } ?: return
        store.updateEpisode(episode.copy(
            lastChunkIndex = chunkIndex,
            lastChunkOffset = chunkOffset,
            lastReadAt = System.currentTimeMillis(),
            isRead = episode.isRead || (chunks.isNotEmpty() && chunkIndex >= chunks.size)
        ))
    }

    private fun saveCurrentStoryPosition() {
        val storyId = currentStoryId ?: return
        val records = loadStoryRecords()
        var updated = false
        for (index in 0 until records.length()) {
            val item = records.optJSONObject(index) ?: continue
            if (item.optString("id") == storyId) {
                item.put("lastChunkIndex", chunkIndex)
                item.put("lastChunkOffset", chunkOffset)
                item.put("lastReadAt", System.currentTimeMillis())
                updated = true
                break
            }
        }
        if (updated) prefs.edit().putString("saved_stories", records.toString()).apply()
    }

    private fun restoreSettings() {
        val restoredStoryId = prefs.getString("current_story_id", null)
        val restoredEpisodeId = prefs.getString("current_episode_id", null)
        urlInput.setText(prefs.getString("url", ""))
        novelInput.setText(prefs.getString("text", ""))
        speechTextOverride = prefs.getString("speech_text_override", null)
        currentStoryId = restoredStoryId
        currentEpisodeId = restoredEpisodeId
        applyRubyAnnotations()
        speed = prefs.getFloat("speed", 1.0f).coerceIn(0.5f, 2.0f)
        textSizeSp = prefs.getFloat("text_size", 20f).coerceIn(12f, 36f)
        speedSeekBar.progress = ((speed - 0.5f) * 10f).toInt().coerceIn(0, 15)
        sizeSeekBar.progress = (textSizeSp - 12f).toInt().coerceIn(0, 24)
        verticalWritingEnabled = prefs.getBoolean("vertical_writing", false)
        fullscreenEnabled = prefs.getBoolean("fullscreen", false)
        rubyDisplayEnabled = prefs.getBoolean("ruby_display", true)
        fontFamilyName = prefs.getString("font_family", "sans-serif") ?: "sans-serif"
        lineSpacingMultiplier = prefs.getFloat("line_spacing", 1.2f).coerceIn(1.0f, 2.0f)
        readerMarginDp = prefs.getInt("reader_margin", 12).coerceIn(4, 32)
        announceTimeOnPause = prefs.getBoolean("announce_time_on_pause", false)
        timeAnnouncementCheck.isChecked = announceTimeOnPause
        novelInput.textSize = textSizeSp
        applyReaderDisplaySettings()
        speedLabel.text = "読み上げ速度：%.1f倍".format(Locale.JAPAN, speed)
        sizeLabel.text = "本文の文字サイズ：${textSizeSp.toInt()}"
        // TextWatcher may clear the active IDs while restoring the text fields.
        saveSettings()
    }

    private fun saveSettings() {
        if (!::novelInput.isInitialized) return
        prefs.edit()
            .putString("url", urlInput.text.toString())
            .putString("text", novelInput.text.toString())
            .putFloat("speed", speed)
            .putFloat("text_size", textSizeSp)
            .putBoolean("vertical_writing", verticalWritingEnabled)
            .putBoolean("fullscreen", fullscreenEnabled)
            .putBoolean("ruby_display", rubyDisplayEnabled)
            .putString("font_family", fontFamilyName)
            .putFloat("line_spacing", lineSpacingMultiplier)
            .putInt("reader_margin", readerMarginDp)
            .putBoolean("announce_time_on_pause", announceTimeOnPause)
            .putString("current_story_id", currentStoryId)
            .putString("current_episode_id", currentEpisodeId)
            .apply()
        if (speechTextOverride != null) {
            prefs.edit().putString("speech_text_override", speechTextOverride).apply()
        } else {
            prefs.edit().remove("speech_text_override").apply()
        }
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFF333333.toInt())
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun actionButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 12f
            setOnClickListener { action() }
        }

    private fun marginParams(bottom: Int = 0) =
        LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(bottom)
        }

    private fun weightedParams() =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(2)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        saveCurrentEpisodePosition()
        saveSettings()
        super.onPause()
    }

    companion object {
        private const val REQUEST_HTML_FILE = 4101
    }

    override fun onDestroy() {
        speechHandler.removeCallbacksAndMessages(null)
        cancelSleepTimer()
        clearReadingHighlight()
        if (::tts.isInitialized) {
            speechEngine.stop()
            speechEngine.shutdown()
        }
        if (::hiddenWebView.isInitialized) hiddenWebView.destroy()
        if (::readerWebView.isInitialized) readerWebView.destroy()
        super.onDestroy()
    }
}
