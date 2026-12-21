package app.torsher.androidtv

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ALIAS = "torsher.tmdb"
private const val CIPHER = "AES/GCM/NoPadding"
private const val IV_BYTES = 12

private fun deviceKey(create: Boolean): SecretKey? {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val existing = store.getKey(ALIAS, null) as? SecretKey
    if (existing != null || !create) return existing
    val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256).build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        .apply { init(spec) }.generateKey()
}

internal class TrailerStore(
    private val preferences: SharedPreferences,
    private val key: (Boolean) -> SecretKey? = ::deviceKey,
) {
    fun hasKey() = preferences.contains(ALIAS)

    fun read(): String? {
        return try {
            val saved = preferences.getString(ALIAS, null) ?: return null
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            if (bytes.size <= IV_BYTES + 16) return null
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(false) ?: return null, GCMParameterSpec(128, bytes, 0, IV_BYTES))
            val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
            try { plain.decodeToString().takeIf(::isTrailerKey) } finally { plain.fill(0) }
        } catch (_: Exception) {
            null
        }
    }

    fun save(value: String?): Boolean {
        try {
            if (value == null) {
                preferences.edit(commit = true) { remove(ALIAS) }
                return !hasKey()
            }
            if (!isTrailerKey(value)) return false
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key(true) ?: return false)
            val iv = cipher.iv
            if (iv.size != IV_BYTES) return false
            val plain = value.encodeToByteArray()
            val encrypted = try { cipher.doFinal(plain) } finally { plain.fill(0) }
            val saved = Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
            preferences.edit(commit = true) { putString(ALIAS, saved) }
            return preferences.getString(ALIAS, null) == saved
        } catch (_: Exception) {
            return false
        }
    }
}

private fun Context.trailerStore() = TrailerStore(getSharedPreferences("trailers", Context.MODE_PRIVATE))

internal suspend fun trailerCredential(context: Context): String? =
    withContext(Dispatchers.IO) { context.trailerStore().read() }

internal fun ComponentActivity.showTrailerSettings() = showTrailerSettings(trailerStore())

internal fun ComponentActivity.showTrailerSettings(store: TrailerStore) {
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.apply {
        addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setBackgroundDrawable(android.graphics.Color.TRANSPARENT.toDrawable())
    }
    val owner = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycle.addObserver(owner)
    dialog.setOnDismissListener { lifecycle.removeObserver(owner) }
    dialog.setContentView(ComposeView(dialog.context).apply {
        if (Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= 30) importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        setContent { TrailerForm(store, dialog::dismiss) }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}

@Composable
private fun TrailerForm(store: TrailerStore, dismiss: () -> Unit) {
    val saved by produceState(false) { value = withContext(Dispatchers.IO) { store.hasKey() } }
    // Keep input out of the saved instance state, even across process recreation.
    val input = remember { TextFieldState() }
    var focused by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember(input.text) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val cancel = remember { FocusRequester() }
    val mode = LocalInputModeManager.current
    LaunchedEffect(Unit) { if (mode.inputMode == InputMode.Keyboard) cancel.requestFocus() }

    fun submit(clear: Boolean = false) {
        if (saving) return
        val value = if (clear) null else input.text.toString().trim()
        if (value != null && !isTrailerKey(value)) {
            if (value.isBlank()) dismiss()
            else problem = R.string.trailer_invalid_key
            return
        }
        saving = true
        scope.launch {
            if (withContext(Dispatchers.IO) { store.save(value) }) dismiss()
            else {
                problem = if (clear) R.string.trailer_delete_failed else R.string.trailer_save_failed
                saving = false
            }
        }
    }

    Box(Modifier.safeDrawingPadding().padding(horizontal = ScreenInset, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()
            .background(Palette.panel, RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState()).padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(stringResource(R.string.trailer_heading), 23, Modifier.semantics { heading() }, bold = true)
            Label(stringResource(if (saved) R.string.trailer_saved_hint else R.string.trailer_setup_hint),
                15, color = Palette.muted, lines = Int.MAX_VALUE)
            val label = stringResource(R.string.trailer_key_label)
            val errorMessage = problem?.let { stringResource(it) }
            Label(label, 15, bold = true)
            val shape = RoundedCornerShape(CardRadius)
            BasicSecureTextField(
                state = input, enabled = !saving,
                textObfuscationMode = TextObfuscationMode.Hidden,
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = label; errorMessage?.let { error(it) } }
                    .background(Palette.surface, shape)
                    .border(if (focused) 2.dp else 1.dp, if (focused) Gold else Palette.muted, shape)
                    .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                textStyle = TextStyle(fontFamily = Onest, fontSize = 17.sp, color = Palette.text),
                cursorBrush = SolidColor(Gold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() },
            )
            errorMessage?.let {
                Label(it, 15, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Palette.bad, lines = Int.MAX_VALUE)
            }
            ShellButton(stringResource(R.string.trailer_save), primary = true, enabled = !saving && input.text.isNotBlank(),
                onClick = { submit() })
            ShellButton(stringResource(R.string.trailer_cancel), primary = false, modifier = Modifier.focusRequester(cancel),
                enabled = !saving, topGap = false, onClick = dismiss)
            if (saved) ShellButton(stringResource(R.string.trailer_delete_key), primary = false, enabled = !saving,
                topGap = false, onClick = { submit(clear = true) })
        }
    }
}
