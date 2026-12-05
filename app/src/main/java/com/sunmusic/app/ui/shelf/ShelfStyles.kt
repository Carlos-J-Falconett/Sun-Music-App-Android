package com.sunmusic.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

// ---------------------------------------------------------------------------------------------
// Style switcher: a ‹ style › bar above the shelf for cycling through the looks
// ---------------------------------------------------------------------------------------------

@Composable
internal fun ShelfStyleSwitcher(
    style: ShelfStyle,
    onSelect: (ShelfStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    val styles = ShelfStyle.entries
    val idx = styles.indexOf(style).coerceAtLeast(0)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SwitcherArrow("‹", "Previous shelf style") { onSelect(styles[(idx - 1 + styles.size) % styles.size]) }
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = style.label.uppercase(),
                style = SunMonoTinyStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${idx + 1} / ${styles.size}",
                style = SunMonoTinyStyle.copy(fontSize = 8.sp),
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SwitcherArrow("›", "Next shelf style") { onSelect(styles[(idx + 1) % styles.size]) }
    }
}

@Composable
private fun SwitcherArrow(glyph: String, label: String, onClick: () -> Unit) {
    val colors = LocalSunColors.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.accentInk)
    }
}
