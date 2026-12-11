package app.androidflow.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Small programmatic views for the toast pill, the Copy card and the long-press menu (no Compose in the service). */
object Overlays {
    const val NAVY = 0xFF0B1433.toInt()
    const val TEAL = 0xFF4FC1C6.toInt()
    const val RED = 0xFFE8452C.toInt()

    fun dp(ctx: Context, v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)

    private fun background(ctx: Context, radiusDp: Float) = GradientDrawable().apply {
        setColor(NAVY); cornerRadius = dp(ctx, radiusDp)
    }

    private fun text(ctx: Context, s: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(ctx).apply {
        this.text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun action(ctx: Context, label: String, onClick: () -> Unit) = text(ctx, label, 14f, TEAL, true).apply {
        val p = dp(ctx, 12f).toInt()
        setPadding(p, p / 2, p, p / 2)
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun pill(ctx: Context, message: String, actionLabel: String? = null, onAction: () -> Unit = {}): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = dp(ctx, 14f).toInt()
            setPadding(p, p / 2, if (actionLabel == null) p else p / 2, p / 2)
            background = background(ctx, 24f)
            addView(text(ctx, message, 14f))
            if (actionLabel != null) addView(action(ctx, actionLabel, onAction))
        }

    fun copyCard(ctx: Context, dictated: String, onCopy: () -> Unit, onDismiss: () -> Unit): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(ctx, 16f).toInt()
            setPadding(p, p, p, p / 2)
            background = background(ctx, 20f)
            minimumWidth = dp(ctx, 280f).toInt()
            addView(text(ctx, "Couldn't type it here", 14f, TEAL, true))
            addView(text(ctx, dictated, 15f).apply {
                maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, p / 2, 0, p / 2)
            })
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.END
                addView(action(ctx, "Dismiss", onDismiss))
                addView(action(ctx, "Copy", onCopy))
            })
        }

    fun menu(ctx: Context, items: List<Pair<String, () -> Unit>>): View =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(ctx, 8f).toInt()
            setPadding(p, p, p, p)
            background = background(ctx, 16f)
            items.forEach { (label, run) ->
                addView(text(ctx, label, 15f).apply {
                    val q = dp(ctx, 14f).toInt()
                    setPadding(q, q / 2, q, q / 2)
                    isClickable = true
                    setOnClickListener { run() }
                })
            }
        }
}
