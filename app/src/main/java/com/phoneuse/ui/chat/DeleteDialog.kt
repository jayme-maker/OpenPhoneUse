package com.phoneuse.ui.chat

import com.phoneuse.i18n.tr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.MonoStyle
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A plain confirmation dialog whose confirm action is drawn in the danger colour. */
@Composable
fun DeleteDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = pu
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(16.dp),
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = { Text(body, fontSize = 14.5.sp, lineHeight = 21.sp, color = c.text2) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = c.danger, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
        },
    )
}