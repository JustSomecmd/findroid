package dev.jdtech.jellyfin.settings.domain

object Constants {
    // Player - Media Segments
    object PlayerMediaSegmentsAutoSkip {
        const val ALWAYS = "always"
        const val PIP = "pip"
    }

    /** What happens at a SponsorBlock segment. */
    object SponsorBlock {
        const val BUTTON = "button"
        const val AUTO = "auto"
        const val OFF = "off"
    }

    /** What plays after a JRWI episode when both a Rolled and an episode could. */
    object AfterEpisode {
        const val NEXT = "next"
        const val ROLLED = "rolled"
    }

    /** The version of a JRWI episode the players go on to. */
    object EpisodeVersion {
        const val VIDEO = "video"
        const val AUDIO = "audio"
    }

    /** Whether what played goes back once the sleep timer has stopped it. */
    object SleepRewind {
        const val OFF = "off"
        const val ON = "on"
        /** As the switch in the timer's sheet says, each time it's set. */
        const val ASK = "ask"
    }

    // Network
    const val NETWORK_DEFAULT_REQUEST_TIMEOUT = 30_000L
    const val NETWORK_DEFAULT_CONNECT_TIMEOUT = 6_000L
    const val NETWORK_DEFAULT_SOCKET_TIMEOUT = 10_000L
}
