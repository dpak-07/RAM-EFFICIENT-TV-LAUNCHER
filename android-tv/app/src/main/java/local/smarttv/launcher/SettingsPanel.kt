package local.smarttv.launcher

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal data class SettingsPage(
    val title: String,
    val detail: () -> String,
    val actions: List<Pair<String, () -> Unit>>
)

internal class SettingsPanel(
    context: Context,
    private val pages: List<SettingsPage>,
    selected: Int,
    private val motion: Boolean,
    private val onSelected: (Int) -> Unit
) : LinearLayout(context) {
    private val menu = LinearLayout(context).apply { orientation = VERTICAL; clipChildren = false }
    private val details = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(25), dp(18), dp(25), dp(18))
        setBackgroundResource(R.drawable.cinema_hero)
    }
    private var active = -1
    val firstControl: View get() = menu.getChildAt(active.coerceAtLeast(0))

    init {
        orientation = HORIZONTAL
        clipChildren = false
        addView(ScrollView(context).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            addView(menu)
        }, LayoutParams(dp(210), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(18) })
        addView(ScrollView(context).apply { isFocusable = false; addView(details) },
            LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        pages.forEachIndexed { index, page ->
            menu.addView(control(page.title, R.drawable.nav_focus).apply {
                id = View.generateViewId()
                setOnClickListener { select(index); details.getChildAt(2)?.requestFocus() }
                setOnFocusChangeListener { _, focused -> if (focused) select(index) }
            }, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
        }
        select(selected.coerceIn(pages.indices))
    }

    fun refresh() {
        val index = active
        if (index < 0) return
        (details.getChildAt(1) as? TextView)?.text = pages[index].detail()
    }

    private fun select(index: Int) {
        if (active == index) return
        if (active >= 0) menu.getChildAt(active).apply {
            isSelected = false
            (this as Button).setTextColor(context.getColor(R.color.lavender))
        }
        active = index
        val current = menu.getChildAt(index) as Button
        current.isSelected = true
        current.setTextColor(context.getColor(R.color.cyan))
        onSelected(index)
        val page = pages[index]
        details.removeAllViews()
        details.addView(text(page.title, 24f, R.color.text_primary).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        details.addView(text(page.detail(), 15f, R.color.lavender).apply {
            setPadding(0, dp(9), 0, dp(18))
            setLineSpacing(dp(3).toFloat(), 1f)
        })
        page.actions.forEachIndexed { position, (label, action) ->
            val button = control(label, R.drawable.app_glass).apply {
                id = View.generateViewId()
                setOnClickListener { action() }
                nextFocusLeftId = current.id
                if (position > 0) nextFocusUpId = details.getChildAt(position + 1).id
                bindGlassFocus(this, motion, 1.02f)
            }
            if (position == 0) current.nextFocusRightId = button.id
            details.addView(button, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply { bottomMargin = dp(7) })
        }
    }

    private fun control(label: String, background: Int) = Button(context).apply {
        text = label
        isAllCaps = false
        isFocusableInTouchMode = true
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        textSize = 14f
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        setPadding(dp(12), 0, dp(8), 0)
        setTextColor(context.getColor(R.color.lavender))
        setBackgroundResource(background)
    }

    private fun text(label: String, size: Float, color: Int) = TextView(context).apply {
        text = label
        textSize = size
        setTextColor(context.getColor(color))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}
