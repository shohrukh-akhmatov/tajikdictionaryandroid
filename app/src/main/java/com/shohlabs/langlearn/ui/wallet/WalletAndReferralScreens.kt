package com.shohlabs.langlearn.ui.wallet

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WorkspacePremium
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.billing.BillingManager
import com.shohlabs.langlearn.data.cloud.ReferralSummary
import com.shohlabs.langlearn.data.cloud.SupabaseSyncClient
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.ui.components.AppCard
import com.shohlabs.langlearn.ui.components.SectionHeader
import com.shohlabs.langlearn.ui.theme.LocalExtendedColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    userData: UserDataRepository,
    settings: SettingsRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val balance by userData.coinBalance.collectAsStateWithLifecycle(initialValue = 0)
    val transactions by userData.coinTransactions.collectAsStateWithLifecycle(initialValue = emptyList())
    val adsRemoved by settings.adsRemovedEffective.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.wallet_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "balance_hero") {
                AppCard(borderColor = LocalExtendedColors.current.accentAmber.copy(alpha = 0.4f)) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                Icons.Filled.MonetizationOn,
                                contentDescription = null,
                                tint = LocalExtendedColors.current.accentAmber,
                                modifier = Modifier.size(32.dp),
                            )
                            Text(
                                stringResource(R.string.wallet_balance, balance),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            stringResource(R.string.wallet_how_to_earn),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "perks") {
                AppCard {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Optional Coin Perks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Hints 2 & 3 cost 5 coins during drills. Hint 1 and explanations are always free.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            enabled = balance >= 40 && !adsRemoved,
                            onClick = {
                                scope.launch {
                                    val ok = BillingManager.activate24hAdFreeWithCoins(userData, settings)
                                    Toast.makeText(
                                        context,
                                        if (ok) "Ad-Free unlocked!" else "Need 40 coins",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(if (adsRemoved) "Ad-Free Active ✓" else "24h Ad-Free Pass (40 coins)")
                        }
                    }
                }
            }

            item(key = "ledger_header") {
                SectionHeader(title = "Recent activity")
            }

            if (transactions.isEmpty()) {
                item(key = "empty_ledger") {
                    Text(
                        "Finish a practice round or invite a learner to see coin history here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(transactions, key = { it.id }) { tx ->
                    AppCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tx.reason, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(tx.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                text = if (tx.amount >= 0) "+${tx.amount}" else "${tx.amount}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (tx.amount >= 0) LocalExtendedColors.current.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferralScreen(
    settings: SettingsRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val savedCode by settings.referralCode.collectAsStateWithLifecycle(initialValue = "")
    val referredBy by settings.referredByCode.collectAsStateWithLifecycle(initialValue = "")
    var summary by remember { mutableStateOf<ReferralSummary?>(null) }
    var friendCodeInput by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(savedCode) {
        val inst = settings.getOrCreateInstallId()
        val remote = SupabaseSyncClient.getOrCreateReferralCode(inst)
        if (remote != null && remote.code.isNotBlank()) {
            summary = remote
            settings.setReferralCode(remote.code)
        } else if (savedCode.isBlank()) {
            val fallback = "ZAB-" + inst.replace("-", "").take(6).uppercase()
            settings.setReferralCode(fallback)
        }
    }

    val activeCode = summary?.code?.takeIf { it.isNotBlank() } ?: savedCode.ifBlank { "ZAB-FRIEND" }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.referral_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppCard {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.CardGiftcard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(activeCode, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        stringResource(R.string.referral_rule),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (summary != null) {
                        Text(
                            "Qualified invites: ${summary!!.qualifiedCount} · Pending: ${summary!!.pendingCount}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Button(
                        onClick = {
                            val url = com.shohlabs.langlearn.core.AppLinks.referralUrl(activeCode)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Learn Tajik, Uzbek, Russian & English offline with ZABONOMUZ! Use code $activeCode: $url")
                            }
                            context.startActivity(Intent.createChooser(share, context.getString(R.string.share)))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.share))
                    }
                }
            }

            AppCard {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Have a friend's invite code?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (referredBy.isNotBlank()) {
                        Text(
                            "Linked code: $referredBy (finish 5 prompts to unlock 30 coins)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalExtendedColors.current.success,
                        )
                    } else {
                        OutlinedTextField(
                            value = friendCodeInput,
                            onValueChange = { friendCodeInput = it.uppercase() },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("ZAB-XXXXXX") },
                        )
                        OutlinedButton(
                            enabled = friendCodeInput.trim().length >= 4 && friendCodeInput.trim() != activeCode,
                            onClick = {
                                val entered = friendCodeInput.trim()
                                scope.launch {
                                    settings.setReferredByCode(entered)
                                    val inst = settings.getOrCreateInstallId()
                                    SupabaseSyncClient.trackReferralEvent(entered, inst, "pending_install")
                                    Toast.makeText(context, "Invite code saved! Finish 5 practice prompts to qualify.", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.submit))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlusPaywallSheet(
    settings: SettingsRepository,
    onDismiss: () -> Unit,
) {
    val plusActive by settings.plusActive.collectAsStateWithLifecycle(initialValue = false)
    val adsRemoved by settings.adsRemovedEffective.collectAsStateWithLifecycle(initialValue = false)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = LocalActivity.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.plus_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            Text(
                stringResource(R.string.plus_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlusBenefitRow("Free forever: 100% offline dictionary, unlimited SRS & Hint 1")
                    HorizontalDivider(thickness = 0.5.dp)
                    PlusBenefitRow("Plus: Zero banner & interstitial ads anywhere")
                    PlusBenefitRow("Plus: Larger AI assistant quota & exam packs")
                    PlusBenefitRow("Plus: Family plan supports up to 3 learners")
                }
            }

            com.shohlabs.langlearn.billing.PlusProduct.entries.forEach { product ->
                Button(
                    enabled = !(if (product.grantsPlus) plusActive else adsRemoved),
                    onClick = {
                        scope.launch {
                            val ok = if (activity != null) {
                                BillingManager.launchPurchase(activity, product, settings)
                            } else {
                                false
                            }
                            Toast.makeText(
                                context,
                                if (ok) "Activated ${product.title}" else "Play Store billing unavailable on this device",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("${product.title} — ${product.priceDisplay}")
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = {
                    scope.launch {
                        val restored = BillingManager.restorePurchases(settings, context)
                        Toast.makeText(
                            context,
                            if (restored) "Entitlement active" else "No purchases found",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }) {
                    Text(stringResource(R.string.plus_restore))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.game_done))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PlusBenefitRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = LocalExtendedColors.current.success, modifier = Modifier.size(16.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
