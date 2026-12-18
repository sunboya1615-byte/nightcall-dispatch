package com.nightcall.dispatch

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** 다크 + 라임 포인트 디자인용 작은 UI 도구 모음 (XML 없이 코드로 화면 구성) */
object C {
    val BG = Color.parseColor("#0B0B0B")
    val CARD = Color.parseColor("#161616")
    val CARD2 = Color.parseColor("#1E1E1E")
    val STROKE = Color.parseColor("#2A2A2A")
    val LIME = Color.parseColor("#C6F24E")
    val LIME_DIM = Color.parseColor("#2A3318")
    val TEXT = Color.WHITE
    val SUB = Color.parseColor("#9A9A9A")
    val MUTED = Color.parseColor("#5E5E5E")
    val RED = Color.parseColor("#FF6B6B")
    val RED_DIM = Color.parseColor("#3A1C1C")
    val ORANGE = Color.parseColor("#FFB547")
}

class Ui(private val ctx: Context) {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()
    fun dpf(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)

    fun round(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dpf(radiusDp.toFloat())
        if (stroke != null) setStroke(dp(1), stroke)
    }

    fun ripple(color: Int, radiusDp: Int, stroke: Int? = null) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), round(color, radiusDp, stroke), null)

    fun col(padH: Int = 0, padV: Int = 0) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
    }

    fun row() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    fun lp(w: Int = MATCH_PARENT, h: Int = WRAP_CONTENT, weight: Float = 0f, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(start), dp(top), dp(end), dp(bottom)) }

    fun text(s: CharSequence, size: Float = 14f, color: Int = C.TEXT, bold: Boolean = false) = TextView(ctx).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    /** 둥근 카드. 제목/설명이 있으면 머리에 붙임 */
    fun card(parent: ViewGroup, title: String? = null, desc: String? = null, bg: Int = C.CARD): LinearLayout {
        val c = col(18, 16)
        c.background = round(bg, 20, C.STROKE)
        if (title != null) c.addView(text(title, 16f, C.TEXT, bold = true))
        if (desc != null) c.addView(text(desc, 12.5f, C.SUB), lp(top = 4))
        parent.addView(c, lp(top = 12))
        return c
    }

    fun sectionLabel(parent: ViewGroup, s: String) =
        parent.addView(text(s, 12f, C.MUTED, bold = true).apply { letterSpacing = 0.08f }, lp(top = 22, start = 4))

    /** 라임색 꽉 찬 버튼 */
    fun primary(s: String, onClick: () -> Unit) = text(s, 15f, Color.BLACK, bold = true).apply {
        gravity = Gravity.CENTER; setPadding(dp(16), dp(14), dp(16), dp(14))
        background = ripple(C.LIME, 14); isClickable = true; setOnClickListener { onClick() }
    }

    /** 어두운 테두리 버튼 */
    fun secondary(s: String, color: Int = C.TEXT, onClick: () -> Unit) = text(s, 14f, color, bold = true).apply {
        gravity = Gravity.CENTER; setPadding(dp(14), dp(12), dp(14), dp(12))
        background = ripple(C.CARD2, 14, C.STROKE); isClickable = true; setOnClickListener { onClick() }
    }

    /** 작은 둥근 상태 표시 */
    fun pill(s: String, fg: Int, bg: Int) = text(s, 12f, fg, bold = true).apply {
        setPadding(dp(10), dp(4), dp(10), dp(4)); background = round(bg, 50)
    }

    /** 선택형 칩 묶음. 선택된 인덱스 반환 콜백 */
    fun chips(parent: ViewGroup, labels: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val r = row()
        val views = labels.mapIndexed { i, l ->
            text(l, 13f, C.TEXT, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(dp(6), dp(10), dp(6), dp(10)); isClickable = true
            }
        }
        fun paint(sel: Int) = views.forEachIndexed { i, v ->
            v.background = ripple(if (i == sel) C.LIME else C.CARD2, 12, if (i == sel) null else C.STROKE)
            v.setTextColor(if (i == sel) Color.BLACK else C.TEXT)
        }
        views.forEachIndexed { i, v ->
            v.setOnClickListener { paint(i); onPick(i) }
            r.addView(v, lp(0, WRAP_CONTENT, 1f, end = if (i < views.size - 1) 6 else 0))
        }
        paint(selected)
        parent.addView(r, lp(top = 12))
        return r
    }

    /** 제목+설명+스위치 한 줄 */
    fun toggle(parent: ViewGroup, title: String, desc: String?, on: Boolean, divider: Boolean = true, f: (Boolean) -> Unit): Switch {
        val r = row().apply { setPadding(0, dp(12), 0, dp(12)) }
        val t = col()
        t.addView(text(title, 15f, C.TEXT))
        if (desc != null) t.addView(text(desc, 12f, C.SUB), lp(top = 2))
        r.addView(t, lp(0, WRAP_CONTENT, 1f, end = 12))
        val sw = Switch(ctx).apply {
            isChecked = on
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.LIME, Color.parseColor("#BDBDBD")))
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(C.LIME_DIM, Color.parseColor("#3A3A3A")))
            setOnCheckedChangeListener { _, c -> f(c) }
        }
        r.addView(sw)
        r.setOnClickListener { sw.toggle() }
        if (divider && parent.childCount > 0 && parent.getChildAt(parent.childCount - 1) !is TextView) parent.addView(divider())
        parent.addView(r)
        return sw
    }

    /**
     * 안드로이드 15(엣지 투 엣지 강제)에서 화면이 상태바/하단 버튼 밑으로 들어가는 것 방지:
     * 상태바·네비게이션바·키보드 높이만큼 안쪽 여백 추가 (원래 여백은 유지)
     */
    fun fitSystemBars(root: View) {
        val l = root.paddingLeft; val t = root.paddingTop; val r = root.paddingRight; val b = root.paddingBottom
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int; val bottom: Int; val left: Int; val right: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
                top = bars.top; left = bars.left; right = bars.right; bottom = maxOf(bars.bottom, ime.bottom)
            } else {
                @Suppress("DEPRECATION")
                run { top = insets.systemWindowInsetTop; left = insets.systemWindowInsetLeft; right = insets.systemWindowInsetRight; bottom = insets.systemWindowInsetBottom }
            }
            v.setPadding(l + left, t + top, r + right, b + bottom)
            insets
        }
        root.requestApplyInsets()
    }

    fun divider() = View(ctx).apply { setBackgroundColor(C.STROKE) }.also { it.layoutParams = lp(MATCH_PARENT, 1) }

    /** 라벨 + 입력칸 */
    fun field(parent: ViewGroup, label: String, value: String, kind: String = "text", hint: String = ""): EditText {
        parent.addView(text(label, 12f, C.SUB), lp(top = 14))
        val e = EditText(ctx).apply {
            setText(value); this.hint = hint; setTextColor(C.TEXT); setHintTextColor(C.MUTED); textSize = 15f
            background = round(C.CARD2, 12, C.STROKE); setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = when (kind) {
                "decimal" -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                "number" -> InputType.TYPE_CLASS_NUMBER
                "url" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                else -> InputType.TYPE_CLASS_TEXT
            }
            isSingleLine = true
        }
        parent.addView(e, lp(top = 6))
        return e
    }
}
