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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shohlabs.langlearn.BuildConfig
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.billing.BillingManager
import com.shohlabs.langlearn.billing.AdultBillingVisit
import com.shohlabs.langlearn.billing.PlanOffer
import com.shohlabs.langlearn.data.referrals.LocalReferralService
import com.shohlabs.langlearn.data.referrals.ReferralConsentGate
import com.shohlabs.langlearn.data.referrals.ReferralWire
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.StudyPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansButton(settings: SettingsRepository, label: String = stringResource(R.string.jahon_plans)) {
    if (!BuildConfig.PLAY_BILLING_ENABLED) return
    val owner by settings.generalLearningOwnership.collectAsStateWithLifecycle(initialValue = null)
    val frame by settings.practicePresentation.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var mount by remember(settings, activity, lifecycle) { mutableStateOf(Any()) }
    var opened by remember(settings, activity, lifecycle) { mutableStateOf<AdultBillingVisit?>(null) }

    fun closeVisit(visit: AdultBillingVisit? = opened) {
        visit?.close()
        if (opened === visit) {
            opened = null
            mount = Any()
        }
    }

    DisposableEffect(settings, activity, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) closeVisit()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            closeVisit()
        }
    }
    LaunchedEffect(owner, frame, opened) {
        val visit = opened ?: return@LaunchedEffect
        if (!visit.permits(owner, settings.practicePresentation.value)) closeVisit(visit)
    }
    LaunchedEffect(settings, frame) {
        settings.refreshPracticePresentation()
    }

    val renderedOwner = owner
    val renderedFrame = frame
    @Suppress("StateFlowValueCalledInComposition")
    val liveFrame = settings.practicePresentation.value
    if (renderedOwner == null || renderedOwner.kind != com.shohlabs.langlearn.domain.model.ProfileKind.ADULT ||
        !renderedOwner.registered || liveFrame !== renderedFrame ||
        !renderedFrame.allows(renderedOwner)
    ) {
        Text(stringResource(R.string.plans_parent))
        return
    }
    val mountedActivity = activity ?: return
    val renderedMount = mount
    Button(onClick = {
        if (opened != null) return@Button
        val candidate = AdultBillingVisit(renderedOwner, renderedFrame) {
            mount === renderedMount && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                !mountedActivity.isFinishing && !mountedActivity.isDestroyed
        }
        scope.launch {
            val accepted = candidate.admit(settings) {
                if (opened == null) opened = candidate else candidate.close()
            }
            if (!accepted) candidate.close()
        }
    }) { Text(label) }

    val visit = opened?.takeIf { it.permits(owner, settings.practicePresentation.value) } ?: return
    val current by settings.studyPlan.collectAsStateWithLifecycle(initialValue = StudyPlan.FREE)
    val lifetime by settings.adsRemoved.collectAsStateWithLifecycle(initialValue = false)
    var offers by remember(visit) { mutableStateOf<List<PlanOffer>?>(null) }
    var status by remember(visit) { mutableIntStateOf(0) }
    var busy by remember(visit) { mutableStateOf(false) }
    LaunchedEffect(visit) {
        val result = try {
            BillingManager.offers(mountedActivity, settings, visit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        currentCoroutineContext().ensureActive()
        visit.admit(settings) { offers = result }
    }
    ModalBottomSheet(onDismissRequest = { closeVisit(visit) }) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.jahon_plans), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.plan_free))
            // Informational planned policy when LocalReferralService is null (default);
            // actions remain strictly gated behind ReferralConsentGate.
            val referralService = LocalReferralService.current
            val canActOnReferrals = ReferralConsentGate.canShareOrAccept(
                serviceAvailable = referralService != null,
                ownerRegistered = renderedOwner.registered,
                profileKind = renderedOwner.kind,
                termsShownBeforeAction = true,
                explicitConsentConfirmed = false,
                termsVersion = ReferralWire.TERMS_VERSION,
            )
            Text(stringResource(R.string.referral_planned_terms_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.referral_planned_terms_body), style = MaterialTheme.typography.bodySmall)
            check(!canActOnReferrals || referralService != null)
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
                            if (busy || !visit.permits(owner, settings.practicePresentation.value)) return@OutlinedButton
                            busy = true
                            scope.launch {
                                try {
                                    val launched = BillingManager.launchPurchase(mountedActivity, offer, settings, visit)
                                    currentCoroutineContext().ensureActive()
                                    visit.admit(settings) { status = if (launched) 0 else R.string.plan_unavailable }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    visit.admit(settings) { status = R.string.plan_unavailable }
                                } finally {
                                    busy = false
                                }
                            }
                        },
                    ) {
                        Text(stringResource(if (offer.product.yearly) R.string.plan_year else R.string.plan_month, offer.price))
                    }
                }
            }
            TextButton(enabled = !busy, onClick = {
                if (busy || !visit.permits(owner, settings.practicePresentation.value)) return@TextButton
                busy = true
                scope.launch {
                    try {
                        val restored = BillingManager.restoreFromPlans(settings, mountedActivity, visit)
                        currentCoroutineContext().ensureActive()
                        visit.admit(settings) {
                            status = if (restored) R.string.plan_refreshed else R.string.plan_unavailable
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        visit.admit(settings) { status = R.string.plan_unavailable }
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.plan_restore)) }
            if (status != 0) Text(stringResource(status))
        }
    }
}
