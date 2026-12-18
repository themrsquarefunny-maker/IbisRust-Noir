package com.ibisrust.noir.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Native Material-inspired widgets kept dependency-free for API 24 devices. */
object Ui {
    val BACKGROUND: Int = Color.rgb(16, 19, 29)
    val CANVAS_BACKGROUND: Int = Color.rgb(9, 11, 18)
    val SURFACE: Int = Color.rgb(25, 29, 43)
    val SURFACE_ALT: Int = Color.rgb(35, 40, 58)
    val TEXT: Int = Color.rgb(242, 244, 251)
    val MUTED: Int = Color.rgb(157, 166, 190)
    val ACCENT: Int = Color.rgb(156, 140, 255)
    val ACCENT_DARK: Int = Color.rgb(75, 63, 137)
    val CYAN: Int = Color.rgb(101, 214, 196)
    val DANGER: Int = Color.rgb(255, 112, 132)

    fun dp(context: Context, value: Number): Int =
        (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(color: Int, radiusDp: Number = 14, context: Context? = null): GradientDrawable {
        val radius = if (context == null) radiusDp.toFloat() else dp(context, radiusDp).toFloat()
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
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
        onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        setAllCaps(false)
        setTextColor(if (primary) Color.WHITE else if (danger) DANGER else TEXT)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        background = rounded(
            when {
                primary -> ACCENT_DARK
                danger -> Color.rgb(60, 30, 45)
                else -> SURFACE_ALT
            }, 12f, context
        )
        minWidth = 0
        minHeight = dp(context, 44f)
        setPadding(dp(context, 14f), 0, dp(context, 14f), 0)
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
        setBackgroundColor(Color.rgb(52, 58, 78))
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
}
