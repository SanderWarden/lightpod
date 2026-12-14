package nl.sandergrootendorst.lightpod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Zoals .swipeActions(edge: .trailing) met één rode knop op iOS (sinds 21645f8). Veeg een regel
 * naar links: dan verschijnt rechts een rode prullenbak om op te tikken. Veeg je verder dan de
 * helft, dan gaat de regel meteen weg. Voor TalkBack staat dezelfde handeling op de prullenbak in de regel.
 *
 * Zelf getekend met de sleepgebaren van Compose, zodat het werkt met elke versie van Material.
 */
@Composable
fun SwipeToRemove(label: String, onRemove: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    val remove by rememberUpdatedState(onRemove)
    val density = LocalDensity.current
    val button = with(density) { 80.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }

    // Wegvegen of tikken: de regel schuift weg. Verdwijnt hij daarna niet uit de lijst
    // (bijvoorbeeld omdat opslaan mislukte), dan schuift hij na een seconde terug.
    fun removeRow() = scope.launch {
        offset.animateTo(-width.toFloat())
        remove()
        delay(1_000)
        offset.animateTo(0f)
    }

    Box(modifier.onSizeChanged { width = it.width }.clipToBounds()) {
        val revealed = -offset.value
        if (revealed > 0f) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(with(density) { revealed.toDp() })
                        .background(Destructive)
                        .clickable(role = Role.Button, onClickLabel = label) { removeRow() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(LightpodIcons.Trash, contentDescription = label, tint = Color.White)
                }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val distance = -offset.value
                            when {
                                width > 0 && distance > width / 2f -> removeRow()
                                distance > button / 2f -> scope.launch { offset.animateTo(-button) }
                                else -> scope.launch { offset.animateTo(0f) }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, amount ->
                        change.consume()
                        scope.launch { offset.snapTo((offset.value + amount).coerceIn(-width.toFloat(), 0f)) }
                    }
                },
        ) { content() }
    }
}
