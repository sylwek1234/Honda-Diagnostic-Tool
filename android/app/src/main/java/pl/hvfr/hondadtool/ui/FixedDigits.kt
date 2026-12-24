package pl.hvfr.hondadtool.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit

/**
 * Right-aligned number in fixed equal cells ([DigitCells]) — every digit keeps
 * its screen position when the speed value changes (no left/right sliding).
 */
@Composable
fun FixedDigits(
    text: String,
    slots: Int,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val cells = DigitCells.cells(text, slots)
    val cellWidth = with(LocalDensity.current) { fontSize.toDp() } * DigitCells.CELL_EM
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        for (cell in cells) {
            Box(Modifier.width(cellWidth), contentAlignment = Alignment.BottomCenter) {
                if (cell != null) {
                    Text(
                        cell,
                        fontSize = fontSize,
                        fontWeight = fontWeight,
                        color = color,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
