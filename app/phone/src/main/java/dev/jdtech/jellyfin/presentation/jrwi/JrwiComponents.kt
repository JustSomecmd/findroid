package dev.jdtech.jellyfin.presentation.jrwi

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiMessages
import dev.jdtech.jellyfin.jrwi.JrwiItem
import dev.jdtech.jellyfin.jrwi.JrwiProblem
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.fullDate
import dev.jdtech.jellyfin.presentation.tube.jrwiClickable
import dev.jdtech.jellyfin.presentation.tube.taUrl
import dev.jdtech.jellyfin.presentation.utils.openUrl
import dev.jdtech.jellyfin.presentation.utils.rememberKept

/** Address of the JRWI archiver, for the images it serves. */
val LocalJrwiBaseUrl = staticCompositionLocalOf<String?> { null }

/** Full address of a path the archiver gives, such as /files/posts/300/thumbnail.webp. */
@Composable
internal fun jrwiUrl(path: String?): String? {
    if (path.isNullOrBlank()) return null
    // Including a picture kept on the phone with a download
    if (path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file:")) {
        return path
    }
    val base = LocalJrwiBaseUrl.current ?: return null
    return base + (if (path.startsWith("/")) path else "/$path")
}

@Composable
internal fun JrwiImage(
    path: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** Behind the picture, before it loads and around it when it's fitted. */
    background: Color = JrwiColors.Picture,
    /** Told the picture's own size once it has loaded. */
    onLoaded: ((Size) -> Unit)? = null,
) {
    AsyncImage(
        model = jrwiUrl(path),
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier.background(background),
        onSuccess =
            onLoaded?.let { told ->
                { state: AsyncImagePainter.State.Success -> told(state.painter.intrinsicSize) }
            },
    )
}

/**
 * One of a post's own pictures, which the archiver gives as large as they were made: a ring says
 * how far it's come until it's in.
 */
@Composable
internal fun JrwiPostPicture(
    path: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val url = jrwiUrl(path)
    var loading by remember(url) { mutableStateOf(false) }
    Box(contentAlignment = Alignment.Center, modifier = modifier.background(JrwiColors.Picture)) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = contentScale,
            onState = { loading = it is AsyncImagePainter.State.Loading },
            modifier = Modifier.fillMaxSize(),
        )
        if (loading) JrwiPictureLoading(url)
    }
}

/**
 * Show [showId]'s picture at [path] as kept on the phone, so it shows at once and offline: the kept
 * copy while there is one, read again from the archiver in the background and swapped when it has
 * changed; the archiver's address until a copy is kept.
 */
@Composable
internal fun rememberShowPicture(showId: String, path: String?): String? {
    val pictures = rememberKept { jrwiShowPictures() }
    val changes by pictures.changes.collectAsStateWithLifecycle()
    // A picture kept on the phone with a download, or another server's, is shown as it is
    val ours = path?.takeIf { !it.startsWith("file:") }
    LaunchedEffect(showId, ours) { if (ours != null) pictures.refresh(showId, ours) }
    val saved = remember(showId, changes) { pictures.saved(showId) }
    return if (ours != null) saved ?: ours else path
}

/**
 * An item's picture: TubeArchivist's full-size thumbnail when the episode is a YouTube upload
 * TubeArchivist has, else (and while that's asked for, or when it doesn't load) the archive's.
 */
@Composable
internal fun JrwiItemPicture(
    item: JrwiItem,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val thumbs = rememberKept { jrwiTaThumbs() }
    val youtubeId = remember(item) { thumbs.youtubeIdOf(item) }
    // Held per video: produceState kept its value when the key changed, so a card reused for
    // another episode (the list moving, a new episode at the top) went on showing the one before's
    // thumbnail, as it never asked again
    var taPath by remember(youtubeId) { mutableStateOf(youtubeId?.let { thumbs.cached(it) }) }
    LaunchedEffect(youtubeId) {
        if (youtubeId != null && taPath == null) taPath = thumbs.resolve(youtubeId)
    }
    val ta = taUrl(taPath)
    if (ta == null) {
        JrwiImage(path = item.thumbnail, contentScale = contentScale, modifier = modifier)
        return
    }
    val archive = jrwiUrl(item.thumbnail)
    AsyncImage(
        model = ta,
        contentDescription = null,
        contentScale = contentScale,
        // TubeArchivist's can't be reached offline, or has gone: the archive's then
        error = archive?.let { rememberAsyncImagePainter(it) },
        modifier = modifier.background(JrwiColors.Picture),
    )
}

/** Turns a message from a JRWI page into text. */
internal fun jrwiMessageText(context: Context, message: String): String =
    when (message) {
        JrwiMessages.SAVED -> context.getString(CoreR.string.jrwi_saved)
        JrwiMessages.CHECK_STARTED -> context.getString(CoreR.string.jrwi_check_started)
        JrwiMessages.CHECK_RUNNING -> context.getString(CoreR.string.jrwi_check_running)
        JrwiMessages.NOT_IN_JELLYFIN -> context.getString(CoreR.string.jrwi_not_in_jellyfin)
        JrwiMessages.NOT_SAVED -> context.getString(CoreR.string.jrwi_not_saved)
        JrwiMessages.STOPPING -> context.getString(CoreR.string.jrwi_stopping)
        JrwiMessages.NOTHING_RUNNING -> context.getString(CoreR.string.jrwi_nothing_running)
        JrwiMessages.REREAD_STARTED -> context.getString(CoreR.string.jrwi_reread_started)
        JrwiMessages.PODCAST_READING -> context.getString(CoreR.string.jrwi_podcast_reading)
        else -> message
    }

/** A square button in Home's header that opens [url], a page of the archiver's web app. */
@Composable
internal fun JrwiHeaderLinkButton(url: String?) {
    val context = LocalContext.current
    Surface(
        onClick = { openUrl(context, url) },
        enabled = url != null,
        modifier = Modifier.fillMaxHeight().aspectRatio(1f),
        shape = LocalPillShape.current,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_external_link),
                contentDescription = stringResource(CoreR.string.jrwi_open_in_archiver),
            )
        }
    }
}

/** The archiver's admin page: what it's doing, its controls, and the posts it couldn't save. */
internal const val JRWI_ADMIN_PATH = "/admin"

/** Which version of its episode a single post is, when the episode has more than one. */
@Composable
internal fun versionLabel(post: JrwiItem): String? {
    if (!post.paired) return null
    val version =
        when (post.version) {
            "video" -> CoreR.string.jrwi_video
            "audio" -> CoreR.string.jrwi_audio
            "youtube" -> CoreR.string.jrwi_youtube
            else -> return null
        }
    return stringResource(version)
}

/** A small label, as the web app's tags next to a post's date. */
@Composable
internal fun JrwiTag(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = JrwiColors.PillText,
        modifier =
            Modifier.background(JrwiColors.Pill, JrwiPillShape)
                .padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

/**
 * An item's picture with its length, and whether it has a video, audio or both, each drawn yellow
 * when it's on the phone. With [marks], a check when it was watched and a bar when it was partly
 * played, as in the TubeArchivist lists. [contentScale] crops the picture to fill its 16:9 box, or
 * fits it whole inside. [overlay] draws more on the picture, such as Continue watching's marks.
 */
@Composable
internal fun JrwiThumbnail(
    item: JrwiItem,
    modifier: Modifier = Modifier,
    marks: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier = modifier.aspectRatio(16f / 9f).clip(JrwiShape)) {
        JrwiItemPicture(
            item = item,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
        if (marks && item.progress?.finished == true) {
            Icon(
                painter = painterResource(CoreR.drawable.ic_check),
                contentDescription = stringResource(CoreR.string.jrwi_watched),
                tint = JrwiColors.AccentInk,
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(JrwiShape)
                        .background(JrwiColors.Accent)
                        .padding(4.dp)
                        .size(14.dp),
            )
        }
        val played = item.playedFraction
        if (marks && played != null) {
            val bar = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
            Box(modifier = bar.background(Color.Black.copy(alpha = 0.4f))) {
                Box(Modifier.fillMaxWidth(played).height(4.dp).background(JrwiColors.Accent))
            }
        }
        overlay()
        JrwiVersionLabel(item = item, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

/** Such as "Episode 136 · 7 Nov 2026", or "Season 2, episode 1" after the first season. */
@Composable
internal fun itemDetails(item: JrwiItem, otherShow: String? = null): String? {
    val episode = item.episode?.takeIf { "episodes" in item.ownTabs }
    val season = item.season ?: 1
    val number =
        when {
            episode == null -> null
            season > 1 -> stringResource(CoreR.string.jrwi_season_episode, season, episode)
            else -> stringResource(CoreR.string.jrwi_episode, episode)
        }
    val parts = listOfNotNull(otherShow, number, fullDate(item.date))
    return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

/**
 * An item with its picture at the side, as in a show's list. [label] goes under its details, such
 * as which version of its episode a post is.
 */
@Composable
internal fun JrwiItemRow(
    item: JrwiItem,
    onClick: () -> Unit,
    otherShow: String? = null,
    label: String? = null,
    /** The show it's from, for its menu, when [otherShow] doesn't say it. */
    showName: String? = otherShow,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier =
            Modifier.fillMaxWidth()
                .clip(JrwiShape)
                .jrwiClickable(item, showName, onClick = onClick),
    ) {
        JrwiThumbnail(item = item, modifier = Modifier.width(160.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            itemDetails(item, otherShow)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            label?.let { Box(Modifier.padding(top = 4.dp)) { JrwiTag(it) } }
            if (item.locked) {
                Text(
                    text = stringResource(CoreR.string.jrwi_locked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun JrwiSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.medium,
                top = MaterialTheme.spacings.large,
                bottom = MaterialTheme.spacings.small,
            ),
    )
}

/** The posts the archiver couldn't fully save, and why; a post's title opens it. */
@Composable
internal fun JrwiProblemsCard(problems: List<JrwiProblem>, onItemClick: (Long) -> Unit) {
    JrwiStatsCard(title = stringResource(CoreR.string.jrwi_problems)) {
        if (problems.isEmpty()) {
            Text(
                text = stringResource(CoreR.string.jrwi_no_problems),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        problems.forEachIndexed { index, problem ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(vertical = MaterialTheme.spacings.small),
                )
            }
            Text(
                text = problem.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onItemClick(problem.postId) },
            )
            problem.problems.forEach {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
