package io.github.kwensiu.dpis.onboarding.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.settings.AppLocaleManager
import io.github.kwensiu.dpis.ui.design.ChoiceMenu
import io.github.kwensiu.dpis.ui.design.ChoiceOption
import io.github.kwensiu.dpis.ui.design.LocalSpacing

internal enum class WelcomeFeature(val label: String, val title: Int, val description: Int) {
    LSPOSED("LSPosed", R.string.onboarding_feature_dpi_title, R.string.onboarding_feature_dpi_description),
    VIEWPORT("Viewport", R.string.onboarding_feature_scale_title, R.string.onboarding_feature_scale_description),
    FONTS("Fonts", R.string.onboarding_feature_font_title, R.string.onboarding_feature_font_description),
}

private val welcomeFeatures = if (BuildConfig.DPIS_BUILD_VARIANT == "modern") {
    listOf(WelcomeFeature.LSPOSED, WelcomeFeature.VIEWPORT, WelcomeFeature.FONTS)
} else {
    listOf(WelcomeFeature.VIEWPORT, WelcomeFeature.FONTS)
}

@Composable
internal fun WelcomeStep() {
    val spacing = LocalSpacing.current
    val fontScale = LocalDensity.current.fontScale
    val carouselState = rememberCarouselState { welcomeFeatures.size }
    val selectedFeature = welcomeFeatures[carouselState.currentItem]
    val routingProgress = animateFloatAsState(
        targetValue = if (selectedFeature == WelcomeFeature.FONTS) 1f else 0f,
        animationSpec = tween(durationMillis = 520),
        label = "font-routing-morph",
    )
    val scaleProgress = animateFloatAsState(
        targetValue = if (selectedFeature == WelcomeFeature.VIEWPORT) 1f else 0f,
        animationSpec = tween(durationMillis = 520),
        label = "interface-scale-morph",
    )
    Column(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.xl),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            BrandMark(modifier = Modifier.widthIn(max = 320.dp))
            Text(
                text = stringResource(R.string.onboarding_welcome_message),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
        ) {
            val carouselHeight = (if (maxWidth < 400.dp) 340.dp else 300.dp) +
                160.dp * (fontScale - 1f).coerceAtLeast(0f)
            val carouselPadding = if (maxWidth < 420.dp) spacing.sm else spacing.lg
            val preferredCardWidth = (maxWidth - carouselPadding * 2)
                .coerceAtMost(360.dp)
                .coerceAtLeast(260.dp)
            HorizontalCenteredHeroCarousel(
                state = carouselState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(carouselHeight),
                preferredItemWidth = preferredCardWidth,
                itemSpacing = spacing.sm,
                contentPadding = PaddingValues(horizontal = carouselPadding),
            ) { index ->
                val drawInfo = carouselItemDrawInfo
                val rawCompression = (
                    (drawInfo.maxSize - drawInfo.size) /
                        (drawInfo.maxSize - drawInfo.minSize).coerceAtLeast(1f)
                    ).coerceIn(0f, 1f)
                // Leave the expanded card crisp; blur and label crossfade belong to the fold.
                val compression = if (rawCompression < 0.1f) {
                    0f
                } else {
                    ((rawCompression - 0.1f) / 0.9f).coerceIn(0f, 1f)
                }
                WelcomeFeatureCard(
                    feature = welcomeFeatures[index],
                    number = "0${index + 1}",
                    routingProgress = routingProgress,
                    scaleProgress = scaleProgress,
                    compressedFraction = compression,
                    modifier = Modifier
                        .fillMaxSize()
                        .maskClip(MaterialTheme.shapes.medium),
                )
            }
        }
        WelcomeCommunityLinks()
    }
}

@Composable
private fun WelcomeFeatureCard(
    feature: WelcomeFeature,
    number: String,
    routingProgress: State<Float>,
    scaleProgress: State<Float>,
    compressedFraction: Float,
    modifier: Modifier,
) {
    val spacing = LocalSpacing.current
    val cardColor = when (feature) {
        WelcomeFeature.LSPOSED -> MaterialTheme.colorScheme.primaryContainer
        WelcomeFeature.VIEWPORT -> MaterialTheme.colorScheme.secondaryContainer
        WelcomeFeature.FONTS -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val onCardColor = when (feature) {
        WelcomeFeature.LSPOSED -> MaterialTheme.colorScheme.onPrimaryContainer
        WelcomeFeature.VIEWPORT -> MaterialTheme.colorScheme.onSecondaryContainer
        WelcomeFeature.FONTS -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val orbitActive = compressedFraction < 0.18f && feature == WelcomeFeature.LSPOSED
    val viewport = feature == WelcomeFeature.VIEWPORT
    val expandedTextAlpha = (1f - compressedFraction / 0.72f).coerceIn(0f, 1f)
    val cardShape = MaterialTheme.shapes.medium
    Box(
        modifier = modifier
            .background(cardColor, cardShape)
            .graphicsLayer {
                shape = cardShape
                clip = true
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (feature == WelcomeFeature.LSPOSED) {
                WelcomeFeatureArtwork(
                    feature = feature,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur((compressedFraction * 10f).coerceAtMost(10f).dp),
                    routingProgress = routingProgress,
                    scaleProgress = scaleProgress,
                    orbitActive = orbitActive,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            // Viewport artwork may reach the card edge; only its text stays inset.
                            horizontal = if (viewport) 0.dp else spacing.lg,
                            vertical = spacing.lg,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (viewport) spacing.lg else 0.dp)
                            .graphicsLayer { alpha = expandedTextAlpha },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = number,
                            style = MaterialTheme.typography.labelMedium,
                            color = onCardColor.copy(alpha = 0.72f),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = feature.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = onCardColor.copy(alpha = 0.72f),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        WelcomeFeatureArtwork(
                            feature = feature,
                            modifier = Modifier
                                .fillMaxSize()
                                .blur((compressedFraction * 10f).coerceAtMost(10f).dp),
                            routingProgress = routingProgress,
                            scaleProgress = scaleProgress,
                            orbitActive = orbitActive,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .padding(horizontal = if (viewport) spacing.lg else 0.dp)
                            .graphicsLayer { alpha = expandedTextAlpha },
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Text(
                            text = stringResource(feature.title),
                            style = MaterialTheme.typography.titleSmall,
                            color = onCardColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(feature.description),
                            style = MaterialTheme.typography.labelMedium,
                            color = onCardColor.copy(alpha = 0.78f),
                        )
                    }
                }
            }
            if (feature == WelcomeFeature.LSPOSED) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = expandedTextAlpha },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = number,
                            style = MaterialTheme.typography.labelMedium,
                            color = onCardColor.copy(alpha = 0.72f),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = feature.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = onCardColor.copy(alpha = 0.72f),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        modifier = Modifier.graphicsLayer { alpha = expandedTextAlpha },
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Text(
                            text = stringResource(feature.title),
                            style = MaterialTheme.typography.titleSmall,
                            color = onCardColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(feature.description),
                            style = MaterialTheme.typography.labelMedium,
                            color = onCardColor.copy(alpha = 0.78f),
                        )
                    }
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = ((compressedFraction - 0.42f) / 0.34f).coerceIn(0f, 1f)
                    },
            ) {
                drawIntoCanvas { canvas ->
                    val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = onCardColor.toArgb()
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        textSize = 18.sp.toPx()
                        textAlign = Paint.Align.CENTER
                    }
                    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = onCardColor.copy(alpha = 0.9f).toArgb()
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        textSize = 12.sp.toPx()
                        textAlign = Paint.Align.CENTER
                    }

                    fun drawRotatedText(text: String, paint: Paint, centerY: Float) {
                        val centerX = size.width / 2f
                        val baseline = centerY - (paint.ascent() + paint.descent()) / 2f
                        canvas.save()
                        canvas.nativeCanvas.rotate(90f, centerX, centerY)
                        canvas.nativeCanvas.drawText(text, centerX, baseline, paint)
                        canvas.restore()
                    }
                    drawRotatedText(number, numberPaint, 34.dp.toPx())
                    drawRotatedText(
                        feature.label,
                        labelPaint,
                        size.height - 44.dp.toPx(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun WelcomeLanguageOverlay(
    onLanguageSelected: (String) -> Unit,
) {
    val context = LocalContext.current
    val spacing = LocalSpacing.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val options = AppLocaleManager.supportedLanguages().map { option ->
        val label = if (option.tag == AppLocaleManager.TAG_FOLLOW_SYSTEM) {
            context.applicationContext.getString(option.labelResId)
        } else {
            stringResource(option.labelResId)
        }
        ChoiceOption(option.tag, label)
    }
    ChoiceMenu(
        expanded = expanded,
        options = options,
        selected = AppLocaleManager.getLanguageTag(context),
        onDismiss = { expanded = false },
        onSelected = { tag ->
            expanded = false
            onLanguageSelected(tag)
        },
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .offset(y = spacing.sm)
                    .testTag("onboarding-language-button"),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_language_24),
                    contentDescription = stringResource(R.string.settings_language_label),
                )
            }
        }
    }
}

@Composable
private fun WelcomeCommunityLinks() {
    val context = LocalContext.current
    val links = listOf(
        Triple(
            R.drawable.ic_qq_24,
            stringResource(R.string.home_feedback_qq),
            stringResource(R.string.home_feedback_qq_url),
        ),
        Triple(
            R.drawable.ic_github_24,
            stringResource(R.string.home_feedback_github),
            stringResource(R.string.about_source_url),
        ),
        Triple(
            R.drawable.ic_telegram_24,
            stringResource(R.string.home_feedback_telegram),
            stringResource(R.string.home_feedback_telegram_url),
        ),
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp),
    ) {
        if (maxWidth < 340.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                links.forEach { (iconRes, label, url) ->
                    FilledIconButton(
                        onClick = {
                            openExternalLink(context, url)
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(),
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = label,
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                links.forEach { (iconRes, label, url) ->
                    FilledTonalButton(
                        onClick = {
                            openExternalLink(context, url)
                        },
                    ) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                        )
                        Text(label)
                    }
                }
            }
        }
    }
}

private fun openExternalLink(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // A missing browser or community app is an unavailable optional action, not a crash.
    }
}
