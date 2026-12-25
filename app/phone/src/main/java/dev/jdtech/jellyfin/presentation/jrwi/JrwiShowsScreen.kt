package dev.jdtech.jellyfin.presentation.jrwi

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowsViewModel
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.presentation.film.components.TabTopBar
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.relativeDate
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.pictureColor

/** JRWI mode's Shows: every show of the archive, as the Channels tab lists channels. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JrwiShowsScreen(
    onShowClick: (String) -> Unit,
    viewModel: JrwiShowsViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        val state by viewModel.state.collectAsStateWithLifecycle()
        LifecycleResumeEffect(Unit) {
            viewModel.load()
            onPauseOrDispose {}
        }
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
        JrwiScaffold(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            topBar = {
                // As tall as Home's header, so the bar stays put between the tabs
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    TabTopBar(
                        title = stringResource(CoreR.string.jrwi_shows),
                        modifier =
                            Modifier.windowInsetsPadding(TopBarInsets)
                                .padding(
                                    horizontal = MaterialTheme.spacings.medium,
                                    vertical = MaterialTheme.spacings.small,
                                ),
                    )
                }
            },
            contentWindowInsets = TopBarInsets,
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = { viewModel.load(force = true) },
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
            ) {
                val showColors = rememberJrwiShowColors()
                LazyVerticalGrid(
                    // One band a row, wider in landscape
                    columns = GridCells.Fixed(1),
                    // Kept by the view model, so it's where it was left after a show's page
                    state = viewModel.showsGridState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    state.error?.let { error ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        }
                    }
                    items(state.shows, key = { show -> show.id }, contentType = { "show" }) { show
                        ->
                        JrwiShowBand(
                            show = show,
                            picture = state.showPictures[show.id],
                            colors = showColors,
                            onClick = { onShowClick(show.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * A show as a band across the page in its own colour (F of the Shows mockups): its cover filling
 * the band's height at the start, a stripe of its accent, then its name in large type and how many
 * posts it has and when its newest came. The colours are picked in settings or taken from the
 * cover; a show without a cover of its own has the JRWI logo, shown whole, on the default colours.
 * [picture] stands in on archivers older than 0.6.0, which give neither of the show's own.
 */
@Composable
private fun JrwiShowBand(
    show: JrwiShow,
    picture: String?,
    colors: JrwiShowColors,
    onClick: () -> Unit,
) {
    val ownPicture = show.poster ?: show.banner
    val path = show.image ?: ownPicture ?: picture
    val shown = rememberShowPicture(show.id, path)
    // The logo is shown whole, as the web app does
    val logo = ownPicture == null && show.image != null
    rememberShowColor(path?.takeIf { !logo }, show.id, colors)
    val background by
        animateColorAsState(colors.main(show.id) ?: JrwiPurple.Card, label = "show colour")
    val highlight by
        animateColorAsState(colors.accent(show.id) ?: JrwiPurple.Accent, label = "show accent")
    // The picture in its own shape, as wide as that makes it within limits; square until it has
    // loaded once, and for the logo
    val ratio = path?.takeIf { !logo }?.let { showPictureRatios[it] }
    val pictureWidth by
        animateDpAsState(
            ratio?.let { (BAND_HEIGHT * it).coerceIn(BAND_PICTURE_MIN, BAND_PICTURE_MAX) }
                ?: BAND_HEIGHT,
            label = "show picture width",
        )
    // As tall as its text needs, never less than a band: the text sets the height, and the
    // picture and stripe fill it
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .background(background)
                // The site's pattern in the band's own colour, lined up with the next band's
                .jrwiPattern(LocalJrwiPattern.current, background)
                .clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.matchParentSize()) {
            Box(
                modifier =
                    Modifier.fillMaxHeight().width(pictureWidth).background(JrwiColors.Picture)
            ) {
                JrwiImage(
                    path = shown,
                    contentScale = if (logo) ContentScale.Fit else ContentScale.Crop,
                    modifier =
                        Modifier.fillMaxSize()
                            .then(
                                if (logo) Modifier.padding(MaterialTheme.spacings.small)
                                else Modifier
                            ),
                    onLoaded =
                        if (logo || path == null) null
                        else
                            { size ->
                                if (size.width > 0f && size.height > 0f && size.width.isFinite()) {
                                    showPictureRatios[path] = size.width / size.height
                                }
                            },
                )
            }
            Box(modifier = Modifier.fillMaxHeight().width(4.dp).background(highlight))
        }
        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = BAND_HEIGHT)
                    .padding(
                        start = pictureWidth + 4.dp + 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
        ) {
            // Nothing is cut short: a long name goes on to more lines, set closer, and the band
            // grows to hold them
            Text(
                text = show.name,
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        lineHeight = 26.sp,
                    ),
                color = Color.White,
            )
            val count =
                pluralStringResource(CoreR.plurals.jrwi_item_count, show.itemCount, show.itemCount)
            val newest =
                relativeDate(show.latest)?.let { stringResource(CoreR.string.jrwi_show_newest, it) }
            Text(
                text =
                    buildAnnotatedString {
                        // Each part kept whole (no-break spaces inside it), so when both don't
                        // fit on one line the newest post's age goes on to the next as a whole
                        withStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold)) {
                            append(count.uppercase().keptWhole())
                        }
                        if (newest != null) {
                            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.75f))) {
                                append(" · ")
                                append(newest.keptWhole())
                            }
                        }
                    },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * Finds the colour of the picture at [path] for the show [key], kept in [colors] so it's found
 * once, unless it's there already. None for a show without a picture of its own.
 */
@Composable
internal fun rememberShowColor(path: String?, key: String, colors: JrwiShowColors) {
    val context = LocalContext.current
    val url = jrwiUrl(path)
    LaunchedEffect(url, key) {
        if (url == null || colors.fromPicture[key] != null) return@LaunchedEffect
        context.pictureColor(url)?.let { colors.fromPicture[key] = it }
    }
}

// A show's band's height, and the narrowest one gets before two sit side by side
private val BAND_HEIGHT = 96.dp

/** [this] with its spaces made no-break spaces, so a line isn't broken inside it. */
private fun String.keptWhole(): String = replace(' ', '\u00A0')

// The narrowest and widest a show's picture gets in its band (a 2:3 poster is 64, 16:9 is 171)
private val BAND_PICTURE_MIN = 56.dp
private val BAND_PICTURE_MAX = 200.dp

// Each show picture's width over its height, by path, once it has loaded, so a band reused while
// scrolling is the right width at once
private val showPictureRatios = mutableStateMapOf<String, Float>()
