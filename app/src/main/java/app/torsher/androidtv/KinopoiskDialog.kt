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
    var session by remember { mutableStateOf<KinopoiskImport?>(null) }
    var file by remember { mutableStateOf<KinopoiskCsv?>(null) }
    var preview by remember { mutableStateOf<KinopoiskPreview?>(null) }
    var result by remember { mutableStateOf<KinopoiskResult?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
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
                if (isActive) problem = "Сеанс изменился. Открой импорт заново."
                throw e
            } catch (e: Exception) {
                problem = when {
                    e is KinopoiskProblem -> e.message
                    applying -> "Результат не подтверждён. Проверь импорт в панели Torsher перед повторной попыткой."
                    e is NativeCatalog.Failure && e.status in 401..403 -> "Для импорта войди как владелец сервера."
                    e is NativeCatalog.Failure && e.status == 409 -> "Профиль изменился. Открой импорт заново."
                    else -> "Не удалось получить ответ Torsher. Проверь подключение и импорт в панели."
                }
            } finally {
                status = null
                if (applying) dialog.setCancelable(true)
            }
        }
    }

    LaunchedEffect(api) {
        runStep("Проверяем профиль…") { session = KinopoiskImport.open(api) }
    }
    val picker = rememberLauncherForActivityResult(LocalCsv) { uri ->
        if (uri != null) runStep("Читаем файл на устройстве…") {
            file = withContext(Dispatchers.IO) {
                try {
                    require(uri.scheme == "content")
                    checkNotNull(context.contentResolver.openInputStream(uri)).use(::readKinopoiskCsv)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: KinopoiskProblem) {
                    throw e
                } catch (_: Exception) {
                    throw KinopoiskProblem("Не удалось прочитать файл. Выбери локальный CSV.")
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
            Label("Оценки Кинопоиска", 23, Modifier.semantics { heading() }, bold = true)
            val active = session
            val data = file
            val review = preview
            val summary = result
            if (active != null) Label(active.viewer.name + " · " + displayAddress(api.base), 15,
                color = Palette.muted, lines = Int.MAX_VALUE)
            when {
                status != null -> Label(status.orEmpty(), 16, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                summary != null -> {
                    Label("Добавлено " + summary.imported + " · Без изменений " + summary.unchanged +
                        " · На проверке " + summary.unmatched, 17, lines = Int.MAX_VALUE)
                    Label("Сверить спорные записи и отменить последний импорт можно в панели Torsher.",
                        15, color = Palette.muted, lines = Int.MAX_VALUE)
                }
                active != null && data == null -> {
                    Label("Выбери kinopoisk_ratings.csv из TyranR/kinopoisk-ratings-export. " +
                        "До 4 МБ и 20 000 строк. Файл откроется на устройстве.",
                        15, lines = Int.MAX_VALUE)
                    Label("Нужны колонки Title, Year, Title Type, Your Rating и Kinopoisk ID. " +
                        "История серий, даты и фильмы без оценок не переносятся.",
                        15, color = Palette.muted, lines = Int.MAX_VALUE)
                    ShellButton("Выбрать CSV", primary = true, onClick = {
                        try {
                            picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel",
                                "application/octet-stream"))
                        } catch (_: android.content.ActivityNotFoundException) {
                            problem = "На устройстве нет приложения для выбора файлов."
                        }
                    })
                }
                active != null && data != null && review == null && problem == null -> {
                    val movies = data.ratings.count { it.movie }
                    Label("Фильмы " + movies + " · Сериалы " + (data.ratings.size - movies), 17, bold = true)
                    Label("Дубли " + data.duplicates + " · Пропущено " + data.skipped, 15, color = Palette.muted)
                    for (row in data.ratings.take(3)) Label(row.title + " (" + row.year + ") · " + row.score + "/10", 15)
                    Label("На сервер Torsher уйдут только название, год, тип и оценка. " +
                        "Для поиска совпадений сервер обращается к TMDB. Перед записью появится ещё один шаг.",
                        15, lines = Int.MAX_VALUE)
                    ShellButton("Отправить на сверку", primary = true, onClick = {
                        matching = runStep("Сверяем с каталогом…") {
                            preview = active.match(data) { done, total -> status = "Сверено $done из $total" }
                        }
                    })
                }
                active != null && review != null && problem == null -> {
                    Label("Новых оценок " + review.fresh, 18, bold = true)
                    Label("Уже совпадают " + review.same + " · Сохраним прежние " + review.conflicts,
                        15, lines = Int.MAX_VALUE)
                    Label("Спорные " + review.unsure + " · Без совпадений " + review.missing +
                        ". Эти записи останутся на проверке в панели после импорта.", 15, lines = Int.MAX_VALUE)
                    Label("Torsher считает оценённые фильмы просмотренными и убирает их из «Буду смотреть». " +
                        "Датой новой оценки станет день импорта.", 15, color = Palette.muted, lines = Int.MAX_VALUE)
                    if (review.fresh > 0) ShellButton("Добавить новые оценки", primary = true, onClick = {
                        runStep("Сохраняем оценки…", applying = true) {
                            result = active.apply(review)
                            onApplied()
                        }
                    })
                }
            }
            problem?.let {
                Label(it, 15, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = Palette.bad, lines = Int.MAX_VALUE)
            }
            if (active?.hasJob == true && summary == null) {
                Label("При закрытии сверка останется в панели Torsher.", 14, color = Palette.muted, lines = Int.MAX_VALUE)
                ShellButton("Отменить сверку", primary = false, topGap = false,
                    enabled = !cancelling && (status == null || matching?.isActive == true), onClick = {
                        if (!cancelling) {
                            cancelling = true
                            scope.launch {
                                matching?.cancelAndJoin()
                                runStep("Отменяем сверку…") {
                                    active.cancel()
                                    dialog.dismiss()
                                }?.join()
                                cancelling = false
                            }
                        }
                    })
            }
            ShellButton("Закрыть", primary = false, enabled = status == null, topGap = false, onClick = dialog::dismiss)
        }
    }
}
