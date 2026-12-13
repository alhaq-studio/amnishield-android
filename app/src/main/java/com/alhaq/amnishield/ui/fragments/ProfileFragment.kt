package com.alhaq.amnishield.ui.fragments

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.app.Activity
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.alhaq.amnishield.R
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.ui.activity.MainActivity
import com.alhaq.amnishield.ui.screens.ProfileScreen
import com.alhaq.amnishield.ui.theme.AmniShieldTheme
import com.alhaq.amnishield.ui.viewmodel.AmniShieldViewModel
import com.alhaq.amnishield.utils.GoogleSignInHelper

import androidx.lifecycle.lifecycleScope
import com.alhaq.amnishield.data.AmniShieldAccount
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.security.AccountEmailLinkPolicy
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProfileFragment : Fragment() {

    private lateinit var googleSignInHelper: GoogleSignInHelper
    private lateinit var viewModel: AmniShieldViewModel
    private var isGoogleSignedInState by mutableStateOf(false)

    // Activity result launcher for Google Sign-In flow
    private val googleSignInLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val account = googleSignInHelper.handleSignInResult(result.data)
            if (account != null) {
                val linkDecision = AccountEmailLinkPolicy.evaluateGoogleLinkForContext(
                    requireContext(),
                    account.email
                )
                if (linkDecision is AccountEmailLinkPolicy.GoogleLinkDecision.MismatchBlocked) {
                    googleSignInHelper.signOut {}
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Account Email Mismatch")
                        .setMessage(linkDecision.guidanceMessage)
                        .setPositiveButton("OK", null)
                        .show()
                    return@registerForActivityResult
                }

                val appContext = requireContext().applicationContext
                val loader = com.alhaq.amnishield.utils.SavedPreferencesLoader(appContext)
                val existingName = loader.getProfileName()
                if ((existingName.isBlank() || existingName == "Guardian") && !account.displayName.isNullOrBlank()) {
                    loader.setProfileName(account.displayName)
                }
                if (!account.email.isNullOrBlank()) {
                    loader.setProfileEmail(account.email, verified = true)
                }
                appContext.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("is_google_signed_in", true)
                    .apply()
                isGoogleSignedInState = true

                // Refresh ViewModel state
                loadProfileData()
                Toast.makeText(requireContext(), getString(R.string.signed_in_as, account.email), Toast.LENGTH_SHORT).show()
                
                // Automatically connect and verify with Supabase backend
                syncAccountWithBackend(account)
            } else {
                Toast.makeText(requireContext(), "Sign in failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun syncAccountWithBackend(account: AmniShieldAccount) {
        val appContext = requireContext().applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val rest = SupabaseRest()
                var profile: SupabaseRest.UserProfile? = null

                var activeAccessToken: String? = null
                var cloudAuthError = false
                if (!account.idToken.isNullOrBlank()) {
                    try {
                        val session = rest.signInWithGoogleIdToken(account.idToken)
                        if (session != null) {
                            activeAccessToken = session.accessToken
                            runCatching {
                                com.alhaq.amnishield.data.sync.SecureKeyStore(appContext).saveSession(session)
                            }.onFailure { err ->
                                android.util.Log.e("ProfileFragment", "Failed to store session in SecureKeyStore", err)
                            }
                            val resolvedEmail = session.email ?: account.email.orEmpty()
                            com.alhaq.amnishield.utils.SavedPreferencesLoader(appContext).apply {
                                saveUserProfile(
                                    session.userId,
                                    resolvedEmail,
                                    account.displayName
                                )
                                if (resolvedEmail.isNotBlank()) {
                                    setProfileEmail(resolvedEmail, verified = true)
                                }
                                setPersonalCloudSyncEnabled(true)
                            }
                            profile = rest.fetchProfile(session)
                            withContext(Dispatchers.Main) {
                                loadProfileData()
                            }
                        } else {
                            cloudAuthError = true
                        }
                    } catch (e: Exception) {
                        cloudAuthError = true
                        android.util.Log.w("ProfileFragment", "Supabase id_token exchange failed, falling back to email profile fetch", e)
                    }
                } else {
                    cloudAuthError = true
                }

                if (cloudAuthError && activeAccessToken == null) {
                    val hasExisting = com.alhaq.amnishield.data.sync.PolicySyncManager
                        .resolveActiveSession(appContext, rest) != null
                    if (!hasExisting) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                appContext,
                                "Google linked locally, but Cloud Sync sign-in failed. Sign in with Email OTP in Sync Hub.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }

                if (profile == null && !account.email.isNullOrBlank()) {
                    try {
                        val fallbackToken = activeAccessToken ?: com.alhaq.amnishield.data.sync.PolicySyncManager
                            .resolveActiveSession(appContext, rest)?.accessToken
                        profile = rest.fetchProfileByEmail(account.email, fallbackToken)
                    } catch (e: Exception) {
                        android.util.Log.w("ProfileFragment", "Fetch profile by email failed", e)
                    }
                }

                if (profile != null) {
                    val key = profile.licenseKey
                    if (!key.isNullOrBlank()) {
                        val activated = PremiumManager.getInstance(appContext).redeemLicenseKey(key)
                        if (activated) {
                            withContext(Dispatchers.Main) {
                                loadProfileData()
                                Toast.makeText(appContext, "Pro License Synced and Activated from Account!", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else if (profile.isPremium) {
                        PremiumManager.getInstance(appContext).updatePremiumStatus(true)
                        withContext(Dispatchers.Main) {
                            loadProfileData()
                            Toast.makeText(appContext, "AmniShield Pro Status Synced!", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("ProfileFragment", "Background account sync error", e)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[AmniShieldViewModel::class.java]
        googleSignInHelper = GoogleSignInHelper(requireContext().applicationContext)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return ComposeView(requireContext()).apply {
            setContent {
                val activeTheme = com.alhaq.amnishield.utils.ThemeUtils.resolveAppTheme(requireContext())
                viewModel.updateTheme(activeTheme)
                val state by viewModel.state.collectAsState()

                AmniShieldTheme(appTheme = activeTheme) {
                    ProfileScreen(
                        state = state,
                        viewModel = viewModel,
                        isGoogleSignedIn = isGoogleSignedInState,
                        onGoogleSignIn = { signInWithGoogle() },
                        onGoogleSignOut = { signOutFromGoogle() },
                        onBack = {
                            if (!parentFragmentManager.popBackStackImmediate()) {
                                requireActivity().finish()
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadProfileData()
    }

    private fun signInWithGoogle() {
        val signInIntent = googleSignInHelper.getSignInIntent()
        googleSignInLauncher.launch(signInIntent)
    }

    private fun signOutFromGoogle() {
        googleSignInHelper.signOut {
            requireContext().getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("is_google_signed_in", false)
                .apply()
            com.alhaq.amnishield.data.sync.PolicySyncManager.clearSessionOnSignOut(requireContext())
            isGoogleSignedInState = false
            loadProfileData()
            Toast.makeText(requireContext(), getString(R.string.signed_out_successfully), Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadProfileData() {
        val appContext = requireContext().applicationContext
        val loader = com.alhaq.amnishield.utils.SavedPreferencesLoader(appContext)
        viewModel.bindPersistence(appContext, loader)

        val prefs = appContext.getSharedPreferences("AppPreferences", Context.MODE_PRIVATE)
        isGoogleSignedInState = googleSignInHelper.isSignedIn() ||
            prefs.getBoolean("is_google_signed_in", false)
        val account = googleSignInHelper.getLastSignedInAccount()

        // Backfill from Google account only if local fields have never been set
        val googleName = account?.displayName
        val googleEmail = account?.email
        if (prefs.getString("profile_name", null).isNullOrBlank() && !googleName.isNullOrBlank()) {
            loader.setProfileName(googleName)
        }
        if (loader.getProfileEmail().isBlank() && !googleEmail.isNullOrBlank()) {
            loader.setProfileEmail(googleEmail, verified = true)
        }

        val name = loader.getProfileName()
        val email = loader.getProfileEmail()
        val bio = loader.getProfileBio()
        val profileType = loader.getProfileType()
        val imageUri = loader.getProfileImageUri()
        val avatarId = loader.getProfileAvatarId()
        val goalMinutes = loader.getProfileGoalMinutes()
        val smartRecs = loader.isSmartRecommendationsEnabled()
        val pinEnabled = prefs.getBoolean("profile_pin_enabled", loader.isPinSecurityEnabled())
        val pinCode = prefs.getString("profile_pin", loader.getPinCode()) ?: ""

        // Compute production-ready dynamic guardian stats
        val guardianStats = com.alhaq.amnishield.utils.GuardianStatsEngine.computeGuardianStats(appContext)
        viewModel.updateGuardianStats(
            streakDays = guardianStats.focusStreakDays,
            shieldScore = guardianStats.focusShieldScore,
            threatsBlocked = guardianStats.totalThreatsBlocked
        )

        viewModel.updateProfile(
            name = name,
            email = email,
            bio = bio,
            goalMinutes = goalMinutes,
            profileType = profileType,
            pinEnabled = pinEnabled,
            pin = pinCode,
            imageUri = imageUri,
            avatarId = avatarId
        )

        val isAdvanced = true
        val premiumManager = com.alhaq.amnishield.premium.PremiumManager.getInstance(appContext)
        val isPremium = premiumManager.isPremium()
        val isFounder = premiumManager.isFounderPassActive()
        viewModel.loadState(
            viewModel.state.value.copy(
                isPremiumUser = isPremium,
                isFounderPassActive = isFounder,
                founderSupporterName = loader.getFounderSupporterName(),
                isAdvancedMode = isAdvanced,
                smartRecommendationsEnabled = smartRecs
            )
        )
    }

    override fun onResume() {
        super.onResume()
        loadProfileData()
    }
    
    fun refreshProfile() {
        if (isAdded) {
            loadProfileData()
        }
    }

    companion object {
        const val FRAGMENT_ID = "profile"
    }
}
