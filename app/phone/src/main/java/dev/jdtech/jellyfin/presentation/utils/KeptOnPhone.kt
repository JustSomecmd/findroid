package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.film.presentation.HomeTroubles
import dev.jdtech.jellyfin.jrwi.JrwiOnPhone
import dev.jdtech.jellyfin.net.Connection
import dev.jdtech.jellyfin.thumbs.JellyfinUserPicture
import dev.jdtech.jellyfin.thumbs.JrwiShowPictures
import dev.jdtech.jellyfin.thumbs.JrwiSiteLook
import dev.jdtech.jellyfin.thumbs.JrwiTaThumbs
import dev.jdtech.jellyfin.thumbs.PictureClient

/**
 * What's kept on the phone that small composables all over the pages show, which aren't given a
 * view model: the pictures, and which of JRWI's posts are downloaded. And the connection with what
 * keeps the Homes from loading, for the bottom bar.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface KeptOnPhone {
    fun jrwiOnPhone(): JrwiOnPhone

    fun jrwiTaThumbs(): JrwiTaThumbs

    fun jrwiShowPictures(): JrwiShowPictures

    fun jrwiSiteLook(): JrwiSiteLook

    fun jellyfinUserPicture(): JellyfinUserPicture

    fun pictureClient(): PictureClient

    fun connection(): Connection

    fun homeTroubles(): HomeTroubles
}

/** One of the things in [KeptOnPhone], as `rememberKept { jrwiTaThumbs() }`. */
@Composable
internal fun <T> rememberKept(which: KeptOnPhone.() -> T): T {
    val context = LocalContext.current
    return remember {
        EntryPointAccessors.fromApplication(context.applicationContext, KeptOnPhone::class.java)
            .which()
    }
}
