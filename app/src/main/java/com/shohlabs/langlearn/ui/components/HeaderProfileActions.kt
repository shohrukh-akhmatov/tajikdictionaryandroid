package com.shohlabs.langlearn.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.R

/** Persistent header action surfacing Profile ("You") across top-level tabs. */
@Composable
fun HeaderProfileActions(
    onOpenYou: () -> Unit,
    isChildProfile: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (!isChildProfile) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onOpenYou),
        ) {
            Icon(
                Icons.Outlined.Person,
                contentDescription = stringResource(R.string.tab_you),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(6.dp).size(18.dp),
            )
        }
    }
}
