package com.phoneuse.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.pu

/**
 * The bubble UI (DESIGN §9, v0.20): one window instead of the strip+mini pair. Collapsed it is a chat bubble —
 * round avatar + the latest line; tapped it expands to the detail. Dragging it moves it anywhere on screen.
 * Results render as blocks ([ResultBlock], the pickle AgentPageBlock idea kept local): a separated renderer
 * over a plain builder, so a CardSpec subtype can feed it later without touching the window.
 */
sealed interface ResultBlock {
    data class Text(val text: String) : ResultBlock
    data class ListBlock(val title: String, val items: List<String>) : ResultBlock
    data class Stat(val label: String, val value: String) : ResultBlock
    data class Action(val label: String, val key: String) : ResultBlock
}

/** What the run touched, as blocks. shortcut: app names are package tails here (no Context in the builder);
 *  upgrade to loaded labels if the summary ever needs the real names. */
fun resultBlocks(state: AgentUiState): List<ResultBlock> {
    val out = ArrayList<ResultBlock>()
    state.lines.lastOrNull()?.takeIf { it.isNotBlank() }?.let { out += ResultBlock.Text(it) }
    val s = state.summary ?: return out
    if (s.apps.isNotEmpty()) out += ResultBlock.ListBlock(tr("Apps", "만진 앱"), s.apps.map(::prettyPackage))
    if (s.sent.isNotEmpty()) out += ResultBlock.ListBlock(tr("Sent", "보낸 것"), s.sent)
    if (s.undo.isNotEmpty()) out += ResultBlock.ListBlock(tr("Undoable", "되돌리기"), s.undo)
    state.step?.let { step -> percentText(step)?.let { out += ResultBlock.Stat(tr("Progress", "진행"), it) } }
    state.failed?.let { out += ResultBlock.Action(tr("Retry", "다시 시도"), "retry") }
    return out
}

/** The bubble's one line: what the card waits on, else the toast, else the latest step. */
fun bubbleLine(state: AgentUiState): String =
    state.card?.prompt()?.takeIf { it.isNotBlank() }
        ?: state.toast?.text?.takeIf { it.isNotBlank() }
        ?: miniStepText(state.step, state.lines.lastOrNull()).ifBlank { phaseLabel(state.phase) }

/** The collapsed bubble: avatar + one line. The whole chip drags; a tap expands. */
@Composable
fun BubbleChip(
    state: AgentUiState,
    percent: String?,
    onTap: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val c = pu
    val live = state.phase == AgentPhase.THINKING || state.phase == AgentPhase.ACTING
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(c.surface.copy(alpha = MINI_ALPHA))
            .border(1.dp, c.line, RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, drag -> change.consume(); onDrag(drag.x, drag.y) },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                    onDragStart = { },
                )
            }
            .clickable(role = Role.Button, onClickLabel = tr("Show the work detail", "작업 상세 보기")) { onTap() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (live) c.accentSoft else c.sunken),
            contentAlignment = Alignment.Center,
        ) {
            Text("눈", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.accentText)
        }
        Text(
            bubbleLine(state),
            Modifier.weight(1f),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (percent != null) {
            Text(percent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
        }
    }
}

/** Renders [blocks] one by one; an [ResultBlock.Action] tap reports its key through [onAction]. */
@Composable
fun ResultBlocksView(blocks: List<ResultBlock>, onAction: (String) -> Unit = {}) {
    val c = pu
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in blocks) {
            when (b) {
                is ResultBlock.Text -> Text(b.text, fontSize = 13.5.sp, lineHeight = 19.sp, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                is ResultBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(b.title, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
                    Text(b.items.joinToString(" · "), fontSize = 12.5.sp, lineHeight = 17.sp, color = c.text2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                is ResultBlock.Stat -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(b.label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
                    Text(b.value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                }
                is ResultBlock.Action -> Text(
                    b.label,
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.accentSoft)
                        .clickable(role = Role.Button) { onAction(b.key) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.accentText,
                )
            }
        }
    }
}
