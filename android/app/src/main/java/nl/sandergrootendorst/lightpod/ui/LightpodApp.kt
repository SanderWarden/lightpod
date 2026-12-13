package nl.sandergrootendorst.lightpod.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.sandergrootendorst.lightpod.R

// Tegenhanger van ContentView.swift. Fase 0: alleen de drie tabbladen, nog zonder inhoud.

private enum class Destination(@StringRes val title: Int) {
    Episodes(R.string.tab_episodes),
    Podcasts(R.string.tab_podcasts),
    Playlist(R.string.tab_playlist),
}

@Composable
fun LightpodApp() {
    LightpodTheme {
        var destination by rememberSaveable { mutableStateOf(Destination.Episodes) }

        // Android-terugknop: vanaf een ander tabblad eerst terug naar Episodes, daarna sluit de app.
        BackHandler(enabled = destination != Destination.Episodes) {
            destination = Destination.Episodes
        }

        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
        ) {
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                Destination.entries.forEach { item ->
                    TabButton(item, selected = item == destination) { destination = item }
                }
            }
            HorizontalDivider()
            Box(Modifier.fillMaxSize()) {
                Text(
                    text = stringResource(destination.title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
    }
}

// Zoals tabButton in ContentView.swift: lichte teal achtergrond en een teal streep van 3 punten onder het gekozen tabblad.
@Composable
private fun RowScope.TabButton(destination: Destination, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp)
            .background(if (selected) Teal.copy(alpha = 0.10f) else Color.Transparent)
            .drawBehind {
                if (selected) {
                    val line = 3.dp.toPx()
                    drawRect(Teal, topLeft = Offset(0f, size.height - line), size = Size(size.width, line))
                }
            }
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(destination.title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onBackground
            else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
        )
    }
}
