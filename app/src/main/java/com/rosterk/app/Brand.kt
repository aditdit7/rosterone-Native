package com.rosterk.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Navy background with a faint city skyline (same look as the Rosterk web header). */
@Composable
fun Skyline(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF2B4478), Color(0xFF1F3560))))) {
        Canvas(Modifier.matchParentSize()) {
            val h = size.height; val w = size.width
            // building: x fraction, width fraction, height fraction of the bar
            val b = listOf(0.00f to 0.10f, 0.12f to 0.08f, 0.22f to 0.12f, 0.38f to 0.09f, 0.50f to 0.13f, 0.66f to 0.09f, 0.78f to 0.11f, 0.91f to 0.09f)
            val hs = listOf(0.55f, 0.75f, 0.62f, 0.85f, 0.58f, 0.80f, 0.66f, 0.72f)
            val wall = Color(0x22FFFFFF); val win = Color(0x38FFFFFF)
            b.forEachIndexed { k, (x, bw) ->
                val bh = h * hs[k]; val left = x * w; val width = bw * w
                drawRect(wall, Offset(left, h - bh), Size(width, bh))
                val step = 12.dp.toPx(); val ws = 5.dp.toPx()
                var yy = h - bh + step * 0.6f
                while (yy + ws < h) {
                    var xx = left + step * 0.5f
                    while (xx + ws < left + width) { drawRect(win, Offset(xx, yy), Size(ws, ws)); xx += step }
                    yy += step
                }
            }
        }
        content()
    }
}

/** The Rosterk logo card (white rounded box with the blue border). */
@Composable
fun RosterkLogo(height: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.rosterk_logo), "Rosterk", modifier = modifier.height(height))
}
