package nl.sandergrootendorst.lightpod.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import nl.sandergrootendorst.lightpod.Message
import nl.sandergrootendorst.lightpod.R

/** De tekst van een melding uit Library of Playback, uit strings.xml. */
@Composable
fun Message.text(): String = when (this) {
    is Message.LibraryUnavailable -> stringResource(R.string.library_unavailable, detail)
    is Message.RefreshFailed -> stringResource(R.string.refresh_failed, title)
    is Message.Error -> detail
    is Message.DownloadFailed -> stringResource(R.string.download_failed, title)
    Message.DownloadNotRemoved -> stringResource(R.string.download_not_removed)
    Message.DownloadCleanupFailed -> stringResource(R.string.download_cleanup_failed)
    Message.PlaylistNotSaved -> stringResource(R.string.playlist_not_saved)
    Message.PlaylistNotReloaded -> stringResource(R.string.playlist_not_reloaded)
    Message.HistoryNotSaved -> stringResource(R.string.history_not_saved)
    Message.PositionNotRestored -> stringResource(R.string.position_not_restored)
    Message.PlayFailed -> stringResource(R.string.play_failed)
    Message.DownloadedFileFailed -> stringResource(R.string.downloaded_file_failed)
    Message.NextEpisodeFailed -> stringResource(R.string.next_episode_failed)
    Message.QueueNotSaved -> stringResource(R.string.queue_not_saved)
}
