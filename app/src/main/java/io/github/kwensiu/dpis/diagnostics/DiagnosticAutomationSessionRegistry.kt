package io.github.kwensiu.dpis.diagnostics

import android.content.Context
import android.os.SystemClock
import java.io.File

/**
 * Process-level owner for the debug automation session.
 *
 * The automation Activity is intentionally backgrounded behind the target app and may be
 * destroyed by the system. The foreground service keeps this process alive; retaining only the
 * Session here lets a stop broadcast finish the same capture without recreating collection state.
 */
internal object DiagnosticAutomationSessionRegistry {
    private const val STATUS_FILE_NAME = "diagnostic-automation-status.txt"

    private data class ActiveSession(
        val session: Session,
        val sessionId: String,
        val experimentLabel: String,
    )

    @Volatile
    private var activeSession: ActiveSession? = null

    @Synchronized
    fun install(session: Session, sessionId: String, experimentLabel: String): Boolean {
        if (activeSession != null) return false
        activeSession = ActiveSession(session, sessionId, experimentLabel)
        return true
    }

    fun finish(sessionId: String): Boolean {
        val active = activeSession ?: return false
        if (active.sessionId != sessionId) return false
        return active.session.finishForAutomation()
    }

    fun isCurrent(sessionId: String, experimentLabel: String): Boolean {
        val active = activeSession ?: return false
        return active.sessionId == sessionId &&
            (experimentLabel.isEmpty() || active.experimentLabel == experimentLabel)
    }

    fun appendMarker(
        context: Context,
        sessionId: String,
        experimentLabel: String,
        state: String,
    ): Boolean {
        val active = activeSession ?: return false
        if (active.sessionId != sessionId ||
            (experimentLabel.isNotEmpty() && active.experimentLabel != experimentLabel)
        ) {
            return false
        }
        val body = buildString {
            appendLine("state=$state")
            appendLine("sessionId=$sessionId")
            appendLine("emittedElapsedMs=${SystemClock.elapsedRealtime()}")
            appendLine("emittedEpochMs=${System.currentTimeMillis()}")
            appendLine("experimentLabel=${active.experimentLabel}")
        }
        return runCatching {
            File(context.applicationContext.cacheDir, STATUS_FILE_NAME)
                .appendText(body + "\n")
        }.isSuccess
    }

    @Synchronized
    fun clear(session: Session) {
        if (activeSession?.session === session) activeSession = null
    }
}
