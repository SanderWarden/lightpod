package nl.sandergrootendorst.lightpod

// De meldingen van Library en Playback. De zinnen zelf staan in res/values/strings.xml
// (zie ui/Messages.kt), met dezelfde tekst als op iOS. Zo blijven Library en Playback
// zonder telefoon te testen, en is vertalen later alleen een kwestie van strings.xml.

sealed interface Message {
    /** "Couldn’t open your episode library. …" met de foutmelding erachter. */
    data class LibraryUnavailable(val detail: String) : Message

    /** "Couldn’t refresh episodes for …." */
    data class RefreshFailed(val title: String) : Message

    /** Een foutmelding van het systeem zelf (error.localizedDescription op iOS). */
    data class Error(val detail: String) : Message

    /** "Couldn’t download “…”. Try again." */
    data class DownloadFailed(val title: String) : Message

    /** "Couldn’t remove the download." */
    data object DownloadNotRemoved : Message

    /** "Couldn’t clean up a missing download." (sinds iOS f81db92): een download zonder bestand bleef in de lijst. */
    data object DownloadCleanupFailed : Message

    /** "Couldn’t save your playlist." */
    data object PlaylistNotSaved : Message

    /**
     * "Couldn’t reload your playlist." (sinds iOS b29ff40): bewaren lukte niet, en daarna lukte het ook niet om de
     * bewaarde playlist weer te lezen. Sinds b29ff40 is "Couldn’t save your playlist order." weg; ook een
     * mislukte volgorde geeft "Couldn’t save your playlist.".
     */
    data object PlaylistNotReloaded : Message

    /** "Couldn’t save your listening history." */
    data object HistoryNotSaved : Message

    /** "Couldn’t restore your listening position." */
    data object PositionNotRestored : Message

    /** "Couldn’t play this episode. Check your connection and try again." */
    data object PlayFailed : Message

    /** "Couldn’t play the downloaded file." (sinds iOS b29ff40): dan biedt Retry "Download again" en "Stream episode". */
    data object DownloadedFileFailed : Message

    /** "Couldn’t load the next episode." (sinds iOS b6ced42) */
    data object NextEpisodeFailed : Message

    /**
     * "Couldn’t save your listening queue." (sinds iOS babe014; daarvoor "Couldn’t save the show queue."):
     * de keuze met zijn lijst kon niet bewaard worden.
     */
    data object QueueNotSaved : Message
}
