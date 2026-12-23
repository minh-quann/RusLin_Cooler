package app.ruslin.glass.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ruslin.glass.core.GlassBackdrop
import app.ruslin.glass.theme.RegularGlassAppearance
import app.ruslin.glass.theme.rememberRegularGlassAppearance

enum class LiquidModalPosition {
    Bottom,
    Center,
}

/**
 * Liquid Glass confirmation modal built on [LiquidBottomSheet],
 * supporting bottom sheet drag-to-dismiss and centered dialog presentation.
 */
@Composable
fun LiquidConfirmationModal(
    visible: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    backdrop: GlassBackdrop?,
    title: String = "Confirm Action",
    message: String = "Are you sure you want to continue?",
    confirmText: String = "Confirm",
    cancelText: String = "Cancel",
    position: LiquidModalPosition = LiquidModalPosition.Bottom,
    accentColor: Color = Color(0xFF0088FF),
    appearance: RegularGlassAppearance = rememberRegularGlassAppearance(),
) {
    LiquidBottomSheet(
        visible = visible,
        onDismiss = onCancel,
        backdrop = backdrop,
        position = position,
        blurRadius = if (appearance.targetDark) 8.dp else 16.dp,
        refractionHeight = 24.dp,
        refractionAmount = 48.dp,
        showDragHandle = false,
        horizontalPadding = 16.dp,
        bottomPadding = if (position == LiquidModalPosition.Bottom) 24.dp else 16.dp,
        appearance = appearance,
    ) { modalBackdrop ->
        Column(modifier = Modifier.padding(20.dp)) {
            BasicText(
                text = title,
                style = TextStyle(
                    color = appearance.ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(modifier = Modifier.height(8.dp))
            BasicText(
                text = message,
                style = TextStyle(
                    color = appearance.secondaryInk,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LiquidButton(
                    onClick = onCancel,
                    backdrop = modalBackdrop,
                    appearance = appearance,
                    modifier = Modifier.weight(1f),
                ) {
                    BasicText(
                        text = cancelText,
                        style = TextStyle(
                            color = appearance.ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
                LiquidButton(
                    onClick = onConfirm,
                    backdrop = modalBackdrop,
                    tint = accentColor.copy(alpha = 0.85f),
                    appearance = appearance,
                    modifier = Modifier.weight(1f),
                ) {
                    BasicText(
                        text = confirmText,
                        style = TextStyle(
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
    }
}
