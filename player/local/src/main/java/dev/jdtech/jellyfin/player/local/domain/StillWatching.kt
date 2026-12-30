package dev.jdtech.jellyfin.player.local.domain

/**
 * Whether somebody may no longer be watching: a video started by itself and ended without anything
 * being touched meanwhile. The player tells it what happens, and asks before it goes on to another.
 */
class StillWatching {
    // Whether what plays started by itself, with nobody touching anything since the last one ended
    private var byItself = false

    // Whether what plays next does
    private var nextByItself = false

    private var touched = false

    // Whether what ended had played through like that
    private var unattended = false

    /** Whether to ask before another video plays: so far nobody was there. */
    val asks: Boolean
        get() = unattended && !touched

    /** Somebody did something: a tap, a key, or a press in the phone's media controls. */
    fun touched() {
        touched = true
    }

    /** What plays ended. From now on it counts whether anybody is there for the next. */
    fun ended() {
        unattended = byItself && !touched
        touched = false
    }

    /** Another video follows without being picked, unless somebody still does pick one. */
    fun goesOnByItself() {
        nextByItself = true
    }

    /** A video starts, or the same one loaded [again]. */
    fun started(again: Boolean) {
        // One that's a playlist by itself starts over as any other follows
        if (again && !nextByItself) return
        byItself = nextByItself && !touched
        nextByItself = false
        touched = false
        unattended = false
    }
}
