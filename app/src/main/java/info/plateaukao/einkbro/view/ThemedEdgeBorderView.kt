package info.plateaukao.einkbro.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.util.AttributeSet
import android.view.View

/**
 * Toolbar separator line. Upstream draws a 5dp themed edge border here; this
 * fork keeps the original 1px DKGRAY hairline instead. [edgeAtTop] is retained
 * for source compatibility with layout callers.
 */
class ThemedEdgeBorderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var edgeAtTop: Boolean = true

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.DKGRAY)
    }
}
