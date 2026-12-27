package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiDownloadEntry
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiEpisodeNumber
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiTaVideo
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProgress
import dev.jdtech.jellyfin.jrwi.inShowOrder
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.film.DownloadMenuButton
import dev.jdtech.jellyfin.presentation.film.VideoDownloadRow
import dev.jdtech.jellyfin.presentation.film.bytesOnPhone
import dev.jdtech.jellyfin.presentation.film.components.DownloadRow
import dev.jdtech.jellyfin.presentation.film.formatLength
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.formatBytes
import kotlin.math.roundToInt

/**
 * A JRWI download as Downloads lists it: a video through Jellyfin, or what the archiver gave, an
 * episode's audio or a post to read.
 */
sealed interface JrwiDownloadCard {
    val key: String

    /** The JRWI item kept with it, for its show, tabs and season; null when the app hasn't one. */
    val jrwi: JrwiItem?

    /** How many bytes it takes on the phone; null when unknown. */
    val bytes: Long?

    /** [jrwi] is the item kept with the video, when the app has it. */
    data class Video(val item: FindroidItem, override val jrwi: JrwiItem? = null) :
        JrwiDownloadCard {
        override val key: String
            get() = item.id.toString()

        override val bytes: Long?
            get() = item.bytesOnPhone().takeIf { it > 0 }
    }

    data class Kept(val entry: JrwiDownloadEntry) : JrwiDownloadCard {
        override val key: String
            get() = "kept:" + entry.download.itemId

        override val jrwi: JrwiItem?
            get() = entry.item

        override val bytes: Long?
            get() = entry.download.size
    }
}

/**
 * One show's downloads, its videos, audio and posts together, oldest first. [showId] is the
 * archiver's ID for it, from the items kept with its downloads; null when none has one.
 */
data class JrwiShowDownloads(
    val name: String,
    val cards: List<JrwiDownloadCard>,
    val showId: String? = null,
)

/**
 * JRWI's downloads by show, as TubeArchivist's are by channel: the shows in [showOrder], the
 * archiver's, as Shows lists them, each with its numbered episodes first from the oldest on, an
 * episode's video before its audio, then the rest, oldest first. [other] names the posts without a
 * show. A video's watched mark and bar show how far the archive has it played ([videoWatch], by
 * episode ID), as its page does, in place of the position kept with its Jellyfin download.
 * TubeArchivist's downloads of JRWI episodes ([tubeArchivist], by episode ID) go under their show
 * with their number, which Jellyfin doesn't know them by, as it files them under the channel.
 * [videoItems] gives the item kept with each video, by episode ID, and [showNames] the shows'
 * names, by ID.
 */
fun jrwiDownloadsByShow(
    videos: List<FindroidItem>,
    kept: List<JrwiDownloadEntry>,
    other: String,
    videoWatch: Map<String, JrwiProgress>,
    tubeArchivist: Map<String, JrwiTaVideo>,
    videoItems: Map<String, JrwiItem>,
    showNames: Map<String, String>,
    showOrder: List<String>,
): List<JrwiShowDownloads> {
    data class Sorted(
        val number: JrwiEpisodeNumber?,
        val second: Boolean,
        val title: String,
        val date: String?,
    )
    // Each card goes under its show's ID, which the archiver gives every item from its post's tags,
    // so a version's name for the show (Jellyfin's series, the name kept with a download, or none
    // at all) can't split a show or send it to Other posts. A card known only by a name goes under
    // the show of that name when one has it, else under the name.
    val idsByName = showNames.entries.associate { (id, name) -> name.trim().lowercase() to id }
    val names = mutableMapOf<String, String>()
    val byShow = mutableMapOf<String, MutableList<Pair<Sorted, JrwiDownloadCard>>>()
    fun add(showId: String?, name: String?, sorted: Sorted, card: JrwiDownloadCard) {
        val named = name?.trim()?.takeIf { it.isNotEmpty() }
        val id =
            showId?.takeIf { it.isNotBlank() && it != OTHER_SHOW }
                ?: named?.let { idsByName[it.lowercase()] }
        val key =
            when {
                id != null -> "id:$id"
                named != null -> "name:${named.lowercase()}"
                else -> OTHER_KEY
            }
        val shown = id?.let { showNames[it] } ?: named
        if (shown != null) names.putIfAbsent(key, shown)
        byShow.getOrPut(key) { mutableListOf() }.add(sorted to card)
    }
    videos.forEach { item ->
        val episode = item as? FindroidEpisode
        val fromTa = episode?.let { tubeArchivist[it.id.toString()] }
        // Season 0 holds the specials, which the archiver doesn't number as episodes
        val number =
            if (fromTa != null) fromTa.number
            else
                episode
                    ?.takeIf { it.parentIndexNumber > 0 }
                    ?.let { JrwiEpisodeNumber(it.parentIndexNumber, it.indexNumber) }
        val watch = episode?.let { videoWatch[it.id.toString()] }
        val shown = if (episode != null && watch != null) episode.playedAs(watch) else item
        val jrwi = videoItems[item.id.toString()]
        add(
            showId = jrwi?.show ?: fromTa?.showId,
            name = if (fromTa != null) fromTa.showName else episode?.seriesName,
            sorted =
                Sorted(
                    number = number,
                    second = false,
                    title = fromTa?.title ?: item.name,
                    date = jrwi?.date,
                ),
            card = JrwiDownloadCard.Video(shown, jrwi),
        )
    }
    // Those still to come are in the queue at the top, until they're on the phone
    kept
        .filter { it.download.done }
        .forEach { entry ->
            add(
                showId = entry.item?.show ?: entry.download.showId,
                name = entry.download.showName,
                sorted =
                    Sorted(
                        number = entry.number,
                        second = true,
                        title = entry.download.title,
                        date = entry.item?.date,
                    ),
                card = JrwiDownloadCard.Kept(entry),
            )
        }
    val order =
        compareBy<Pair<Sorted, JrwiDownloadCard>>(
            { it.first.number == null },
            { it.first.number?.season ?: 0 },
            { it.first.number?.episode ?: 0 },
            // Numbered, the video and the audio of one episode, whatever their dates
            { if (it.first.number == null) it.first.date ?: NO_DATE else "" },
            { if (it.first.number == null) it.first.title.lowercase() else "" },
            { it.first.second },
        )
    fun downloadsOf(key: String, cards: List<Pair<Sorted, JrwiDownloadCard>>): JrwiShowDownloads {
        val sorted = cards.sortedWith(order).map { it.second }
        return JrwiShowDownloads(
            name = names[key] ?: other,
            cards = sorted,
            showId =
                key.removePrefix("id:").takeIf { key.startsWith("id:") }
                    ?: sorted.firstNotNullOfOrNull { it.jrwi?.show },
        )
    }
    // Posts without a show come last, as on Shows
    val withoutShow = byShow.remove(OTHER_KEY)
    return byShow
        .map { (key, cards) -> downloadsOf(key, cards) }
        .sortedWith(inShowOrder(showOrder, { it.showId }, { it.name })) +
        listOfNotNull(withoutShow?.let { downloadsOf(OTHER_KEY, it) })
}

// The archiver's show for items without one
private const val OTHER_SHOW = "other"
private const val OTHER_KEY = "other"

// Sorts after every date, for what has none
private const val NO_DATE = "~"

/** The episode as far played as [watch] says, in the video's timeline. */
private fun FindroidEpisode.playedAs(watch: JrwiProgress): FindroidEpisode =
    copy(
        played = watch.finished,
        playbackPositionTicks =
            if (watch.finished) 0L else (watch.position * TICKS_PER_SECOND).toLong(),
    )

private const val TICKS_PER_SECOND = 10_000_000.0

/**
 * A JRWI download as a row of its show's on Downloads: a video as the other downloads, an audio or
 * a post with a mark that says so. Its menu takes it off the phone, and for a video has what every
 * video's has.
 */
@Composable
fun JrwiDownloadRow(
    card: JrwiDownloadCard,
    showName: String,
    onVideoClick: (FindroidItem) -> Unit,
    onVideoDelete: (FindroidItem) -> Unit,
    onPostClick: (postId: Long) -> Unit,
    onRemove: (itemId: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val size = card.bytes?.let { formatBytes(it) }
    when (card) {
        is JrwiDownloadCard.Video -> {
            val item = card.item
            val length =
                (card.jrwi?.video?.duration?.times(1000)?.toLong()
                        ?: item.runtimeTicks.takeIf { it > 0 }?.div(10_000))
                    ?.let { formatLength(it) }
            VideoDownloadRow(
                item = item,
                title = card.jrwi?.title?.takeIf { it.isNotBlank() } ?: item.name,
                size = size,
                length = length,
                onClick = { onVideoClick(item) },
                onDelete = { onVideoDelete(item) },
                modifier = modifier,
                jrwi = card.jrwi,
                showName = showName,
            )
        }
        is JrwiDownloadCard.Kept -> {
            val entry = card.entry
            val download = entry.download
            val watch = entry.watch
            var menuOpen by remember { mutableStateOf(false) }
            val length = entry.item?.audio?.duration?.let { formatLength((it * 1000).toLong()) }
            DownloadRow(
                title = download.title,
                detail = size,
                length = length,
                onClick = { onPostClick(download.pagePostId) },
                onLongClick = { menuOpen = true },
                picture = { modifier -> KeptPicture(entry, 28.dp, modifier) },
                modifier = modifier,
                played =
                    watch
                        ?.takeIf { !it.finished && it.position > 0 }
                        ?.duration
                        ?.takeIf { it > 0 }
                        ?.let { (watch.position / it).toFloat() },
                watched = watch?.finished == true,
                badges = {
                    Icon(
                        painter = painterResource(entry.icon),
                        contentDescription = entry.kind(),
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(16.dp),
                    )
                },
                menu = {
                    Box {
                        DownloadMenuButton(onClick = { menuOpen = true })
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(CoreR.string.jrwi_download_remove)) },
                                onClick = {
                                    menuOpen = false
                                    onRemove(download.itemId)
                                },
                            )
                        }
                    }
                },
            )
        }
    }
}

/** Headphones for an episode's audio, a page for a post to read. */
private val JrwiDownloadEntry.icon: Int
    get() = if (download.isAudio) CoreR.drawable.ic_headphones else CoreR.drawable.ic_file_text

@Composable
private fun JrwiDownloadEntry.kind(): String =
    stringResource(if (download.isAudio) CoreR.string.jrwi_audio else CoreR.string.jrwi_post)

/** A download's picture on the phone, or its mark while it has none. */
@Composable
private fun KeptPicture(entry: JrwiDownloadEntry, iconSize: Dp, modifier: Modifier = Modifier) {
    if (entry.picture != null) {
        AsyncImage(
            model = entry.picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(contentAlignment = Alignment.Center, modifier = modifier) {
            Icon(
                painter = painterResource(entry.icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * JRWI's downloads still to come, for the queue at the top of Downloads: the one downloading first,
 * then those waiting in the queue's order, then those that failed.
 */
fun jrwiQueued(entries: List<JrwiDownloadEntry>): List<JrwiDownloadEntry> =
    entries
        .filter { !it.download.done }
        .sortedWith(
            compareBy<JrwiDownloadEntry>({
                    when {
                        it.download.failed -> 2
                        it.progress != null -> 0
                        else -> 1
                    }
                })
                .thenBy { it.download.addedAt }
        )

/**
 * An episode's audio or a post in the queue at the top of Downloads, as the video downloads there
 * are: its picture, title, show, and how it's going, with a bar while it downloads. A tap opens its
 * page, where it's tried again or removed.
 */
@Composable
fun JrwiQueueRow(entry: JrwiDownloadEntry, onClick: () -> Unit) {
    val download = entry.download
    val progress = entry.progress
    val status =
        when {
            download.failed -> stringResource(CoreR.string.download_failed)
            progress != null ->
                stringResource(CoreR.string.download_downloading) +
                    " · ${(progress * 100).roundToInt()}%"
            else -> stringResource(CoreR.string.download_queued)
        }
    Row(
        modifier =
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeptPicture(
            entry = entry,
            iconSize = 24.dp,
            modifier =
                Modifier.height(64.dp)
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(MaterialTheme.spacings.medium))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
        ) {
            Text(
                text = download.title.ifBlank { entry.kind() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            download.showName
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    Text(
                        text = it,
                        modifier = Modifier.alpha(0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            Text(
                text = status,
                color =
                    if (download.failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                // Digits of equal width, so the line doesn't shift as the numbers change
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            )
            if (progress != null && !download.failed) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
