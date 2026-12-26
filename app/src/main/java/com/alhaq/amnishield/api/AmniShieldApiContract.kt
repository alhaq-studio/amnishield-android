package com.alhaq.amnishield.api

/**
 * Shared IPC wire definitions for external clients binding to [AmniShieldApiService]
 * via [IAmniShieldApi]. All names and values constitute a stable public interface.
 */
object AmniShieldApiContract {
    const val API_VERSION = 2

    const val ARG_TARGET = "target"
    const val ARG_ENABLE = "enable"
    const val ARG_MINUTES = "minutes"

    const val VAR_FOCUS_GROUP = "focus_group"
    const val VAR_FOCUS_REMAINING = "focus_remaining"
    const val VAR_SCREENTIME = "screentime"
    const val VAR_REELS = "reels"

    const val STATUS_OK = "OK"
    const val STATUS_DENIED = "DENIED"
    const val STATUS_UNKNOWN_COMMAND = "UNKNOWN_COMMAND"
    const val STATUS_FAILED = "FAILED"
}

enum class ApiCommand {
    START_FOCUS,
    STOP_FOCUS,
    SET_APP_BLOCKER_GROUP,
    SET_KEYWORD_BLOCKER,
    SET_KEYWORD_GROUP,
    SET_REEL_BLOCKER,
    SET_SOCIAL_MEDIA_BLOCKER,
    SET_GRAYSCALE_GROUP,
    SET_REEL_COUNTER,
    SET_DND;

    companion object {
        private val byName: Map<String, ApiCommand> = entries.associateBy { it.name }

        fun fromNameOrNull(name: String?): ApiCommand? = name?.let(byName::get)
    }
}

enum class ApiState {
    FOCUS_ACTIVE,
    SCREENTIME_TODAY,
    REELS_TODAY;

    companion object {
        private val byName: Map<String, ApiState> = entries.associateBy { it.name }

        fun fromNameOrNull(name: String?): ApiState? = name?.let(byName::get)
    }
}

enum class ApiList {
    FOCUS_GROUPS,
    APP_BLOCKER_GROUPS,
    KEYWORD_GROUPS,
    GRAYSCALE_GROUPS,
    AUTO_DND_GROUPS,
    STATUS;

    companion object {
        private val byName: Map<String, ApiList> = entries.associateBy { it.name }

        fun fromNameOrNull(name: String?): ApiList? = name?.let(byName::get)
    }
}
