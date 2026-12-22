package com.example.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val STALE_STAMP_TEXT = "OUTDATED"

/** A see-through rubber stamp across a stale quote. It is only drawn, so everything under it can still be read and tapped. */
@Composable
fun Modifier.staleStamp(show: Boolean): Modifier {
    if (!show) return this
    val ink = MaterialTheme.colorScheme.error.copy(alpha = 0.38f)
    val measurer = rememberTextMeasurer()
    return this
        .semantics { stateDescription = "Outdated quote" }
        .drawWithContent {
            drawContent()
            val text = measurer.measure(
                STALE_STAMP_TEXT,
                TextStyle(color = ink, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp),
                softWrap = false
            )
            val padX = 14.dp.toPx()
            val padY = 2.dp.toPx()
            val box = Size(text.size.width + padX * 2, text.size.height + padY * 2)
            val corner = Offset(center.x - box.width / 2, center.y - box.height / 2)
            rotate(-12f) {
                drawRoundRect(ink, corner, box, CornerRadius(8.dp.toPx()), Stroke(3.dp.toPx()))
                drawText(text, topLeft = Offset(corner.x + padX, corner.y + padY))
            }
        }
}
