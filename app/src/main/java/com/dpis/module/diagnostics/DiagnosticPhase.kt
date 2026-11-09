package com.dpis.module.diagnostics

/**
 * Authoritative lifecycle for one diagnostic session.
 *
 * The retained Session owns this state; presentation state is only a projection of it.
 */
enum class DiagnosticPhase {
    IDLE,
    PREPARING,
    CAPTURING,
    FINISHING,
    PACKAGING,
    READY,
    FAILED,
    CANCELLED,
}
