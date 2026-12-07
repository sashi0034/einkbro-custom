package info.plateaukao.einkbro.view

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.ColorUtils
import info.plateaukao.einkbro.unit.InlineDictionaryEntry
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Non-focusable in-app dictionary card anchored to either the top or bottom of
 * [MainContentLayout]. Because it lives inside the browser activity window with
 * [ViewGroup.FOCUS_BLOCK_DESCENDANTS], showing, scrolling, or switching
 * dictionary tabs never steals focus from [EBWebView] and leaves Android's
 * native text-selection ActionMode intact.
 */
class InlineDictionaryOverlay(context: Context) : LinearLayout(context) {

    enum class Placement { TOP, BOTTOM }

    var onDismissRequested: (() -> Unit)? = null
    var onOpenExternalRequested: ((String) -> Unit)? = null
    var onLookupWordRequested: ((String) -> Unit)? = null

    private val headerBar: LinearLayout
    private val headerDivider: View
    private val tabStrip: LinearLayout
    private val externalDivider: View
    private val externalButton: TextView
    private val closeDivider: View
    private val closeButton: TextView
    private val bodyContainer: FrameLayout
    private val statusText: TextView

    // Lazily created on first dictionary display so devices that never use this
    // overlay pay zero WebView initialization cost.
    private var contentWebView: WebView? = null

    private var currentKeyword: String = ""
    private var currentEntries: List<InlineDictionaryEntry> = emptyList()
    private var selectedIndex: Int = 0
    private var currentPlacement: Placement = Placement.BOTTOM
    private var bgArgb: Int = Color.WHITE
    private var fgArgb: Int = Color.BLACK
    private var accentArgb: Int = Color.BLACK
    private var dividerArgb: Int = Color.DKGRAY

    init {
        orientation = VERTICAL
        visibility = View.GONE
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        isClickable = true
        // Crisp flat e-ink card: no Android drop shadow.
        elevation = 0f
        stateListAnimator = null

        headerBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(38))
        }

        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            isFocusableInTouchMode = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }

        tabStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        tabScroll.addView(tabStrip)
        headerBar.addView(tabScroll)

        externalDivider = createVerticalDivider()
        headerBar.addView(externalDivider)

        externalButton = TextView(context).apply {
            text = "辞書"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            isFocusable = false
            isFocusableInTouchMode = false
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setOnClickListener {
                val kw = currentKeyword
                if (kw.isNotEmpty()) onOpenExternalRequested?.invoke(kw)
            }
        }
        headerBar.addView(externalButton)

        closeDivider = createVerticalDivider()
        headerBar.addView(closeDivider)

        closeButton = TextView(context).apply {
            text = "×"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            isFocusable = false
            isFocusableInTouchMode = false
            layoutParams = LayoutParams(dp(38), LayoutParams.MATCH_PARENT)
            setOnClickListener { onDismissRequested?.invoke() }
        }
        headerBar.addView(closeButton)

        addView(headerBar)

        headerDivider = View(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(Color.DKGRAY)
        }
        addView(headerDivider)

        bodyContainer = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            isFocusable = false
            isFocusableInTouchMode = false
        }

        statusText = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        bodyContainer.addView(statusText)
        addView(bodyContainer)
    }

    fun showLoading(keyword: String, placement: Placement) {
        currentKeyword = keyword
        currentEntries = emptyList()
        selectedIndex = 0
        applyThemeColors()
        applyPlacement(placement)
        renderStatusHeader(keyword)
        contentWebView?.visibility = View.GONE
        statusText.text = "辞書を読み込み中…"
        statusText.visibility = View.VISIBLE
        visibility = View.VISIBLE
        bringToFront()
    }

    fun showEntries(
        keyword: String,
        entries: List<InlineDictionaryEntry>,
        placement: Placement,
    ) {
        if (entries.isEmpty()) {
            showNotFound(keyword, placement)
            return
        }
        currentKeyword = keyword
        currentEntries = entries
        selectedIndex = 0
        applyThemeColors()
        applyPlacement(placement)
        renderEntryTabs()
        statusText.visibility = View.GONE
        renderSelectedEntry()
        visibility = View.VISIBLE
        bringToFront()
    }

    fun showNotFound(keyword: String, placement: Placement) {
        currentKeyword = keyword
        currentEntries = emptyList()
        selectedIndex = 0
        applyThemeColors()
        applyPlacement(placement)
        renderStatusHeader(keyword)
        contentWebView?.visibility = View.GONE
        statusText.text = "「$keyword」の辞書項目が見つかりませんでした"
        statusText.visibility = View.VISIBLE
        visibility = View.VISIBLE
        bringToFront()
    }

    fun updatePlacement(placement: Placement) {
        if (visibility == View.VISIBLE && placement != currentPlacement) {
            applyPlacement(placement)
        }
    }

    fun hide() {
        if (visibility != View.GONE) {
            visibility = View.GONE
        }
        currentKeyword = ""
        currentEntries = emptyList()
        selectedIndex = 0
    }

    fun destroy() {
        contentWebView?.let { wv ->
            bodyContainer.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        contentWebView = null
    }

    private fun applyThemeColors() {
        bgArgb = ThemedBorders.baseArgb(context)
        accentArgb = ThemedBorders.accentArgb(context)
        val isDarkBg = ColorUtils.calculateLuminance(bgArgb) < 0.5
        fgArgb = if (isDarkBg) Color.WHITE else Color.BLACK
        dividerArgb = if (isDarkBg) Color.GRAY else Color.DKGRAY

        val borderPx = dp(1).coerceAtLeast(2)
        setPadding(borderPx, borderPx, borderPx, borderPx)
        background = ColorDrawable(bgArgb)
        // Draw the 4-sided frame as foreground so the child WebView can never
        // overdraw the left, right, or bottom borders.
        foreground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.TRANSPARENT)
            setStroke(borderPx, accentArgb)
        }

        headerDivider.setBackgroundColor(dividerArgb)
        externalDivider.setBackgroundColor(dividerArgb)
        closeDivider.setBackgroundColor(dividerArgb)
        statusText.setTextColor(fgArgb)
        closeButton.setTextColor(fgArgb)
        externalButton.setTextColor(fgArgb)
        contentWebView?.setBackgroundColor(bgArgb)
    }

    private fun applyPlacement(placement: Placement) {
        currentPlacement = placement
        val lp = layoutParams as? ConstraintLayout.LayoutParams ?: return
        val marginH = dp(8)
        val marginV = dp(8)
        val parentHeight = (parent as? View)?.height ?: 0
        val desiredHeight = if (parentHeight > 0) {
            (parentHeight * HEIGHT_FRACTION).roundToInt().coerceIn(dp(MIN_HEIGHT_DP), dp(MAX_HEIGHT_DP))
        } else {
            dp(DEFAULT_HEIGHT_DP)
        }

        lp.width = 0
        lp.height = desiredHeight
        lp.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
        lp.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
        lp.marginStart = marginH
        lp.marginEnd = marginH

        when (placement) {
            Placement.TOP -> {
                lp.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                lp.bottomToBottom = ConstraintLayout.LayoutParams.UNSET
                lp.topMargin = marginV
                lp.bottomMargin = 0
            }
            Placement.BOTTOM -> {
                lp.topToTop = ConstraintLayout.LayoutParams.UNSET
                lp.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                lp.topMargin = 0
                lp.bottomMargin = marginV
            }
        }
        layoutParams = lp
    }

    private fun renderStatusHeader(keyword: String) {
        tabStrip.removeAllViews()
        val label = TextView(context).apply {
            text = keyword
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(fgArgb)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            isFocusableInTouchMode = false
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }
        tabStrip.addView(label)
    }

    private fun renderEntryTabs() {
        tabStrip.removeAllViews()
        val singleEntry = currentEntries.size == 1
        val indicatorHeightPx = dp(3)
        currentEntries.forEachIndexed { index, entry ->
            if (index > 0) {
                tabStrip.addView(createVerticalDivider())
            }
            val selected = index == selectedIndex
            val chip = TextView(context).apply {
                text = entry.dictName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(fgArgb)
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = false
                isFocusableInTouchMode = false
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
                background = if (selected) {
                    createSelectedTabIndicator(accentArgb, indicatorHeightPx)
                } else {
                    null
                }
                if (!singleEntry) {
                    setOnClickListener {
                        if (selectedIndex != index) {
                            selectedIndex = index
                            renderEntryTabs()
                            renderSelectedEntry()
                        }
                    }
                }
            }
            tabStrip.addView(chip)
        }
    }

    private fun createVerticalDivider(): View = View(context).apply {
        layoutParams = LayoutParams(1, LayoutParams.MATCH_PARENT)
        setBackgroundColor(dividerArgb)
    }

    private fun createSelectedTabIndicator(color: Int, heightPx: Int): Drawable =
        LayerDrawable(arrayOf(ColorDrawable(color))).apply {
            setLayerGravity(0, Gravity.BOTTOM)
            setLayerHeight(0, heightPx)
        }

    private fun renderSelectedEntry() {
        val entry = currentEntries.getOrNull(selectedIndex) ?: return
        val webView = ensureWebView()
        webView.visibility = View.VISIBLE
        webView.scrollTo(0, 0)
        val html = buildEntryDocument(entry)
        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun ensureWebView(): WebView {
        contentWebView?.let { return it }
        return WebView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(bgArgb)
            settings.javaScriptEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.defaultTextEncodingName = "UTF-8"
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val uri = request?.url ?: return true
                    // MDX / StarDict cross-reference links use entry://word.
                    if (uri.scheme.equals("entry", ignoreCase = true)) {
                        val target = Uri.decode(
                            uri.schemeSpecificPart.orEmpty().removePrefix("//")
                        ).trim()
                        if (target.isNotEmpty()) {
                            onLookupWordRequested?.invoke(target)
                        }
                    }
                    return true
                }
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            bodyContainer.addView(this)
            contentWebView = this
        }
    }

    private fun buildEntryDocument(entry: InlineDictionaryEntry): String {
        val bgHex = colorToHex(bgArgb)
        val fgHex = colorToHex(fgArgb)
        val extraCss = entry.styleSheet
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta charset="utf-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <style>
                html, body {
                    margin: 0;
                    padding: 8px 12px;
                    background: $bgHex !important;
                    color: $fgHex !important;
                    font-size: 15px;
                    line-height: 1.5;
                    word-break: break-word;
                    overflow-wrap: anywhere;
                }
                a { color: $fgHex; text-decoration: underline; }
                img { max-width: 100%; height: auto; }
                $extraCss
            </style>
            </head>
            <body>${entry.explanationHtml}</body>
            </html>
        """.trimIndent()
    }

    private fun colorToHex(argb: Int): String = String.format(Locale.US, "#%06X", argb and 0xFFFFFF)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val HEIGHT_FRACTION = 0.38f
        private const val MIN_HEIGHT_DP = 180
        private const val MAX_HEIGHT_DP = 340
        private const val DEFAULT_HEIGHT_DP = 250
    }
}
