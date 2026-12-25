package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings

/** The app's logo with its name beside it, at the top of the setup's pages and About. */
@Composable
fun AppLogo(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = modifier,
    ) {
        Box(modifier = Modifier.size(72.dp)) {
            Image(
                painter = painterResource(CoreR.drawable.ic_ta_logo_ring),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                painter = painterResource(CoreR.drawable.ic_tubedroid_head),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            text = stringResource(CoreR.string.app_title),
            style = MaterialTheme.typography.displaySmall,
        )
    }
}
