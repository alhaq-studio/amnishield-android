package com.alhaq.amnishield.utils

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.alhaq.amnishield.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Shared app-language picker dialog used by the Compose shell and MainActivity.
 */
object AppLanguageDialogHelper {

    fun showLanguageDialog(
        context: Context,
        onLanguageUpdated: () -> Unit = {}
    ) {
        val languages = arrayOf(
            context.getString(R.string.language_system) to "",
            context.getString(R.string.language_english) to "en",
            context.getString(R.string.language_arabic) to "ar",
            context.getString(R.string.language_urdu) to "ur",
            context.getString(R.string.language_pashto) to "ps",
            context.getString(R.string.language_persian) to "fa",
            context.getString(R.string.language_spanish) to "es",
            context.getString(R.string.language_french) to "fr",
            context.getString(R.string.language_hindi) to "hi",
            context.getString(R.string.language_russian) to "ru",
            context.getString(R.string.language_turkish) to "tr"
        )

        val languageNames = languages.map { it.first }.toTypedArray()
        val currentLocale = AppCompatDelegate.getApplicationLocales()[0]?.language ?: ""
        val currentIndex = languages.indexOfFirst { it.second == currentLocale }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.choose_language)
            .setSingleChoiceItems(languageNames, currentIndex) { dialog, which ->
                val selectedLanguage = languages[which].second
                val localeList = if (selectedLanguage.isEmpty()) {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.forLanguageTags(selectedLanguage)
                }
                AppCompatDelegate.setApplicationLocales(localeList)
                onLanguageUpdated()
                Toast.makeText(context, R.string.restart_required, Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
