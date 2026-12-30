package com.alhaq.amnishield.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alhaq.amnishield.data.sync.PolicySyncManager
import com.alhaq.amnishield.data.sync.SupabaseRest
import com.alhaq.amnishield.premium.PremiumManager
import com.alhaq.amnishield.ui.components.FounderClaimBottomSheet
import com.alhaq.amnishield.utils.SavedPreferencesLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class FoundingSupporter(
    val id: Int,
    val handle: String,
    val joinedDate: String,
    val tier: String,
    val isSeedDeveloper: Boolean = false,
    val buyerRank: Int? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyAndFoundersScreen(
    onNavigateBack: () -> Unit,
    onNavigateToProfile: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val preferencesLoader = remember { SavedPreferencesLoader(context.applicationContext) }
    val premiumManager = remember { PremiumManager.getInstance(context.applicationContext) }

    var isFounderActive by remember { mutableStateOf(preferencesLoader.isFounderPassActive()) }
    var isFounderBadgeUnlocked by remember { mutableStateOf(preferencesLoader.isFounderBadgeUnlocked()) }
    var isEligible by remember { mutableStateOf(preferencesLoader.isFounderEligible()) }
    var supporterName by remember { mutableStateOf(preferencesLoader.getFounderSupporterName()) }
    val usernamePrefs = remember { context.getSharedPreferences("profile_prefs", Context.MODE_PRIVATE) }
    var accountUsername by remember { mutableStateOf(usernamePrefs.getString("username", "").orEmpty()) }
    var showClaimSheet by remember { mutableStateOf(false) }
    var isClaimingFounderSlot by remember { mutableStateOf(false) }
    var claimErrorMessage by remember { mutableStateOf<String?>(null) }

    var supporters by remember { mutableStateOf(loadFoundingSupporters(context)) }
    var isRefreshingSupporters by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    // Local-only by default: do not contact Supabase automatically on screen open (F-Droid privacy compliance).

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Our Journey & Founders",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isRefreshingSupporters,
                        onClick = {
                            isRefreshingSupporters = true
                            coroutineScope.launch {
                                val remoteList = withContext(Dispatchers.IO) {
                                    fetchFoundersFromNetwork(context)
                                }
                                if (remoteList.isNotEmpty()) {
                                    supporters = remoteList
                                }
                                if (!preferencesLoader.isStandaloneMode()) {
                                    val rest = SupabaseRest()
                                    val session = withContext(Dispatchers.IO) {
                                        PolicySyncManager.resolveActiveSession(context.applicationContext, rest)
                                    }
                                    if (session != null) {
                                        val remoteEnt = withContext(Dispatchers.IO) {
                                            rest.fetchFounderEntitlement(session)
                                        }
                                        val remoteProfile = withContext(Dispatchers.IO) {
                                            runCatching { rest.fetchProfile(session) }.getOrNull()
                                        }
                                        remoteProfile?.username?.takeIf { it.isNotBlank() }?.let { uname ->
                                            accountUsername = uname
                                            usernamePrefs.edit().putString("username", uname).apply()
                                        }
                                        if (remoteEnt != null) {
                                            val eligible = remoteEnt.isEligible && remoteEnt.revokedReason == null
                                            isEligible = eligible
                                            preferencesLoader.setFounderEligible(eligible)
                                        }
                                    }
                                }
                                isRefreshingSupporters = false
                            }
                        }
                    ) {
                        if (isRefreshingSupporters) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh supporters list"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Offline by default: tapping Refresh downloads the public list of founding supporters from our Supabase server. No user data is sent, but the server will see your IP address as with any website.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                JourneyHeroCard()
            }

            // User's Personal Founder Status Card:
            // 1. If already claimed: show PersonalFounderCard with active/lifetime status
            // 2. If eligible pre-registerer: show ClaimFounderInvitationCard to opt-in & claim
            // 3. If regular user: show milestone informational card (no claim button)
            item {
                if (isFounderActive || isFounderBadgeUnlocked) {
                    PersonalFounderCard(
                        supporterName = supporterName.ifBlank { "Anonymous Supporter" },
                        expiryTimeMs = preferencesLoader.getFounderPassExpiry()
                    )
                } else if (isEligible) {
                    ClaimFounderInvitationCard(
                        onClaimClick = { showClaimSheet = true }
                    )
                } else {
                    FoundersProgramInfoCard()
                }
            }

            // Our Core Pillars / Journey Narrative
            item {
                Text(
                    text = "THE AMNISHIELD MISSION",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.2.sp
                )
            }

            item {
                JourneyPillarCard(
                    icon = Icons.Outlined.VisibilityOff,
                    title = "Zero Telemetry, Complete Sovereignty",
                    description = "AmniShield is built on a zero-knowledge principle. All screen and application inspections execute 100% locally on your device without sending private data anywhere."
                )
            }

            item {
                JourneyPillarCard(
                    icon = Icons.Outlined.Key,
                    title = "Offline Cryptographic Verification",
                    description = "We reject intrusive account registration. Supporter entitlements and features are validated offline using cryptographic NIST P-256 ECDSA signatures."
                )
            }

            item {
                JourneyPillarCard(
                    icon = Icons.Outlined.Shield,
                    title = "Unyielding Digital Discipline",
                    description = "Engineered with triple-PIN barriers, device-admin defense, and uninstallation deterrence to protect you when willpower fluctuates."
                )
            }

            // Hall of Fame Header - Displayed to Everyone
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "FOUNDING SUPPORTERS WALL",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE5B842),
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        text = "${supporters.size} Pioneers",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Hall of Fame Items - Displayed to Everyone
            items(supporters) { supporter ->
                SupporterWallItem(supporter = supporter)
            }

            item {
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    if (showClaimSheet) {
        FounderClaimBottomSheet(
            accountUsername = accountUsername,
            isSubmitting = isClaimingFounderSlot,
            errorMessage = claimErrorMessage,
            onSetUsernameInProfile = onNavigateToProfile?.let { navigate ->
                {
                    claimErrorMessage = null
                    showClaimSheet = false
                    navigate()
                }
            },
            onConfirm = { optIn ->
                claimErrorMessage = null
                if (!preferencesLoader.isStandaloneMode()) {
                    isClaimingFounderSlot = true
                    coroutineScope.launch {
                        val rest = SupabaseRest()
                        val session = withContext(Dispatchers.IO) {
                            PolicySyncManager.resolveActiveSession(context.applicationContext, rest)
                        }
                        if (session == null) {
                            isClaimingFounderSlot = false
                            claimErrorMessage = "Sign in to your account first to claim your Founder Pass slot."
                            return@launch
                        }
                        if (optIn) {
                            val claimResult = withContext(Dispatchers.IO) {
                                rest.claimFounderSupporterSlot(session)
                            }
                            isClaimingFounderSlot = false
                            claimResult.onSuccess { claimedHandle ->
                                val displayHandle = claimedHandle.ifBlank { accountUsername }
                                preferencesLoader.grantFounderPass(
                                    supporterName = displayHandle,
                                    optInPublic = true,
                                    durationDays = 90
                                )
                                isFounderActive = true
                                isFounderBadgeUnlocked = true
                                isEligible = false
                                supporterName = displayHandle
                                showClaimSheet = false
                                val refreshed = withContext(Dispatchers.IO) {
                                    fetchFoundersFromNetwork(context)
                                }
                                if (refreshed.isNotEmpty()) supporters = refreshed
                            }.onFailure { err ->
                                claimErrorMessage = err.message ?: "Could not claim Founder Pass slot."
                            }
                        } else {
                            withContext(Dispatchers.IO) {
                                rest.setFounderWallVisibility(session, false)
                            }
                            isClaimingFounderSlot = false
                            preferencesLoader.grantFounderPass(
                                supporterName = accountUsername,
                                optInPublic = false,
                                durationDays = 90
                            )
                            isFounderActive = true
                            isFounderBadgeUnlocked = true
                            isEligible = false
                            supporterName = accountUsername
                            showClaimSheet = false
                        }
                    }
                } else {
                    preferencesLoader.grantFounderPass(
                        supporterName = accountUsername,
                        optInPublic = false,
                        durationDays = 90
                    )
                    isFounderActive = true
                    isFounderBadgeUnlocked = true
                    isEligible = false
                    supporterName = accountUsername
                    showClaimSheet = false
                }
            },
            onDismiss = {
                claimErrorMessage = null
                showClaimSheet = false
            }
        )
    }
}

@Composable
private fun JourneyHeroCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Our Story & Vision",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "From open-source idea to distraction shield",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Modern tech products are deliberately designed to capture attention and monetize human vulnerability. AmniShield was created as an antidote: a transparent, offline-first shield that restores autonomy, focus, and digital peace.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PersonalFounderCard(
    supporterName: String,
    expiryTimeMs: Long
) {
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()) }
    val expiryText = if (expiryTimeMs > 0) dateFormat.format(Date(expiryTimeMs)) else "90 Days"
    val now = remember { System.currentTimeMillis() }
    val isStillInTrial = expiryTimeMs > now
    val statusText = if (isStillInTrial) "ACTIVE" else "FOUNDER"
    val description = if (isStillInTrial) {
        "Thank you for supporting AmniShield. Your Founder Pass unlocks all PIN barriers, strict anti-uninstall protection, and the exclusive Founder Obsidian Gold theme until $expiryText."
    } else {
        "Thank you for being an early pioneer of AmniShield. Your Founder Obsidian Gold theme and verified supporter badge remain permanently active."
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFFE5B842).copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Color(0xFFE5B842).copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.WorkspacePremium,
                        contentDescription = "Founder",
                        tint = Color(0xFFE5B842),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "FOUNDING SUPPORTER",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE5B842),
                        letterSpacing = 1.1.sp
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFFE5B842).copy(alpha = 0.2f)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFE5B842),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = supporterName,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun FoundersProgramInfoCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.MilitaryTech,
                    contentDescription = null,
                    tint = Color(0xFFE5B842),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Pre-Registration Milestone",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "The Founder Pass, security suite trial, and supporter badges were awarded as an exclusive pre-registration reward to our early pioneers who joined AmniShield before official launch. The Founding Supporters Wall below permanently commemorates their dedication to our mission.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ClaimFounderInvitationCard(
    onClaimClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.MilitaryTech,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Pre-Registration Reward Available",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "You are recognized as an early pre-registered supporter. Claim your complimentary 3 months of Full Premium protection, Founder Obsidian theme, and verified Founder badge.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onClaimClick,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Claim 3-Month Founder Pass", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun JourneyPillarCard(
    icon: ImageVector,
    title: String,
    description: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SupporterWallItem(supporter: FoundingSupporter) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFE5B842).copy(alpha = 0.15f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        val badgeLabel = when {
                            supporter.isSeedDeveloper -> "DEV"
                            supporter.buyerRank != null -> "#${supporter.buyerRank}"
                            else -> "#${supporter.id}"
                        }
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE5B842)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val label = if (!supporter.isSeedDeveloper && !supporter.handle.startsWith("@")) {
                            "@${supporter.handle}"
                        } else {
                            supporter.handle
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(
                            imageVector = Icons.Outlined.WorkspacePremium,
                            contentDescription = "Founder Badge",
                            tint = Color(0xFFE5B842),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Joined ${supporter.joinedDate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xFFE5B842).copy(alpha = 0.12f),
                border = BorderStroke(0.5.dp, Color(0xFFE5B842).copy(alpha = 0.3f))
            ) {
                Text(
                    text = supporter.tier,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFE5B842),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

private fun loadFoundingSupporters(context: Context): List<FoundingSupporter> {
    // 1. Try to load from cached file in app internal storage (offline synced copy)
    try {
        val cacheFile = File(context.filesDir, "founders_cache.json")
        if (cacheFile.exists() && cacheFile.length() > 0) {
            val jsonString = cacheFile.readText()
            val list = parseFoundersJson(jsonString)
            if (list.isNotEmpty()) return list
        }
    } catch (_: Exception) {}

    // 2. Fall back to bundled immutable assets/founders.json
    return try {
        val jsonString = context.assets.open("founders.json").bufferedReader().use { it.readText() }
        parseFoundersJson(jsonString)
    } catch (_: Exception) {
        listOf(
            FoundingSupporter(1, "Al-Haq Team", "2026-08-01", "Founder", isSeedDeveloper = true),
            FoundingSupporter(2, "Habibur Rahman", "2026-08-10", "Core Architect", isSeedDeveloper = true)
        )
    }
}

private fun parseFoundersJson(jsonString: String): List<FoundingSupporter> {
    return try {
        val jsonArray = JSONArray(jsonString)
        val list = mutableListOf<FoundingSupporter>()
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            val resolvedName = obj.optString("username").takeIf { it.isNotBlank() }
                ?: obj.optString("handle", "Anonymous Supporter")
            val isSeed = obj.optBoolean("is_seed_developer", obj.optInt("id", i + 1) <= 2)
            val rank = if (obj.has("buyer_rank") && !obj.isNull("buyer_rank")) obj.optInt("buyer_rank") else null
            list.add(
                FoundingSupporter(
                    id = obj.optInt("id", i + 1),
                    handle = resolvedName,
                    joinedDate = obj.optString("joined_date", "2026-08"),
                    tier = obj.optString("tier", "Founder"),
                    isSeedDeveloper = isSeed,
                    buyerRank = rank
                )
            )
        }
        list
    } catch (e: Exception) {
        emptyList()
    }
}

private suspend fun fetchFoundersFromNetwork(context: Context): List<FoundingSupporter> {
    return try {
        val anonKey = SupabaseRest.ANON_KEY
        if (anonKey.isBlank()) return emptyList()
        val url = java.net.URL("${SupabaseRest.BASE_URL}/rest/v1/founding_supporters_public?select=id,username,joined_date,tier,is_seed_developer,buyer_rank&order=id.asc")
        val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Accept", "application/json")
        }
        if (conn.responseCode == 200) {
            val jsonString = conn.inputStream.bufferedReader().use { it.readText() }
            val list = parseFoundersJson(jsonString)
            if (list.isNotEmpty()) {
                File(context.filesDir, "founders_cache.json").writeText(jsonString)
                return list
            }
        }
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}
