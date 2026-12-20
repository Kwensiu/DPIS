package io.github.kwensiu.dpis.onboarding.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.isActive
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas as AndroidCanvas

private data class BrandParticle(
    val position: Offset,
    val textParticle: Boolean,
)

private data class GridCell(
    val row: Int,
    val column: Int,
    val position: Offset,
    val textParticle: Boolean,
)

private val TypographyDustPoints = listOf(
    -0.05f to 0.12f,
    0.08f to -0.05f,
    0.32f to -0.07f,
    0.68f to -0.05f,
    1.05f to 0.12f,
    -0.08f to 0.38f,
    0.06f to 0.34f,
    0.94f to 0.36f,
    1.08f to 0.48f,
    -0.06f to 0.64f,
    0.12f to 0.72f,
    0.86f to 0.68f,
    1.05f to 0.62f,
    -0.04f to 0.88f,
    0.18f to 1.06f,
    0.42f to 0.96f,
    0.72f to 1.05f,
    1.04f to 0.90f,
)

@Composable
internal fun BrandMark(
    modifier: Modifier = Modifier,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var touchTarget by remember { mutableStateOf<Offset?>(null) }
    var touchRenderPoint by remember { mutableStateOf(Offset.Zero) }
    var touchStrength by remember { mutableFloatStateOf(0f) }
    var frameNanos by remember { mutableLongStateOf(0L) }
    val densityScale = LocalDensity.current.density
    val particles = remember(canvasSize, densityScale) {
        if (canvasSize == IntSize.Zero) {
            emptyList()
        } else {
            createBrandParticles(
                width = canvasSize.width,
                height = canvasSize.height,
                spacing = 2.8f * densityScale,
            )
        }
    }
    val textPoints = remember(particles) { particles.pointsFor(textParticles = true) }
    val dustPoints = remember(particles) { particles.pointsFor(textParticles = false) }
    val textPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val dustPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val glowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }

    LaunchedEffect(Unit) {
        while (isActive) {
            withFrameNanos {
                frameNanos = it
                touchTarget?.let { target ->
                    touchRenderPoint = Offset(
                        x = touchRenderPoint.x + (target.x - touchRenderPoint.x) * 0.22f,
                        y = touchRenderPoint.y + (target.y - touchRenderPoint.y) * 0.22f,
                    )
                }
                val targetStrength = if (touchTarget == null) 0f else 1f
                touchStrength += (targetStrength - touchStrength) * 0.18f
            }
        }
    }

    val particleColor = MaterialTheme.colorScheme.onSurface
    val glowColor = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .fillMaxWidth()
            .height(132.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    touchTarget = down.position
                    do {
                        val event = awaitPointerEvent()
                        event.changes.firstOrNull()?.let { change ->
                            touchTarget = change.position
                        }
                    } while (event.changes.any { it.pressed })
                    touchTarget = null
                }
            }
            .testTag("onboarding-brand-mark"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it },
        ) {
            val time = frameNanos / 1_000_000_000f
            val pulseAlpha = 0.88f + sin(time * 1.21f) * 0.12f
            val textRadius = 0.9.dp.toPx()
            val dustRadius = 0.34.dp.toPx()
            glowPaint.color = glowColor.toArgb()
            glowPaint.alpha = (pulseAlpha * 12f).roundToInt()
            glowPaint.strokeWidth = textRadius * 3.8f
            textPaint.color = particleColor.toArgb()
            textPaint.alpha = (pulseAlpha * 255f).roundToInt()
            textPaint.strokeWidth = textRadius * 2f
            dustPaint.color = particleColor.toArgb()
            dustPaint.alpha = (pulseAlpha * 65f).roundToInt()
            dustPaint.strokeWidth = dustRadius * 2f

            drawIntoCanvas { canvas ->
                val nativeCanvas = canvas.nativeCanvas
                if (textPoints.isNotEmpty()) {
                    glowPaint.strokeWidth = textRadius * 3.8f
                    nativeCanvas.drawPoints(textPoints, 0, textPoints.size, glowPaint)
                    nativeCanvas.drawPoints(textPoints, 0, textPoints.size, textPaint)
                }
                if (dustPoints.isNotEmpty()) {
                    glowPaint.strokeWidth = dustRadius * 3.8f
                    nativeCanvas.drawPoints(dustPoints, 0, dustPoints.size, glowPaint)
                    nativeCanvas.drawPoints(dustPoints, 0, dustPoints.size, dustPaint)
                }
            }
            if (touchStrength > 0.01f) {
                drawCircle(
                    color = glowColor.copy(alpha = touchStrength * 0.18f),
                    radius = 68.dp.toPx() * touchStrength,
                    center = touchRenderPoint,
                )
            }
        }
    }
}

private fun List<BrandParticle>.pointsFor(textParticles: Boolean): FloatArray {
    val matching = count { it.textParticle == textParticles }
    val points = FloatArray(matching * 2)
    var index = 0
    forEach { particle ->
        if (particle.textParticle == textParticles) {
            points[index++] = particle.position.x
            points[index++] = particle.position.y
        }
    }
    return points
}

private fun createBrandParticles(
    width: Int,
    height: Int,
    spacing: Float,
): List<BrandParticle> {
    val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = min(height * 0.9f, width * 0.27f)
    }
    val text = "DPIS"
    val textWidth = paint.measureText(text)
    val metrics = paint.fontMetrics
    val baseline = (height - metrics.top - metrics.bottom) / 2f
    canvas.drawText(text, (width - textWidth) / 2f, baseline, paint)

    val gridCells = ArrayList<GridCell>()
    var row = 0
    var y = spacing / 2f
    while (y < height) {
        var column = 0
        var x = spacing / 2f
        while (x < width) {
            val pixel = bitmap[
                x.toInt().coerceIn(0, width - 1),
                y.toInt().coerceIn(0, height - 1),
            ]
            val textParticle = android.graphics.Color.alpha(pixel) > 64
            gridCells += GridCell(
                row = row,
                column = column,
                position = Offset(x, y),
                textParticle = textParticle,
            )
            column++
            x += spacing
        }
        row++
        y += spacing
    }
    bitmap.recycle()

    val textCells = gridCells.filter { it.textParticle }
    if (textCells.isEmpty()) {
        return emptyList()
    }
    val minColumn = textCells.minOf { it.column }
    val maxColumn = textCells.maxOf { it.column }
    val minRow = textCells.minOf { it.row }
    val maxRow = textCells.maxOf { it.row }
    val dustCells = TypographyDustPoints.map { (x, y) ->
        (minRow + ((maxRow - minRow) * y).roundToInt()) to
                (minColumn + ((maxColumn - minColumn) * x).roundToInt())
    }.toSet()

    return gridCells.mapNotNull { cell ->
        val dustParticle = !cell.textParticle && (cell.row to cell.column) in dustCells
        if (!cell.textParticle && !dustParticle) {
            return@mapNotNull null
        }
        BrandParticle(
            position = cell.position,
            textParticle = cell.textParticle,
        )
    }
}
