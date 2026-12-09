package de.familienwecker.famwake.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * Initialen-Kreis – wiederverwendbar für Member-Listen.
 * Farbe wird deterministisch aus dem Namens-Hash berechnet (wie iOS).
 */
@Composable
fun InitialsAvatar(
    name: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val initials = remember(name) {
        val words = name.trim().split("\\s+".toRegex())
        when {
            words.isEmpty() || words[0].isEmpty() -> "?"
            words.size == 1 -> words[0].take(2).uppercase()
            else -> "${words[0].first()}${words[1].first()}".uppercase()
        }
    }

    // WCAG-AA-konforme Palette (>= 5.5:1 Kontrast zu Weiß, 1:1 synchron mit iOS InitialsAvatar.swift)
    val palette = listOf(
        Color(0xFFB53543), // Rosé
        Color(0xFFA84D17), // Pfirsich
        Color(0xFF8A6200), // Gold
        Color(0xFF2E6E36), // Salbei
        Color(0xFF176E6E), // Teal
        Color(0xFF1E608A), // Sky
        Color(0xFF30539E), // Blau
        Color(0xFF60409E), // Lavendel
        Color(0xFF883885), // Mauve
        Color(0xFFAD3262), // Pink
    )

    val avatarColor = remember(name) {
        var h = 5381u
        var i = 0
        while (i < name.length) {
            val cp = Character.codePointAt(name, i)
            h = ((h shl 5) + h) + cp.toUInt()
            i += Character.charCount(cp)
        }
        palette[(h % palette.size.toUInt()).toInt()]
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(avatarColor)
            .clearAndSetSemantics { } // Dekorativ – Name steht daneben
    ) {
        Text(
            text = initials,
            color = Color.White,
            fontSize = (size.value * 0.38f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}
