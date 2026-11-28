package com.focuslock.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

val BG: Int = Color.parseColor("#F6F7FB")
val INK: Int = Color.parseColor("#14161F")
val MUTED: Int = Color.parseColor("#6B7080")
val ACCENT: Int = Color.parseColor("#4F46E5")
val LINE: Int = Color.parseColor("#E4E6EF")
val RED: Int = Color.parseColor("#DC2626")
val AMBER: Int = Color.parseColor("#B45309")
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class AppItem(val pkg: String, val label: String, val icon: Drawable)

fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight)

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.toast(m: String) {
    Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}

fun Context.label(t: String, size: Float = 16f, color: Int = INK, bold: Boolean = false): TextView {
    val v = TextView(this)
    v.text = t
    v.textSize = size
    v.setTextColor(color)
    if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
    return v
}

fun Context.button(t: String, primary: Boolean = false, onClick: () -> Unit): Button {
    val b = Button(this)
    b.text = t
    b.setAllCaps(false)
    b.textSize = 15f
    b.minimumHeight = 0
    b.minimumWidth = 0
    b.setTextColor(if (primary) Color.WHITE else INK)
    val g = GradientDrawable()
    g.cornerRadius = dp(12).toFloat()
    g.setColor(if (primary) ACCENT else Color.WHITE)
    g.setStroke(dp(1), if (primary) ACCENT else LINE)
    b.background = g
    b.setPadding(dp(14), dp(10), dp(14), dp(10))
    b.setOnClickListener { onClick() }
    return b
}

fun Context.pinField(hint: String, numeric: Boolean = true): EditText {
    val e = EditText(this)
    e.hint = hint
    e.gravity = Gravity.CENTER
    e.textSize = 22f
    if (numeric) {
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        e.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(8))
    } else {
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    e.imeOptions = EditorInfo.IME_ACTION_DONE
    return e
}

fun Context.loadApps(): List<AppItem> {
    val pm = packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .filter { it.activityInfo.packageName != packageName }
        .distinctBy { it.activityInfo.packageName }
        .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
        .sortedBy { it.label.lowercase() }
}
