package com.shohlabs.langlearn.ui.reader

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.StudyAccessPolicy
import com.shohlabs.langlearn.domain.model.StudyAllowance
import com.shohlabs.langlearn.ui.responsive.Text

@Composable
fun ReaderAllowanceLabel(
    settings: SettingsRepository,
    modifier: Modifier = Modifier,
) {
    val left by settings.remainingAllowanceFlow(StudyAllowance.TRANSLATIONS)
        .collectAsStateWithLifecycle(initialValue = StudyAllowance.TRANSLATIONS.dailyBaseLimit)
    Text(
        text = if (StudyAccessPolicy.isStudyUnlimited || left == Int.MAX_VALUE) stringResource(R.string.plan_unlimited) else stringResource(R.string.reader_allowance_left_fmt, left),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}
