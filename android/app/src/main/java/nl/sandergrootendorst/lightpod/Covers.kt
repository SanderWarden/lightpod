package nl.sandergrootendorst.lightpod

import java.io.File
import java.io.IOException

// Tegenhanger van Catalog.thumbnail op iOS: het hoesje van een podcast, verkleind tot 160 pixels,
// als PNG in de cache van de app. De cache gaat niet mee in back-ups, en Android mag hem leegmaken.

/**
 * [shrink] verkleint een plaatje tot een PNG van hooguit 160 pixels breed en hoog, of geeft null
 * als het geen plaatje is. Op de telefoon doet Androids BitmapFactory dat (AndroidCovers.kt).
 */
class Covers(private val directory: File, private val shrink: (ByteArray) -> ByteArray?) {

    /** Het bestand van hoesje [name] in de cache; het hoeft er nog niet te staan. */
    fun file(name: String): File = File(directory, name)

    /** Geeft de bestandsnaam van het hoesje in de cache, of null als het niet lukte. */
    suspend fun thumbnail(url: String): String? {
        val name = Catalog.coverName(url)
        val file = File(directory, name)
        if (file.exists()) return name
        val data = try {
            Catalog.cover(url)
        } catch (_: IOException) {
            return null
        }
        val png = shrink(data) ?: return null
        // Eerst naar een tijdelijk bestand, zodat er nooit een half hoesje staat (.atomic op iOS).
        directory.mkdirs()
        val part = File(directory, "$name.part")
        return try {
            part.writeBytes(png)
            if (part.renameTo(file)) name else null
        } catch (_: IOException) {
            null
        } finally {
            part.delete()
        }
    }

    companion object {
        /** De grootste zijde van een hoesje (kCGImageSourceThumbnailMaxPixelSize op iOS). */
        const val MAXIMUM_PIXELS = 160

        /** Breedte en hoogte van het hoesje: de grootste zijde hooguit 160, in dezelfde verhouding, nooit groter. */
        fun size(width: Int, height: Int, maximum: Int = MAXIMUM_PIXELS): Pair<Int, Int> {
            val largest = maxOf(width, height)
            if (largest <= maximum) return width to height
            val scale = maximum.toDouble() / largest
            return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
        }

        /**
         * Hoeveel kleiner BitmapFactory het plaatje al bij het inlezen mag maken (een macht van 2),
         * zodat een groot plaatje niet in zijn geheel in het geheugen hoeft. Daarna is de grootste zijde nog minstens 160.
         */
        fun sampleSize(width: Int, height: Int, maximum: Int = MAXIMUM_PIXELS): Int {
            val largest = maxOf(width, height)
            var sample = 1
            while (largest / (sample * 2) >= maximum) sample *= 2
            return sample
        }
    }
}
