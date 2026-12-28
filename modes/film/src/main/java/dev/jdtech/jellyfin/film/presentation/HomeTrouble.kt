package dev.jdtech.jellyfin.film.presentation

import dev.jdtech.jellyfin.jrwi.JrwiApiException
import dev.jdtech.jellyfin.tubearchivist.TaApiException
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold

/** Why a Home has nothing from its server, or nothing new, for the page to say so. */
data class HomeTrouble(
    val reason: Reason,
    /** The page was in before the connection went, so it stays. */
    val loaded: Boolean,
    val onPhone: OnPhone,
) {
    enum class Reason {
        /** The phone is on no network at all. */
        NO_CONNECTION,

        /** It's on one, but the server doesn't answer. */
        NO_ANSWER,
    }
}

/** What offline mode has to show: how much [toPlay], and how many posts [toRead]. */
data class OnPhone(val toPlay: Int, val toRead: Int = 0) {
    val any: Boolean
        get() = toPlay + toRead > 0
}

/** How far a Home is with getting its page from its server. */
enum class HomeLoad {
    ASKING,
    IN,
    /** The server couldn't be reached. */
    NO_ANSWER,
    /** It answered, but not with the page. */
    FAILED,
}

/**
 * What's in the way of a Home, from how its [load] goes and whether the phone is [connected]; null
 * while nothing is. It stays as it was while the page is asked for again, so it doesn't come and go
 * with each try. [onPhone] is asked for when it begins.
 */
fun homeTrouble(
    load: Flow<HomeLoad>,
    connected: Flow<Boolean>,
    onPhone: suspend () -> OnPhone,
): Flow<HomeTrouble?> =
    combine(load, connected, ::Pair)
        .distinctUntilChanged()
        .runningFold(Step(load = null, trouble = null)) { before, (now, online) ->
            val reason =
                when {
                    !online -> HomeTrouble.Reason.NO_CONNECTION
                    now == HomeLoad.IN || now == HomeLoad.FAILED -> null
                    // Asked for now, or about to be, as the connection just came back
                    now == HomeLoad.ASKING || now == before.load ->
                        before.trouble?.takeIf { !it.loaded }?.reason
                    else -> HomeTrouble.Reason.NO_ANSWER
                }
            val trouble = reason?.let {
                val here = before.trouble?.onPhone ?: onPhone()
                HomeTrouble(it, loaded = now == HomeLoad.IN, onPhone = here)
            }
            Step(now, trouble)
        }
        .map { it.trouble }
        .distinctUntilChanged()

private class Step(val load: HomeLoad?, val trouble: HomeTrouble?)

/** Whether nothing answered, or only what stands before the server, such as a proxy. */
val Throwable.noAnswer: Boolean
    get() =
        when (this) {
            is TaApiException -> code in SERVER_AWAY
            is JrwiApiException -> code in SERVER_AWAY
            else -> this is IOException
        }

// Bad gateway, service unavailable, gateway timeout
private val SERVER_AWAY = 502..504
