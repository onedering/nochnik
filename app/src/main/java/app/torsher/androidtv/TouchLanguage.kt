package app.torsher.androidtv

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.view.ViewGroup.LayoutParams
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** An empty tag follows Android. Never change the Torsher profile or the device locale. */
internal enum class TouchLanguage(val tag: String, val nameInLanguage: String, val metadata: String?) {
    System("", "", null),
    English("en", "English", "en-US"),
    Russian("ru", "Русский", "ru-RU"),
    Chinese("zh-CN", "简体中文", "zh-CN");

    companion object {
        private fun preferences(context: Context) =
            context.getSharedPreferences("touch-language", Context.MODE_PRIVATE)

        fun selected(context: Context): TouchLanguage {
            val tag = if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)?.language
            } else preferences(context).getString("locale", null)
            return entries.firstOrNull { it.tag.substringBefore('-') == tag?.substringBefore('-') } ?: System
        }

        // ComponentActivity has no AppCompat delegate. Scope the legacy override to this Activity.
        fun wrap(base: Context): Context {
            if (Build.VERSION.SDK_INT >= 33) return base
            val tag = selected(base).tag
            if (tag.isEmpty()) return base
            return base.createConfigurationContext(Configuration().apply {
                setLocales(LocaleList.forLanguageTags(tag))
            })
        }

        fun apply(activity: ComponentActivity, choice: TouchLanguage) {
            if (selected(activity) == choice) return
            if (Build.VERSION.SDK_INT >= 33) {
                activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                    LocaleList.forLanguageTags(choice.tag)
            } else {
                preferences(activity).edit { putString("locale", choice.tag) }
                activity.recreate()
            }
        }
    }
}

internal fun ComponentActivity.showLanguagePicker() {
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
    val owner = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycle.addObserver(owner)
    dialog.setOnDismissListener { lifecycle.removeObserver(owner) }
    val current = TouchLanguage.selected(this)
    dialog.setContentView(ComposeView(dialog.context).apply {
        setContent {
            LanguagePicker(current) { language ->
                dialog.dismiss()
                TouchLanguage.apply(this@showLanguagePicker, language)
            }
        }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}

@Composable
internal fun LanguagePicker(current: TouchLanguage, choose: (TouchLanguage) -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth()
                .background(Palette.bg, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label(stringResource(R.string.touch_language), 23, Modifier.semantics { heading() }, bold = true)
            Label(stringResource(R.string.language_scope), 15, color = Palette.muted, lines = Int.MAX_VALUE)
            for (language in TouchLanguage.entries) {
                val label = if (language == TouchLanguage.System) stringResource(R.string.language_system)
                    else language.nameInLanguage
                val active = language == current
                TvAction(if (active) "✓  $label" else label,
                    Modifier.fillMaxWidth().semantics { selected = active }
                        .then(if (active) Modifier.focusRequester(focus) else Modifier)
                ) { choose(language) }
            }
        }
    }
    LaunchedEffect(focus) { focus.requestFocus() }
}
