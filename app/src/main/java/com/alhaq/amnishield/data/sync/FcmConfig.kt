package com.alhaq.amnishield.data.sync

import com.alhaq.amnishield.BuildConfig

object FcmConfig {
    private const val PLACEHOLDER_PREFIX = "YOUR_"

    private val entries: Map<String, String> by lazy {
        mapOf(
            "project_id" to normalizeBuildField(BuildConfig.FCM_PROJECT_ID),
            "app_id" to normalizeBuildField(BuildConfig.FCM_APP_ID),
            "api_key" to normalizeBuildField(BuildConfig.FCM_API_KEY),
            "sender_id" to normalizeBuildField(BuildConfig.FCM_SENDER_ID),
        )
    }

    val PROJECT_ID: String get() = entries.getValue("project_id")
    val APP_ID: String get() = entries.getValue("app_id")
    val API_KEY: String get() = entries.getValue("api_key")
    val SENDER_ID: String get() = entries.getValue("sender_id")

    val isConfigured: Boolean
        get() = entries.values.all { it.isNotBlank() }

    private fun normalizeBuildField(rawValue: String): String {
        val candidate = rawValue.trim()
        return if (candidate.startsWith(PLACEHOLDER_PREFIX)) "" else candidate
    }
}
