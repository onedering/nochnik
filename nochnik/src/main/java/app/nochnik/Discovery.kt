package app.nochnik

import androidx.compose.runtime.*
import kotlinx.coroutines.*

internal enum class Destination { Catalog, Settings, Releases, Manual }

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
    var releases by mutableStateOf(emptyList<Release>())
        private set
    var selected by mutableStateOf<Title?>(null)
        private set
    var query by mutableStateOf("")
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
        use(record, TmdbCatalog(record.key, language), RuTracker(record.user, record.password))
        results = catalog!!.search("")
    }

    private fun use(record: Account, tmdb: TmdbCatalog, tracker: RuTracker) {
        account = record
        catalog = tmdb
        this.tracker = tracker
        query = ""
        term = ""
        results = emptyList()
        releases = emptyList()
        selected = null
    }

    fun save(record: Account) = request {
        val tmdb = TmdbCatalog(record.key, language)
        val titles = tmdb.search("")
        val source = RuTracker(record.user, record.password)
        source.login()
        withContext(Dispatchers.IO) { store.save(record) }
        use(record, tmdb, source)
        results = titles
        destination = Destination.Catalog
    }

    fun forget() = request {
        withContext(Dispatchers.IO) { store.clear() }
        account = null
        catalog = null
        tracker = null
        results = emptyList()
        selected = null
        releases = emptyList()
        query = ""
        term = ""
        destination = Destination.Catalog
    }

    fun show(next: Destination) {
        job?.cancel()
        busy = false
        message = null
        destination = next
    }

    fun search() {
        val source = catalog ?: return
        val text = query.trim()
        request {
            term = text
            results = emptyList()
            results = source.search(text)
        }
    }

    fun find(title: Title) {
        val source = tracker ?: return
        selected = title
        destination = Destination.Releases
        releases = emptyList()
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

internal fun rank(hits: List<Release>, title: Title): List<Release> =
    hits.distinctBy { it.id }.sortedWith(
        compareByDescending<Release> { it.seeds > 0 }
            .thenByDescending { title.year.isNotBlank() && title.year in it.name }
            .thenByDescending { it.seeds }
    )
