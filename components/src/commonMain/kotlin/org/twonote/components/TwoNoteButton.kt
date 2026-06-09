package org.twonote.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TwoNoteButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    type: ButtonType = ButtonType.PRIMARY
) {
    DisableSelection {
        when (type) {
            ButtonType.PRIMARY -> {
                Button(
                    onClick = onClick,
                    modifier = modifier.wrapContentWidth(),
                    enabled = enabled,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(text = text)
                }
            }

            ButtonType.SECONDARY -> {
                OutlinedButton(
                    onClick = onClick,
                    modifier = modifier.wrapContentWidth(),
                    enabled = enabled,
                    shape = RoundedCornerShape(8.dp),
                    border = if (enabled) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                        )
                    }
                ) {
                    Text(text = text)
                }
            }
        }

    }
}