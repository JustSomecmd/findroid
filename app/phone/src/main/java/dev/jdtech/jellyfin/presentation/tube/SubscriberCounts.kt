package dev.jdtech.jellyfin.presentation.tube

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaSubscriberCounts

/** The media coordinator's subscriber counts to show, by channel ID ([TaSubscriberCounts]). */
val LocalSubscriberCounts = compositionLocalOf<Map<String, Long>> { emptyMap() }

/** This channel's subscribers: as the coordinator has them in [counts], else TubeArchivist. */
fun TaChannel.subscribers(counts: Map<String, Long>): Long? = counts[id] ?: subs

/** "251K subscribers", or null when they aren't known. */
@Composable
fun subscribersText(channel: TaChannel): String? =
    channel.subscribers(LocalSubscriberCounts.current)?.let {
        stringResource(CoreR.string.ta_subscribers, formatCount(it))
    }
