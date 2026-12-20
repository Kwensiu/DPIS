package io.github.kwensiu.dpis.viewport.state

enum class ScopeEpisodeState {
    UNKNOWN,
    DISPLAY,
    WINDOW,
}

data class ScopeEpisodeTransition(
    val accepted: Boolean,
    val previous: ScopeEpisodeState,
    val current: ScopeEpisodeState,
    val episode: Long?,
    val reason: String,
)

/** Serializes resource scope changes so stale display/window callbacks cannot both write. */
class ScopeEpisodeCoordinator {
    private var state = ScopeEpisodeState.UNKNOWN
    private var episode = 0L

    @Synchronized
    fun current(): ScopeEpisodeState = state

    @Synchronized
    fun episodeId(): Long? = episode.takeIf { it > 0L }

    @Synchronized
    fun advance(next: ScopeEpisodeState, confirmed: Boolean): ScopeEpisodeTransition {
        val previous = state
        if (next == ScopeEpisodeState.UNKNOWN) {
            return ScopeEpisodeTransition(false, previous, previous, null, "unknown_scope")
        }
        if (next == previous) {
            return ScopeEpisodeTransition(true, previous, next, episodeId(), "same_episode")
        }
        if (previous == ScopeEpisodeState.UNKNOWN) {
            state = next
            episode += 1L
            return ScopeEpisodeTransition(true, previous, next, episode, "initial_scope")
        }
        if (!confirmed) {
            return ScopeEpisodeTransition(false, previous, previous, null, "unconfirmed_transition")
        }
        state = next
        episode += 1L
        return ScopeEpisodeTransition(true, previous, next, episode, "confirmed_transition")
    }

    @Synchronized
    fun reset() {
        state = ScopeEpisodeState.UNKNOWN
        episode = 0L
    }
}
