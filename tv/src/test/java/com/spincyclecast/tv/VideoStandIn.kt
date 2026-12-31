package com.spincyclecast.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * A drawn picture for the video behind the overlay: a road running to hills and
 * mountains under an evening sky, the same on every run. Every point is a
 * fraction of the screen's width and height.
 */
@Composable
internal fun VideoStandIn() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF4F7FB8), Color(0xFFF2C99A)), endY = size.height * HORIZON))
        drawCircle(Color(0xFFFFE9B0), radius = size.height * 0.07f, center = at(0.23f, 0.34f))
        // Far mountains, then the nearer hills.
        shape(
            Color(0xFF7D8DB5),
            0f to HORIZON, 0f to 0.46f, 0.12f to 0.33f, 0.21f to 0.45f, 0.36f to 0.27f, 0.52f to 0.48f,
            0.66f to 0.36f, 0.81f to 0.50f, 0.91f to 0.40f, 1f to 0.47f, 1f to HORIZON,
        )
        shape(
            Color(0xFF55786E),
            0f to HORIZON, 0f to 0.52f, 0.14f to 0.48f, 0.30f to 0.57f, 0.50f to HORIZON,
            0.68f to 0.50f, 0.84f to 0.55f, 1f to 0.49f, 1f to HORIZON,
        )
        drawRect(
            Brush.verticalGradient(
                listOf(Color(0xFF7A9B5B), Color(0xFF3F6B45)),
                startY = size.height * HORIZON,
                endY = size.height,
            ),
            topLeft = at(0f, HORIZON),
        )
        road()
        tree(0.10f, 0.71f, 0.17f)
        tree(0.17f, 0.66f, 0.11f)
        tree(0.67f, 0.65f, 0.09f)
        tree(0.74f, 0.73f, 0.19f)
    }
}

/** The road, narrowing to the horizon, with a centre line whose dashes shrink into the distance. */
private fun DrawScope.road() {
    shape(Color(0xFF4B4A57), 0.405f to HORIZON, 0.425f to HORIZON, 0.74f to 1f, 0.08f to 1f)
    val edge = Color(0xFFE8E4D8)
    shape(edge, 0.4065f to HORIZON, 0.4075f to HORIZON, 0.125f to 1f, 0.11f to 1f)
    shape(edge, 0.4225f to HORIZON, 0.4235f to HORIZON, 0.71f to 1f, 0.695f to 1f)
    // Each dash as how far down the road it starts and ends, from 0 at the horizon to 1 at the bottom edge.
    for ((far, near) in listOf(0.05f to 0.09f, 0.15f to 0.22f, 0.32f to 0.45f, 0.62f to 0.86f)) {
        fun x(down: Float, side: Float) =
            CENTRE_AT_HORIZON + CENTRE_SHIFT * down + side * DASH_HALF_WIDTH * down
        fun y(down: Float) = HORIZON + (1f - HORIZON) * down
        shape(
            Color(0xFFFFD27A),
            x(far, -1f) to y(far), x(far, 1f) to y(far), x(near, 1f) to y(near), x(near, -1f) to y(near),
        )
    }
}

/** A pine standing on ([x], [foot]), [height] of the screen tall. */
private fun DrawScope.tree(x: Float, foot: Float, height: Float) {
    val halfWidth = height * 0.16f
    shape(Color(0xFF2C4A3C), x - halfWidth to foot, x to foot - height, x + halfWidth to foot)
}

private fun DrawScope.shape(color: Color, vararg corners: Pair<Float, Float>) {
    val path = Path()
    corners.forEachIndexed { index, (x, y) ->
        val point = at(x, y)
        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    path.close()
    drawPath(path, color)
}

private fun DrawScope.at(x: Float, y: Float) = Offset(size.width * x, size.height * y)

private const val HORIZON = 0.60f

/** The road's centre line: where it starts, how far it has moved by the bottom edge, and a dash's half width there. */
private const val CENTRE_AT_HORIZON = 0.415f
private const val CENTRE_SHIFT = -0.005f
private const val DASH_HALF_WIDTH = 0.008f
