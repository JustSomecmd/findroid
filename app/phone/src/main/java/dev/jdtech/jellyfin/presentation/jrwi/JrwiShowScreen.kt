package dev.jdtech.jellyfin.presentation.jrwi

import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowPage
import dev.jdtech.jellyfin.film.presentation.jrwi.JrwiShowViewModel
import dev.jdtech.jellyfin.film.presentation.jrwi.pages
import dev.jdtech.jellyfin.jrwi.JrwiShow
import dev.jdtech.jellyfin.presentation.components.pageSwipes
import dev.jdtech.jellyfin.presentation.components.rememberPageSwiper
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.fullDate
import dev.jdtech.jellyfin.presentation.utils.TopBarInsets
import dev.jdtech.jellyfin.presentation.utils.openUrl
import dev.jdtech.jellyfin.utils.ObserveAsEvents
import kotlin.math.roundToInt

/**
 * A show: its picture across the top with its name, as the web app's show page has it, then a tab
 * for each kind of post it has, such as episodes and aftershows, or each season of them, and their
 * list. Scrolling a list folds the picture away into the top bar, which then shows the picture
 * small with the name, and keeps the tabs under it.
 */
@Composable
fun JrwiShowScreen(
    showId: String,
    onItemClick: (Long) -> Unit,
    navigateBack: () -> Unit,
    viewModel: JrwiShowViewModel = hiltViewModel(),
) {
    // In the archiver's own colours
    JrwiTheme {
        LaunchedEffect(showId) { viewModel.load(showId) }
        val show by viewModel.show.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()
        // A tab of a show with more than one season gets a page per season
        val tabs = remember(show) { show?.pages().orEmpty() }
        // Swiped between like the main tabs, with the same feel
        val pages = rememberPagerState { tabs.size }
        val swiper = rememberPageSwiper(pages)
        val shownTab =
            (swiper.target ?: pages.currentPage).coerceIn(0, tabs.lastIndex.coerceAtLeast(0))
        val collapse = remember { JrwiCollapse() }
        val context = LocalContext.current
        // A page downloaded whole, such as a season: its pop-up, and a note on what came of it
        val pageDownload by viewModel.pageDownload.collectAsStateWithLifecycle()
        val queueing by viewModel.queueing.collectAsStateWithLifecycle()
        ObserveAsEvents(viewModel.downloadResults) { result ->
            Toast.makeText(context, pageDownloadText(context, result), Toast.LENGTH_LONG).show()
        }
        pageDownload?.let { download ->
            JrwiPageDownloadDialog(
                download = download,
                onDownload = viewModel::download,
                onDismiss = viewModel::cancelDownload,
            )
        }
        val topInset = TopBarInsets.asPaddingValues().calculateTopPadding()
        val barHeight = topInset + JRWI_SHOW_BAR_HEIGHT
        // The purple of the header, its tabs and its bar, in the show's accent's hue once that's
        // known: picked in settings, or from its picture
        val showColors = rememberJrwiShowColors()
        show?.let { shown ->
            val own = shown.poster ?: shown.banner
            rememberShowColor((shown.image ?: own)?.takeIf { own != null }, shown.id, showColors)
        }
        val headerColor by
            animateColorAsState(
                show?.let { showColors.accent(it.id) }?.let { showHeaderColor(it) }
                    ?: JrwiColors.Header,
                label = "show header colour",
            )
        // The whole page in the show's main colour, fading up into its accent behind the
        // picture, once both are known
        val pageMain = show?.let { showColors.main(it.id) }
        val pageAccent = show?.let { showColors.accent(it.id) }
        val tinted = pageMain != null && pageAccent != null
        val mainColor by
            animateColorAsState(pageMain ?: JrwiColors.Background, label = "show page colour")
        val accentColor by
            animateColorAsState(pageAccent ?: JrwiColors.Background, label = "show page accent")
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        val fadeEnd = heroHeight(topInset, screenHeight) * PAGE_FADE_END
        val fadeEndPx = with(LocalDensity.current) { fadeEnd.toPx() }
        // The page's colour where the picture ends, which the picture fades into
        val heroFade = lerp(accentColor, mainColor, pageFade(1f / PAGE_FADE_END))

        JrwiScaffold(contentWindowInsets = WindowInsets(0)) { innerPadding ->
            Box(
                modifier =
                    Modifier.padding(innerPadding)
                        .fillMaxSize()
                        .then(
                            if (tinted)
                                Modifier.drawBehind {
                                        drawRect(
                                            // Eased, so it settles into the main colour
                                            // with no edge where it ends
                                            Brush.verticalGradient(
                                                *Array(PAGE_FADE_STOPS + 1) { i ->
                                                    val at = i / PAGE_FADE_STOPS.toFloat()
                                                    at to lerp(accentColor, mainColor, pageFade(at))
                                                },
                                                startY = 0f,
                                                endY = fadeEnd.toPx(),
                                            )
                                        )
                                    }
                                    // The site's pattern over it, in the page's colours
                                    .jrwiPattern(
                                        LocalJrwiPattern.current,
                                        mainColor,
                                        fadeFrom = accentColor,
                                        fadeEnd = { fadeEndPx },
                                        fadeEasing = ::pageFade,
                                    )
                            else Modifier
                        )
            ) {
                Column(modifier = Modifier.fillMaxSize().nestedScroll(collapse.connection)) {
                    show?.let { shown ->
                        JrwiShowHeader(
                            show = shown,
                            collapse = collapse,
                            topInset = topInset,
                            barHeight = barHeight,
                            // The picture fades into the page's colour, or the tabs' when they
                            // follow it
                            fadeTo =
                                when {
                                    tinted -> heroFade
                                    tabs.size > 1 -> headerColor
                                    else -> JrwiColors.Background
                                },
                            background = if (tinted) Color.Transparent else headerColor,
                        )
                    } ?: Spacer(Modifier.height(barHeight))
                    if (tabs.size > 1) {
                        JrwiShowTabs(
                            tabs = tabs,
                            selected = shownTab,
                            onSelect = { swiper.turnTo(it) },
                            color = if (tinted) Color.Transparent else headerColor,
                        )
                    }
                    when {
                        tabs.isNotEmpty() ->
                            HorizontalPager(
                                state = pages,
                                modifier = Modifier.weight(1f).fillMaxWidth().pageSwipes(swiper),
                                userScrollEnabled = false,
                                key = { page -> tabs[page].key },
                            ) { page ->
                                JrwiTabList(
                                    viewModel = viewModel,
                                    showId = showId,
                                    tab = tabs[page],
                                    onItemClick = onItemClick,
                                    queueing = queueing == tabs[page].key,
                                    onDownload = { viewModel.prepareDownload(tabs[page]) },
                                    topPadding =
                                        if (tabs.size > 1) 4.dp else MaterialTheme.spacings.medium,
                                )
                            }
                        error != null ->
                            Text(
                                text = error.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        show != null ->
                            Text(
                                text = stringResource(CoreR.string.jrwi_nothing_here),
                                modifier = Modifier.padding(MaterialTheme.spacings.medium),
                            )
                        else ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                    }
                }
                // The shown page on the archiver's web app, which takes the same tab and season
                val shownPage = tabs.getOrNull(shownTab)
                val archiveUrl =
                    jrwiUrl(
                        buildString {
                            append("/shows/").append(Uri.encode(showId))
                            shownPage?.let { page ->
                                append("?tab=").append(Uri.encode(page.tab))
                                page.season?.let { append("&season=").append(it) }
                            }
                        }
                    )
                JrwiShowBar(
                    show = show,
                    collapse = collapse,
                    navigateBack = navigateBack,
                    archiveUrl = archiveUrl,
                    color = headerColor,
                )
            }
        }
    }
}

/**
 * How far a show page's header has folded away: [offset] goes from 0, open, to minus [range],
 * folded. Lists scrolled up fold it before they move, and once a list is back at its top, scrolling
 * on opens it again.
 */
@Stable
private class JrwiCollapse {
    var offset by mutableFloatStateOf(0f)
    var range by mutableFloatStateOf(0f)

    /** From 0, open, to 1, folded. */
    val fraction: Float
        get() = if (range > 0f) (-offset / range).coerceIn(0f, 1f) else 0f

    /** The bar's purple, which comes in over the last part of the folding. */
    val barAlpha: Float
        get() = ((fraction - BAR_FROM) / (1f - BAR_FROM)).coerceIn(0f, 1f)

    val connection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f) Offset(0f, move(available.y)) else Offset.Zero

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset = if (available.y > 0f) Offset(0f, move(available.y)) else Offset.Zero
        }

    private fun move(delta: Float): Float {
        val before = offset.coerceIn(-range, 0f)
        val after = (before + delta).coerceIn(-range, 0f)
        offset = after
        return after - before
    }

    private companion object {
        const val BAR_FROM = 0.6f
    }
}

/**
 * The show's picture across the top, fading into [fadeTo], with its name and how many posts it has
 * over it. A show without a picture of its own has the JRWI logo shown whole on the bar's purple.
 * It folds away up to the bar as [collapse] says.
 */
@Composable
private fun JrwiShowHeader(
    show: JrwiShow,
    collapse: JrwiCollapse,
    topInset: Dp,
    barHeight: Dp,
    fadeTo: Color,
    /** Behind the picture, in place of the purple. */
    background: Color = JrwiColors.Header,
) {
    val ownPicture = show.poster ?: show.banner
    val picture = rememberShowPicture(show.id, show.image ?: ownPicture)
    // The logo is shown whole, as on the show tiles
    val logo = ownPicture == null
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val heroHeight = heroHeight(topInset, screenHeight)
    Column(
        modifier =
            Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                val placeable =
                    measurable.measure(
                        constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                    )
                val range = (placeable.height - barHeight.roundToPx()).coerceAtLeast(0).toFloat()
                if (collapse.range != range) collapse.range = range
                val offset = collapse.offset.coerceIn(-range, 0f).roundToInt()
                layout(placeable.width, placeable.height + offset) { placeable.place(0, offset) }
            }
    ) {
        Box(
            contentAlignment = Alignment.BottomStart,
            modifier = Modifier.fillMaxWidth().height(heroHeight).background(background),
        ) {
            if (logo) {
                // The glow behind the logo, as on the rest of the archiver's pages
                Box(
                    Modifier.matchParentSize().drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                0f to JrwiColors.LogoGlow,
                                1f to Color.Transparent,
                                center = Offset(size.width / 2, size.height * 0.4f),
                                radius = size.width * 0.6f,
                            )
                        )
                    }
                )
                JrwiImage(
                    path = picture,
                    contentScale = ContentScale.Fit,
                    modifier =
                        Modifier.matchParentSize()
                            .padding(
                                top = topInset + MaterialTheme.spacings.large,
                                bottom = 96.dp,
                                start = 64.dp,
                                end = 64.dp,
                            ),
                    // On the glow, not on a dark box
                    background = Color.Transparent,
                )
            } else {
                JrwiImage(path = picture, modifier = Modifier.matchParentSize())
            }
            // Dark at the top for the back button, and into the page at the bottom, as the web
            // app's .hero
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to JrwiColors.Background.copy(alpha = if (logo) 0f else 0.55f),
                            0.24f to Color.Transparent,
                            0.42f to Color.Transparent,
                            1f to fadeTo.copy(alpha = 0.96f),
                        )
                    )
            )
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier =
                    Modifier.padding(
                        start = MaterialTheme.spacings.medium,
                        end = MaterialTheme.spacings.medium,
                        bottom = 14.dp,
                    ),
            ) {
                Text(
                    text = show.name.uppercase(),
                    color = JrwiColors.Text,
                    style =
                        MaterialTheme.typography.headlineLarge.copy(
                            fontWeight = FontWeight.Black,
                            lineHeight = 34.sp,
                            shadow =
                                Shadow(
                                    color = Color.Black.copy(alpha = 0.6f),
                                    offset = Offset(0f, 4f),
                                    blurRadius = 24f,
                                ),
                        ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val count =
                    pluralStringResource(
                        CoreR.plurals.jrwi_item_count,
                        show.itemCount,
                        show.itemCount,
                    )
                val newest =
                    fullDate(show.latest)?.let { stringResource(CoreR.string.jrwi_show_newest, it) }
                Text(
                    text = listOfNotNull(count, newest).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = JrwiColors.ChipText,
                )
            }
        }
    }
}

/**
 * A show page's pages as tabs under its picture, as they were under the bar before: on the bar's
 * purple, the shown one in white with the archiver's yellow line under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JrwiShowTabs(
    tabs: List<JrwiShowPage>,
    selected: Int,
    onSelect: (Int) -> Unit,
    color: Color = JrwiColors.Header,
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = selected,
        edgePadding = MaterialTheme.spacings.medium,
        containerColor = color,
        contentColor = JrwiColors.Text,
        divider = {},
    ) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = index == selected,
                onClick = { onSelect(index) },
                text = { Text(pageTitle(tab), fontWeight = FontWeight.Bold) },
                selectedContentColor = JrwiColors.Text,
                unselectedContentColor = JrwiColors.Muted,
            )
        }
    }
}

/**
 * The show page's bar, over its picture: Back, and at the other end the page on the archiver's web
 * app, each on a dark square while the picture shows, and once it's folded away the bar's purple
 * with the picture small and the show's name.
 */
@Composable
private fun JrwiShowBar(
    show: JrwiShow?,
    collapse: JrwiCollapse,
    navigateBack: () -> Unit,
    archiveUrl: String?,
    color: Color = JrwiColors.Header,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier =
            Modifier.fillMaxWidth()
                .drawBehind { drawRect(color.copy(alpha = collapse.barAlpha)) }
                .windowInsetsPadding(TopBarInsets)
                .height(JRWI_SHOW_BAR_HEIGHT)
                .padding(horizontal = MaterialTheme.spacings.small),
    ) {
        JrwiShowBarButton(
            icon = CoreR.drawable.ic_arrow_left,
            contentDescription = stringResource(CoreR.string.back),
            collapse = collapse,
            onClick = navigateBack,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).graphicsLayer { alpha = collapse.barAlpha },
        ) {
            if (show != null) {
                val ownPicture = show.poster ?: show.banner
                JrwiImage(
                    path = rememberShowPicture(show.id, show.image ?: ownPicture),
                    contentScale = if (ownPicture == null) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier.size(32.dp).clip(JrwiShape),
                )
                Text(
                    text = show.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = JrwiColors.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (archiveUrl != null) {
            JrwiShowBarButton(
                icon = CoreR.drawable.ic_external_link,
                contentDescription = stringResource(CoreR.string.jrwi_open_in_archiver),
                collapse = collapse,
                onClick = { openUrl(context, archiveUrl) },
            )
        }
    }
}

/** A button in the show page's bar, on a dark square while the picture shows. */
@Composable
private fun JrwiShowBarButton(
    @DrawableRes icon: Int,
    contentDescription: String?,
    collapse: JrwiCollapse,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier.size(44.dp)
                .clip(JrwiShape)
                .drawBehind {
                    drawRect(JrwiColors.Background.copy(alpha = 0.55f * (1f - collapse.barAlpha)))
                }
                .clickable(onClick = onClick),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = JrwiColors.Text,
        )
    }
}

// The show page's bar, under the status bar, and its picture's height under that
private val JRWI_SHOW_BAR_HEIGHT = 64.dp
private val JRWI_HERO_HEIGHT = 300.dp

// How far down a show's page its accent has faded into its main colour, in hero heights
private const val PAGE_FADE_END = 1.8f
private const val PAGE_FADE_STOPS = 16

/**
 * How far a show's page has faded from its accent to its main colour, [at] of the way down the
 * fade: smoothly in and out, so neither end shows as a line.
 */
private fun pageFade(at: Float): Float {
    val t = at.coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

/** A show page's picture's height: its own plus the status bar's, at most half the screen. */
private fun heroHeight(topInset: Dp, screenHeight: Dp): Dp =
    (JRWI_HERO_HEIGHT + topInset).coerceAtMost(screenHeight * 0.5f)

/**
 * A page's name: its tab's, or for one season "Season 2: Empty Graves" and "Just Rolled With It:
 * Season 2", as on the archiver's web app.
 */
@Composable
private fun pageTitle(page: JrwiShowPage): String {
    val season = page.season ?: return page.tabName
    val name = page.seasonName?.takeIf { it.isNotBlank() }
    return when {
        page.tab != "episodes" -> stringResource(CoreR.string.jrwi_tab_season, page.tabName, season)
        name != null -> stringResource(CoreR.string.jrwi_season_named, season, name)
        else -> stringResource(CoreR.string.jrwi_season, season)
    }
}

@Composable
private fun JrwiTabList(
    viewModel: JrwiShowViewModel,
    showId: String,
    tab: JrwiShowPage,
    onItemClick: (Long) -> Unit,
    /** Its episodes are being read or queued to download. */
    queueing: Boolean,
    /** Downloads every episode of the page, after the pop-up. */
    onDownload: () -> Unit,
    topPadding: Dp,
) {
    val flow = remember(tab) { viewModel.items(tab) }
    val list by flow.collectAsStateWithLifecycle()
    val showNames by viewModel.showNames.collectAsStateWithLifecycle()
    LaunchedEffect(tab) { if (list.page == 0) viewModel.loadMore(tab) }
    val downloadLabel = pageDownloadLabel(tab)
    LazyColumn(
        contentPadding =
            PaddingValues(
                start = MaterialTheme.spacings.medium,
                end = MaterialTheme.spacings.medium,
                top = topPadding,
                bottom = MaterialTheme.spacings.medium,
            ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        modifier = Modifier.fillMaxSize(),
    ) {
        downloadLabel?.let { label ->
            item(key = "download") {
                JrwiPageDownloadButton(label = label, busy = queueing, onClick = onDownload)
            }
        }
        items(list.items, key = { it.id }, contentType = { "item" }) { item ->
            JrwiItemRow(
                item = item,
                // Posts the site's tags place here from another show say which show they're from
                otherShow = showNames[item.show]?.takeIf { item.show != showId },
                onClick = { onItemClick(item.id) },
                showName = showNames[item.show],
            )
        }
        list.error?.let { error ->
            item { Text(text = error, color = MaterialTheme.colorScheme.error) }
        }
        if (list.hasMore && list.error == null) {
            item {
                // Shown at the end of the list, which loads the next page
                LaunchedEffect(list.items.size) { viewModel.loadMore(tab) }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (list.items.isEmpty() && list.error == null) {
            item { Text(stringResource(CoreR.string.jrwi_nothing_here)) }
        }
    }
}
