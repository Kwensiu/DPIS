package io.github.kwensiu.dpis.viewport.model

enum class ResourceProjectionScope { DISPLAY, WINDOW, UNKNOWN }
enum class ConfigurationDensityPolicy { SOURCE, TARGET }
enum class MetricsDensityPolicy { SOURCE, TARGET }
enum class MetricsPixelPolicy { SOURCE, DISPLAY, WINDOW }

data class ResourceProjectionDecision(
    val generation: Long,
    val scope: ResourceProjectionScope,
    val source: ResourceSourceBaseline?,
    val target: ResourceProjectionTarget?,
    val configurationDensityPolicy: ConfigurationDensityPolicy,
    val metricsDensityPolicy: MetricsDensityPolicy,
    val metricsPixelPolicy: MetricsPixelPolicy,
    val writable: Boolean,
    val reason: String,
) {
    fun configurationDensityDpi(): Int? = when {
        !writable -> null
        configurationDensityPolicy == ConfigurationDensityPolicy.SOURCE -> source?.configurationDensityDpi
        else -> target?.densityDpi
    }

    fun metricsDensityDpi(): Int? = when {
        !writable -> null
        metricsDensityPolicy == MetricsDensityPolicy.SOURCE -> source?.metricsDensityDpi
        else -> target?.densityDpi
    }

    companion object {
        @JvmStatic
        fun passThrough(generation: Long, scope: ResourceProjectionScope, reason: String) =
            ResourceProjectionDecision(
                generation,
                scope,
                null,
                null,
                ConfigurationDensityPolicy.SOURCE,
                MetricsDensityPolicy.SOURCE,
                MetricsPixelPolicy.SOURCE,
                false,
                reason,
            )
    }
}
