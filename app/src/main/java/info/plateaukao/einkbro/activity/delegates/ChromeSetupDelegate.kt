package info.plateaukao.einkbro.activity.delegates

import android.annotation.SuppressLint
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View.INVISIBLE
import android.view.View.VISIBLE
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import info.plateaukao.einkbro.R
import info.plateaukao.einkbro.activity.BrowserState
import info.plateaukao.einkbro.browser.BrowserAction
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.preference.DarkMode
import info.plateaukao.einkbro.preference.ToolbarPosition
import info.plateaukao.einkbro.unit.ViewUnit
import info.plateaukao.einkbro.util.Constants
import info.plateaukao.einkbro.view.EBWebView
import info.plateaukao.einkbro.view.MultitouchListener
import info.plateaukao.einkbro.view.SwipeTouchListener
import info.plateaukao.einkbro.view.TranslationPanelView
import info.plateaukao.einkbro.view.handlers.GestureHandler
import info.plateaukao.einkbro.view.statusbar.StatusbarPosition
import info.plateaukao.einkbro.view.viewControllers.ComposeToolbarViewController
import info.plateaukao.einkbro.view.viewControllers.FabImageViewController
import info.plateaukao.einkbro.view.viewControllers.OverviewDialogController
import info.plateaukao.einkbro.view.viewControllers.TouchAreaViewController
import info.plateaukao.einkbro.view.viewControllers.TwoPaneController
import info.plateaukao.einkbro.viewmodel.AlbumViewModel
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

class ChromeSetupDelegate(
    private val activity: FragmentActivity,
    private val state: BrowserState,
    private val config: ConfigManager,
    private val displayConfigDelegate: DisplayConfigDelegate,
    private val fullscreenDelegate: FullscreenDelegate,
    private val gestureHandler: GestureHandler,
    private val contextMenuDelegate: ContextMenuDelegate,
    private val actionModeDelegate: ActionModeDelegate,
    private val inputBarDelegate: InputBarDelegate,
    private val albumViewModel: AlbumViewModel,
    private val composeToolbarViewControllerProvider: () -> ComposeToolbarViewController,
    private val twoPaneControllerProvider: () -> TwoPaneController?,
    private val dispatch: (BrowserAction) -> Unit,
    private val updateAlbum: (String?) -> Unit,
    private val addAlbum: (String, String, Boolean) -> Unit,
    private val addIncognitoAlbum: () -> Unit,
    private val newATab: () -> Unit,
    private val closeAllTabs: () -> Unit,
    private val toggleSplitScreen: (String?) -> Unit,
    private val focusOnInput: () -> Unit,
    private val showFastToggleDialog: () -> Unit,
    private val toggleFullscreen: () -> Unit,
) {
    lateinit var overviewDialogController: OverviewDialogController
        private set

    private var touchControllerInternal: TouchAreaViewController? = null
    val touchController: TouchAreaViewController?
        get() = touchControllerInternal

    fun initContentViews() {
        val binding = state.binding
        val swipeRefreshLayout = activity.findViewById<SwipeRefreshLayout>(R.id.swipe_refresh_layout)
        state.swipeRefreshLayout = swipeRefreshLayout
        state.mainContentLayout = activity.findViewById(R.id.main_content)
        val translationPanelView = TranslationPanelView(activity).apply {
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        state.translationPanelView = translationPanelView
        binding.twoPanelLayout.addView(translationPanelView)

        swipeRefreshLayout.setOnChildScrollUpCallback { _, _ ->
            val ebWebView = state.ebWebView
            ebWebView.isTouchOnInnerScrollable
                || !ebWebView.wasAtTopOnTouchStart
                || ebWebView.scrollY > 0
                || !ebWebView.isInnerScrollAtTop
        }
        swipeRefreshLayout.setOnRefreshListener {
            if (state.currentAlbumController != null) state.ebWebView.reload()
            else swipeRefreshLayout.isRefreshing = false
        }
        swipeRefreshLayout.isEnabled = config.browser.enablePullToRefresh
        ViewUnit.updateAppbarPosition(binding)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun initToolbar() {
        state.progressBar = activity.findViewById(R.id.main_progress_bar)
        state.progressBarVertical = activity.findViewById(R.id.main_progress_bar_vertical)
        if (config.display.darkMode == DarkMode.FORCE_ON) {
            val nightModeFlags = activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
            if (nightModeFlags == android.content.res.Configuration.UI_MODE_NIGHT_NO) {
                state.progressBar.setFillColor(android.graphics.Color.WHITE)
                state.progressBarVertical.setFillColor(android.graphics.Color.WHITE)
            }
        }
        initFAB()
        if (config.touch.enableNavButtonGesture) {
            val onNavButtonTouchListener = object : SwipeTouchListener(activity) {
                override fun onSwipeTop() = gestureHandler.handle(config.touch.navGestureUp)
                override fun onSwipeBottom() = gestureHandler.handle(config.touch.navGestureDown)
                override fun onSwipeRight() = gestureHandler.handle(config.touch.navGestureRight)
                override fun onSwipeLeft() = gestureHandler.handle(config.touch.navGestureLeft)
            }
            state.fabImageViewController.defaultTouchListener = onNavButtonTouchListener
        }
        composeToolbarViewControllerProvider().updateIcons()
    }

    private fun initFAB() {
        val controller = FabImageViewController(
            displayConfigDelegate.orientation,
            activity.findViewById(R.id.fab_imageButtonNav),
            { if (state.isWebApp) toggleFullscreen() else fullscreenDelegate.showToolbar() },
            longClickAction = {
                if (config.touch.enableNavButtonGesture) gestureHandler.handle(config.touch.navButtonLongClickGesture)
                else showFastToggleDialog()
            },
            isWebApp = state.isWebApp,
        )
        state.fabImageViewController = controller
    }

    fun initOverview() {
        overviewDialogController = OverviewDialogController(
            activity,
            albumViewModel.albums,
            albumViewModel.focusIndex,
            state.binding.layoutOverview,
            gotoUrlAction = { url -> updateAlbum(url) },
            addTabAction = { title, url, isForeground -> addAlbum(title, url, isForeground) },
            addIncognitoTabAction = { addIncognitoAlbum() },
            splitScreenAction = { url -> toggleSplitScreen(url) },
            addEmptyTabAction = { newATab() },
            closeAllTabsAction = { closeAllTabs() },
        )
    }

    fun initTouchArea() = composeToolbarViewControllerProvider().updateIcons()

    fun initTouchAreaViewController() {
        touchControllerInternal = TouchAreaViewController(state.binding.activityMainContent) { dispatch(it) }
    }

    fun applyStatusbarConstraints(position: StatusbarPosition) {
        val root = state.binding.root
        val cs = androidx.constraintlayout.widget.ConstraintSet().apply { clone(root) }
        val statusBarId = state.binding.statusBar.id
        val twoPanelId = state.binding.twoPanelLayout.id
        val top = androidx.constraintlayout.widget.ConstraintSet.TOP
        val bottom = androidx.constraintlayout.widget.ConstraintSet.BOTTOM
        val parent = androidx.constraintlayout.widget.ConstraintSet.PARENT_ID

        // Work out which view, if any, already owns each horizontal edge, then
        // stack the status bar and the content between them. A vertical toolbar
        // owns a side rather than an edge, so it leaves both free; a second
        // toolbar takes whichever edge the first one did not.
        val isToolbarTop = config.ui.toolbarPosition == ToolbarPosition.Top
        val isVertical = config.ui.isVerticalToolbar
        val secondBarId =
            if (config.ui.hasSecondToolbar && state.binding.secondAppBarSupported) state.binding.appBar2.id
            else null
        val appBarId = if (isVertical) null else state.binding.appBar.id
        val topOwnerId = if (isToolbarTop) appBarId else secondBarId
        val bottomOwnerId = if (isToolbarTop) secondBarId else appBarId

        // Anchor to the inner side of the owning bar, or to the parent edge.
        val topAnchorId = topOwnerId ?: parent
        val topAnchorSide = if (topOwnerId != null) bottom else top
        val bottomAnchorId = bottomOwnerId ?: parent
        val bottomAnchorSide = if (bottomOwnerId != null) top else bottom

        cs.clear(statusBarId, top)
        cs.clear(statusBarId, bottom)
        cs.clear(twoPanelId, top)
        cs.clear(twoPanelId, bottom)

        when (position) {
            StatusbarPosition.Top -> {
                cs.connect(statusBarId, top, topAnchorId, topAnchorSide)
                cs.connect(twoPanelId, top, statusBarId, bottom)
                cs.connect(twoPanelId, bottom, bottomAnchorId, bottomAnchorSide)
            }
            StatusbarPosition.Bottom -> {
                cs.connect(statusBarId, bottom, bottomAnchorId, bottomAnchorSide)
                cs.connect(twoPanelId, top, topAnchorId, topAnchorSide)
                cs.connect(twoPanelId, bottom, statusBarId, top)
            }
        }
        cs.applyTo(root)
    }

    fun handleWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(state.binding.root) { view, windowInsets ->
            val insetsNavigationBar: Insets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val insetsKeyboard: Insets = windowInsets.getInsets(WindowInsetsCompat.Type.ime())
            // Pre-R the visible-frame listener in listenKeyboardShowHide() owns
            // this margin. The insets dispatched here are unusable there anyway:
            // the decor has already consumed the navigation bar (nav reads 0)
            // while ime still includes the nav-bar band, so any value computed
            // from them is off by that band — and a second writer makes the two
            // listeners overwrite each other every frame, visibly bouncing the
            // url input bar.
            if (config.ui.hideStatusbar && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val params = view.layoutParams as FrameLayout.LayoutParams
                params.bottomMargin = when {
                    insetsKeyboard.bottom > 0 -> insetsKeyboard.bottom
                    insetsNavigationBar.bottom > 0 -> insetsNavigationBar.bottom
                    else -> 0
                }
                view.layoutParams = params
            }
            updateTopInsetForPage(windowInsets)
            windowInsets
        }
    }

    /**
     * On Android 15+ (targetSdk 35+) the window is forced edge-to-edge, so a
     * regular page would render under the transparent status bar and its web UI
     * would be blocked; pad the content below the bar instead (the bar area
     * shows the window background). The start page opts out only when the
     * WebView itself occupies the top of the screen: it stays behind the
     * transparent bar for a full-bleed background and pads its own content
     * (assets/start_page.html). When native chrome sits at the top edge (top
     * or vertical toolbar, top info bar, or a full-screen overlay), the root
     * must still pad below the status bar so those controls are not covered.
     *
     * The bottom is padded by the tappable inset: 3-button navigation is opaque
     * and steals every tap aimed at the toolbar (#628), while gesture
     * navigation just draws its pill over the app and reports no tappable
     * inset. The keyboard inset is folded in the same way, because
     * adjustResize is also ignored on a forced edge-to-edge window — without
     * it the bottom-docked address bar input opens behind the keyboard. In
     * hide-statusbar mode the insets listener already compensates with a
     * bottom margin, so the padding stays out of it.
     *
     * Hidden bars (fullscreen mode, hide statusbar setting) report a zero
     * inset, and older versions keep the decor-managed behavior, so both stay
     * as before.
     */
    fun updateTopInsetForPage(insets: WindowInsetsCompat? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val binding = state.binding
        val root = binding.root
        val windowInsets = insets
            ?: root.rootWindowInsets?.let { WindowInsetsCompat.toWindowInsetsCompat(it, root) }
            ?: return
        val pageUrl = if (state.isWebViewInitialized) {
            state.ebWebView.currentPageUrl ?: state.ebWebView.url
        } else null
        val isStartPage = pageUrl?.startsWith(Constants.START_PAGE_URL) == true
        val hasTopChrome =
            (config.ui.toolbarPosition != ToolbarPosition.Bottom && binding.appBar.visibility != android.view.View.GONE) ||
                (config.ui.toolbarPosition == ToolbarPosition.Bottom && binding.appBar2.visibility != android.view.View.GONE) ||
                (binding.statusBar.isVisible && config.ui.statusbarPosition == StatusbarPosition.Top) ||
                binding.inputUrl.isVisible ||
                binding.layoutOverview.isVisible
        val bleedStartPageUnderStatusBar = isStartPage && !hasTopChrome
        val statusBarTop = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top
        val top = if (bleedStartPageUnderStatusBar) 0 else statusBarTop
        val bottom =
            if (config.ui.hideStatusbar) 0
            else maxOf(
                windowInsets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom,
                windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom,
            )
        val rootBg = info.plateaukao.einkbro.view.ThemedBorders.baseArgb(activity)
        root.setBackgroundColor(rootBg)
        val isDarkBg = androidx.core.graphics.ColorUtils.calculateLuminance(rootBg) < 0.5
        WindowCompat.getInsetsController(activity.window, root).apply {
            isAppearanceLightStatusBars = !isDarkBg
            isAppearanceLightNavigationBars = !isDarkBg
        }
        val paddingChanged = root.paddingTop != top || root.paddingBottom != bottom
        if (paddingChanged) {
            root.setPadding(0, top, 0, bottom)
        }
        if (isStartPage && state.isWebViewInitialized) {
            val webView = state.ebWebView
            val cssTopInset =
                if (bleedStartPageUnderStatusBar) (statusBarTop / root.resources.displayMetrics.density).toInt()
                else 0
            if (paddingChanged || webView.lastStartPageCssTopInset != cssTopInset) {
                webView.lastStartPageCssTopInset = cssTopInset
                webView.evaluateJavascript(
                    "document.documentElement.style.setProperty('--top-inset', '${cssTopInset}px')",
                    null,
                )
            }
        }
    }

    fun listenKeyboardShowHide() {
        val binding = state.binding
        binding.root.viewTreeObserver.addOnGlobalLayoutListener {
            val controller = touchControllerInternal
            val keyboardDisplaying = inputBarDelegate.isKeyboardDisplaying()
            if (keyboardDisplaying) controller?.maybeDisableTemporarily()
            else controller?.maybeEnableAgain()
            updateToolbarForKeyboard(keyboardDisplaying)
            // tab switches and navigations all end in a layout pass; cheap check
            updateTopInsetForPage()

            @Suppress("DEPRECATION")
            val isFullscreen = (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                // Sole owner of the root bottom margin on pre-R (see
                // handleWindowInsets). In fullscreen the window ignores
                // adjustResize, so lift the content by the keyboard height,
                // measured from the visible frame; the frame ends above the
                // navigation bar the decor already insets the root by, so that
                // bar must not be counted again. Without fullscreen the window
                // resizes itself and no margin is needed.
                val keypadHeight = if (isFullscreen) {
                    val rect = Rect()
                    binding.root.getWindowVisibleDisplayFrame(rect)
                    val screenHeight = binding.root.rootView.height
                    val navigationBarHeight = binding.root.rootWindowInsets?.let {
                        WindowInsetsCompat.toWindowInsetsCompat(it, binding.root)
                            .getInsets(WindowInsetsCompat.Type.navigationBars())
                            .bottom
                    } ?: 0
                    val height = (screenHeight - rect.bottom - navigationBarHeight).coerceAtLeast(0)
                    if (height > screenHeight * 0.15) height else 0
                } else {
                    0
                }
                val params = binding.root.layoutParams as FrameLayout.LayoutParams
                if (params.bottomMargin != keypadHeight) {
                    params.bottomMargin = keypadHeight
                    binding.root.layoutParams = params
                }
            }
        }
    }

    private var toolbarHiddenForKeyboard = false

    // While the soft keyboard is up for web content, hide the toolbar and tab
    // bar so the page keeps the remaining room. Only when the WebView itself
    // is being typed into: the url input bar and search-on-site panel live in
    // the same toolbar area, and dialogs size their own window.
    private fun updateToolbarForKeyboard(keyboardDisplaying: Boolean) {
        val binding = state.binding
        if (keyboardDisplaying) {
            if (binding.appBar.isVisible &&
                !state.searchOnSite &&
                activity.hasWindowFocus() &&
                activity.currentFocus is EBWebView
            ) {
                toolbarHiddenForKeyboard = true
                binding.setAppBarsVisibility(android.view.View.GONE)
                ViewUnit.updateSideTabBarVisibility(binding)
            }
        } else if (toolbarHiddenForKeyboard) {
            toolbarHiddenForKeyboard = false
            binding.setAppBarsVisibility(VISIBLE)
            ViewUnit.updateSideTabBarVisibility(binding)
        }
    }

    fun scrollChange() {
        val ebWebView = state.ebWebView
        ebWebView.setScrollChangeListener(object : EBWebView.OnScrollChangeListener {
            override fun onScrollChange(scrollY: Int, oldScrollY: Int) {
                ebWebView.updatePageInfo()
                twoPaneControllerProvider()?.scrollChange(scrollY - oldScrollY)
                if (state.isWebApp || !config.ui.shouldHideToolbar) return
                val height = floor(ebWebView.contentHeight * ebWebView.resources.displayMetrics.density.toDouble()).toInt()
                val webViewHeight = ebWebView.height
                val cutoff = height - webViewHeight - (112 * activity.resources.displayMetrics.density).roundToInt()
                if (scrollY in (oldScrollY + 1)..cutoff) {
                    if (state.binding.appBar.isVisible) toggleFullscreen()
                }
            }
        })
    }

    fun createMultiTouchTouchListener(ebWebView: EBWebView): MultitouchListener =
        object : MultitouchListener(activity, ebWebView) {
            private var longPressStartPoint: Point? = null
            override fun onSwipeTop() = gestureHandler.handle(config.touch.multitouchUp)
            override fun onSwipeBottom() = gestureHandler.handle(config.touch.multitouchDown)
            override fun onSwipeRight() = gestureHandler.handle(config.touch.multitouchRight)
            override fun onSwipeLeft() = gestureHandler.handle(config.touch.multitouchLeft)
            override fun onLongPressMove(motionEvent: MotionEvent) {
                super.onLongPressMove(motionEvent)
                if (config.touch.enableDragUrlToAction && contextMenuDelegate.isInLongPressMode && contextMenuDelegate.activeContextMenuDialog != null) {
                    contextMenuDelegate.activeContextMenuDialog?.updateHoveredItem(motionEvent.rawX, motionEvent.rawY)
                    return
                }
                if (longPressStartPoint == null) {
                    longPressStartPoint = Point(motionEvent.x.toInt(), motionEvent.y.toInt())
                    return
                }
                if (abs(motionEvent.x - (longPressStartPoint?.x ?: 0)) > ViewUnit.dpToPixel(15) ||
                    abs(motionEvent.y - (longPressStartPoint?.y ?: 0)) > ViewUnit.dpToPixel(15)
                ) {
                    actionModeDelegate.actionModeViewRef?.visibility = INVISIBLE
                    longPressStartPoint = null
                }
            }
            override fun onMoveDone(motionEvent: MotionEvent) {
                if (contextMenuDelegate.isInLongPressMode && contextMenuDelegate.activeContextMenuDialog != null) {
                    contextMenuDelegate.activeContextMenuDialog?.onFingerLifted()
                    contextMenuDelegate.activeContextMenuDialog = null
                    contextMenuDelegate.isInLongPressMode = false
                    return
                }
            }
        }

    fun dispose() {
        touchControllerInternal?.dispose()
    }
}
