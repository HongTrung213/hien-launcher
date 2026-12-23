package com.hien.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView

private fun Activity.show(title: String, body: View?, p: Palette, build: AlertDialog.Builder.() -> Unit): AlertDialog? = safe("hộp thoại") {
    val theme = if (p.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    val d = AlertDialog.Builder(this, theme).apply {
        setCustomTitle(label(title, 19, p.text, Font.bold(this@show), 3).apply { setPadding(dp(24), dp(24), dp(24), dp(8)) })
        if (body != null) setView(body)
        build()
    }.create()
    d.window?.setBackgroundDrawable(android.graphics.drawable.InsetDrawable(round(p.card, dp(26).toFloat()), dp(20)))
    d.show()
    for (b in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) d.getButton(b)?.apply {
        setTextColor(p.accent)
        isAllCaps = false
        typeface = Font.medium(context)
    }
    d
}

/** Hỏi một đoạn chữ; bỏ trống thì không lưu. */
fun Activity.ask(title: String, value: String, hint: String, multi: Boolean, delete: (() -> Unit)?, save: (String) -> Unit) {
    val p = Palette(this)
    val e = EditText(this).apply {
        setText(value)
        setSelection(text.length)
        this.hint = hint
        setTextColor(p.text)
        setHintTextColor(p.dim)
        textSize = 16f
        typeface = Font.regular(context)
        background = round(p.field, dp(14).toFloat())
        setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or (if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        if (multi) {
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP
        }
    }
    val box = FrameLayout(this).apply {
        setPadding(dp(24), dp(8), dp(24), dp(4))
        addView(e)
    }
    val d = show(title, box, p) {
        setPositiveButton("Lưu") { _, _ -> e.text.toString().trim().let { if (it.isNotEmpty()) save(it) } }
        setNegativeButton("Hủy", null)
        if (delete != null) setNeutralButton("Xóa") { _, _ -> delete() }
    }
    d?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    e.requestFocus()
}

fun Activity.confirm(title: String, message: String, yes: String, no: String? = "Hủy", run: () -> Unit) {
    val p = Palette(this)
    val body = label(message, 15, p.dim, lines = 40).apply { setPadding(dp(24), dp(4), dp(24), dp(8)); setLineSpacing(dp(3).toFloat(), 1f) }
    show(title, ScrollView(this).apply { addView(body) }, p) {
        setPositiveButton(yes) { _, _ -> run() }
        if (no != null) setNegativeButton(no, null)
    }
}

fun Activity.choose(title: String, options: List<String>, current: Int, pick: (Int) -> Unit) {
    val p = Palette(this)
    var d: AlertDialog? = null
    val col = column { setPadding(dp(12), dp(4), dp(12), 0) }
    options.forEachIndexed { i, o ->
        col.addView(row {
            minimumHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            background = ripple(if (i == current) p.soft else 0, dp(14).toFloat(), p.dark)
            addView(label(o, 16, if (i == current) p.accent else p.text, if (i == current) Font.medium(context) else Font.regular(context)), lp(0, WRAP, 1f))
            if (i == current) addView(icon(R.drawable.ic_check, p.accent, "Đang chọn"), lp(dp(22), dp(22)))
            setOnClickListener { d?.dismiss(); pick(i) }
        }, lp(MATCH, WRAP))
    }
    val scroll = ScrollView(this).apply { addView(col) }
    d = show(title, scroll, p) { setNegativeButton("Hủy", null) }
    if (current > 5) scroll.post { scroll.scrollTo(0, (current - 2) * dp(48)) }
}

fun Activity.chooseCity(done: () -> Unit) {
    val names = listOf("Không hiện thời tiết") + Weather.CITIES.map { it.name }
    choose("Thời tiết ở đâu?", names, names.indexOf(Prefs.city).coerceAtLeast(0)) { i ->
        Prefs.set("city", if (i == 0) "" else names[i])
        done()
    }
}

/** Mở nơi đặt Hiên làm launcher mặc định. */
fun Activity.becomeHome() {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val ok = safe("vai trò màn hình chính") {
            val r = getSystemService(android.app.role.RoleManager::class.java)
            if (r.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) && !r.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                @Suppress("DEPRECATION")
                startActivityForResult(r.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 90)
                true
            } else false
        }
        if (ok == true) return
    }
    open(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS), "Hãy vào Cài đặt máy, mục Ứng dụng mặc định")
}

fun Context.isHome(): Boolean {
    val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
    return safe("launcher mặc định") { packageManager.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName } == packageName
}
