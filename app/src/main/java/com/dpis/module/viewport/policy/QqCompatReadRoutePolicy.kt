
    @JvmStatic
    fun shouldIsolateManagerMetrics(
        packageName: String?,
        viewportEnabled: Boolean,
        resourcesHooksEnabled: Boolean,
    ): Boolean = packageName == QQ_PACKAGE && viewportEnabled && resourcesHooksEnabled