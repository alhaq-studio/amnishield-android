package com.alhaq.amnishield.ui.fragments.features

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.alhaq.amnishield.BuildConfig
import com.alhaq.amnishield.Constants
import com.alhaq.amnishield.R
import com.alhaq.amnishield.ui.activity.FragmentActivity
import com.alhaq.amnishield.ui.activity.MainActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Presents the AmniShield development roadmap and support channel actions.
 */
class RoadmapFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_roadmap, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<MaterialButton>(R.id.btnViewFoundingSupporters)?.setOnClickListener {
            navigateToJourneyTab()
        }
        view.findViewById<MaterialButton>(R.id.btnSupportInitiative)?.setOnClickListener {
            displaySupportSheet()
        }
    }

    private fun navigateToJourneyTab() {
        val intent = Intent(requireContext(), MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAVIGATE_TO, DEST_JOURNEY)
        }
        startActivity(intent)
    }

    private fun openProPassScreen() {
        val intent = Intent(requireContext(), FragmentActivity::class.java).apply {
            putExtra(EXTRA_FEATURE_TYPE, DEST_PREMIUM_FEATURES)
        }
        startActivity(intent)
    }

    private fun displaySupportSheet() {
        val contentView = layoutInflater.inflate(R.layout.dialog_support_hub, null)
        val sheet = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.support_dialog_title)
            .setView(contentView)
            .setNegativeButton(R.string.close, null)
            .create()

        if (BuildConfig.IS_PLAYSTORE) {
            for (hiddenId in PLAYSTORE_HIDDEN_CARDS) {
                contentView.findViewById<View>(hiddenId)?.visibility = View.GONE
            }
        }

        for ((cardId, url) in EXTERNAL_LINK_CARDS) {
            contentView.findViewById<View>(cardId)?.setOnClickListener {
                launchExternalUrl(url)
                sheet.dismiss()
            }
        }

        contentView.findViewById<View>(R.id.card_pro_pass)?.setOnClickListener {
            openProPassScreen()
            sheet.dismiss()
        }

        sheet.show()
    }

    private fun launchExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), ERROR_OPEN_LINK, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val EXTRA_NAVIGATE_TO = "navigate_to"
        private const val DEST_JOURNEY = "journey"
        private const val EXTRA_FEATURE_TYPE = "feature_type"
        private const val DEST_PREMIUM_FEATURES = "premium_features"
        private const val ERROR_OPEN_LINK = "Could not open link"

        private val PLAYSTORE_HIDDEN_CARDS = intArrayOf(
            R.id.card_initiative_hub,
            R.id.card_sponsors_initiative,
            R.id.card_sponsors_developer,
            R.id.card_kofi,
            R.id.card_buymeacoffee,
            R.id.card_patreon
        )

        private val EXTERNAL_LINK_CARDS: List<Pair<Int, String>> = listOf(
            R.id.card_initiative_hub to Constants.ALHAQ_INITIATIVE_DONATE_URL,
            R.id.card_sponsors_initiative to Constants.GITHUB_SPONSORS_INITIATIVE_URL,
            R.id.card_sponsors_developer to Constants.GITHUB_SPONSORS_PERSONAL_URL,
            R.id.card_kofi to Constants.KOFI_URL,
            R.id.card_buymeacoffee to Constants.BUY_ME_A_COFFEE_URL,
            R.id.card_patreon to Constants.PATREON_URL,
            R.id.card_studio_site to Constants.ALHAQ_STUDIO_URL,
            R.id.card_amnishield_website to Constants.AMNISHIELD_WEBSITE_URL
        )
    }
}
