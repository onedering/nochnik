package app.torsher.androidtv

import android.content.Context
import android.content.Intent
import android.view.ViewGroup.LayoutParams
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun ComponentActivity.showKinopoiskImport(api: NativeCatalog, onApplied: () -> Unit = {}) {
    val dialog = ComponentDialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.setCanceledOnTouchOutside(false)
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
        setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides this@showKinopoiskImport) {
                KinopoiskForm(api, dialog, onApplied)
            }
        }
    })
    dialog.show()
    dialog.window?.setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
}

private object LocalCsv : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
private fun KinopoiskForm(api: NativeCatalog, dialog: ComponentDialog, onApplied: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    var session by remember { mutableStateOf<KinopoiskImport?>(null) }
    var file by remember { mutableStateOf<KinopoiskCsv?>(null) }
    var preview by remember { mutableStateOf<KinopoiskPreview?>(null) }
    var result by remember { mutableStateOf<KinopoiskResult?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var matching by remember { mutableStateOf<Job?>(null) }
    var cancelling by remember { mutableStateOf(false) }

    fun runStep(task: String, applying: Boolean = false, action: suspend () -> Unit): Job? {
        if (status != null) return null
        status = task
        problem = null
        if (applying) dialog.setCancelable(false)
        return scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                if (isActive) problem = R.string.kinopoisk_session_changed
                throw e
            } catch (e: Exception) {
                problem = when {
                    e is KinopoiskProblem -> e.messageRes
                    applying -> R.string.kinopoisk_apply_unconfirmed
                    e is NativeCatalog.Failure && e.status in 401..403 -> R.string.kinopoisk_owner_required
                    e is NativeCatalog.Failure && e.status == 409 -> R.string.kinopoisk_profile_changed
                    else -> R.string.kinopoisk_no_response
                }
            } finally {
                status = null
                if (applying) dialog.setCancelable(true)
            }
        }
    }

    LaunchedEffect(api) {
        runStep(resources.getString(R.string.kinopoisk_checking_profile)) { session = KinopoiskImport.open(api) }
    }
    val picker = rememberLauncherForActivityResult(LocalCsv) { uri ->
        if (uri != null) runStep(resources.getString(R.string.kinopoisk_reading_file)) {
            file = withContext(Dispatchers.IO) {
                try {
                    require(uri.scheme == "content")
                    checkNotNull(context.contentResolver.openInputStream(uri)).use(::readKinopoiskCsv)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: KinopoiskProblem) {
                    throw e
                } catch (_: Exception) {
                    throw KinopoiskProblem(R.string.kinopoisk_read_failed)
                }
            }
        }
    }

    Box(Modifier.safeDrawingPadding().padding(horizontal = ScreenInset, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()
            .background(Palette.panel, RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState()).padding(ScreenInset),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(stringResource(R.string.kinopoisk_heading), 23, Modifier.semantics { heading() }, bold = true)
            val active = session
            val data = file
            val review = preview
            val summary = result
            if (active != null) Label(active.viewer.name + " · " + displayAddress(api.base), 15,
                color = Palette.muted, lines = Int.MAX_VALUE)
            when {
                status != null -> Label(status.orEmpty(), 16, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                summary != null -> {
                    Label(
                        stringResource(R.string.kinopoisk_result, summary.imported, summary.unchanged, summary.unmatched),
                        17, lines = Int.MAX_VALUE,
                    )
                    Label(stringResource(R.string.kinopoisk_result_hint),
                        15, color = Palette.muted, lines = Int.MAX_VALUE)
                }
                active != null && data == null -> {
                    Label(stringResource(R.string.kinopoisk_file_hint),
                        15, lines = Int.MAX_VALUE)
                    Label(stringResource(R.string.kinopoisk_columns_hint),
                        15, color = Palette.muted, lines = Int.MAX_VALUE)
                    ShellButton(stringResource(R.string.kinopoisk_choose_csv), primary = true, onClick = {
                        try {
                            picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel",
                                "application/octet-stream"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            problem = R.string.kinopoisk_no_picker
                        }
                    })
                }
                active != null && data != null && review == null && problem == null -> {
                    val movies = data.ratings.count { it.movie }
                    Label(stringResource(R.string.kinopoisk_title_counts, movies, data.ratings.size - movies),
                        17, bold = true)
                    Label(stringResource(R.string.kinopoisk_skipped_counts, data.duplicates, data.skipped),
                        15, color = Palette.muted)
                    for (row in data.ratings.take(3)) {
                        Label(stringResource(R.string.kinopoisk_row, row.title, row.year, row.score), 15)
                    }
                    Label(stringResource(R.string.kinopoisk_match_hint),
                        15, lines = Int.MAX_VALUE)
                    ShellButton(stringResource(R.string.kinopoisk_submit_match), primary = true, onClick = {
                        matching = runStep(resources.getString(R.string.kinopoisk_matching)) {
                            preview = active.match(data) { done, total ->
                                status = resources.getString(R.string.kinopoisk_match_progress, done, total)
                            }
                        }
                    })
                }
                active != null && review != null && problem == null -> {
                    Label(stringResource(R.string.kinopoisk_new_count, review.fresh), 18, bold = true)
                    Label(stringResource(R.string.kinopoisk_conflict_counts, review.same, review.conflicts),
                        15, lines = Int.MAX_VALUE)
                    Label(stringResource(R.string.kinopoisk_unmatched_counts, review.unsure, review.missing),
                        15, lines = Int.MAX_VALUE)
                    Label(stringResource(R.string.kinopoisk_watchlist_hint), 15, color = Palette.muted, lines = Int.MAX_VALUE)
                    if (review.fresh > 0) ShellButton(stringResource(R.string.kinopoisk_add_ratings), primary = true, onClick = {
                        runStep(resources.getString(R.string.kinopoisk_saving), applying = true) {
                            result = active.apply(review)
                            onApplied()
                        }
                    })
                }
            }
            problem?.let {
                Label(stringResource(it), 15, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Palette.bad, lines = Int.MAX_VALUE)
            }
            if (active?.hasJob == true && summary == null) {
                Label(stringResource(R.string.kinopoisk_close_hint), 14, color = Palette.muted, lines = Int.MAX_VALUE)
                ShellButton(stringResource(R.string.kinopoisk_cancel_match), primary = false, topGap = false,
                    enabled = !cancelling && (status == null || matching?.isActive == true), onClick = {
                        if (!cancelling) {
                            cancelling = true
                            scope.launch {
                                matching?.cancelAndJoin()
                                runStep(resources.getString(R.string.kinopoisk_cancelling)) {
                                    active.cancel()
                                    dialog.dismiss()
                                }?.join()
                                cancelling = false
                            }
                        }
                    })
            }
            ShellButton(stringResource(R.string.extras_close), primary = false,
                enabled = status == null, topGap = false, onClick = dialog::dismiss)
        }
    }
}
