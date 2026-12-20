package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dagger.hilt.android.EntryPointAccessors
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.jrwi.JrwiTaThumbsEntryPoint
import dev.jdtech.jellyfin.presentation.theme.LocalPillShape
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.tube.TaSideSwitch
import dev.jdtech.jellyfin.presentation.tube.TabTitle
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.OfflineModeButton
import kotlin.math.abs
import kotlin.math.max

/** Search and the account, for the bars of the main tabs, set by the main pager for each tab. */
class MainBarActions(val onSearch: () -> Unit, val onAccount: () -> Unit)

val LocalMainBarActions = staticCompositionLocalOf<MainBarActions?> { null }

/**
 * A main tab's bar (Channels, Shows, Downloads): its [title] in Home's bold type, then the search
 * field and the account, as on Home. [actions], such as the side switch, go in the search field.
 */
@Composable
fun TabTopBar(
    title: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
    /** Before the search field, such as a link to the page in a browser. */
    endActions: (@Composable RowScope.() -> Unit)? = null,
    /** What the search field shows besides search, such as the side it's on. */
    barKey: Any? = null,
) {
    val barActions = LocalMainBarActions.current
    MainTopBar(
        title = { TabTitle(text = title) },
        onSearchClick = barActions?.onSearch,
        onUserClick = barActions?.onAccount,
        modifier = modifier,
        actions = actions,
        endActions = endActions,
        barKey = barKey,
    )
}

/**
 * The main tabs' one-row bar: [title] at the start, then [endActions], the search field holding
 * [actions] after a divider, and the account's round button.
 *
 * The title takes what the rest leaves it, measured against its own length: when it wouldn't fit
 * whole, the search field gives up its word first, keeping its icon, and only then is the title cut
 * short.
 *
 * In the main pager the search field and the account stay where they are while the tabs are swiped,
 * fading from one tab's to the next's only where they differ; the title and [endActions] move with
 * their tab.
 */
@Composable
fun MainTopBar(
    title: @Composable () -> Unit,
    onSearchClick: (() -> Unit)?,
    /** The account's round button at the end; left out when null. */
    onUserClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Shown inside the search field after a divider, such as the side switch. */
    actions: (@Composable () -> Unit)? = null,
    /** Shown before the search field, such as a link. */
    endActions: (@Composable RowScope.() -> Unit)? = null,
    /** What the search field shows besides search, such as the side it's on. */
    barKey: Any? = null,
) {
    val gap = MaterialTheme.spacings.small
    val offline = LocalOfflineMode.current
    val fieldColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val page = LocalMainBarPage.current
    // Where the search field starts, for the title to be cut off there while the tabs move
    val fieldStart = remember { IntArray(1) }
    val clusterKey =
        listOf(
            barKey,
            actions != null,
            onSearchClick != null,
            onUserClick != null,
            offline,
            fieldColor,
        )
    Layout(
        contents =
            listOf(
                { Box(contentAlignment = Alignment.CenterStart) { title() } },
                {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        endActions?.invoke(this)
                    }
                },
                {
                    MainBarCluster(key = clusterKey) {
                        SearchAndAccount(
                            onSearchClick = onSearchClick,
                            onUserClick = onUserClick,
                            actions = actions,
                        )
                    }
                },
            ),
        modifier =
            modifier
                .fillMaxWidth()
                .height(56.dp)
                .then(if (page != null) Modifier.swipedTitle(page, fieldStart) else Modifier),
    ) { (titles, middles, clusters), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val gapPx = gap.roundToPx()
        val loose = Constraints(maxWidth = width, maxHeight = height)
        val middle = middles.first().measure(loose)
        val clusterMeasurable = clusters.first()
        val titleMeasurable = titles.first()
        // Room beside the title, for it and the search field
        val beside = width - (if (middle.width > 0) middle.width + gapPx else 0) - gapPx
        val clusterFull = clusterMeasurable.maxIntrinsicWidth(height)
        val clusterLeast = minOf(clusterMeasurable.minIntrinsicWidth(height), clusterFull)
        val titleNeeds = titleMeasurable.maxIntrinsicWidth(height)
        // The field as wide as it is whole when the title fits beside it, else narrower, down to
        // its icons
        val clusterWidth = (beside - titleNeeds).coerceIn(clusterLeast, clusterFull)
        val cluster =
            clusterMeasurable.measure(Constraints(maxWidth = clusterWidth, maxHeight = height))
        val titleWidth = (beside - cluster.width).coerceAtLeast(0)
        val titlePlaceable =
            titleMeasurable.measure(Constraints(maxWidth = titleWidth, maxHeight = height))
        layout(width, height) {
            titlePlaceable.placeRelative(0, (height - titlePlaceable.height) / 2)
            val clusterX = width - cluster.width
            fieldStart[0] = clusterX
            cluster.placeRelative(clusterX, (height - cluster.height) / 2)
            if (middle.width > 0) {
                middle.placeRelative(clusterX - gapPx - middle.width, (height - middle.height) / 2)
            }
        }
    }
}

/** The search field holding [actions], and the account's round button. */
@Composable
private fun SearchAndAccount(
    onSearchClick: (() -> Unit)?,
    onUserClick: (() -> Unit)?,
    actions: (@Composable () -> Unit)?,
) {
    val pill = LocalPillShape.current
    val offline = LocalOfflineMode.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val search = onSearchClick?.takeIf { !offline }
        if (search != null || offline || actions != null) {
            // The search field, with the side switch in its end
            Surface(
                shape = pill,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                // Measured after the account, so it's the field that gives way, never the avatar
                modifier = Modifier.height(44.dp).weight(1f, fill = false),
            ) {
                Row(
                    modifier = Modifier.padding(end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (offline) {
                        // In search's place, a reminder that only what's on the phone is shown
                        Box(modifier = Modifier.height(44.dp)) { OfflineModeButton(shape = pill) }
                    } else if (search != null) {
                        // Measured after the switch, so it's the search's word that gives way
                        Surface(
                            onClick = search,
                            shape = pill,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(44.dp).weight(1f, fill = false),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SearchLabel(
                                    modifier =
                                        Modifier.weight(1f, fill = false)
                                            .padding(start = 13.dp, end = 9.dp)
                                )
                                // Without the switch, its room kept as part of search, so the
                                // field is as long on every tab
                                if (actions == null) SwitchRoom()
                            }
                        }
                    }
                    if (actions != null) {
                        if (search != null || offline) {
                            Box(
                                modifier =
                                    Modifier.padding(horizontal = 4.dp)
                                        .width(1.dp)
                                        .height(22.dp)
                                        .background(
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                alpha = 0.35f
                                            )
                                        )
                            )
                        }
                        actions()
                    }
                }
            }
        }
        if (onUserClick != null) {
            // The account, as a round avatar ringed in the accent colour
            val account = stringResource(CoreR.string.title_settings)
            Surface(
                onClick = onUserClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                modifier = Modifier.size(40.dp).semantics { contentDescription = account },
            ) {
                // The signed-in Jellyfin account's picture, kept on the phone; the icon without one
                val picture = rememberJellyfinUserPicture()
                Box(contentAlignment = Alignment.Center) {
                    if (picture != null) {
                        AsyncImage(
                            model = picture,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    } else {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_user),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The signed-in Jellyfin account's profile picture as kept on the phone (a `file:` address), read
 * again from Jellyfin in the background once per run; null while it has none.
 */
@Composable
private fun rememberJellyfinUserPicture(): String? {
    val context = LocalContext.current
    val pictures = remember {
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                JrwiTaThumbsEntryPoint::class.java,
            )
            .jellyfinUserPicture()
    }
    LaunchedEffect(pictures) { pictures.refresh() }
    val changes by pictures.changes.collectAsStateWithLifecycle()
    return remember(changes) { pictures.saved() }
}

/** Search's icon and word, the word left out when there isn't room for it. */
@Composable
private fun SearchLabel(modifier: Modifier = Modifier) {
    val search = stringResource(CoreR.string.search)
    Layout(
        content = {
            Icon(
                painter = painterResource(CoreR.drawable.ic_search),
                contentDescription = search,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = search,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        modifier = modifier,
        measurePolicy = SearchLabelPolicy,
    )
}

private object SearchLabelPolicy : MeasurePolicy {
    private val GAP = 8.dp

    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val (iconMeasurable, labelMeasurable) = measurables
        val icon = iconMeasurable.measure(Constraints(maxHeight = constraints.maxHeight))
        val label = labelMeasurable.measure(Constraints(maxHeight = constraints.maxHeight))
        val gap = GAP.roundToPx()
        val whole = icon.width + gap + label.width
        val withLabel = !constraints.hasBoundedWidth || whole <= constraints.maxWidth
        val width =
            (if (withLabel) whole else icon.width).coerceIn(
                constraints.minWidth,
                constraints.maxWidth,
            )
        val height =
            max(icon.height, if (withLabel) label.height else 0)
                .coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(width, height) {
            icon.placeRelative(0, (height - icon.height) / 2)
            if (withLabel) label.placeRelative(icon.width + gap, (height - label.height) / 2)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int = measurables[0].maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int =
        measurables[0].maxIntrinsicWidth(height) +
            GAP.roundToPx() +
            measurables[1].maxIntrinsicWidth(height)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.maxOf { it.minIntrinsicHeight(width) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(
        measurables: List<IntrinsicMeasurable>,
        width: Int,
    ): Int = measurables.maxOf { it.maxIntrinsicHeight(width) }
}

/**
 * The search fields and accounts of the main pager's tabs, drawn over the pager by [MainBarOverlay]
 * where each sits in its tab's bar, so they stay put while the tabs move.
 */
@Stable
class MainBarHost {
    internal val entries = mutableStateMapOf<Int, MainBarEntry>()
}

internal class MainBarEntry {
    var content by mutableStateOf<@Composable () -> Unit>({})
    var key by mutableStateOf<Any?>(null)
    var offset by mutableStateOf(IntOffset.Zero)
    var size by mutableStateOf(IntSize.Zero)
    var colors by mutableStateOf<ColorScheme?>(null)
    var typography by mutableStateOf<Typography?>(null)
    var shapes by mutableStateOf<Shapes?>(null)
    var pill by mutableStateOf<Shape>(CircleShape)
    var offline by mutableStateOf(false)
    var contentColor by mutableStateOf(Color.Unspecified)
}

/** One of the main pager's tabs, by its page. */
class MainBarPage(val index: Int, val host: MainBarHost, private val pages: PagerState) {
    internal var coordinates: LayoutCoordinates? = null

    /** Where the page is, in pages from where it's settled: 0 there, 1 a page to the right. */
    internal val position: Float
        get() = index - (pages.currentPage + pages.currentPageOffsetFraction)

    internal val width: Int
        get() = coordinates?.takeIf { it.isAttached }?.size?.width ?: 0
}

val LocalMainBarPage = staticCompositionLocalOf<MainBarPage?> { null }

/** A main pager's page [index], whose bar's search field and account [MainBarOverlay] draws. */
@Composable
fun MainBarPageBox(
    index: Int,
    host: MainBarHost,
    pages: PagerState,
    content: @Composable BoxScope.() -> Unit,
) {
    val page = remember(index, host, pages) { MainBarPage(index, host, pages) }
    CompositionLocalProvider(LocalMainBarPage provides page) {
        Box(modifier = Modifier.fillMaxSize().onPlaced { page.coordinates = it }, content = content)
    }
}

/**
 * Outside the main pager, [content] itself. In it, a stand-in that takes its room in the bar,
 * unseen and untouched, while [MainBarOverlay] draws [content] in its place.
 */
@Composable
private fun MainBarCluster(key: Any?, content: @Composable () -> Unit) {
    val page = LocalMainBarPage.current
    if (page == null) {
        content()
        return
    }
    val entry = remember { MainBarEntry() }
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val shapes = MaterialTheme.shapes
    val pill = LocalPillShape.current
    val offline = LocalOfflineMode.current
    val contentColor = LocalContentColor.current
    SideEffect {
        entry.content = content
        entry.key = key
        entry.colors = colors
        entry.typography = typography
        entry.shapes = shapes
        entry.pill = pill
        entry.offline = offline
        entry.contentColor = contentColor
    }
    DisposableEffect(page, entry) {
        page.host.entries[page.index] = entry
        onDispose {
            if (page.host.entries[page.index] === entry) page.host.entries.remove(page.index)
        }
    }
    Box(
        modifier =
            Modifier.onGloballyPositioned { coordinates ->
                    val pageCoordinates = page.coordinates?.takeIf { it.isAttached }
                    if (pageCoordinates != null) {
                        // Where it is in its tab, the same while the tab moves
                        val offset =
                            pageCoordinates.localPositionOf(coordinates, Offset.Zero).round()
                        if (entry.offset != offset) entry.offset = offset
                    }
                    if (entry.size != coordinates.size) entry.size = coordinates.size
                }
                .graphicsLayer { alpha = 0f }
                .clearAndSetSemantics {}
                .pointerInput(Unit) {
                    // The one drawn over it takes the taps
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach {
                                it.consume()
                            }
                        }
                    }
                }
    ) {
        content()
    }
}

/**
 * Draws the tabs' search fields and accounts over [pages], where each is in its own tab's bar.
 * While the tabs are swiped, two that look the same stay as one; two that differ, such as with and
 * without the side switch, fade from one to the other.
 */
@Composable
fun MainBarOverlay(host: MainBarHost, pages: PagerState, modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        host.entries.keys.sorted().forEach { index ->
            key(index) { host.entries[index]?.let { MainBarOverlayEntry(host, pages, index, it) } }
        }
    }
}

/** One tab's search field and account in [MainBarOverlay], while its tab is in sight. */
@Composable
private fun MainBarOverlayEntry(
    host: MainBarHost,
    pages: PagerState,
    index: Int,
    entry: MainBarEntry,
) {
    // Only those of the tabs in sight, so one out of sight takes no taps
    val inSight by remember {
        derivedStateOf { abs(index - (pages.currentPage + pages.currentPageOffsetFraction)) < 1f }
    }
    val colors = entry.colors
    if (!inSight || entry.size == IntSize.Zero || colors == null) return
    Box(
        modifier =
            Modifier.offset { entry.offset }
                .layout { measurable, _ ->
                    val size = entry.size
                    val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .graphicsLayer {
                    val position = index - (pages.currentPage + pages.currentPageOffsetFraction)
                    val distance = abs(position)
                    val other =
                        when {
                            position > 0f -> index - 1
                            position < 0f -> index + 1
                            else -> null
                        }
                    val same = other == null || host.entries[other]?.key == entry.key
                    alpha =
                        when {
                            distance >= 1f -> 0f
                            same -> 1f
                            else -> 1f - distance
                        }
                }
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = entry.typography ?: MaterialTheme.typography,
            shapes = entry.shapes ?: MaterialTheme.shapes,
        ) {
            CompositionLocalProvider(
                LocalPillShape provides entry.pill,
                LocalOfflineMode provides entry.offline,
                LocalContentColor provides entry.contentColor,
            ) {
                entry.content()
            }
        }
    }
}

/**
 * While the tabs are swiped, the bar's title and the buttons before the search field fade out by
 * 40% of the way and are cut off at the search field's start, so they come out from behind it,
 * never sliding under it or the account.
 */
private fun Modifier.swipedTitle(page: MainBarPage, fieldStart: IntArray): Modifier =
    graphicsLayer {
        alpha = (1f - abs(page.position) / TITLE_GONE_AT).coerceIn(0f, 1f)
    }
    .drawWithContent {
        val position = page.position
        if (position <= 0f) {
            drawContent()
        } else {
            // The field stays put while the tab moves right by this much
            clipRect(right = fieldStart[0] - position * page.width) {
                this@drawWithContent.drawContent()
            }
        }
    }

/** How far into a swipe, in pages, the title is gone. */
private const val TITLE_GONE_AT = 0.4f

/** The room the side switch and its divider take, kept empty: measured, never placed. */
@Composable
private fun SwitchRoom() {
    Layout(
        content = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clearAndSetSemantics {},
            ) {
                Box(modifier = Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp))
                TaSideSwitch(onServer = true, onToggle = {}, showLabel = false)
            }
        }
    ) { measurables, constraints ->
        val room = measurables.first().measure(constraints.copy(minWidth = 0))
        layout(room.width, room.height) {}
    }
}
