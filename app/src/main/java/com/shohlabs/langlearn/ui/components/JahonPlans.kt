package com.shohlabs.langlearn.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.billing.BillingManager
import com.shohlabs.langlearn.billing.PlanOffer
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansButton(settings: SettingsRepository, label: String = stringResource(R.string.jahon_plans)) {
    val profile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    if (profile?.isChild != false) {
        Text(stringResource(R.string.plans_parent))
        return
    }
    var open by remember { mutableStateOf(false) }
    Button(onClick = { open = true }) { Text(label) }
    if (!open) return
    val activity = LocalActivity.current ?: return
    val scope = rememberCoroutineScope()
    val current by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val lifetime by settings.adsRemoved.collectAsStateWithLifecycle(initialValue = false)
    var offers by remember { mutableStateOf<List<PlanOffer>?>(null) }
    var status by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(activity) { offers = BillingManager.offers(activity, settings) }
    ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.jahon_plans), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.plan_free))
            for (tier in listOf(StudyPlan.AD_FREE, StudyPlan.PLUS, StudyPlan.PRO)) {
                HorizontalDivider()
                Text(when (tier) {
                    StudyPlan.AD_FREE -> stringResource(R.string.plan_ad_free)
                    StudyPlan.PLUS -> "Jahon Plus"
                    else -> "Jahon Pro"
                }, style = MaterialTheme.typography.titleLarge)
                if (tier == StudyPlan.AD_FREE && !BuildConfig.ADS_ENABLED) {
                    Text(stringResource(R.string.plan_no_ads))
                    continue
                }
                if (tier == StudyPlan.PLUS) Text(stringResource(R.string.plan_plus))
                if (tier == StudyPlan.PRO) Text(stringResource(R.string.plan_pro))
                if (current >= tier || (tier == StudyPlan.AD_FREE && lifetime)) {
                    Text(stringResource(R.string.plan_included), color = MaterialTheme.colorScheme.primary)
                    continue
                }
                val available = offers?.filter { it.product.plan == tier }
                if (available == null) LinearProgressIndicator()
                else if (available.isEmpty()) Text(stringResource(R.string.plan_unavailable))
                else for (offer in available) {
                    OutlinedButton(
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            busy = true
                            scope.launch {
                                status = if (BillingManager.launchPurchase(activity, offer, settings)) 0 else R.string.plan_unavailable
                                busy = false
                            }
                        },
                    ) {
                        Text(stringResource(if (offer.product.yearly) R.string.plan_year else R.string.plan_month, offer.price))
                    }
                }
            }
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    status = if (BillingManager.restorePurchases(settings, activity)) R.string.plan_refreshed else R.string.plan_unavailable
                    busy = false
                }
            }) { Text(stringResource(R.string.plan_restore)) }
            if (status != 0) Text(stringResource(status))
        }
    }
}
