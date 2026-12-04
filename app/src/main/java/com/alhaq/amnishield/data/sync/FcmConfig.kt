package com.alhaq.amnishield.data.sync

import com.alhaq.amnishield.BuildConfig

object FcmConfig {
    private fun cleanValue(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("YOUR_")) "" else trimmed
    }

    val PROJECT_ID: String = cleanValue(BuildConfig.FCM_PROJECT_ID)
    val APP_ID: String = cleanValue(BuildConfig.FCM_APP_ID)
    val API_KEY: String = cleanValue(BuildConfig.FCM_API_KEY)
    val SENDER_ID: String = cleanValue(BuildConfig.FCM_SENDER_ID)

    val isConfigured: Boolean
        get() = PROJECT_ID.isNotBlank() && APP_ID.isNotBlank() && API_KEY.isNotBlank() && SENDER_ID.isNotBlank()
}
