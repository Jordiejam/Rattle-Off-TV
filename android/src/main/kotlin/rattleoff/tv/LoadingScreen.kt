package rattleoff.tv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar

/** Covers the page until the game is ready, in the theme that was on last time. */
class LoadingScreen(context: Context) : LinearLayout(context) {
    private val looks = context.getSharedPreferences("loading", Context.MODE_PRIVATE)
    val ground = looks.getInt("ground", context.getColor(R.color.ground))

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(ground)
        val icon = ImageView(context).apply {
            setImageResource(ICONS[looks.getString("theme", null)] ?: R.drawable.icon_standard)
            contentDescription = context.getString(R.string.app_name)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, view.width * 0.19f)
            }
        }
        val spinner = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(looks.getInt("colour", context.getColor(R.color.loading)))
        }
        addView(icon, LayoutParams(dp(150), dp(150)))
        addView(spinner, LayoutParams(dp(44), dp(44)).apply { topMargin = dp(32) })
    }

    /** Colours are as CSS writes them, such as #11241f. */
    fun remember(theme: String, ground: String, colour: String) {
        val colours = runCatching { Color.parseColor(ground) to Color.parseColor(colour) }.getOrNull() ?: return
        looks.edit().putString("theme", theme).putInt("ground", colours.first).putInt("colour", colours.second).apply()
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private companion object {
        val ICONS = mapOf(
            "standard" to R.drawable.icon_standard,
            "full-volume" to R.drawable.icon_full_volume,
            "split-flap" to R.drawable.icon_split_flap,
            "marbles" to R.drawable.icon_marbles,
        )
    }
}
