package io.github.kwensiu.dpis.onboarding.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Canvas as AndroidCanvas

@Composable
internal fun WelcomeFeatureArtwork(
    feature: WelcomeFeature,
    modifier: Modifier,
    routingProgress: State<Float>,
    scaleProgress: State<Float>,
    orbitActive: Boolean,
) {
    when (feature) {
        WelcomeFeature.LSPOSED -> WelcomeRuntimeOrbitArtwork(modifier, orbitActive)
        WelcomeFeature.VIEWPORT -> WelcomeInterfaceSkeletonArtwork(modifier, scaleProgress)
        WelcomeFeature.FONTS -> WelcomeFontRoutingArtwork(modifier, routingProgress)
    }
}

@Composable
private fun WelcomeFontRoutingArtwork(
    modifier: Modifier,
    progress: State<Float>,
) {
    val textColor = MaterialTheme.colorScheme.onTertiaryContainer
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val asciiArt = remember(resources, configuration) {
        resources.openRawResource(R.raw.font_routing_ascii).bufferedReader().use {
            it.readText().trim('\n')
        }
    }
    val asciiParticles = remember(asciiArt, textColor, density) {
        createAsciiParticles(asciiArt, textColor.toArgb(), density)
    }
    val asciiParticlePoints = remember(asciiParticles) {
        FloatArray(asciiParticles.size * 2).also { points ->
            asciiParticles.forEachIndexed { index, point ->
                points[index * 2] = point.x
                points[index * 2 + 1] = point.y
            }
        }
    }
    val particlePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val targetPositions = remember { listOf(0f, 0.12f, 0.25f, 0.45f, 0.7f, 1f) }
    val particleMaxY = remember(asciiParticles) { asciiParticles.maxOfOrNull { it.y } ?: 0f }
    val aPaint = remember(textColor, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor.toArgb()
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = with(density) { 92.sp.toPx() }
        }
    }
    val aWidth = remember(aPaint) { aPaint.measureText("A") }
    val aBounds = remember(aPaint) {
        android.graphics.Rect().also { aPaint.getTextBounds("A", 0, 1, it) }
    }
    Canvas(modifier) {
        val currentProgress = progress.value
        val narrow = ((1.65f - size.width / size.height.coerceAtLeast(1f)) / 0.65f)
            .coerceIn(0f, 1f)
        // Balance the tall ruler's visual weight on narrow cards without changing artwork size.
        val verticalOffset = size.height * 0.04f * narrow
        val baselineY = size.height * 0.92f + verticalOffset
        val lineColor = textColor
        val top = size.height * 0.02f + verticalOffset
        val rulerStrokeWidth = 2.dp.toPx()
        val rulerBottom = baselineY - rulerStrokeWidth / 2f
        val spacing = (rulerBottom - top) / 5f
        val tickWidth = size.width * 0.06f
        val particleWidth = 48.dp.toPx()
        val aGap = 8.dp.toPx()
        val rulerGap = 28.dp.toPx()
        val groupWidth = aWidth + aGap + particleWidth + rulerGap + tickWidth
        val groupStart = (size.width - groupWidth) / 2f
        val aX = groupStart
        val particleX = aX + aWidth + aGap
        val spineX = particleX + particleWidth + rulerGap
        val aScaleY = 1.8f
        val aBaseline = baselineY - aBounds.bottom * aScaleY - 0.5.dp.toPx()
        val artworkScale = (
            (size.width - 16.dp.toPx()) / groupWidth.coerceAtLeast(1f)
        ).coerceIn(0.55f, 1f)

        // Keep the space released by narrow-card scaling balanced above and below the artwork.
        scale(
            scale = artworkScale,
            pivot = Offset(size.width / 2f, (top + baselineY) / 2f),
        ) {
        drawLine(
            lineColor,
            Offset(spineX, top),
            Offset(spineX, rulerBottom),
            rulerStrokeWidth,
            StrokeCap.Round
        )
        targetPositions.forEachIndexed { index, targetFraction ->
            val startY = top + spacing * index
            val targetY = top + (rulerBottom - top) * targetFraction
            val y = startY + (targetY - startY) * currentProgress
            drawLine(
                lineColor,
                Offset(spineX, y),
                Offset(spineX + tickWidth, y),
                rulerStrokeWidth,
                StrokeCap.Round,
            )
        }
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.translate(aX, aBaseline)
            canvas.scale(1f, aScaleY)
            canvas.nativeCanvas.drawText("A", 0f, 0f, aPaint)
            canvas.restore()
        }

        val particleRadius = 0.4.dp.toPx()
        val particleBottom = particleMaxY + particleRadius
        val particleOriginY = baselineY - particleBottom
        particlePaint.color = textColor.toArgb()
        particlePaint.alpha = 230
        particlePaint.strokeWidth = particleRadius * 2f
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.save()
            canvas.nativeCanvas.translate(particleX, particleOriginY)
            canvas.nativeCanvas.drawPoints(
                asciiParticlePoints,
                0,
                asciiParticlePoints.size,
                particlePaint,
            )
            canvas.nativeCanvas.restore()
        }
        }
    }
}

private fun createAsciiParticles(
    asciiArt: String,
    color: Int,
    density: androidx.compose.ui.unit.Density,
): List<Offset> {
    val width = with(density) { 48.dp.roundToPx() }
    val height = with(density) { 64.dp.roundToPx() }
    val bitmap = createBitmap(width, height)
    val canvas = AndroidCanvas(bitmap)
    val cellWidth = width / 29f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        textSize = with(density) { 2.sp.toPx() }
        textAlign = Paint.Align.LEFT
        textScaleX = cellWidth / measureText(" ")
    }
    val firstBaseline = -paint.fontMetrics.ascent
    val lineHeight = with(density) { 3.sp.toPx() }
    asciiArt.split('\n').forEachIndexed { row, rawLine ->
        val line = rawLine.padEnd(35, ' ').substring(6, 35)
        line.forEachIndexed { column, character ->
            if (character != ' ') {
                canvas.drawText(
                    character.toString(),
                    column * cellWidth,
                    firstBaseline + row * lineHeight,
                    paint
                )
            }
        }
    }
    val sampleSpacing = with(density) { 1.dp.toPx() }
    return buildList {
        var y = sampleSpacing / 2f
        while (y < height) {
            var x = sampleSpacing / 2f
            while (x < width) {
                val pixel = bitmap[
                    x.roundToInt().coerceIn(0, width - 1),
                    y.roundToInt().coerceIn(0, height - 1)
                ]
                if (android.graphics.Color.alpha(pixel) > 40) add(Offset(x, y))
                x += sampleSpacing
            }
            y += sampleSpacing
        }
    }
}

@Composable
private fun WelcomeInterfaceSkeletonArtwork(
    modifier: Modifier,
    progress: State<Float>,
) {
    val textColor = MaterialTheme.colorScheme.onSecondaryContainer
    val outlineColor = textColor.copy(alpha = 0.68f)
    val mutedColor = textColor.copy(alpha = 0.24f)
    val frameFillColor = MaterialTheme.colorScheme.secondaryContainer
    val valuePaint = remember(textColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor.copy(alpha = 0.56f).toArgb()
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 10f
        }
    }
    Canvas(modifier) {
        val currentProgress = progress.value
        val referenceWidth = 200f
        val referenceHeight = 156f
        val narrow = ((1.65f - size.width / size.height.coerceAtLeast(1f)) / 0.65f)
            .coerceIn(0f, 1f)
        val compression = (1f - size.width / 360.dp.toPx()).coerceIn(0f, 1f) * narrow
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        // Preserve the intentional tablet crop and enlarged phone on narrow cards.
        // Wider cards instead show both complete devices; uniform scaling preserves device proportions.
        val fit = minOf(size.width / referenceWidth, size.height / referenceHeight) *
            (0.82f + 0.26f * narrow)
        val deviceBottom = 148f
        // Narrow cards need a slightly higher visual anchor for the enlarged devices.
        val bottomY = size.height * (0.92f - 0.03f * narrow)
        val offsetX = (size.width - referenceWidth * fit) / 2f - size.width * 0.035f * narrow
        val offsetY = bottomY - deviceBottom * fit
        val visibleRight = (size.width - offsetX) / fit
        translate(offsetX, offsetY) {
            scale(fit, fit, Offset.Zero) {
                val phoneWidth = 76f
                val phoneHeight = phoneWidth / 0.56f
                val phoneLeft = 24f + compression * 30f
                val phoneFrame = Rect(phoneLeft, deviceBottom - phoneHeight, phoneLeft + phoneWidth, deviceBottom)
                val tabletShift = compression * 48f
                // Keep the phone outline (including its stroke) below the artwork's top edge.
                val phoneScale = minOf(1f + compression * 0.62f, bottomY / (fit * (phoneHeight + 0.5f)))
                // Enlarge the tablet alongside the phone so the intentional right crop does not make it look smaller.
                val tabletScale = 1f + compression * 0.62f
                val enlargedPhoneFrame = Rect(
                    phoneFrame.left,
                    phoneFrame.bottom - phoneFrame.height * phoneScale,
                    phoneFrame.left + phoneFrame.width * phoneScale,
                    phoneFrame.bottom,
                )
                val tabletWidth = 114f
                val tabletLeft = 72f + tabletShift
                val tabletFrame = Rect(tabletLeft, deviceBottom - tabletWidth / 1.35f, tabletLeft + tabletWidth, deviceBottom)
                val enlargedTabletFrame = Rect(
                    tabletFrame.left,
                    tabletFrame.bottom - tabletFrame.height * tabletScale,
                    tabletFrame.left + tabletFrame.width * tabletScale,
                    tabletFrame.bottom,
                )
                val frameRadius = 8f
                val stroke = Stroke(width = 1f)
                val contentScale = 1f / (1f + 0.5f * currentProgress)

                fun drawSkeletonFrame(frame: Rect, isTablet: Boolean) {
                    if (isTablet) {
                        drawRoundRect(frameFillColor, frame.topLeft, frame.size, CornerRadius(frameRadius))
                    }
                    drawRoundRect(outlineColor, frame.topLeft, frame.size, CornerRadius(frameRadius), style = stroke)
                    val inset = if (isTablet) 8f else 4f
                    val contentWidth = (frame.width - inset * 2f).coerceAtLeast(0f)
                    val contentHeight = (frame.height - inset * 2f).coerceAtLeast(0f)
                    clipRect(frame.left + inset, frame.top + inset, frame.right - inset, frame.bottom - inset) {
                        translate(frame.left + inset, frame.top + inset) {
                            scale(contentScale, contentScale, Offset.Zero) {
                                val logicalWidth = contentWidth / contentScale
                                val logicalHeight = contentHeight / contentScale
                                val headerHeight = 7f
                                val headerRadius = headerHeight / 2f
                                val headerInset = 2f
                                val capsuleLeft = 15f
                                drawCircle(
                                    mutedColor,
                                    headerRadius,
                                    Offset(headerInset + headerRadius, headerInset + headerRadius),
                                )
                                drawRoundRect(
                                    mutedColor,
                                    Offset(capsuleLeft, headerInset),
                                    Size(logicalWidth - capsuleLeft - headerInset, headerHeight),
                                    CornerRadius(headerRadius),
                                )
                                val bodyTop = headerHeight + if (isTablet) 10f else 8f
                                val bodyHeight = (logicalHeight - bodyTop).coerceAtLeast(0f)
                                if (isTablet) {
                                    val columnGap = 5f
                                    val cardWidth = ((logicalWidth - headerInset * 2f - columnGap) / 2f).coerceAtLeast(0f)
                                    val cardHeight = 22f
                                    val rowStep = 29f
                                    var row = 0
                                    while (row * rowStep < bodyHeight) {
                                        val y = bodyTop + row * rowStep
                                        var column = 0
                                        while (column < 2) {
                                            val x = headerInset + column * (cardWidth + columnGap)
                                            drawRoundRect(mutedColor.copy(alpha = mutedColor.alpha * 0.35f), Offset(x, y), Size(cardWidth, cardHeight), CornerRadius(5f))
                                            drawRoundRect(mutedColor, Offset(x + 4f, y + 4f), Size(13f, 13f), CornerRadius(3f))
                                            drawRoundRect(mutedColor, Offset(x + 21f, y + 6f), Size((cardWidth - 27f).coerceAtLeast(0f), 2f), CornerRadius(1f))
                                            drawRoundRect(mutedColor, Offset(x + 21f, y + 12f), Size((cardWidth - 33f).coerceAtLeast(0f), 1.5f), CornerRadius(0.75f))
                                            column++
                                        }
                                        row++
                                    }
                                } else {
                                    val rowStep = 16f
                                    var row = 0
                                    while (row * rowStep < bodyHeight) {
                                        val y = bodyTop + row * rowStep
                                        drawRoundRect(mutedColor, Offset(2f, y + 1f), Size(10f, 10f), CornerRadius(2f))
                                        drawRoundRect(mutedColor, Offset(15f, y + 2f), Size((logicalWidth - 17f).coerceAtLeast(0f), 2f), CornerRadius(1f))
                                        drawRoundRect(mutedColor, Offset(15f, y + 6f), Size((logicalWidth * 0.58f - 15f).coerceAtLeast(0f), 1.5f), CornerRadius(0.75f))
                                        row++
                                    }
                                }
                            }
                        }
                    }
                }

                scale(phoneScale, phoneScale, Offset(phoneFrame.left, phoneFrame.bottom)) {
                    drawSkeletonFrame(phoneFrame, isTablet = false)
                }
                scale(tabletScale, tabletScale, Offset(tabletFrame.left, tabletFrame.bottom)) {
                    drawSkeletonFrame(tabletFrame, isTablet = true)
                }
                drawIntoCanvas { canvas ->
                    val scalePercent = "${(100 + currentProgress * 50f).roundToInt()}%"
                    val densityValue = "${(398 + currentProgress * 199f).roundToInt()}dp"
                    canvas.nativeCanvas.save()
                    canvas.nativeCanvas.translate(enlargedPhoneFrame.right + 4f, enlargedPhoneFrame.top + 4f)
                    canvas.nativeCanvas.rotate(90f)
                    canvas.nativeCanvas.drawText(scalePercent, 0f, 0f, valuePaint)
                    canvas.nativeCanvas.restore()
                    val densityLabelWidth = valuePaint.measureText(densityValue)
                    val densityLabelX = minOf(
                        enlargedTabletFrame.right - densityLabelWidth - 4f,
                        visibleRight - densityLabelWidth - 12f,
                    )
                    canvas.nativeCanvas.drawText(
                        densityValue,
                        densityLabelX,
                        enlargedTabletFrame.top - (10f - 5f * narrow),
                        valuePaint,
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeRuntimeOrbitArtwork(
    modifier: Modifier,
    active: Boolean,
) {
    val rotation = remember { Animatable(0f) }
    val orbitProgress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            launch {
                orbitProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(520, easing = FastOutSlowInEasing),
                )
            }
            launch {
                val motionDurationScale = currentCoroutineContext()[MotionDurationScale]
                // Animatable honors the system scale for each tween. With scale 0, each
                // tween finishes on the next frame, so also stop the repeat loop to avoid
                // turning the disabled animation into a tight rotation loop.
                if (motionDurationScale?.scaleFactor != 0f) {
                    rotation.animateTo(
                        targetValue = rotation.value + 360f,
                        animationSpec = tween(520, easing = LinearEasing),
                    )
                    while (isActive && motionDurationScale?.scaleFactor != 0f) {
                        rotation.animateTo(
                            targetValue = rotation.value + 360f,
                            animationSpec = tween(7200, easing = LinearEasing),
                        )
                    }
                }
            }
        } else {
            orbitProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(420, easing = FastOutSlowInEasing),
            )
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val geistMono = FontFamily(Font(R.font.geist_mono_102, FontWeight.Normal))
    val orbitColors = listOf(
        primary.copy(alpha = 0.78f),
        primary.copy(alpha = 0.48f),
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f),
    )
    val orbitRadii = listOf(68.dp, 96.dp, 118.dp)
    val orbitDirections = listOf(1f, -0.72f, 0.48f)
    val density = LocalDensity.current
    val cookiePath = remember(density) {
        with(density) { createOrbitCookiePath(18.dp.toPx()) }
    }
    val flowerPath = remember(density) {
        with(density) { createOrbitFlowerPath(14.dp.toPx()) }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val centerRadius = 38.dp.toPx()
            orbitRadii.forEachIndexed { index, radiusDp ->
                val targetRadius = radiusDp.toPx()
                val radius = centerRadius + (targetRadius - centerRadius) * orbitProgress.value
                val orbitAlpha = orbitProgress.value
                drawCircle(
                    orbitColors[index].copy(alpha = orbitColors[index].alpha * orbitAlpha),
                    radius,
                    center,
                    style = Stroke(1.dp.toPx()),
                )
                val angle = Math.toRadians(
                    (-90f + rotation.value * orbitDirections[index]).toDouble(),
                ).toFloat()
                val node = Offset(
                    center.x + cos(angle) * radius,
                    center.y + sin(angle) * radius,
                )
                val nodeSize = if (index == 0) 18.dp.toPx() else 14.dp.toPx()
                val shapeColor = orbitColors[index].copy(
                    alpha = orbitColors[index].alpha * orbitProgress.value,
                )
                when (index) {
                    0 -> translate(node.x - nodeSize / 2f, node.y - nodeSize / 2f) {
                        drawPath(cookiePath, shapeColor)
                    }
                    1 -> drawCircle(
                        color = shapeColor,
                        radius = nodeSize / 2f,
                        center = node,
                    )
                    else -> translate(node.x - nodeSize / 2f, node.y - nodeSize / 2f) {
                        drawPath(flowerPath, shapeColor)
                    }
                }
            }
            drawCircle(primary, centerRadius, center)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "102",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = geistMono),
                fontWeight = FontWeight.Normal,
                color = onPrimary,
            )
            Text(
                "API",
                style = MaterialTheme.typography.labelMedium,
                color = onPrimary.copy(alpha = 0.82f),
            )
        }
    }
}

private fun createOrbitCookiePath(size: Float): Path {
    val path = Path()
    val center = size / 2f
    val radius = size / 2f
    repeat(24) { index ->
        val angle = (-Math.PI / 2.0) + (Math.PI * 2.0 * index / 24.0)
        val pointRadius = radius * if (index % 2 == 0) 1f else 0.82f
        val point = Offset(
            center + (cos(angle) * pointRadius).toFloat(),
            center + (sin(angle) * pointRadius).toFloat(),
        )
        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    path.close()
    return path
}

private fun createOrbitFlowerPath(size: Float): Path {
    val path = Path()
    val center = size / 2f
    val baseRadius = size * 0.43f
    repeat(32) { index ->
        val angle = (-Math.PI / 2.0) + (Math.PI * 2.0 * index / 32.0)
        val radius = baseRadius * (1f + 0.16f * cos(angle * 8.0).toFloat())
        val point = Offset(
            center + (cos(angle) * radius).toFloat(),
            center + (sin(angle) * radius).toFloat(),
        )
        if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    path.close()
    return path
}

@Preview(showBackground = true)
@Composable
private fun WelcomeFeatureArtworkPreview() {
    ComposeDesignSystem(darkTheme = false) {
        val zeroProgress = remember { mutableFloatStateOf(0f) }
        val fullProgress = remember { mutableFloatStateOf(1f) }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            WelcomeFeatureArtwork(
                WelcomeFeature.LSPOSED, Modifier
                    .fillMaxWidth()
                    .height(160.dp), zeroProgress, zeroProgress, false
            )
            WelcomeFeatureArtwork(
                WelcomeFeature.VIEWPORT, Modifier
                    .fillMaxWidth()
                    .height(160.dp), zeroProgress, fullProgress, false
            )
            WelcomeFeatureArtwork(
                WelcomeFeature.FONTS, Modifier
                    .fillMaxWidth()
                    .height(160.dp), fullProgress, zeroProgress, false
            )
        }
    }
}
