package app.nochnik

import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal enum class Destination(val route: String) {
    Catalog("/"), Picks("/discover"), Manual("/play"), Search("/search"), Profile("/profile"),
    Settings("/profile"), Releases("/title"), Detail("/title"),
    Saved("/profile"), Watched("/profile"), About("/profile"), Preferences("/profile")
}

internal class Discovery(
    private val store: AccountStore,
    private val scope: CoroutineScope,
    private val language: String,
) {
    var destination by mutableStateOf(Destination.Catalog)
        private set
    var account by mutableStateOf<Account?>(null)
        private set
    var catalog by mutableStateOf<TmdbCatalog?>(null)
        private set
    var results by mutableStateOf(emptyList<Title>())
        private set
    var weekly by mutableStateOf(emptyList<Title>())
        private set
    private val history = ArrayDeque<Destination>()
    val canGoBack get() = destination != Destination.Catalog || history.isNotEmpty()
    val tab get() = if (destination == Destination.Detail || destination == Destination.Releases)
        history.lastOrNull { it != Destination.Detail } ?: Destination.Catalog else destination
    var initialTab by mutableStateOf<BrowseTab?>(null)
        private set
    fun browse(tab: BrowseTab) {
        show(Destination.Catalog)
        initialTab = tab
    }

    fun openTitle(title: Title) {
        selected = title
        show(Destination.Detail)
    }

    var releases by mutableStateOf(emptyList<Release>())
        private set
    var selected by mutableStateOf<Title?>(null)
        private set
    private var draft by mutableStateOf("")
    var query: String
        get() = draft
        set(value) {
            if (destination == Destination.Search && draft.trim() != value.trim()) {
                searchJob?.cancel()
                if (searchJob === job) busy = false
                message = null
            }
            draft = value
        }
    private var searchJob: Job? = null
    var term by mutableStateOf("")
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var tracker: RuTracker? = null
    private var job: Job? = null

    fun initialize() = request {
        val record = withContext(Dispatchers.IO) { store.load() } ?: return@request
        use(record, TmdbCatalog(record.key, language), record.trackerOrNull())
        weekly = catalog!!.search("")
    }

    private fun use(record: Account, tmdb: TmdbCatalog, tracker: RuTracker?) {
        account = record
        catalog = tmdb
        this.tracker = tracker
        query = ""
        term = ""
        results = emptyList()
        releases = emptyList()
        selected = null
    }

    fun saveCatalog(key: String) = saveSettings(account.withCatalogKey(key), catalogOnly = true)

    fun save(record: Account) = saveSettings(record, catalogOnly = false)

    private fun saveSettings(record: Account, catalogOnly: Boolean) = request {
        val tmdb = TmdbCatalog(record.key, language)
        val titles = tmdb.search("")
        val source = if (catalogOnly) tracker else record.trackerOrNull()?.also { it.login() }
        withContext(Dispatchers.IO) { store.save(record) }
        use(record, tmdb, source)
        weekly = titles
        history.clear()
        destination = Destination.Catalog
    }

    fun forget() = request {
        withContext(Dispatchers.IO) { store.clear() }
        account = null
        catalog = null
        tracker = null
        results = emptyList()
        weekly = emptyList()
        selected = null
        releases = emptyList()
        query = ""
        term = ""
        history.clear()
        destination = Destination.Catalog
    }

    fun show(next: Destination) {
        if (next == destination) return
        initialTab = null
        // Leaving the title flow via a bottom tab must not revive a stale title later.
        if (destination == Destination.Releases && history.lastOrNull() == Destination.Detail &&
            next != Destination.Settings) history.removeLast()
        if (destination != Destination.Releases && destination != Destination.Settings &&
            (destination != Destination.Detail || next == Destination.Releases)) {
            if (history.size >= 24) history.removeFirst()
            history.addLast(destination)
        }
        change(next)
    }

    fun back() {
        initialTab = null
        change(history.removeLastOrNull() ?: Destination.Catalog)
    }

    private fun change(next: Destination) {
        if (destination == Destination.Releases || destination == Destination.Settings || destination == Destination.Search) {
            job?.cancel()
            busy = false
        }
        message = null
        destination = next
        if (!busy && account != null && weekly.isEmpty() && (next == Destination.Catalog || next == Destination.Picks)) refresh()
    }

    fun refresh() {
        val source = catalog ?: return
        request { weekly = source.search("") }
    }

    fun search() {
        val source = catalog ?: return
        searchWith(source::search)
    }

    internal fun searchWith(load: suspend (String) -> List<Title>) {
        val text = query.trim()
        if (text.isEmpty()) {
            job?.cancel()
            term = ""
            results = emptyList()
            busy = false
            message = null
            return
        }
        request {
            val found = load(text)
            currentCoroutineContext().ensureActive()
            term = text
            results = found
        }
        searchJob = job
    }

    fun find(title: Title) {
        selected = title
        if (destination != Destination.Releases) show(Destination.Releases)
        releases = emptyList()
        val source = tracker
        if (source == null) {
            job?.cancel()
            busy = false
            message = R.string.manual_tracker
            return
        }
        request {
            val matches = source.search(title.name)
            val hits = if (matches.isEmpty() && title.original.isNotBlank() &&
                !title.original.equals(title.name, ignoreCase = true)) source.search(title.original) else matches
            releases = rank(hits, title)
        }
    }

    fun download(release: Release, ready: (ByteArray) -> Unit) {
        val source = tracker ?: return
        if (!busy) request {
            val data = source.download(release.id)
            currentCoroutineContext().ensureActive()
            ready(data)
        }
    }

    private fun request(block: suspend () -> Unit) {
        job?.cancel()
        busy = true
        message = null
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                message = when (e) {
                    is TmdbUnauthorized -> R.string.tmdb_invalid
                    is TrackerLoginRequired -> R.string.tracker_invalid
                    is TrackerChallenge -> R.string.challenge
                    else -> R.string.service_error
                }
            } finally {
                if (isActive) busy = false
            }
        }
    }
}

internal fun Account?.withCatalogKey(key: String) = Account(key.trim(), this?.user.orEmpty(), this?.password.orEmpty())

internal fun Account.trackerOrNull(): RuTracker? {
    if (user.isEmpty() && password.isEmpty()) return null
    require(user.isNotBlank() && password.isNotEmpty())
    return RuTracker(user, password)
}

internal fun rank(hits: List<Release>, title: Title): List<Release> =
    hits.distinctBy { it.id }.sortedWith(
        compareByDescending<Release> { it.seeds > 0 }
            .thenByDescending { title.year.isNotBlank() && title.year in it.name }
            .thenByDescending { it.seeds }
    )
