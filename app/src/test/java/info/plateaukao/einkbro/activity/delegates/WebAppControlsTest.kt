package info.plateaukao.einkbro.activity.delegates

import android.view.View
import android.widget.FrameLayout
import info.plateaukao.einkbro.activity.BrowserState
import info.plateaukao.einkbro.preference.ConfigManager
import info.plateaukao.einkbro.unit.ViewUnit
import info.plateaukao.einkbro.view.MainActivityLayout
import info.plateaukao.einkbro.view.ThemedEdgeBorderView
import info.plateaukao.einkbro.view.viewControllers.FabImageViewController
import io.mockk.Called
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.Runs
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class WebAppControlsTest {
    @Test
    fun `standalone controls toggle without changing browser preferences or system bars`() {
        val state = mockk<BrowserState>(relaxed = true)
        val config = mockk<ConfigManager>()
        val bar = mockk<FrameLayout>(relaxed = true)
        val fab = mockk<FabImageViewController>(relaxed = true)
        var visibility = View.VISIBLE
        every { state.isWebApp } returns true
        every { state.searchOnSite } returns false
        every { state.binding.appBar } returns bar
        every { state.binding.setAppBarsVisibility(any()) } answers { visibility = firstArg() }
        every { state.fabImageViewController } returns fab
        every { bar.visibility } answers { visibility }
        every { bar.visibility = any() } answers { visibility = firstArg() }
        val delegate = FullscreenDelegate(mockk(), config, state, mockk())
        mockkObject(ViewUnit)
        every { ViewUnit.updateSideTabBarVisibility(any()) } just Runs
        every { ViewUnit.hideKeyboard(any()) } just Runs
        try {
            delegate.toggleFullscreen()
            assertEquals(View.GONE, visibility)
            verify { state.binding.setAppBarsVisibility(View.GONE) }
            verify { fab.show() }
            verify { state.statusbarViewController.hide() }
            verify { state.binding.inputUrl.visibility = View.INVISIBLE }
            verify { config wasNot Called }

            every { config.ui.hideStatusbar } returns true
            every { config.ui.isVerticalToolbar } returns false
            delegate.toggleFullscreen()
            assertEquals(View.VISIBLE, visibility)
            verify { state.binding.setAppBarsVisibility(View.VISIBLE) }
            verify(exactly = 2) { fab.show() }
            verify(exactly = 0) { fab.hide() }
        } finally {
            unmockkObject(ViewUnit)
        }
    }

    @Test
    fun `setAppBarsVisibility keeps both toolbars and themed borders in sync`() {
        val appBar = mockk<FrameLayout>(relaxed = true)
        val appBar2 = mockk<FrameLayout>(relaxed = true)
        val separator = mockk<ThemedEdgeBorderView>(relaxed = true)
        val separator2 = mockk<ThemedEdgeBorderView>(relaxed = true)
        val layout = MainActivityLayout(
            root = mockk(relaxed = true),
            appBar = appBar,
            appBar2 = appBar2,
            composeIconBar = mockk(relaxed = true),
            composeIconBar2 = mockk(relaxed = true),
            mainSearchPanel = mockk(relaxed = true),
            twoPanelLayout = mockk(relaxed = true),
            activityMainContent = mockk(relaxed = true),
            inputUrl = mockk(relaxed = true),
            contentSeparator = separator,
            contentSeparator2 = separator2,
            layoutOverview = mockk(relaxed = true),
            statusBar = mockk(relaxed = true),
            sideTabBar = mockk(relaxed = true),
        )

        layout.secondAppBarEnabled = true
        layout.setAppBarsVisibility(View.GONE)
        verify { appBar.visibility = View.GONE }
        verify { separator.visibility = View.GONE }
        verify { appBar2.visibility = View.GONE }
        verify { separator2.visibility = View.GONE }

        layout.setAppBarsVisibility(View.VISIBLE)
        verify { appBar.visibility = View.VISIBLE }
        verify { separator.visibility = View.VISIBLE }
        verify { appBar2.visibility = View.VISIBLE }
        verify { separator2.visibility = View.VISIBLE }

        layout.secondAppBarHiddenForSearch = true
        layout.setAppBarsVisibility(View.VISIBLE)
        verify(exactly = 2) { appBar2.visibility = View.GONE }
        verify(exactly = 2) { separator2.visibility = View.GONE }

        layout.secondAppBarHiddenForSearch = false
        layout.secondAppBarSupported = false
        layout.setAppBarsVisibility(View.VISIBLE)
        verify(exactly = 3) { appBar2.visibility = View.GONE }
        verify(exactly = 3) { separator2.visibility = View.GONE }
    }
}
