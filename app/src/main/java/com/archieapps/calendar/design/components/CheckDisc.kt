package com.archieapps.calendar.design.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.unit.dp

private val nodeBox = 40.dp
private val nodeDiameter = 24.dp
private val ringWidth = 2.dp

@Composable
fun CheckDisc(
    ring: Color,
    fill: Color,
    check: Color,
    settled: State<Float>,
    press: State<Float>,
    lift: Float,
) {
    Box(modifier = Modifier.size(nodeBox), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier.size(nodeDiameter).drawBehind {
                val filled = (settled.value + lift * press.value).coerceIn(0f, 1f)
                val stroke = ringWidth.toPx()
                val radius = size.minDimension / 2 - stroke / 2
                val center = Offset(size.width / 2, size.height / 2)

                drawCircle(
                    color = ring,
                    radius = radius,
                    center = center,
                    alpha = 1f - filled * 0.9f,
                    style = DrawStroke(width = stroke),
                )

                if (filled <= 0f) {
                    return@drawBehind
                }

                drawCircle(color = fill, radius = radius * (filled / 0.6f).coerceAtMost(1f), center = center)

                val reveal = ((filled - 0.35f) / 0.65f).coerceIn(0f, 1f)

                if (reveal <= 0f) {
                    return@drawBehind
                }

                val arm = radius * 0.52f
                val start = Offset(center.x - arm, center.y)
                val knee = Offset(center.x - arm * 0.15f, center.y + arm * 0.72f)
                val tip = Offset(center.x + arm, center.y - arm * 0.6f)
                val toKnee = (knee - start).getDistance()
                val toTip = (tip - knee).getDistance()
                val walked = (toKnee + toTip) * reveal
                val width = stroke * 1.3f

                drawLine(
                    color = check,
                    start = start,
                    end = lerp(start, knee, (walked / toKnee).coerceAtMost(1f)),
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )

                if (walked > toKnee) {
                    drawLine(
                        color = check,
                        start = knee,
                        end = lerp(knee, tip, ((walked - toKnee) / toTip).coerceAtMost(1f)),
                        strokeWidth = width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        )
    }
}
