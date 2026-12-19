package com.phoneuse.ui.chat

import com.phoneuse.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.chat.Conversation
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu
import java.time.ZoneId

/**
 * Pickle-style sidebar: minimal task switcher for single-session app.
 * Top: "새 작업" button. List: past tasks as title+time rows. Current highlighted.
 * No hamburger menu, no settings/routines rows — single session focus.
 */
@Composable
fun DrawerContent(
    conversations: List<Conversation>,
    current: Long?,
    onNewTask: () -> Unit,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = pu
    var confirmDelete by remember { mutableStateOf<Conversation?>(null) }
    val now = remember(conversations) { System.currentTimeMillis() }
    val zone = remember { ZoneId.systemDefault() }

    Column(modifier.fillMaxHeight().padding(top = 8.dp, bottom = 16.dp)) {
        // 새 작업 버튼 - 상단에 크게, 한 손 영역
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clickable(role = Role.Button, onClick = onNewTask)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PuIcons.Plus, null, tint = c.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Text(tr("새 작업", "새 작업"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.accent)
            Spacer(Modifier.weight(1f))
            Icon(PuIcons.ChevronRight, null, tint = c.textSub, modifier = Modifier.size(18.dp))
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(c.lineSoft).padding(start = 16.dp, top = 8.dp, end = 16.dp))

        // 과거 작업 목록 - 제목+시간, 현재 하이라이트
        if (conversations.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp)) {
                Text(tr("No tasks yet", "아직 작업이 없어요"), fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = c.text)
                Spacer(Modifier.height(4.dp))
                Text(tr("Tasks appear here once you ask for something.", "할 일을 말하면 여기에 쌓여요."), fontSize = 13.sp, color = c.textSub)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                items(conversations, key = { it.id }) { conv ->
                    TaskRow(
                        conv,
                        isCurrent = conv.id == current,
                        time = conversationTime(conv.updatedAt, now, zone),
                        onClick = { onSelect(conv.id) },
                        onLongClick = { confirmDelete = conv },
                    )
                }
            }
        }
    }

    confirmDelete?.let { conv ->
        DeleteDialog(
            title = tr("Delete this task?", "작업을 지울까요?"),
            body = tr("“${conv.title}” and all its messages will be deleted. This can't be undone.", "‘${conv.title}’ 작업과 메시지가 모두 지워져요. 되돌릴 수 없어요."),
            confirm = tr("Delete", "삭제"),
            onConfirm = {
                onDelete(conv.id)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun TaskRow(
    conv: Conversation,
    isCurrent: Boolean,
    time: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = pu
    val bgColor = if (isCurrent) c.accentSoft else c.surface
    val textColor = if (isCurrent) c.accent else c.text
    val timeColor = if (isCurrent) c.accent.copy(alpha = 0.7f) else c.textSub

    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(bgColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = tr("Delete task", "작업 삭제"),
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 현재 표시 인디케이터
            if (isCurrent) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(c.accent))
                Spacer(Modifier.width(8.dp))
            } else {
                Spacer(Modifier.width(16.dp))
            }

            Text(
                conv.title.ifBlank { tr("New task", "새 작업") },
                Modifier.weight(1f),
                fontSize = 14.5.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(time, style = MonoStyle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = timeColor)
        }
    }
}