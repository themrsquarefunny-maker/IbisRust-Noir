package com.ibisrust.noir.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Native Material-inspired widgets kept dependency-free for API 24 devices. */
object Ui {
    // IbisPaint-inspired Classic Dark: neutral charcoal surfaces and a clear blue accent.
    val BACKGROUND: Int = Color.rgb(32, 33, 36)
    val CANVAS_BACKGROUND: Int = Color.rgb(24, 25, 27)
    val SURFACE: Int = Color.rgb(48, 49, 52)
    val SURFACE_ALT: Int = Color.rgb(62, 63, 66)
    val BORDER: Int = Color.rgb(64, 65, 68)
    val TEXT: Int = Color.rgb(241, 241, 241)
    val MUTED: Int = Color.rgb(176, 176, 176)
    val ACCENT: Int = Color.rgb(33, 150, 243)
    val ACCENT_DARK: Int = Color.rgb(25, 118, 210)
    val CYAN: Int = Color.rgb(79, 195, 247)
    val DANGER: Int = Color.rgb(255, 82, 82)

    fun dp(context: Context, value: Number): Int =
        (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(color: Int, radiusDp: Number = 14, context: Context? = null): GradientDrawable {
        val radius = if (context == null) radiusDp.toFloat() else dp(context, radiusDp).toFloat()
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
    }

    /** A rounded shape with an outline, used for selected rows and emphasized cards. */
    fun outlined(
        fill: Int,
        stroke: Int,
        strokeDp: Number = 2,
        radiusDp: Number = 14,
        context: Context? = null
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        val widthPx = if (context == null) {
            strokeDp.toFloat().toInt().coerceAtLeast(1)
        } else {
            dp(context, strokeDp)
        }
        setStroke(widthPx, stroke)
        cornerRadius = if (context == null) radiusDp.toFloat() else dp(context, radiusDp).toFloat()
    }

    fun text(
        context: Context,
        value: String,
        sizeSp: Number = 16,
        color: Int = TEXT,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
        setTextColor(color)
        includeFontPadding = false
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    fun button(
        context: Context,
        label: String,
        primary: Boolean = false,
        danger: Boolean = false,
        compact: Boolean = false,
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        setAllCaps(false)
        setTextColor(if (primary) Color.WHITE else if (danger) DANGER else TEXT)
        setTextSize(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            if (compact) 13f else 14f
        )
        background = rounded(
            when {
                primary -> ACCENT_DARK
                danger -> Color.rgb(69, 35, 35)
                else -> SURFACE_ALT
            },
            if (compact) 12f else 12f,
            context
        )
        minWidth = 0
        minHeight = dp(context, if (compact) 36f else 44f)
        setPadding(dp(context, if (compact) 10f else 14f), 0, dp(context, if (compact) 10f else 14f), 0)
        elevation = 0f
        setOnClickListener { onClick() }
    }

    fun card(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(SURFACE, 16f, context)
        setPadding(dp(context, 16f), dp(context, 16f), dp(context, 16f), dp(context, 16f))
        elevation = 2f
    }

    fun divider(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 1)
        )
        setBackgroundColor(BORDER)
    }

    fun space(context: Context, heightDp: Number = 12): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(context, heightDp)
        )
    }

    fun horizontalSpace(context: Context, widthDp: Number = 8): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, widthDp), 1)
    }

    fun sectionTitle(context: Context, value: String): TextView =
        text(context, value, 20f, TEXT, true)

    fun caption(context: Context, value: String): TextView =
        text(context, value, 13f, MUTED)

    /** A small readout pill used for live slider values. */
    fun badge(context: Context, value: String): TextView = TextView(context).apply {
        text = value
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(TEXT)
        includeFontPadding = false
        gravity = Gravity.CENTER
        background = rounded(SURFACE_ALT, 8f, context)
        minWidth = dp(context, 44f)
        setPadding(dp(context, 8f), dp(context, 4f), dp(context, 8f), dp(context, 4f))
    }
}
