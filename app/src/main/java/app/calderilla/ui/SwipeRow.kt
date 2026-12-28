package app.calderilla.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

class SwipeAction(
    val label: String,
    @param:DrawableRes val icon: Int,
    val container: Color,
    val content: Color,
    val onClick: () -> Unit,
)

private val ACTION_WIDTH = 76.dp

/**
 * Fila que al deslizarla a la izquierda descubre [actions]. Deslizar nunca ejecuta nada por sí solo.
 * [content] recibe un modificador que ofrece las mismas acciones a los lectores de pantalla.
 */
@Composable
fun SwipeRow(
    actions: List<SwipeAction>,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val width = with(density) { (ACTION_WIDTH * actions.size).toPx() }
    val flingSpeed = with(density) { 400.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val revealed by remember { derivedStateOf { offset.value != 0f } }
    val scope = rememberCoroutineScope()

    LaunchedEffect(open, width) { offset.animateTo(if (open) -width else 0f) }

    fun run(action: SwipeAction) {
        onOpenChange(false)
        action.onClick()
    }

    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))) {
        if (revealed) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                actions.forEach { action -> ActionButton(action, onClick = { run(action) }) }
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.surface)
                .draggable(
                    state = rememberDraggableState { delta ->
                        scope.launch { offset.snapTo((offset.value + delta).coerceIn(-width, 0f)) }
                    },
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        val opens = if (abs(velocity) > flingSpeed) velocity < 0 else offset.value < -width / 2
                        onOpenChange(opens)
                        offset.animateTo(if (opens) -width else 0f)
                    },
                ),
        ) {
            content(
                Modifier.semantics {
                    customActions = actions.map { action -> CustomAccessibilityAction(action.label) { run(action); true } }
                },
            )
        }
    }
}

@Composable
private fun ActionButton(action: SwipeAction, onClick: () -> Unit) {
    Column(
        Modifier.width(ACTION_WIDTH).fillMaxHeight().background(action.container)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(action.icon), contentDescription = null, tint = action.content)
        Text(
            action.label,
            color = action.content,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
