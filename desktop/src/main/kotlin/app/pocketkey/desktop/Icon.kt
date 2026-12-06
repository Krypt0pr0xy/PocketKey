package app.pocketkey.desktop

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter

/** Fenster-Icon: Schild mit Schlüsselloch und zwei verbundenen Geräten (Stil der Pocket-Apps, wie das Android-Icon). */
object AppIcon : Painter() {
    override val intrinsicSize = Size(108f, 108f)
    override fun DrawScope.onDraw() {
        val s = size.minDimension / 108f
        drawRoundRect(Color(0xFF0E1116), cornerRadius = CornerRadius(24 * s))
        val shield = Path().apply {
            moveTo(54 * s, 20 * s)
            lineTo(78 * s, 29 * s)
            cubicTo(78 * s, 54 * s, 72 * s, 74 * s, 54 * s, 86 * s)
            cubicTo(36 * s, 74 * s, 30 * s, 54 * s, 30 * s, 29 * s)
            close()
        }
        drawPath(shield, Color(0xFFE8EDF2))
        drawCircle(Color(0xFF0E1116), 7 * s, Offset(54 * s, 47 * s))
        val hole = Path().apply { moveTo(50.5f * s, 50 * s); lineTo(57.5f * s, 50 * s); lineTo(59 * s, 66 * s); lineTo(49 * s, 66 * s); close() }
        drawPath(hole, Color(0xFF0E1116))
        drawLine(Color(0xFF2EC4B6), Offset(72 * s, 78 * s), Offset(86 * s, 64 * s), 3.4f * s, StrokeCap.Round)
        drawCircle(Color(0xFF2EC4B6), 6 * s, Offset(72 * s, 80 * s))
        drawCircle(Color(0xFF0E1116), 2.2f * s, Offset(72 * s, 80 * s), style = Stroke(1.5f * s))
        drawCircle(Color(0xFFF4A261), 6 * s, Offset(88 * s, 62 * s))
        drawCircle(Color(0xFF0E1116), 2.2f * s, Offset(88 * s, 62 * s), style = Stroke(1.5f * s))
    }
}
