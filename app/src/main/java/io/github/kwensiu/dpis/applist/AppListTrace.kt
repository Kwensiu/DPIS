package io.github.kwensiu.dpis.applist

import android.os.Trace

internal fun markAppListTrace(section: String) {
    Trace.beginSection(section)
    Trace.endSection()
}

internal inline fun <T> traceAppList(section: String, block: () -> T): T {
    Trace.beginSection(section)
    return try {
        block()
    } finally {
        Trace.endSection()
    }
}
