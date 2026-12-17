package com.shohlabs.langlearn.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import com.shohlabs.langlearn.ui.responsive.Button
import com.shohlabs.langlearn.ui.responsive.FilterChip
import androidx.compose.material3.Icon
import com.shohlabs.langlearn.data.settings.AppLanguage
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.RoutineAnchor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository

private const val STEP_COUNT = 4

/**
 * First-launch 4-page swipeable intro:
 * offline dictionary (with Tajik/Uzbek/Russian/English pairs) → routine anchor → practice → progress.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    settings: SettingsRepository,
    onFinish: (startPlacement: Boolean) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { STEP_COUNT + 1 })
    val step = pagerState.currentPage.coerceAtMost(STEP_COUNT - 1)
    val scope = rememberCoroutineScope()
    var finished by remember { mutableStateOf(false) }
    var selectedAnchor by remember { mutableStateOf(RoutineAnchor.EVENING) }
    var selectedMode by remember { mutableStateOf(DictionaryMode.TJ_EN) }

    val finishOnboarding: () -> Unit = {
        if (!finished) {
            finished = true
            onFinish(false)
        }
    }
    val finishWithPlacement: () -> Unit = {
        if (!finished) {
            finished = true
            onFinish(true)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage >= STEP_COUNT) {
            finishOnboarding()
        }
    }

    val goToStep: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, STEP_COUNT - 1)
        scope.launch { pagerState.animateScrollToPage(clamped) }
    }
    val next: () -> Unit = { goToStep(pagerState.currentPage + 1) }

    BackHandler(enabled = step > 0) { goToStep(step - 1) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step > 0) {
                    IconButton(onClick = { goToStep(step - 1) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = finishOnboarding) {
                    Text(stringResource(R.string.onboarding_skip), fontWeight = FontWeight.SemiBold)
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = true,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) { current ->
                if (current >= STEP_COUNT) {
                    Box(modifier = Modifier.fillMaxSize())
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 520.dp)
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            when (current) {
                                0 -> {
                                    IntroSlide(
                                        icon = Icons.AutoMirrored.Filled.MenuBook,
                                        title = stringResource(R.string.onboarding_slide1_title),
                                        subtitle = "Тоҷикӣ · Oʻzbekcha · Русский · English",
                                        description = stringResource(R.string.onboarding_slide1_desc),
                                        actionLabel = stringResource(R.string.onboarding_next),
                                        onAction = next,
                                    )
                                }
                                1 -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Spacer(Modifier.weight(1f))
                                        Box(
                                            modifier = Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                        }
                                        Text(stringResource(R.string.anchor_prompt_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            DictionaryMode.entries.forEach { option ->
                                                FilterChip(
                                                    selected = selectedMode == option,
                                                    onClick = {
                                                        selectedMode = option
                                                        scope.launch {
                                                            if (option.base == com.shohlabs.langlearn.domain.model.Language.UZBEK) {
                                                                AppLanguage.apply(AppLanguage.UZBEK)
                                                                settings.setAppLanguage(AppLanguage.UZBEK)
                                                            }
                                                            settings.setMode(option)
                                                            settings.setStudyMode(option)
                                                        }
                                                    },
                                                    label = { Text(option.title) },
                                                )
                                            }
                                        }
                                        RoutineAnchor.entries.forEach { anchor ->
                                            val label = when (anchor) {
                                                RoutineAnchor.MORNING_TEA -> stringResource(R.string.anchor_morning_tea)
                                                RoutineAnchor.COMMUTE -> stringResource(R.string.anchor_commute)
                                                RoutineAnchor.LUNCH -> stringResource(R.string.anchor_lunch)
                                                RoutineAnchor.EVENING -> stringResource(R.string.anchor_evening)
                                            }
                                            FilterChip(
                                                selected = selectedAnchor == anchor,
                                                onClick = {
                                                    selectedAnchor = anchor
                                                    scope.launch { settings.setRoutineAnchor(anchor.code) }
                                                },
                                                label = { Text(label) },
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Button(onClick = next, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                                            Text(stringResource(R.string.onboarding_next), fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                2 -> IntroSlide(
                                    icon = Icons.Filled.SportsEsports,
                                    title = stringResource(R.string.onboarding_slide2_title),
                                    subtitle = null,
                                    description = stringResource(R.string.onboarding_slide2_desc),
                                    actionLabel = stringResource(R.string.onboarding_next),
                                    onAction = next,
                                )
                                else -> IntroSlide(
                                    icon = Icons.Filled.Star,
                                    title = stringResource(R.string.onboarding_slide3_title),
                                    subtitle = null,
                                    description = stringResource(R.string.onboarding_slide3_desc),
                                    actionLabel = stringResource(R.string.onboarding_get_started),
                                    onAction = finishOnboarding,
                                    secondaryActionLabel = stringResource(R.string.onboarding_take_placement),
                                    onSecondaryAction = finishWithPlacement,
                                )
                            }
                        }
                    }
                }
            }

            PageDots(step = step, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp))
        }
    }
}

@Composable
private fun ColumnScope.IntroSlide(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Text(
            description,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
    Button(
        onClick = onAction,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Text(actionLabel, style = MaterialTheme.typography.titleMedium)
    }
    if (secondaryActionLabel != null && onSecondaryAction != null) {
        TextButton(onClick = onSecondaryAction, modifier = Modifier.fillMaxWidth()) {
            Text(secondaryActionLabel, style = MaterialTheme.typography.titleSmall)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PageDots(step: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(STEP_COUNT) { index ->
            val width by animateDpAsState(if (index == step) 20.dp else 8.dp, label = "dot$index")
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (index == step) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
            )
        }
    }
}
