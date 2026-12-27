package dev.jdtech.jellyfin.links

import dev.jdtech.jellyfin.api.JellyfinApi
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields

/** What an item's TubeArchivist or JRWI ID is read from. */
internal val LINK_FIELDS = listOf(ItemFields.PROVIDER_IDS, ItemFields.PATH)

/**
 * Jellyfin's items of [kind], with what tells which video of another server they are: every one,
 * those under [parentId], or the first few that a search for [name] finds.
 */
internal suspend fun JellyfinApi.linkedItems(
    userId: UUID,
    kind: BaseItemKind,
    name: String? = null,
    parentId: UUID? = null,
): List<BaseItemDto> =
    libraryApi
        .getItems(
            userId = userId,
            searchTerm = name?.trim()?.take(SEARCH_LENGTH),
            parentId = parentId,
            includeItemTypes = listOf(kind),
            recursive = true,
            fields = LINK_FIELDS,
            limit = if (name != null) SEARCH_LIMIT else null,
            enableUserData = false,
        )
        .content
        .items

private const val SEARCH_LENGTH = 60
private const val SEARCH_LIMIT = 25
