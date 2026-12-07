package info.plateaukao.einkbro.unit

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.core.view.drawToBitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.view.Menu
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView.LAYER_TYPE_HARDWARE
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.view.WindowInsetsCompat
import info.plateaukao.einkbro.view.CenterExpandProgressBar
import info.plateaukao.einkbro.view.MainActivityLayout
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.util.TranslationLanguage
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject


object ViewUnit: KoinComponent {
    private val config: ConfigManager by inject()

    @JvmStatic
    fun bound(context: Context, view: View) {
        val windowWidth = getWindowWidth(context)
        val windowHeight = getWindowHeight(context)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(windowWidth, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(windowHeight, View.MeasureSpec.EXACTLY)
        view.measure(widthSpec, heightSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @JvmStatic
    fun createImage(width: Int, height: Int, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        paint.color = color
        paint.alpha = 50
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        return bitmap
    }

    // View.draw() paints scrollbars too, so a bar left pinned by a page turn
    // would be baked into a saved image (and into what the image translator
    // reads). Re-enabling fading hides it for the duration of the draw.
    private fun <T> View.withoutScrollbars(block: () -> T): T {
        val wasFading = isScrollbarFadingEnabled
        isScrollbarFadingEnabled = true
        try {
            return block()
        } finally {
            isScrollbarFadingEnabled = wasFading
        }
    }

    fun captureDrawingCache(view: View): Bitmap = view.withoutScrollbars {
        view.drawToBitmap()
    }

    @JvmStatic
    fun isLandscape(context: Context): Boolean =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    @JvmStatic
    fun isTablet(context: Context): Boolean =
        (context.resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >=
                Configuration.SCREENLAYOUT_SIZE_LARGE

    @JvmStatic
    fun getDensity(context: Context): Float {
        return context.resources.displayMetrics.density
    }

    @JvmStatic
    private fun getWindowHeight(context: Context): Int {
        return context.resources.displayMetrics.heightPixels
    }

    @JvmStatic
    fun getWindowWidth(context: Context): Int {
        return context.resources.displayMetrics.widthPixels
    }
    @JvmStatic
    fun getWindowWidthInDp(context: Context): Int {
        return context.resources.displayMetrics.widthPixels.toDp(context)
    }

    @JvmStatic
    fun dpToPixel(dp: Int): Float {
        val metrics = android.content.res.Resources.getSystem().displayMetrics
        return dp * (metrics.densityDpi / 160f)
    }


    fun isWideLayout(context: Context): Boolean = isLandscape(context) || isTablet(context)

    fun Int.toDp(context: Context): Int {
        val metrics = context.resources.displayMetrics
        return (this * (160f / metrics.densityDpi)).toInt()
    }

    fun Int.dp(context: Context): Int {
        val metrics = context.resources.displayMetrics
        return (this * (metrics.densityDpi / 160f)).toInt()
    }

    fun isEdgeToEdgeEnabled(resources: Resources): Boolean {
        val resourceId: Int =
            resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
        if (resourceId > 0) {
            return resources.getInteger(resourceId) == 2
        }
        return false
    }

    private var isNavigationBarDisplayed: Boolean? = null
    @Suppress("DEPRECATION")
    fun setCustomFullscreen(
        window: Window,
        fullscreen: Boolean,
        keepHideStatusBar: Boolean,
        hideNavigationBar: Boolean
    ) {
        if (fullscreen) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (isNavigationBarDisplayed == null) isNavigationBarDisplayed =
                    WindowInsetsCompat.toWindowInsetsCompat(window.decorView.rootWindowInsets)
                        .isVisible(WindowInsetsCompat.Type.navigationBars())
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.statusBars())
                    it.hide(WindowInsets.Type.navigationBars())
                    it.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let {
                    if (isNavigationBarDisplayed == true && !hideNavigationBar) it.show(WindowInsets.Type.navigationBars())
                    if (!keepHideStatusBar) it.show(WindowInsets.Type.statusBars())
                }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
        }
    }

    fun hideKeyboard(activity: Activity) {
        val imm =
            activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        activity.runOnUiThread {
            imm.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
    }

    fun showKeyboard(activity: Activity) {
        val imm =
            activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        activity.runOnUiThread {
            val view = activity.currentFocus ?: return@runOnUiThread
            imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun expandViewTouchArea(view: View, size: Int) {
        val parent = view.parent as View // button: the view you want to enlarge hit area

        parent.post {
            val rect = Rect()
            view.getHitRect(rect)
            rect.top -= size
            rect.left -= size
            rect.bottom += size
            rect.right += size
            parent.touchDelegate = TouchDelegate(rect, view)
        }
    }

    fun isMultiWindowEnabled(activity: Activity): Boolean = activity.isInMultiWindowMode

    fun updateLanguageLabel(textView: TextView, translationLanguage: TranslationLanguage) {
        val languageString = translationLanguage.value
        val language = languageString.split("-").last()
        textView.text = language
    }

    // setLayerType rebuilds the view's hardware layer, and this runs on every
    // onPageFinished (which can fire several times per page) — skip it when
    // the inversion state hasn't changed.
    private val invertedViews = java.util.WeakHashMap<View, Boolean>()

    fun invertColor(view: View, shouldInvertColor: Boolean) {
        if (invertedViews[view] == shouldInvertColor) return
        invertedViews[view] = shouldInvertColor
        if (shouldInvertColor) {
            val invertPaint = Paint().apply {
                val colorMatrix = ColorMatrix(
                    floatArrayOf(
                        -1f, 0f, 0f, 0f, 255f,
                        0f, -1f, 0f, 0f, 255f,
                        0f, 0f, -1f, 0f, 255f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                colorFilter = ColorMatrixColorFilter(colorMatrix)
            }
            view.setLayerType(LAYER_TYPE_HARDWARE, invertPaint)
        } else {
            view.setLayerType(LAYER_TYPE_HARDWARE, null)
        }
    }

    fun updateViewPosition(view: View, point: Point) {
        val properPoint = getProperPosition(view, point)
        view.x = properPoint.x + dpToPixel(10)
        view.y = properPoint.y + dpToPixel(10)
    }

    private fun getProperPosition(view: View, point: Point): Point {
        val parentWidth = (view.parent as View).width
        val parentHeight = (view.parent as View).height

        val width = view.width
        val height = view.height
        // Calculate the new position to ensure the view is within bounds
        val padding = dpToPixel(10)
        val x =
            if (point.x + width + padding > parentWidth) parentWidth - width - padding else point.x
        val y =
            if (point.y + height + padding > parentHeight) parentHeight - height - padding else point.y

        return Point(x.toInt(), y.toInt())
    }

    fun isTextEditMode(context: Context, menu: Menu): Boolean {
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            if (item.title == context.getString(android.R.string.paste)) {
                return true
            }
        }
        return false
    }

    fun createCountString(superScript: Int, subScript: Int): String {
        if (subScript == 0 || superScript == 0) return "1"

        if (subScript == superScript) return subScript.toString()

        return "$superScript/$subScript"
    }


    fun updateAppbarPosition(binding: MainActivityLayout) {
        binding.secondAppBarEnabled = config.ui.hasSecondToolbar
        // Before the placements below, so the ConstraintSets they clone pick the
        // margins up rather than writing back the previous ones.
        updateContentMargins(binding)
        when (config.ui.toolbarPosition) {
            info.plateaukao.einkbro.preference.ToolbarPosition.Top -> moveAppbarToTop(binding)
            info.plateaukao.einkbro.preference.ToolbarPosition.Left -> moveAppbarToLeft(binding)
            info.plateaukao.einkbro.preference.ToolbarPosition.Right -> moveAppbarToRight(binding)
            else -> moveAppbarToBottom(binding)
        }
    }


    /**
     * Insets the page from the top and bottom of the content area by the
     * configured margins, leaving a blank gutter that stays put while the page
     * scrolls — a CSS page margin would scroll away with the text.
     *
     * The page-turn marker gets the same insets so it keeps sharing a coordinate
     * space with the web view it draws over.
     */
    fun updateContentMargins(binding: MainActivityLayout) {
        val content = binding.activityMainContent
        val density = content.root.context.resources.displayMetrics.density
        val top = (config.ui.contentMarginTop * density).toInt()
        val bottom = (config.ui.contentMarginBottom * density).toInt()

        for (view in listOf(content.swipeRefreshLayout, content.pageTurnMarker)) {
            val params = view.layoutParams as? ConstraintLayout.LayoutParams ?: continue
            if (params.topMargin == top && params.bottomMargin == bottom) continue
            params.topMargin = top
            params.bottomMargin = bottom
            view.layoutParams = params
        }
    }

    private fun moveAppbarToBottom(binding: MainActivityLayout) {
        setAppbarHorizontalLayoutParams(binding)
        setProgressBarHorizontal(binding)
        binding.contentSeparator.visibility = android.view.View.VISIBLE
        // toolbar below the band: edge line at the band's top, fill below it
        binding.contentSeparator.edgeAtTop = true
        val constraintSet = ConstraintSet().apply {
            clone(binding.root)
            clear(binding.appBar.id, ConstraintSet.TOP)
            clear(binding.appBar.id, ConstraintSet.START)
            clear(binding.appBar.id, ConstraintSet.END)
            connect(
                binding.appBar.id,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM,
                0
            )
            connect(
                binding.inputUrl.id,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM,
                0
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.START,
                ConstraintSet.PARENT_ID,
                ConstraintSet.START
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.END,
                ConstraintSet.PARENT_ID,
                ConstraintSet.END
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.TOP,
                ConstraintSet.PARENT_ID,
                ConstraintSet.TOP
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.BOTTOM,
                binding.appBar.id,
                ConstraintSet.TOP
            )

            clear(binding.contentSeparator.id, ConstraintSet.TOP)
            clear(binding.contentSeparator.id, ConstraintSet.START)
            clear(binding.contentSeparator.id, ConstraintSet.END)
            connect(
                binding.contentSeparator.id,
                ConstraintSet.BOTTOM,
                binding.appBar.id,
                ConstraintSet.TOP
            )

            // Horizontal toolbars keep the strip inside the app bar itself.
            setVisibility(binding.sideTabBar.id, View.GONE)

            applySecondAppbar(binding, primaryAtTop = false)
        }
        constraintSet.applyTo(binding.root)
    }

    private fun moveAppbarToTop(binding: MainActivityLayout) {
        setAppbarHorizontalLayoutParams(binding)
        setProgressBarHorizontal(binding, atTop = true)
        binding.contentSeparator.visibility = android.view.View.VISIBLE
        // toolbar above the band: edge line at the band's bottom, fill above it
        binding.contentSeparator.edgeAtTop = false
        val constraintSet = ConstraintSet().apply {
            clone(binding.root)
            clear(binding.appBar.id, ConstraintSet.BOTTOM)
            clear(binding.appBar.id, ConstraintSet.START)
            clear(binding.appBar.id, ConstraintSet.END)
            connect(
                binding.appBar.id,
                ConstraintSet.TOP,
                ConstraintSet.PARENT_ID,
                ConstraintSet.TOP,
                0
            )

            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.START,
                ConstraintSet.PARENT_ID,
                ConstraintSet.START
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.END,
                ConstraintSet.PARENT_ID,
                ConstraintSet.END
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.TOP,
                binding.appBar.id,
                ConstraintSet.BOTTOM
            )
            connect(
                binding.twoPanelLayout.id,
                ConstraintSet.BOTTOM,
                ConstraintSet.PARENT_ID,
                ConstraintSet.BOTTOM
            )

            clear(binding.contentSeparator.id, ConstraintSet.BOTTOM)
            clear(binding.contentSeparator.id, ConstraintSet.START)
            clear(binding.contentSeparator.id, ConstraintSet.END)
            connect(
                binding.contentSeparator.id,
                ConstraintSet.TOP,
                binding.appBar.id,
                ConstraintSet.BOTTOM
            )

            // Horizontal toolbars keep the strip inside the app bar itself.
            setVisibility(binding.sideTabBar.id, View.GONE)

            applySecondAppbar(binding, primaryAtTop = true)
        }
        constraintSet.applyTo(binding.root)
    }

    /**
     * Pins the optional second toolbar to the edge the primary bar left free and
     * hangs the content off it. Only the horizontal placements call this: a
     * vertical toolbar already owns a screen edge, and a second column would eat
     * the page. Visibility mirrors the primary bar so fullscreen, the url input
     * and the search panel keep hiding both together.
     */
    private fun ConstraintSet.applySecondAppbar(
        binding: MainActivityLayout,
        primaryAtTop: Boolean,
    ) {
        if (!config.ui.hasSecondToolbar || !binding.secondAppBarSupported) {
            setVisibility(binding.appBar2.id, View.GONE)
            setVisibility(binding.contentSeparator2.id, View.GONE)
            return
        }
        val secondVisibility =
            if (binding.secondAppBarHiddenForSearch) View.GONE else binding.appBar.visibility
        setVisibility(binding.appBar2.id, secondVisibility)
        setVisibility(binding.contentSeparator2.id, secondVisibility)
        // Mirror the primary bar's edge direction: appBar2 sits at the bottom when
        // primaryAtTop (edge line at the band's top) and at the top otherwise.
        binding.contentSeparator2.edgeAtTop = primaryAtTop

        clear(binding.appBar2.id, ConstraintSet.TOP)
        clear(binding.appBar2.id, ConstraintSet.BOTTOM)
        connect(binding.appBar2.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
        connect(binding.appBar2.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)

        clear(binding.contentSeparator2.id, ConstraintSet.TOP)
        clear(binding.contentSeparator2.id, ConstraintSet.BOTTOM)
        connect(binding.contentSeparator2.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
        connect(binding.contentSeparator2.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)

        if (primaryAtTop) {
            connect(binding.appBar2.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
            connect(binding.twoPanelLayout.id, ConstraintSet.BOTTOM, binding.appBar2.id, ConstraintSet.TOP)
            connect(binding.contentSeparator2.id, ConstraintSet.BOTTOM, binding.appBar2.id, ConstraintSet.TOP)
        } else {
            connect(binding.appBar2.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            connect(binding.twoPanelLayout.id, ConstraintSet.TOP, binding.appBar2.id, ConstraintSet.BOTTOM)
            connect(binding.contentSeparator2.id, ConstraintSet.TOP, binding.appBar2.id, ConstraintSet.BOTTOM)
        }
    }

    private fun moveAppbarToLeft(binding: MainActivityLayout) {
        setAppbarVerticalLayoutParams(binding)
        binding.contentSeparator.visibility = android.view.View.GONE
        val showTabBar = shouldShowSideTabBar(binding)
        val constraintSet = ConstraintSet().apply {
            clone(binding.root)
            clear(binding.appBar.id, ConstraintSet.TOP)
            clear(binding.appBar.id, ConstraintSet.BOTTOM)
            clear(binding.appBar.id, ConstraintSet.END)
            connect(binding.appBar.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(binding.appBar.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            connect(binding.appBar.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)

            // The strip clears the toolbar column and spans the rest of the width.
            clear(binding.sideTabBar.id, ConstraintSet.START)
            clear(binding.sideTabBar.id, ConstraintSet.END)
            connect(binding.sideTabBar.id, ConstraintSet.START, binding.appBar.id, ConstraintSet.END)
            connect(binding.sideTabBar.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            anchorSideTabBar(binding, showTabBar)

            connect(binding.twoPanelLayout.id, ConstraintSet.START, binding.appBar.id, ConstraintSet.END)
            connect(binding.twoPanelLayout.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            connectContentEdges(binding, showTabBar)
            setVisibility(binding.appBar2.id, View.GONE)
            setVisibility(binding.contentSeparator2.id, View.GONE)
        }
        constraintSet.applyTo(binding.root)
        setProgressBarVertical(binding, isLeft = true)
    }

    private fun moveAppbarToRight(binding: MainActivityLayout) {
        setAppbarVerticalLayoutParams(binding)
        binding.contentSeparator.visibility = android.view.View.GONE
        val showTabBar = shouldShowSideTabBar(binding)
        val constraintSet = ConstraintSet().apply {
            clone(binding.root)
            clear(binding.appBar.id, ConstraintSet.TOP)
            clear(binding.appBar.id, ConstraintSet.BOTTOM)
            clear(binding.appBar.id, ConstraintSet.START)
            connect(binding.appBar.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
            connect(binding.appBar.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
            connect(binding.appBar.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)

            clear(binding.sideTabBar.id, ConstraintSet.START)
            clear(binding.sideTabBar.id, ConstraintSet.END)
            connect(binding.sideTabBar.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(binding.sideTabBar.id, ConstraintSet.END, binding.appBar.id, ConstraintSet.START)
            anchorSideTabBar(binding, showTabBar)

            connect(binding.twoPanelLayout.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
            connect(binding.twoPanelLayout.id, ConstraintSet.END, binding.appBar.id, ConstraintSet.START)
            connectContentEdges(binding, showTabBar)
            setVisibility(binding.appBar2.id, View.GONE)
            setVisibility(binding.contentSeparator2.id, View.GONE)
        }
        constraintSet.applyTo(binding.root)
        setProgressBarVertical(binding, isLeft = false)
    }

    /**
     * A horizontal toolbar carries its tab strip inside the app bar, so hiding the bar
     * hides the strip with it. The vertical toolbar's strip is a separate view, and has
     * to be hidden explicitly whenever the bar gives up its space — fullscreen, or the
     * soft keyboard taking over. GONE means exactly that; the url input overlay only
     * makes the bar INVISIBLE, and the strip stays with it.
     */
    private fun shouldShowSideTabBar(binding: MainActivityLayout): Boolean =
        config.tab.shouldShowTabBar && binding.appBar.visibility != View.GONE

    /** Re-sync the side strip with the app bar after the bar is hidden or shown. */
    fun updateSideTabBarVisibility(binding: MainActivityLayout) {
        if (!config.ui.isVerticalToolbar) return

        val showTabBar = shouldShowSideTabBar(binding)
        ConstraintSet().apply {
            clone(binding.root)
            anchorSideTabBar(binding, showTabBar)
            connectContentEdges(binding, showTabBar)
        }.applyTo(binding.root)
    }

    /** Pin the side strip to whichever edge the user picked, and show or hide it. */
    private fun ConstraintSet.anchorSideTabBar(binding: MainActivityLayout, showTabBar: Boolean) {
        clear(binding.sideTabBar.id, ConstraintSet.TOP)
        clear(binding.sideTabBar.id, ConstraintSet.BOTTOM)
        if (config.tab.sideTabBarOnTop) {
            connect(binding.sideTabBar.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
        } else {
            connect(binding.sideTabBar.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
        }
        setVisibility(binding.sideTabBar.id, if (showTabBar) View.VISIBLE else View.GONE)
    }

    /** Content fills the space the side strip leaves, on whichever edge it occupies. */
    private fun ConstraintSet.connectContentEdges(binding: MainActivityLayout, showTabBar: Boolean) {
        val onTop = config.tab.sideTabBarOnTop
        if (showTabBar && onTop) {
            connect(binding.twoPanelLayout.id, ConstraintSet.TOP, binding.sideTabBar.id, ConstraintSet.BOTTOM)
        } else {
            connect(binding.twoPanelLayout.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
        }
        if (showTabBar && !onTop) {
            connect(binding.twoPanelLayout.id, ConstraintSet.BOTTOM, binding.sideTabBar.id, ConstraintSet.TOP)
        } else {
            connect(binding.twoPanelLayout.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
        }
    }

    private fun setProgressBarVertical(binding: MainActivityLayout, isLeft: Boolean) {
        val horizontalBar = binding.activityMainContent.mainProgressBar
        val verticalBar = binding.activityMainContent.mainProgressBarVertical
        val root = binding.activityMainContent.root
        val density = root.context.resources.displayMetrics.density
        val barThickness = (2 * density).toInt()

        // Hide the horizontal bar — the vertical center-expand bar takes over.
        horizontalBar.visibility = View.GONE

        val cs = ConstraintSet()
        cs.clone(root)
        cs.clear(verticalBar.id)
        cs.constrainWidth(verticalBar.id, barThickness)
        cs.constrainHeight(verticalBar.id, 0) // MATCH_CONSTRAINT
        cs.connect(verticalBar.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP)
        cs.connect(verticalBar.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM)
        if (isLeft) {
            cs.connect(verticalBar.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
        } else {
            cs.connect(verticalBar.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
        }
        cs.setVisibility(horizontalBar.id, View.GONE)
        // ConstraintSet.clear() resets visibility to the default VISIBLE; restore the current value.
        cs.setVisibility(verticalBar.id, verticalBar.visibility)
        cs.applyTo(root)
    }

    private fun setProgressBarHorizontal(binding: MainActivityLayout, atTop: Boolean = false) {
        val horizontalBar = binding.activityMainContent.mainProgressBar
        val verticalBar = binding.activityMainContent.mainProgressBarVertical
        val root = binding.activityMainContent.root
        val density = root.context.resources.displayMetrics.density
        val barThickness = (4 * density).toInt()

        // Hide the vertical bar — the horizontal ProgressBar takes over.
        verticalBar.visibility = View.GONE

        val cs = ConstraintSet()
        cs.clone(root)
        cs.clear(horizontalBar.id)
        cs.constrainWidth(horizontalBar.id, 0) // MATCH_CONSTRAINT
        cs.constrainHeight(horizontalBar.id, barThickness)
        cs.connect(horizontalBar.id, ConstraintSet.START, ConstraintSet.PARENT_ID, ConstraintSet.START)
        cs.connect(horizontalBar.id, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
        // Inset by the themed contentSeparator's 5dp band so the load line
        // sits just past the border instead of drawing on top of it.
        val borderBand = (5 * density).toInt()
        if (atTop) {
            cs.connect(horizontalBar.id, ConstraintSet.TOP, ConstraintSet.PARENT_ID, ConstraintSet.TOP, borderBand)
        } else {
            cs.connect(horizontalBar.id, ConstraintSet.BOTTOM, ConstraintSet.PARENT_ID, ConstraintSet.BOTTOM, borderBand)
        }
        cs.setVisibility(verticalBar.id, View.GONE)
        // ConstraintSet.clear() resets visibility to the default VISIBLE; restore the current value.
        cs.setVisibility(horizontalBar.id, horizontalBar.visibility)
        cs.applyTo(root)
    }

    private fun setAppbarHorizontalLayoutParams(binding: MainActivityLayout) {
        binding.appBar.layoutParams = (binding.appBar.layoutParams as ConstraintLayout.LayoutParams).apply {
            width = ConstraintLayout.LayoutParams.MATCH_PARENT
            height = ConstraintLayout.LayoutParams.WRAP_CONTENT
        }
        // Restore children to MATCH_PARENT width for horizontal toolbar
        binding.composeIconBar.layoutParams = (binding.composeIconBar.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            height = android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        }
        binding.mainSearchPanel.layoutParams = (binding.mainSearchPanel.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            height = android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        }
    }

    private fun setAppbarVerticalLayoutParams(binding: MainActivityLayout) {
        val toolbarWidthPx = (50 * binding.root.context.resources.displayMetrics.density).toInt()
        binding.appBar.layoutParams = (binding.appBar.layoutParams as ConstraintLayout.LayoutParams).apply {
            width = toolbarWidthPx
            height = ConstraintSet.MATCH_CONSTRAINT
        }
        // Children fill the fixed-width appBar
        binding.composeIconBar.layoutParams = (binding.composeIconBar.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            height = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
        }
        binding.mainSearchPanel.layoutParams = (binding.mainSearchPanel.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
            width = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            height = android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        }
    }
}

fun MotionEvent.toRawPoint(): Point = Point(rawX.toInt(), rawY.toInt())
