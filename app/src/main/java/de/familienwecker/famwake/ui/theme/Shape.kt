package de.familienwecker.famwake.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Zentrale Material-3-Shapes für FamWake (1:1 Radius-Hierarchie Android & iOS):
 * - extraSmall (8dp):  Chips, Status-Badges
 * - small      (12dp): Inputs, Buttons, Stepper, Nav-Rows
 * - medium     (16dp): Sub-Cards, Schedule-Tiles
 * - large      (20dp): BottomSheets
 * - extraLarge (24dp): Primär-Cards (1:1 mit iOS 24pt)
 */
val FamWakeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small      = RoundedCornerShape(12.dp),
    medium     = RoundedCornerShape(16.dp),
    large      = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
