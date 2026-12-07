package info.plateaukao.einkbro.activity.delegates

import android.content.Intent
import android.content.res.Resources
import android.graphics.Point
import android.os.Build
import android.view.ActionMode
import android.view.MenuItem
import android.view.View
import android.view.View.INVISIBLE
import android.view.View.VISIBLE
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import info.plateaukao.einkbro.R
import info.plateaukao.einkbro.activity.BrowserState
import info.plateaukao.einkbro.preference.ChatGPTActionInfo
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.preference.GptActionDisplay
import info.plateaukao.einkbro.preference.GptActionScope
import info.plateaukao.einkbro.preference.HighlightStyle
import info.plateaukao.einkbro.unit.HelperUnit
import info.plateaukao.einkbro.unit.InlineDictionaryProvider
import info.plateaukao.einkbro.unit.InlineDictionaryResult
import info.plateaukao.einkbro.unit.IntentUnit
import info.plateaukao.einkbro.unit.OnyxDictionaryProvider
import info.plateaukao.einkbro.unit.ViewUnit
import info.plateaukao.einkbro.unit.normalizeInlineDictionaryKeyword
import info.plateaukao.einkbro.view.EBToast
import info.plateaukao.einkbro.view.EBWebView
import info.plateaukao.einkbro.view.InlineDictionaryOverlay
import info.plateaukao.einkbro.view.MainActivityLayout
import info.plateaukao.einkbro.view.compose.MyTheme
import info.plateaukao.einkbro.view.dialog.compose.ActionModeMenu
import info.plateaukao.einkbro.viewmodel.ActionModeMenuState
import info.plateaukao.einkbro.viewmodel.ActionModeMenuState.*
import info.plateaukao.einkbro.viewmodel.ActionModeMenuViewModel
import info.plateaukao.einkbro.viewmodel.SplitSearchViewModel
import info.plateaukao.einkbro.viewmodel.TRANSLATE_API
import info.plateaukao.einkbro.viewmodel.TranslationViewModel
import info.plateaukao.einkbro.viewmodel.TtsViewModel
import info.plateaukao.einkbro.database.Article
import info.plateaukao.einkbro.database.BookmarkManager
import info.plateaukao.einkbro.database.Highlight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class ActionModeDelegate(
    private val activity: FragmentActivity,
    private val config: ConfigManager,
    private val browserState: BrowserState,
    private val actionModeMenuViewModel: ActionModeMenuViewModel,
    private val translationViewModel: TranslationViewModel,
    private val ttsViewModel: TtsViewModel,
    private val splitSearchViewModel: SplitSearchViewModel,
    private val remoteConnViewModel: info.plateaukao.einkbro.viewmodel.RemoteConnViewModel,
    private val externalSearchViewModel: info.plateaukao.einkbro.viewmodel.ExternalSearchViewModel,
    private val bookmarkManager: BookmarkManager,
    private val getFocusedWebView: () -> EBWebView,
    private val showTranslationDialog: (isWholePageMode: Boolean) -> Unit,
    private val updateTranslationInput: suspend () -> Unit,
    private val toggleSplitScreen: (url: String?) -> Unit,
    private val chatWithWeb: (useSplitScreen: Boolean, content: String?, runWithAction: ChatGPTActionInfo?) -> Unit,
    private val openWebSearch: (query: String) -> Unit = {},
    private val inlineDictionaryProvider: InlineDictionaryProvider = OnyxDictionaryProvider(),
) {
    private var actionModeView: View? = null

    /** Top edge of the current text selection, px in the root layout. */
    private var selectionTopPx = 0

    private var inlineDictionaryJob: Job? = null
    private var inlineDictionaryOverlayWired = false
    private var isDefaultSelectionModeActive = false
    private var lastDisplayedKeyword: String? = null
    private var lastInlineDictPlacement: InlineDictionaryOverlay.Placement =
        InlineDictionaryOverlay.Placement.BOTTOM

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        isLenient = true
    }

    fun initActionModeViewModel() {
        activity.lifecycleScope.launch {
            actionModeMenuViewModel.actionModeMenuState.collect { state ->
                when (state) {
                    is HighlightText -> {
                        activity.lifecycleScope.launch {
                            highlightText(state.highlightStyle)
                            actionModeMenuViewModel.finish()
                        }
                    }

                    GoogleTranslate, DeeplTranslate -> {
                        val api =
                            if (GoogleTranslate == state) TRANSLATE_API.GOOGLE
                            else if (DeeplTranslate == state) TRANSLATE_API.DEEPL
                            else TRANSLATE_API.GOOGLE
                        translationViewModel.updateTranslateMethod(api)

                        activity.lifecycleScope.launch {
                            updateTranslationInput()
                            showTranslationDialog(false)
                            actionModeMenuViewModel.finish()
                        }
                    }

                    is ActionModeMenuState.ReadFromHere -> readFromThisSentence()

                    is Gpt -> {
                        val gptAction = config.ai.gptActionList[state.gptActionIndex]
                        activity.lifecycleScope.launch {
                            updateTranslationInput()
                            if (translationViewModel.hasOpenAiApiKey()) {
                                translationViewModel.setupGptAction(gptAction)
                                translationViewModel.url = getFocusedWebView().url.orEmpty()

                                when (gptAction.display) {
                                    GptActionDisplay.Popup -> showTranslationDialog(false)
                                    GptActionDisplay.NewTab -> {
                                        chatWithWeb(false, actionModeMenuViewModel.selectedText.value, gptAction)
                                    }
                                    GptActionDisplay.SplitScreen -> {
                                        chatWithWeb(true, actionModeMenuViewModel.selectedText.value, gptAction)
                                    }
                                }
                            } else {
                                EBToast.show(activity, R.string.gpt_api_key_not_set)
                            }
                            actionModeMenuViewModel.finish()
                        }
                    }

                    is SplitSearch -> {
                        splitSearchViewModel.state = state
                        val selectedText = actionModeMenuViewModel.selectedText.value
                        toggleSplitScreen(splitSearchViewModel.getUrl(selectedText))
                        actionModeMenuViewModel.finish()
                    }

                    is Tts -> {
                        IntentUnit.tts(activity, state.text)
                        actionModeMenuViewModel.finish()
                    }

                    is SelectSentence -> getFocusedWebView().selectSentence(browserState.longPressPoint)
                    is SelectParagraph -> getFocusedWebView().selectParagraph(browserState.longPressPoint)
                    Idle -> Unit
                }
            }
        }

        activity.lifecycleScope.launch {
            actionModeMenuViewModel.clickedPoint.collect { point ->
                val view = actionModeView ?: return@collect
                placeActionModeView(view, point)
            }
        }

        activity.lifecycleScope.launch {
            actionModeMenuViewModel.shouldShow.collect { shouldShow ->
                val view = actionModeView ?: return@collect
                if (shouldShow) {
                    val point = actionModeMenuViewModel.clickedPoint.value
                    if (view.width == 0 || view.height == 0) {
                        view.post {
                            placeActionModeView(view, point)
                            view.visibility = VISIBLE
                        }
                    } else {
                        placeActionModeView(view, point)
                        view.visibility = VISIBLE
                    }
                } else {
                    view.visibility = INVISIBLE
                }
            }
        }
    }

    private fun readFromThisSentence() {
        activity.lifecycleScope.launch {
            val ebWebView = browserState.ebWebView
            val selectedSentence = ebWebView.getSelectedText()
            val fullText = ebWebView.getRawText()
            val startIndex = fullText.indexOf(selectedSentence)
            ttsViewModel.readArticle(fullText.substring(startIndex), ebWebView.title.orEmpty())
        }
    }

    private suspend fun highlightText(highlightStyle: HighlightStyle) {
        val focusedWebView = getFocusedWebView()
        focusedWebView.highlightTextSelection(highlightStyle)

        val url = focusedWebView.url.orEmpty()
        val title = focusedWebView.title.orEmpty()
        val article = Article(title, url, System.currentTimeMillis(), "")

        val articleInDb =
            bookmarkManager.getArticleByUrl(url) ?: bookmarkManager.insertArticle(article)

        val selectedText = actionModeMenuViewModel.selectedText.value
        val highlight = Highlight(articleInDb.id, selectedText)
        bookmarkManager.insertHighlight(highlight)
    }

    fun onActionModeStarted(mode: ActionMode) {
        val isTextEditMode = ViewUnit.isTextEditMode(activity, mode.menu)
        if (isTextEditMode || (config.ui.showDefaultActionMenu && !remoteConnViewModel.isSendingTextSearch)) {
            if (config.ui.showDefaultActionMenu && !isTextEditMode) {
                redirectWebSearchToEinkBro(mode)
                isDefaultSelectionModeActive = true
                scheduleInlineDictionaryLookup(getFocusedWebView(), debounceMs = 0L)
            } else {
                hideInlineDictionary()
            }
            if (!actionModeMenuViewModel.isInActionMode()) {
                actionModeMenuViewModel.updateActionMode(mode)
            }
            return
        }
        hideInlineDictionary()

        if (!actionModeMenuViewModel.isInActionMode() || remoteConnViewModel.isSendingTextSearch || isInSplitSearchMode()) {
            actionModeMenuViewModel.updateActionMode(mode)
            mode.hide(1000000)
            mode.menu.clear()
            mode.finish()

            activity.lifecycleScope.launch {
                val webView = getFocusedWebView()
                showSelectionActions(webView, webView.getSelectedText())
            }
        }
        mode.menu.clear()
    }

    fun onMouseSelection(webView: EBWebView) {
        if (config.ui.showDefaultActionMenu && !remoteConnViewModel.isSendingTextSearch) return
        activity.lifecycleScope.launch {
            if (webView.isEditingText()) {
                actionModeMenuViewModel.hide()
                return@launch
            }
            val text = webView.getSelectedText()
            if (webView !== getFocusedWebView()) return@launch
            if (text.isBlank()) {
                actionModeMenuViewModel.finish()
            } else {
                showSelectionActions(webView, text)
            }
        }
    }

    private suspend fun showSelectionActions(webView: EBWebView, selectedText: String) {
        if (remoteConnViewModel.isSendingTextSearch) {
            val keywordWithContext = webView.getSelectedTextWithContext()
            val action = config.ai.gptActionList.firstOrNull { it.name == config.ai.remoteQueryActionName }
            val constructedUrlString = if (action != null) {
                val actionString = json.encodeToString(serializer = ChatGPTActionInfo.serializer(), action)
                "action|||$keywordWithContext|||$actionString"
            } else {
                externalSearchViewModel.generateSearchUrl(selectedText)
            }
            remoteConnViewModel.sendTextSearch(constructedUrlString)
        } else if (!config.ui.showDefaultActionMenu && isInSplitSearchMode()) {
            toggleSplitScreen(splitSearchViewModel.getUrl(selectedText))
        } else {
            actionModeMenuViewModel.updateSelectedText(HelperUnit.unescapeJava(selectedText))
            showActionModeView(translationViewModel) { getFocusedWebView().removeTextSelection() }
        }
    }

    /**
     * Chromium implements the WebView selection menu's "Web search" action by launching an
     * implicit ACTION_WEB_SEARCH intent. That lets Android route the query to another browser,
     * even though the selection was made in EinkBro. Consume just that menu item before
     * Chromium sees it and send the selected text through EinkBro's normal search path instead.
     */
    private fun redirectWebSearchToEinkBro(mode: ActionMode) {
        val webSearchItem = (0 until mode.menu.size())
            .asSequence()
            .map(mode.menu::getItem)
            .firstOrNull(::isWebSearchMenuItem)
            ?: return

        webSearchItem.setOnMenuItemClickListener {
            activity.lifecycleScope.launch {
                val query = getFocusedWebView().getSelectedText()
                if (query.isNotBlank()) {
                    openWebSearch(HelperUnit.unescapeJava(query))
                }
                mode.finish()
            }
            true
        }
    }

    private fun isWebSearchMenuItem(item: MenuItem): Boolean {
        if (item.intent?.action == Intent.ACTION_WEB_SEARCH) return true

        return webSearchResources().any { resources ->
            runCatching { resources.getResourceEntryName(item.itemId) }
                .getOrNull() in WEB_SEARCH_RESOURCE_NAMES
        }
    }

    private fun webSearchResources(): List<Resources> = buildList {
        add(activity.resources)
        add(Resources.getSystem())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WebView.getCurrentWebViewPackage()?.packageName?.let { packageName ->
                runCatching {
                    activity.packageManager.getResourcesForApplication(packageName)
                }.getOrNull()?.let(::add)
            }
        }
    }.distinct()

    private fun isInSplitSearchMode(): Boolean =
        splitSearchViewModel.state != null && isTwoPaneSecondPaneDisplayed()

    private var isTwoPaneSecondPaneDisplayed: () -> Boolean = { false }

    fun setTwoPaneChecker(checker: () -> Boolean) {
        isTwoPaneSecondPaneDisplayed = checker
    }

    private fun showActionModeView(
        translationViewModel: TranslationViewModel,
        clearSelectionAction: () -> Unit,
    ) {
        actionModeMenuViewModel.updateMenuInfos(activity, translationViewModel)
        if (actionModeView == null) {
            actionModeView = ComposeView(activity).apply {
                id = View.generateViewId()
                setContent {
                    val text by actionModeMenuViewModel.selectedText.collectAsState()
                    MyTheme {
                        ActionModeMenu(
                            actionModeMenuViewModel.menuInfos,
                            actionModeMenuViewModel.showIcons,
                        ) { intent ->
                            if (intent != null) {
                                context.startActivity(intent.apply {
                                    putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                                    putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
                                })
                            }
                            clearSelectionAction()
                            actionModeMenuViewModel.updateActionMode(null)
                        }
                    }
                }
            }
            actionModeView?.layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            actionModeView?.visibility = INVISIBLE
            browserState.binding.root.addView(actionModeView)
        }

        actionModeMenuViewModel.show()
    }

    /**
     * Puts the selection menu above the selected text, where the hand dragging
     * the selection handles is not in the way; [belowPoint] (under the
     * selection) is the fallback when there is no room above.
     */
    private fun placeActionModeView(view: View, belowPoint: Point) {
        // updateViewPosition offsets the view by 10dp, so subtract it here to
        // end up SELECTION_GAP_DP above the selection, mirroring the gap below.
        val aboveY = selectionTopPx - view.height -
            ViewUnit.dpToPixel(SELECTION_GAP_DP + 10).toInt()
        val point = if (view.height > 0 && aboveY >= 0) Point(belowPoint.x, aboveY) else belowPoint
        ViewUnit.updateViewPosition(view, point)
    }

    fun updateSelectionRect(left: Float, top: Float, right: Float, bottom: Float) {
        selectionTopPx = ViewUnit.dpToPixel(top.toInt()).toInt()
        val newPoint = Point(
            ViewUnit.dpToPixel(right.toInt()).toInt(),
            ViewUnit.dpToPixel(bottom.toInt() + SELECTION_GAP_DP).toInt()
        )
        if (kotlin.math.abs(newPoint.x - actionModeMenuViewModel.clickedPoint.value.x) > ViewUnit.dpToPixel(15) ||
            kotlin.math.abs(newPoint.y - actionModeMenuViewModel.clickedPoint.value.y) > ViewUnit.dpToPixel(15)
        ) {
            actionModeView?.visibility = INVISIBLE
        }
        actionModeMenuViewModel.updateClickedPoint(newPoint)

        browserState.longPressPoint = Point(
            ViewUnit.dpToPixel(left.toInt() - 1).toInt(),
            ViewUnit.dpToPixel(top.toInt() + 1).toInt()
        )

        // Called from WebView's JavaBridge background thread when selection handles move.
        if (isDefaultSelectionModeActive && config.ui.showDefaultActionMenu) {
            activity.lifecycleScope.launch(Dispatchers.Main) {
                if (isDefaultSelectionModeActive) {
                    scheduleInlineDictionaryLookup(getFocusedWebView(), debounceMs = INLINE_DICT_DEBOUNCE_MS)
                }
            }
        }
    }

    fun onActionModeFinished(mode: ActionMode?) {
        mode?.hide(1000000)
        isDefaultSelectionModeActive = false
        hideInlineDictionary()
        actionModeMenuViewModel.updateActionMode(null)
    }

    fun isActionModeActive(): Boolean = actionModeMenuViewModel.isInActionMode()

    fun dismissActionMode() {
        isDefaultSelectionModeActive = false
        hideInlineDictionary()
        browserState.ebWebView.removeTextSelection()
        actionModeMenuViewModel.updateActionMode(null)
    }

    fun onPause() {
        isDefaultSelectionModeActive = false
        hideInlineDictionary()
        actionModeMenuViewModel.finish()
    }

    fun onDestroy() {
        inlineDictionaryJob?.cancel()
        inlineDictionaryJob = null
        inlineDictionaryOverlayOrNull()?.destroy()
    }

    fun hideInlineDictionary() {
        inlineDictionaryJob?.cancel()
        inlineDictionaryJob = null
        lastDisplayedKeyword = null
        inlineDictionaryOverlayOrNull()?.hide()
    }

    fun hideInlineDictionaryIfVisible(): Boolean {
        val overlay = inlineDictionaryOverlayOrNull() ?: return false
        if (overlay.visibility != VISIBLE) return false
        hideInlineDictionary()
        return true
    }

    private fun inlineDictionaryOverlayOrNull(): InlineDictionaryOverlay? =
        runCatching { browserState.binding.activityMainContent.inlineDictionaryOverlay }.getOrNull()

    private fun ensureInlineDictionaryOverlay(): InlineDictionaryOverlay? {
        val overlay = inlineDictionaryOverlayOrNull() ?: return null
        if (!inlineDictionaryOverlayWired) {
            inlineDictionaryOverlayWired = true
            overlay.onDismissRequested = {
                inlineDictionaryJob?.cancel()
                inlineDictionaryJob = null
                overlay.hide()
            }
            overlay.onOpenExternalRequested = { keyword ->
                hideInlineDictionary()
                inlineDictionaryProvider.createExternalDictIntent(activity, keyword)?.let { intent ->
                    runCatching { activity.startActivity(intent) }
                }
            }
            overlay.onLookupWordRequested = { word ->
                val normalized = normalizeInlineDictionaryKeyword(word)
                if (normalized != null) {
                    launchInlineDictionaryQuery(normalized, lastInlineDictPlacement)
                }
            }
        }
        return overlay
    }

    private fun scheduleInlineDictionaryLookup(webView: EBWebView, debounceMs: Long) {
        if (!config.ui.showDefaultActionMenu ||
            remoteConnViewModel.isSendingTextSearch ||
            !webView.isReaderModeOn ||
            !inlineDictionaryProvider.isAvailable(activity)
        ) {
            hideInlineDictionary()
            return
        }

        inlineDictionaryJob?.cancel()
        inlineDictionaryJob = activity.lifecycleScope.launch(Dispatchers.Main) {
            if (debounceMs > 0L) delay(debounceMs)
            if (!isDefaultSelectionModeActive || !webView.isReaderModeOn || webView !== getFocusedWebView()) {
                hideInlineDictionary()
                return@launch
            }
            val selection = webView.getSelectionForDictionary()
            val keyword = selection?.let { normalizeInlineDictionaryKeyword(it.text) }
            if (selection == null || keyword == null) {
                hideInlineDictionary()
                return@launch
            }

            // Place the dictionary in the opposite half of the screen from the selected text.
            val placement = if (selection.centerRatio >= 0.5f) {
                InlineDictionaryOverlay.Placement.TOP
            } else {
                InlineDictionaryOverlay.Placement.BOTTOM
            }
            lastInlineDictPlacement = placement

            val overlay = ensureInlineDictionaryOverlay() ?: return@launch
            if (keyword == lastDisplayedKeyword && overlay.visibility == VISIBLE) {
                overlay.updatePlacement(placement)
                return@launch
            }

            executeInlineDictionaryQuery(overlay, keyword, placement)
        }
    }

    private fun launchInlineDictionaryQuery(
        keyword: String,
        placement: InlineDictionaryOverlay.Placement,
    ) {
        val overlay = ensureInlineDictionaryOverlay() ?: return
        inlineDictionaryJob?.cancel()
        inlineDictionaryJob = activity.lifecycleScope.launch(Dispatchers.Main) {
            executeInlineDictionaryQuery(overlay, keyword, placement)
        }
    }

    private suspend fun executeInlineDictionaryQuery(
        overlay: InlineDictionaryOverlay,
        keyword: String,
        placement: InlineDictionaryOverlay.Placement,
    ) {
        for (attempt in 0..INLINE_DICT_LOADING_RETRY_DELAYS_MS.size) {
            val result = withContext(Dispatchers.IO) {
                inlineDictionaryProvider.query(activity, keyword)
            }
            when (result) {
                is InlineDictionaryResult.Success -> {
                    lastDisplayedKeyword = keyword
                    overlay.showEntries(keyword, result.entries, placement)
                    return
                }
                InlineDictionaryResult.Loading -> {
                    overlay.showLoading(keyword, placement)
                    val delayMs = INLINE_DICT_LOADING_RETRY_DELAYS_MS.getOrNull(attempt) ?: break
                    delay(delayMs)
                }
                InlineDictionaryResult.NotFound -> {
                    lastDisplayedKeyword = keyword
                    overlay.showNotFound(keyword, placement)
                    return
                }
                InlineDictionaryResult.Error -> {
                    hideInlineDictionary()
                    return
                }
            }
        }
        lastDisplayedKeyword = keyword
        overlay.showNotFound(keyword, placement)
    }

    val actionModeViewRef: View?
        get() = actionModeView

    companion object {
        /** Space between the selection and the menu, above or below it. */
        private const val SELECTION_GAP_DP = 16
        private const val INLINE_DICT_DEBOUNCE_MS = 250L
        private val INLINE_DICT_LOADING_RETRY_DELAYS_MS = longArrayOf(500L, 800L, 1200L, 1500L, 2000L)
        private val WEB_SEARCH_RESOURCE_NAMES = setOf("select_action_menu_web_search", "websearch")
    }
}
