package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ExpiryStatus
import com.example.ui.theme.LocalStatusColors

@Composable
fun ExpiryStatusTag(
    status: ExpiryStatus,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalStatusColors.current
    val (labelRes, bg, fg) = when (status) {
        ExpiryStatus.EXPIRED -> Triple(
            R.string.expiry_expired,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        ExpiryStatus.EXPIRES_SOON -> Triple(
            R.string.expiry_soon,
            statusColors.warningContainer,
            statusColors.onWarningContainer,
        )
        ExpiryStatus.NONE, ExpiryStatus.VALID -> return
    }

    Text(
        text = stringResource(labelRes),
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        modifier = modifier
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
