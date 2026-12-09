package com.UsagiSoda.StickerHop.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object StickerCrateRadius {
    val Xs = 8.dp
    val Sm = 12.dp
    val Md = 14.dp
    val Lg = 16.dp
    val Xl = 20.dp
}

object StickerCrateSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Section = 32.dp
}

val StickerCrateShapes = Shapes(
    extraSmall = RoundedCornerShape(StickerCrateRadius.Xs),
    small = RoundedCornerShape(StickerCrateRadius.Sm),
    medium = RoundedCornerShape(StickerCrateRadius.Md),
    large = RoundedCornerShape(StickerCrateRadius.Lg),
    extraLarge = RoundedCornerShape(StickerCrateRadius.Xl)
)
