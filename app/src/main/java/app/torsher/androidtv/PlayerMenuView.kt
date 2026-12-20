package app.torsher.androidtv

import androidx.core.view.isVisible

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*

class PlayerMenuView @JvmOverloads constructor(context: Context, private val choose: (TouchAction)->Unit = {}) : FrameLayout(context) {
    val isOpen get() = isVisible
    fun show() { visibility = VISIBLE }
    fun dismiss() { visibility = GONE }
    private fun dp(i:Int) = (resources.displayMetrics.density*i).toInt()
    init {
        dismiss()
        setBackgroundColor(0x99000000.toInt())
        setOnClickListener { dismiss() }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(0xff11141b.toInt())
                cornerRadius = dp(24).toFloat()
            }
            setPadding(dp(16),dp(12),dp(16),dp(16))
            isClickable = true
        }
        val scroll = ScrollView(context)
        scroll.addView(panel)
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT,Gravity.BOTTOM))
        fun button(label:String, action:TouchAction?=null, primary:Boolean=false) = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            isFocusable = true
            typeface = androidx.core.content.res.ResourcesCompat.getFont(context,R.font.onest)
            textSize=16f
            minimumHeight=dp(54)
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            if (primary) background=GradientDrawable().apply {
                setColor(0xffe8b84a.toInt())
                cornerRadius=dp(16).toFloat()
            }
            setOnClickListener { dismiss(); if (action!=null) choose(action) }
        }
        val row = LinearLayout(context)
        for ((action,label) in listOf(TouchAction.Rewind to "−10 с",TouchAction.Toggle to "▶ Ⅱ",TouchAction.Forward to "+10 с")) {
            row.addView(button(label,action).apply { contentDescription=context.getString(action.label) },LinearLayout.LayoutParams(0,dp(64),1f))
        }
        panel.addView(TextView(context).apply {
            setText(R.string.touch_menu)
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(42)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.nav_more, 0, 0, 0)
            compoundDrawablePadding = dp(10)
        })
        panel.addView(row)
        if (android.os.Build.VERSION.SDK_INT>=26 && context.packageManager.hasSystemFeature("android.software.picture_in_picture"))
            panel.addView(button(context.getString(R.string.touch_pip),TouchAction.Pip,true))
        panel.addView(button(context.getString(R.string.touch_leave),TouchAction.Back))
        panel.addView(button(context.getString(android.R.string.cancel)))
    }
}
