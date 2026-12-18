package nl.sandergrootendorst.lightpod.ui

import android.content.SharedPreferences
import java.util.Locale
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.sandergrootendorst.lightpod.Catalog
import nl.sandergrootendorst.lightpod.Episode
import nl.sandergrootendorst.lightpod.FeedValidators
import nl.sandergrootendorst.lightpod.Library
import nl.sandergrootendorst.lightpod.Playback
import nl.sandergrootendorst.lightpod.R
import nl.sandergrootendorst.lightpod.Show
import nl.sandergrootendorst.lightpod.feedLink
import nl.sandergrootendorst.lightpod.PlaybackSource

/**
 * De toestand van CatalogView in ContentView.swift. Hij leeft zo lang als de app, zodat een
 * zoekopdracht of podcastpagina blijft staan als je even naar een ander tabblad gaat (zoals op iOS).
 */
class CatalogState(private val library: Library, private val scope: CoroutineScope, private val preferences: SharedPreferences) {
    var regionOverride by mutableStateOf(preferences.getString("region", "").orEmpty())
        private set
    val country: String get() = regionOverride.ifEmpty {
        Locale.getDefault().country.takeIf { it.length == 2 } ?: "US"
    }

    fun selectRegion(code: String) {
        val previous = country
        regionOverride = code
        preferences.edit().putString("region", code).apply()
        if (previous != country && feedLink(query.trim()) == null) search()
    }

    var query by mutableStateOf("")
        private set
    var shows by mutableStateOf<List<Show>>(emptyList())
        private set
    var episodes by mutableStateOf<List<Episode>>(emptyList())
        private set
    var feedURL by mutableStateOf<String?>(null)
        private set
    var feedTitle by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var moreEpisodes by mutableStateOf(false)
        private set

    /** Het zoekveld heeft de focus (en het toetsenbord staat open), zoals searching op iOS. */
    var searching by mutableStateOf(false)

    /** De schakelaar "All Episodes / Downloaded (n)" staat op Downloaded. */
    var downloadsOnly by mutableStateOf(false)

    /** Eerdere zoekresultaten, nieuwste eerst, hooguit 100: voor de suggesties tijdens het typen (sinds iOS b29ff40). */
    private var previousShows by mutableStateOf<List<Show>>(emptyList())

    /** Een suggestie tijdens het typen: een podcast met zijn feed. */
    data class Suggestion(val url: String, val title: String)

    /**
     * Tijdens het typen (zoekveld actief, iets ingevuld, geen RSS-link) hooguit drie podcasts waarvan de naam het
     * zoekwoord bevat (suggestions op iOS, sinds b29ff40): eerst wat je volgt, dan eerdere zoekresultaten.
     */
    val suggestions: List<Suggestion>
        get() {
            val term = query.trim()
            if (!searching || term.isEmpty() || feedLink(term) != null) return emptyList()
            val result = mutableListOf<Suggestion>()
            fun add(url: String, title: String) {
                if (title.contains(term, ignoreCase = true) && result.none { it.url == url }) result.add(Suggestion(url, title))
            }
            for (show in library.follows) {
                add(show.url, show.title)
                if (result.size == 3) return result
            }
            for (show in previousShows) {
                show.feedUrl?.let { add(it, show.collectionName) }
                if (result.size == 3) break
            }
            return result
        }

    /** Een suggestie gekozen: de naam komt in het zoekveld en de podcast gaat open. */
    fun openSuggestion(suggestion: Suggestion) {
        query = suggestion.title
        open(suggestion.url, suggestion.title)
    }
    private var validators = FeedValidators()
    private var request: Job? = null

    fun search() {
        val term = query.trim()
        if (term.isEmpty()) return
        // Zoeken vanaf een podcastpagina brengt je terug naar de resultaten (iOS 5185960).
        feedTitle = null
        feedURL = null
        val link = feedLink(term)
        if (link != null) {
            open(link, "Episodes")
        } else {
            shows = emptyList()
            run {
                val found = Catalog.search(term, country)
                val ids = found.mapTo(HashSet()) { it.id }
                previousShows = (found + previousShows.filter { it.id !in ids }).take(100)
                shows = found
                if (found.isEmpty()) message = R.string.no_podcasts_found
            }
        }
    }

    /**
     * Zoals editQuery in ContentView.swift (sinds iOS 5185960): elke wijziging in het zoekveld stopt
     * wat er laadt, wist de resultaten en sluit een open podcastpagina. Het zoekveld blijft
     * daarom ook op een podcastpagina staan.
     */
    fun editQuery(text: String) {
        if (text == query) return
        request?.cancel()
        query = text
        shows = emptyList()
        loading = false
        message = null
        feedTitle = null
        feedURL = null
    }

    fun back() {
        request?.cancel()
        feedTitle = null
        feedURL = null
        message = null
        loading = false
    }

    fun open(url: String, title: String) {
        moreEpisodes = false
        validators = FeedValidators()
        downloadsOnly = false
        if (feedURL != url) episodes = emptyList()
        feedURL = url
        feedTitle = title
        if (library.follows.any { it.url == url }) {
            loadPage(url, null)
            return
        }
        run {
            // Sinds iOS f81db92 mag openen hooguit 20 seconden duren.
            val found = Catalog.episodes(url, timeoutMs = Catalog.INTERACTIVE_TIMEOUT_MS) ?: throw IllegalStateException("No feed")
            validators = found.validators
            episodes = found.episodes
            if (episodes.isEmpty()) message = R.string.feed_has_no_audio
        }
    }

    fun toggleFollow(url: String, title: String) {
        val current = episodes
        val headers = validators
        scope.launch { library.toggle(url, title, current, headers) }
    }

    fun showMore() {
        feedURL?.let { loadPage(it, episodes.lastOrNull()) }
    }

    /** Zoals .onChange(of: library.archiveVersion) op iOS. */
    fun archiveChanged() {
        val url = feedURL ?: return
        if (library.follows.any { it.url == url }) loadPage(url, null) else moreEpisodes = false
    }

    private fun loadPage(url: String, after: Episode?) {
        run {
            val page = withContext(Dispatchers.IO) { library.archive.episodes(url, after) }
            episodes = if (after == null) page.take(50) else episodes + page.take(50)
            moreEpisodes = page.size > 50
        }
    }

    private fun run(work: suspend () -> Unit) {
        request?.cancel()
        loading = true
        message = null
        request = scope.launch {
            try {
                work()
            } catch (_: Catalog.TooSlow) {
                // Sinds iOS f81db92: na 20 seconden zonder antwoord een eigen melding.
                if (currentCoroutineContext().isActive) message = R.string.server_too_slow
            } catch (_: Exception) {
                if (currentCoroutineContext().isActive) message = R.string.load_failed
            }
            if (currentCoroutineContext().isActive) loading = false
        }
    }
}

@Composable
fun CatalogScreen(library: Library, state: CatalogState, playback: Playback) {
    val focus = LocalFocusManager.current
    val feedTitle = state.feedTitle
    val feedURL = state.feedURL
    // Zijn er geen downloads van deze podcast meer, dan staat de schakelaar weer op alle afleveringen (sinds iOS b29ff40).
    val hasDownloads = feedTitle != null &&
        library.downloads(feedURL, state.episodes.firstOrNull()?.show ?: feedTitle, state.episodes).isNotEmpty()
    LaunchedEffect(hasDownloads) { if (!hasDownloads) state.downloadsOnly = false }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (feedURL != null && feedTitle != null) {
                // De navigatiebalk van de podcastpagina: Terug links, Follow/Unfollow rechts (zoals de toolbar op iOS).
                val title = state.episodes.firstOrNull()?.show ?: feedTitle
                val following = library.follows.any { it.url == feedURL }
                PodcastBar(
                    following = following,
                    showsFollow = following || state.episodes.isNotEmpty(),
                    onBack = state::back,
                    onFollow = { state.toggleFollow(feedURL, title) },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (feedTitle != null) {
                        item {
                            val title = state.episodes.firstOrNull()?.show ?: feedTitle
                            // Sinds iOS b29ff40 groter (title2, vet); de kop "Episodes" eronder is weg.
                            Text(
                                title.ifEmpty { feedTitle },
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.content().semantics { heading() },
                            )
                        }
                    }
                    library.message?.let { item { Text(it.text(), color = Secondary, modifier = Modifier.content()) } }
                    if (state.loading) item { Progress(stringResource(R.string.loading), Modifier.padding(16.dp)) }
                    state.message?.let { item { Text(stringResource(it), color = Secondary, modifier = Modifier.content().padding(16.dp)) } }

                    if (feedTitle != null) {
                        val showName = state.episodes.firstOrNull()?.show ?: feedTitle
                        val downloads = library.downloads(feedURL, showName, state.episodes)
                        if (downloads.isNotEmpty()) {
                            item { EpisodeFilter(state.downloadsOnly, downloads.size) { state.downloadsOnly = it } }
                        }
                        val onlyDownloads = state.downloadsOnly && downloads.isNotEmpty()
                        val displayed = if (onlyDownloads) downloads else state.episodes
                        items(displayed) { episode ->
                            Box(Modifier.content()) {
                                // Naar links vegen verwijdert een download, of haalt hem anders uit de playlist (sinds iOS 7b86d24).
                                EpisodeRow(episode, playback, library, podcastDetail = true, select = { selected ->
                                    // Na afloop verder in deze lijst, ook na een herstart (sinds iOS 50d7d2f): alleen de
                                    // downloads van deze podcast; bij een gevolgde podcast het archief (ook voorbij de
                                    // getoonde afleveringen); anders de getoonde afleveringen.
                                    when {
                                        onlyDownloads -> playback.select(selected, PlaybackSource.DownloadedShow(feedURL, showName))
                                        feedURL != null && library.follows.any { it.url == feedURL } ->
                                            playback.select(selected, PlaybackSource.Feed(feedURL))
                                        else -> playback.selectPreview(selected, displayed)
                                    }
                                })
                            }
                        }
                        if (state.moreEpisodes && !onlyDownloads && feedURL != null) {
                            item {
                                Row(Modifier.content()) {
                                    TextButton(
                                        onClick = state::showMore,
                                        enabled = !state.loading,
                                        colors = ButtonDefaults.textButtonColors(contentColor = Mint),
                                    ) { Text(stringResource(R.string.show_more_episodes)) }
                                }
                            }
                        }
                    } else if (state.query.isBlank() && state.shows.isEmpty() && !state.loading && state.message == null) {
                        // Wat je volgt staat er alleen als het zoekveld leeg is (iOS 5185960), zonder kop
                        // "Following" erboven (sinds iOS 6c698b5).
                        items(library.follows) { show ->
                            Column(Modifier.content()) {
                                val newest = show.episodes.firstOrNull()
                                ListLink(show.title, bold = true, cover = { CoverThumbnail(library, newest?.coverFile, newest?.coverURL) }) {
                                    state.open(show.url, show.title)
                                }
                                HorizontalDivider()
                            }
                        }
                    } else {
                        // Tijdens het typen eerst hooguit drie suggesties (sinds iOS b29ff40).
                        items(state.suggestions, key = { "suggestion:" + it.url }) { suggestion ->
                            Text(
                                suggestion.title,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                modifier = Modifier
                                    .content()
                                    .heightIn(min = 44.dp)
                                    .clickable(role = Role.Button) {
                                        focus.clearFocus()
                                        state.openSuggestion(suggestion)
                                    }
                                    .wrapContentHeight(Alignment.CenterVertically),
                            )
                        }
                        items(state.shows) { show ->
                            Box(Modifier.content()) {
                                ListLink(show.collectionName, bold = false, cover = { CoverThumbnail(library, null, show.artworkUrl60) }) {
                                    show.feedUrl?.let { state.open(it, show.collectionName) }
                                }
                            }
                        }
                    }
                }
            }
            // Het zoekveld staat vast onderaan, ook op een podcastpagina (sinds iOS 21e6f63; daarvoor bovenaan).
            Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), contentAlignment = Alignment.TopCenter) {
                SearchField(state, onSearch = {
                    focus.clearFocus()
                    state.search()
                })
            }
        }
        // Volg je nog niets en is er niets gezocht, dan staat de uitleg over het scherm heen (een overlay op iOS). Sinds
        // iOS 806eda2 pas als de bibliotheek geladen is, in dezelfde stijl als op de andere tabbladen. Sinds iOS 7b86d24
        // over het hele tabblad, zoekveld inbegrepen, op 39% van de hoogte.
        if (feedTitle == null && library.isLoaded && library.follows.isEmpty() && state.query.isEmpty() &&
            state.shows.isEmpty() && !state.loading && state.message == null && library.message == null
        ) {
            EmptyTabMessage(
                LightpodIcons.Antenna,
                stringResource(R.string.no_podcasts_followed),
                stringResource(R.string.no_podcasts_followed_hint),
            )
        }
    }
}

/**
 * De schakelaar "All Episodes / Downloaded (n)" (een Picker met .segmented op iOS). Zelf getekend,
 * zodat hij er hetzelfde uitziet met elke versie van Material.
 */
@Composable
private fun EpisodeFilter(downloadsOnly: Boolean, count: Int, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .content()
            .heightIn(min = 48.dp)
            .background(secondary(0.24f), RoundedCornerShape(9.dp))
            .padding(2.dp)
            .selectableGroup(),
    ) {
        for ((value, text) in listOf(false to stringResource(R.string.all_episodes), true to stringResource(R.string.downloaded_count, count))) {
            val selected = value == downloadsOnly
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (selected) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onChange(value) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else null,
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ListLink(title: String, bold: Boolean, cover: @Composable () -> Unit, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Het hoesje van de podcast (sinds iOS 21e6f63).
        cover()
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.SemiBold else null,
            modifier = Modifier.weight(1f),
        )
        Icon(LightpodIcons.ChevronRight, contentDescription = null, tint = Secondary)
    }
}

@Composable
private fun SearchField(state: CatalogState, onSearch: () -> Unit) {
    val field = remember { FocusRequester() }
    Row(
        modifier = Modifier
            .content()
            .background(secondary(0.09f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        var choosing by remember { mutableStateOf(false) }
        // Sinds iOS 66903e2 grijs in plaats van mint.
        TextButton(onClick = { choosing = true }) { Text(state.country, color = MetaGray) }
        if (choosing) {
            val locale = Locale.getDefault()
            val deviceRegion = stringResource(R.string.device_region)
            val choices = remember(locale) {
                Locale.getISOCountries().map { it to Locale("", it).getDisplayCountry(locale) }
                    .sortedWith(compareBy(java.text.Collator.getInstance(locale)) { it.second })
            }
            AlertDialog(
                onDismissRequest = { choosing = false },
                title = { Text(stringResource(R.string.search_region)) },
                text = {
                    LazyColumn {
                        items(listOf("" to deviceRegion) + choices) { (code, name) ->
                            TextButton(onClick = {
                                choosing = false
                                state.selectRegion(code)
                            }) { Text(if (code == state.regionOverride) "✓ $name" else name) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.close)) } },
            )
        }
        Box(Modifier.weight(1f)) {
            if (state.query.isEmpty()) {
                Text(stringResource(R.string.search_placeholder), color = Secondary, style = MaterialTheme.typography.bodyLarge)
            }
            BasicTextField(
                value = state.query,
                onValueChange = state::editQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(Mint),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(field)
                    .onFocusChanged { state.searching = it.isFocused },
            )
        }
        if (state.query.isNotEmpty()) {
            // Wissen zet de cursor meteen weer in het zoekveld, zoals op iOS.
            IconButton(onClick = { state.editQuery(""); field.requestFocus() }, modifier = Modifier.size(48.dp)) {
                Icon(LightpodIcons.Clear, contentDescription = stringResource(R.string.clear_search), tint = Secondary)
            }
        }
        // Sinds iOS 66903e2 een gewone grijze tekst in plaats van een gevulde mintknop.
        TextButton(
            onClick = onSearch,
            enabled = state.query.isNotBlank(),
            colors = ButtonDefaults.textButtonColors(contentColor = Secondary, disabledContentColor = secondary(0.5f)),
        ) { Text(stringResource(R.string.search), fontSize = 15.sp, fontWeight = FontWeight.Medium) }
    }
}

/**
 * De balk van een podcastpagina: Terug links en Follow/Unfollow rechts. Op iOS staat Follow sinds
 * 5185960 in de navigatiebalk; Terug is daar de knop van het systeem, hier een eigen knop.
 */
@Composable
private fun PodcastBar(following: Boolean, showsFollow: Boolean, onBack: () -> Unit, onFollow: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.content(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.13f))
                    .clickable(role = Role.Button, onClick = onBack)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(LightpodIcons.ChevronLeft, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.back), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            if (showsFollow) {
                // Sinds iOS b29ff40: gevolgd staat er grijs "Gevolgd" op een donkere knop; tikken ontvolgt. TalkBack
                // zegt "Unfollow" of "Follow".
                val label = stringResource(if (following) R.string.unfollow else R.string.follow)
                Button(
                    onClick = onFollow,
                    colors = if (following) ButtonDefaults.buttonColors(containerColor = FollowedButton, contentColor = MetaGray)
                    else ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.Black),
                    modifier = Modifier.heightIn(min = 48.dp).clearAndSetSemantics {
                        contentDescription = label
                        role = Role.Button
                    },
                ) {
                    if (following) {
                        Text(stringResource(R.string.followed), fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(LightpodIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.follow), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

// Sinds iOS 5185960 zonder kaart en met een mintgroene antenne, midden in de lijst.
/** De donkere knop "Gevolgd" (Color(white: 0.08) op iOS, sinds b29ff40). */
private val FollowedButton = Color(0xFF141414)
