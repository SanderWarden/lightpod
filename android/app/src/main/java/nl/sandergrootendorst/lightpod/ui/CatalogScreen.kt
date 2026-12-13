package nl.sandergrootendorst.lightpod.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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

/**
 * De toestand van CatalogView in ContentView.swift. Hij leeft zo lang als de app, zodat een
 * zoekopdracht of podcastpagina blijft staan als je even naar een ander tabblad gaat (zoals op iOS).
 */
class CatalogState(private val library: Library, private val scope: CoroutineScope) {
    var query by mutableStateOf("")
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
    private var validators = FeedValidators()
    private var request: Job? = null

    fun search() {
        val term = query.trim()
        if (term.isEmpty()) return
        val link = feedLink(term)
        if (link != null) {
            open(link, "Episodes")
        } else {
            shows = emptyList()
            run {
                val found = Catalog.search(term)
                shows = found
                if (found.isEmpty()) message = R.string.no_podcasts_found
            }
        }
    }

    fun clear() {
        request?.cancel()
        query = ""
        shows = emptyList()
        loading = false
        message = null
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
        if (feedURL != url) episodes = emptyList()
        feedURL = url
        feedTitle = title
        if (library.follows.any { it.url == url }) {
            loadPage(url, null)
            return
        }
        run {
            val found = Catalog.episodes(url) ?: throw IllegalStateException("No feed")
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
            } catch (_: Exception) {
                if (currentCoroutineContext().isActive) message = R.string.load_failed
            }
            if (currentCoroutineContext().isActive) loading = false
        }
    }
}

@Composable
fun CatalogScreen(library: Library, state: CatalogState, playback: Playback, select: (Episode) -> Unit) {
    val focus = LocalFocusManager.current
    val feedTitle = state.feedTitle
    val feedURL = state.feedURL

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (feedTitle == null) {
            item { Header() }
            item {
                SearchField(state, onSearch = {
                    focus.clearFocus()
                    state.search()
                })
            }
        }
        if (feedURL != null && feedTitle != null) {
            item {
                val title = state.episodes.firstOrNull()?.show ?: feedTitle
                val following = library.follows.any { it.url == feedURL }
                PodcastHeader(
                    title = title.ifEmpty { feedTitle },
                    following = following,
                    showsFollow = state.episodes.isNotEmpty() || following,
                    onBack = state::back,
                    onFollow = { state.toggleFollow(feedURL, title) },
                )
            }
        }
        library.message?.let { item { Text(it.text(), color = Secondary, modifier = Modifier.content()) } }
        if (state.loading) item { Progress(stringResource(R.string.loading), Modifier.padding(16.dp)) }
        state.message?.let { item { Text(stringResource(it), color = Secondary, modifier = Modifier.content().padding(16.dp)) } }

        if (feedTitle != null) {
            if (state.episodes.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.episodes_header)) }
            }
            items(state.episodes) { episode ->
                Box(Modifier.content()) { EpisodeRow(episode, playback, library, select, podcastDetail = true) }
            }
            if (state.moreEpisodes && feedURL != null) {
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
        } else if (state.shows.isEmpty() && !state.loading && state.message == null) {
            item { SectionTitle(stringResource(R.string.following)) }
            if (library.follows.isEmpty()) {
                item { NoPodcastsYet() }
            }
            items(library.follows) { show ->
                Column(Modifier.content()) {
                    ListLink(show.title, bold = true, leading = true) { state.open(show.url, show.title) }
                    HorizontalDivider()
                }
            }
        } else {
            items(state.shows) { show ->
                Box(Modifier.content()) {
                    ListLink(show.collectionName, bold = false, leading = false) {
                        show.feedUrl?.let { state.open(it, show.collectionName) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.content().semantics { heading() },
    )
}

@Composable
private fun ListLink(title: String, bold: Boolean, leading: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading) {
            Icon(LightpodIcons.Antenna, contentDescription = null, tint = Teal)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.SemiBold else null,
            modifier = Modifier.weight(1f),
        )
        Icon(LightpodIcons.ChevronRight, contentDescription = null, tint = Secondary)
    }
}

// De kop met de plaat, zoals in CatalogView.
@Composable
private fun Header() {
    Box(
        Modifier
            .content()
            .clip(RoundedCornerShape(28.dp))
            .background(CardGreen)
    ) {
        // Als achtergrond: de plaat telt niet mee voor de hoogte van de kaart.
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            RecordArt(
                Modifier
                    .offset(x = 28.dp, y = 8.dp)
                    .requiredSize(142.dp, 154.dp)
                    .rotate(-18f)
            )
        }
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Icon(LightpodIcons.Waveform, contentDescription = null, tint = Mint, modifier = Modifier.size(28.dp))
            Text(
                stringResource(R.string.tab_podcasts),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.semantics { heading() },
            )
        }
    }
}

// Tegenhanger van RecordArt in ContentView.swift.
@Composable
private fun RecordArt(modifier: Modifier) {
    Canvas(modifier) {
        val side = minOf(size.width, size.height) * 0.94f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2)
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(Color(0xFF144A45), radius = side / 2, center = center)
        for (ring in 0 until 10) {
            val inset = side * (0.025f + ring * 0.031f)
            drawOval(
                Color.White.copy(alpha = 0.23f),
                topLeft = Offset(topLeft.x + inset, topLeft.y + inset),
                size = Size(side - 2 * inset, side - 2 * inset),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        drawCircle(Mint, radius = side * (0.5f - 0.35f), center = center)
        drawCircle(Color.Black, radius = side * (0.5f - 0.48f), center = center)
    }
}

@Composable
private fun SearchField(state: CatalogState, onSearch: () -> Unit) {
    Row(
        modifier = Modifier
            .content()
            .background(secondary(0.09f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(LightpodIcons.Search, contentDescription = null, tint = Secondary)
        Box(Modifier.weight(1f)) {
            if (state.query.isEmpty()) {
                Text(stringResource(R.string.search_placeholder), color = Secondary, style = MaterialTheme.typography.bodyLarge)
            }
            BasicTextField(
                value = state.query,
                onValueChange = { state.query = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                cursorBrush = SolidColor(Mint),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.query.isNotEmpty()) {
            IconButton(onClick = state::clear, modifier = Modifier.size(48.dp)) {
                Icon(LightpodIcons.Clear, contentDescription = stringResource(R.string.clear_search), tint = Secondary)
            }
        }
        Button(
            onClick = onSearch,
            enabled = state.query.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.Black),
        ) { Text(stringResource(R.string.search)) }
    }
}

@Composable
private fun PodcastHeader(title: String, following: Boolean, showsFollow: Boolean, onBack: () -> Unit, onFollow: () -> Unit) {
    Column(
        modifier = Modifier
            .content()
            .background(CardGreen, RoundedCornerShape(24.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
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
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.semantics { heading() },
        )
        if (showsFollow) {
            Button(
                onClick = onFollow,
                colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color.Black),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(if (following) LightpodIcons.Check else LightpodIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (following) R.string.unfollow else R.string.follow), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun NoPodcastsYet() {
    Column(
        modifier = Modifier
            .content()
            .background(Teal.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(LightpodIcons.Antenna, contentDescription = null, tint = Teal, modifier = Modifier.size(36.dp))
        Text(
            stringResource(R.string.no_podcasts_followed),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.no_podcasts_followed_hint),
            color = Secondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 350.dp),
        )
    }
}
