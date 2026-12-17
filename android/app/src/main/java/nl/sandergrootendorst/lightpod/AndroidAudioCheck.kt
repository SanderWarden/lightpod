package nl.sandergrootendorst.lightpod

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

/**
 * Kijkt met Androids eigen MediaExtractor of een download audio is (Downloads.validate op iOS, sinds b29ff40;
 * daar met AVURLAsset: isPlayable en minstens één audiospoor). Het bestand moet te openen zijn en een spoor met
 * een audio-type hebben; een foutpagina van de server of een kapot bestand valt dan af.
 *
 * Verschil met iOS: daar controleert dezelfde speler die ook afspeelt. Hier is het de MediaExtractor van het
 * systeem en niet Media3 zelf, zonder extra bibliotheek. Die kent de gewone podcastformaten (MP3, AAC, M4A,
 * Ogg/Opus, FLAC, WAV). iOS geeft het tijdelijke bestand een extensie als hint; MediaExtractor kijkt naar de
 * inhoud zelf en heeft die hint niet nodig.
 */
object AndroidAudioCheck : AudioCheck {
    override fun isPlayableAudio(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            (0 until extractor.trackCount).any { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }
}
