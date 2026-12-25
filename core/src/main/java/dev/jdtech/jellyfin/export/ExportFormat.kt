package dev.jdtech.jellyfin.export

/** The name of the export's folder in the one that's picked. */
const val EXPORT_FOLDER = "TubeArchivist export"

internal const val EXPORT_FORMAT = "tubearchivist-channel-export"
internal const val EXPORT_VERSION = 1

/** Goes with every export, for whoever writes something that reads it. */
internal val EXPORT_README =
    """
    TubeArchivist channel export, version $EXPORT_VERSION
    =========================================

    Channels as a TubeArchivist server had them, with everything needed to show and play them
    without the server. Comments are left out. All JSON is UTF-8.

    index.json                      the channels in this export; start here
    channels/<channel id>/
        channel.json                the channel, its totals and its pictures
        videos.json                 every video's details in one list, oldest upload first
        playlists.json              the playlists with videos of the channel in them
        queue.json                  videos of the channel not downloaded: pending and ignored
        banner.*  thumb.*  tvart.*  the channel's pictures
        playlists/<playlist id>.*   the playlists' pictures
        queue/<video id>.*          the pictures of the videos in queue.json
        videos/<video id>/
            video.json              the video's details
            video.mp4               the file, as TubeArchivist has it
            thumb.jpg               its thumbnail
            subtitle.<lang>.<source>.vtt    its subtitles; source is user or auto

    index.json
    ----------
    format              "$EXPORT_FORMAT"
    version             $EXPORT_VERSION
    ta_version          the server's version
    updated             when the export was last written, ISO 8601 in UTC
    channels[]
        channel_id, channel_name
        path            the channel's folder, from the folder this file is in
        exported        when the channel was exported, or null while it never finished
        complete        false when it was stopped or something couldn't be had. Then videos.json
                        may be missing or older; every folder in videos/ that has a video.json
                        is whole
        videos, bytes   how many videos have their file here, and the size of those files
        problems[]      what's missing: youtube_id (null for the channel itself), title, what,
                        reason

    The details
    -----------
    channel.json, video.json, playlists.json and queue.json hold TubeArchivist's own API answers
    with every field unchanged, such as title, description, published, stats.view_count,
    stats.like_count, tags, chapters, streams, sponsorblock and player (watched and position).
    Addresses in them (media_url, vid_thumb_url and the like) are the server's. What this export
    adds is under "export", where every path is from the channel's own folder:

    channel.json        export: { banner, thumb, tvart, aggs, nav }
                        aggs and nav are the server's answers with the channel's totals and tabs
    video.json          export: { media, media_bytes, thumbnail,
                                  subtitles: [{ lang, name, source, file }],
                                  similar: [{ youtube_id, title, channel_id, channel_name,
                                              published, duration }] }
    videos.json         the same, without "channel" (it's in channel.json) and export.similar
    playlists.json      export: { thumbnail }
                        playlist_entries[].downloaded is about the server; whether a video is
                        here is in videos.json. Entries can be of channels that aren't here
    queue.json          export: { thumbnail }; status is pending or ignore

    A path is null when the server didn't have the file.
    """
        .trimIndent() + "\n"
