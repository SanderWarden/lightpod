package nl.sandergrootendorst.lightpod.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Een paar eenvoudige pictogrammen (paden uit Material Icons, Apache 2.0), zodat er geen
// extra pictogrammenbibliotheek nodig is. Tegenhangers van de SF Symbols in ContentView.swift.
object LightpodIcons {
    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
            .build()

    /** arrow.clockwise */
    val Refresh = icon(
        "Refresh",
        "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z",
    )

    /** stop.fill */
    val Stop = icon("Stop", "M6,6h12v12H6z")

    /** plus */
    val Add = icon("Add", "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z")

    /** plus.circle: in de playlist zetten. */
    val AddCircle = icon(
        "AddCircle",
        "M13,7h-2v4H7v2h4v4h2v-4h4v-2h-4V7zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z",
    )

    /** checkmark.circle.fill: staat in de playlist. */
    val CheckCircle = icon(
        "CheckCircle",
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM10,17l-5,-5 1.41,-1.41L10,14.17l7.59,-7.59L19,8l-9,9z",
    )

    /** minus.circle.fill: uit de playlist halen (op het Playlist-tabblad). */
    val RemoveCircle = icon(
        "RemoveCircle",
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM17,13H7v-2h10v2z",
    )

    /** moon: slaaptimer uit. */
    val Moon = icon(
        "Moon",
        "M9.27,4.49c-1.63,7.54 3.75,12.41 7.66,13.8C15.54,19.38 13.81,20 12,20c-4.41,0 -8,-3.59 -8,-8C4,8.55 6.2,5.6 9.27,4.49M11.99,2.01C6.4,1.82 2,6.48 2,12c0,5.52 4.48,10 10,10c3.71,0 6.93,-2.02 8.66,-5.02c-7.51,-0.25 -12.09,-8.43 -8.32,-14.97C12.25,2.01 12.12,2.01 11.99,2.01L11.99,2.01z",
    )

    /** moon.fill: slaaptimer aan. */
    val MoonFilled = icon(
        "MoonFilled",
        "M12.34,2.02C6.59,1.82 2,6.42 2,12c0,5.52 4.48,10 10,10c3.71,0 6.93,-2.02 8.66,-5.02C13.15,16.73 8.57,8.55 12.34,2.02z",
    )

    /** checkmark */
    val Check = icon("Check", "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z")

    /** chevron.left */
    val ChevronLeft = icon("ChevronLeft", "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z")

    /** chevron.down: het afspeelblad en de shownotes sluiten. */
    val ChevronDown = icon("ChevronDown", "M16.59,8.59L12,13.17 7.41,8.59 6,10l6,6 6,-6z")

    /** chevron.right */
    val ChevronRight = icon("ChevronRight", "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")

    /** magnifyingglass */
    val Search = icon(
        "Search",
        "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z",
    )

    /** xmark.circle.fill */
    val Clear = icon(
        "Clear",
        "M12,2C6.47,2 2,6.47 2,12s4.47,10 10,10 10,-4.47 10,-10S17.53,2 12,2zM17,15.59L15.59,17 12,13.41 8.41,17 7,15.59 10.59,12 7,8.41 8.41,7 12,10.59 15.59,7 17,8.41 13.41,12 17,15.59z",
    )

    /** antenna.radiowaves.left.and.right */
    val Antenna = icon(
        "Antenna",
        "M7.76,16.24C6.67,15.16 6,13.66 6,12s0.67,-3.16 1.76,-4.24l1.42,1.42C8.45,9.9 8,10.9 8,12c0,1.1 0.45,2.1 1.17,2.83L7.76,16.24zM16.24,16.24C17.33,15.16 18,13.66 18,12s-0.67,-3.16 -1.76,-4.24l-1.42,1.42C15.55,9.9 16,10.9 16,12c0,1.1 -0.45,2.1 -1.17,2.83L16.24,16.24zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2s2,-0.9 2,-2S13.1,10 12,10zM20,12c0,2.21 -0.9,4.21 -2.35,5.65l1.42,1.42C20.88,17.26 22,14.76 22,12s-1.12,-5.26 -2.93,-7.07l-1.42,1.42C19.1,7.79 20,9.79 20,12zM6.35,6.35L4.93,4.93C3.12,6.74 2,9.24 2,12s1.12,5.26 2.93,7.07l1.42,-1.42C4.9,16.21 4,14.21 4,12S4.9,7.79 6.35,6.35z",
    )

    /** waveform */
    val Waveform = icon("Waveform", "M7,18h2V6H7v12zM11,22h2V2h-2v20zM3,14h2v-4H3v4zM15,18h2V6h-2v12zM19,10v4h2v-4h-2z")

    /** play.fill */
    val Play = icon("Play", "M8,5v14l11,-7z")

    /** pause.fill */
    val Pause = icon("Pause", "M6,19h4V5H6v14zM14,5v14h4V5h-4z")

    /** De pijl van gobackward.15; het getal 15 komt er als tekst in (zie MiniPlayer). */
    val Replay = icon(
        "Replay",
        "M12,5V1L7,6l5,5V7c3.31,0 6,2.69 6,6s-2.69,6 -6,6 -6,-2.69 -6,-6H4c0,4.42 3.58,8 8,8s8,-3.58 8,-8 -3.58,-8 -8,-8z",
    )

    /** arrow.down.circle: aflevering downloaden. */
    val Download = icon(
        "Download",
        "M12,4c4.41,0 8,3.59 8,8s-3.59,8 -8,8s-8,-3.59 -8,-8S7.59,4 12,4M12,2C6.48,2 2,6.48 2,12c0,5.52 4.48,10 10,10c5.52,0 10,-4.48 10,-10C22,6.48 17.52,2 12,2L12,2zM13,12l0,-4h-2l0,4H8l4,4l4,-4H13z",
    )

    /** arrow.down.circle.fill: gedownload. */
    val Downloaded = icon(
        "Downloaded",
        "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10s10,-4.48 10,-10S17.52,2 12,2zM12,16l-4,-4h3V8h2v4h3L12,16z",
    )

    /** trash: download verwijderen. */
    val Trash = icon(
        "Trash",
        "M16,9v10H8V9h8m-1.5,-6h-5l-1,1H5v2h14V4h-3.5l-1,-1zM18,7H6v12c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7z",
    )

    /** playlist_add: in de playlist zetten (vegen en menu). */
    val ListAdd = icon("ListAdd", "M14,10H3v2h11V10zM14,6H3v2h11V6zM18,14v-4h-2v4h-4v2h4v4h2v-4h4v-2H18zM3,16h7v-2H3V16z")

    /** playlist_add_check: staat in de playlist. */
    val ListCheck = icon(
        "ListCheck",
        "M14,10H2v2h12V10zM14,6H2v2h12V6zM2,16h8v-2H2V16zM21.5,11.5L23,13l-6.99,7l-4.51,-4.5L13,14l3.01,3L21.5,11.5z",
    )

    /** Drie streepjes: slepen om de volgorde te veranderen. */
    val DragHandle = icon("DragHandle", "M4,7h16v1.5H4V7zM4,11.25h16v1.5H4V11.25zM4,15.5h16v1.5H4V15.5z")

    /** Een pijl omlaag op een streep: downloaden en gedownload. */
    val DownloadLine = icon("DownloadLine", "M5,20h14v-2H5V20zM19,9h-4V3H9v6H5l7,7L19,9z")

    /** Balkjes: speelt nu. */
    val Bars = icon("Bars", "M10,20h4V4h-4V20zM4,20h4v-8H4V20zM16,9v11h4V9H16z")

    /** Drie puntjes: meer acties. */
    val More = icon(
        "More",
        "M6,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM18,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2 -0.9,-2 -2,-2z",
    )

    /** xmark: Dismiss, uit Recent Episodes halen. */
    val Close = icon(
        "Close",
        "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z",
    )

    /** Lijst met een min: uit de playlist halen (text.badge.minus op iOS). */
    val ListRemove = icon("ListRemove", "M14,10H3v2h11V10zM14,6H3v2h11V6zM3,16h7v-2H3V16zM12,14h10v2H12V14z")

    /** Tabblad Episodes (inbox). */
    val Inbox = icon(
        "Inbox",
        "M19,3H4.99C3.88,3 3.01,3.89 3.01,5L3,19c0,1.1 0.88,2 1.99,2H19c1.1,0 2,-0.9 2,-2V5C21,3.89 20.1,3 19,3zM19,15h-4c0,1.66 -1.35,3 -3,3s-3,-1.34 -3,-3H4.99V5H19V15z",
    )

    /** Tabblad Playlist. */
    val QueueMusic = icon(
        "QueueMusic",
        "M15,6H3v2h12V6zM15,10H3v2h12V10zM3,16h8v-2H3V16zM17,6v8.18C16.69,14.07 16.35,14 16,14c-1.66,0 -3,1.34 -3,3s1.34,3 3,3s3,-1.34 3,-3V8h3V6H17z",
    )

    /** clock.arrow.circlepath: "Recently played" (sinds iOS 66903e2). */
    val History = icon(
        "History",
        "M13,3c-4.97,0 -9,4.03 -9,9L1,12l3.89,3.89 0.07,0.14L9,12L6,12c0,-3.87 3.13,-7 7,-7s7,3.13 7,7 -3.13,7 -7,7c-1.93,0 -3.68,-0.79 -4.94,-2.06l-1.42,1.42C8.27,19.99 10.51,21 13,21c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,8v5l4.28,2.54 0.72,-1.21 -3.5,-2.08L13.5,8L12,8z",
    )

    /** notes: shownotes. */
    val Notes = icon("Notes", "M3,18h12v-2H3V18zM3,6v2h18V6H3zM3,13h18v-2H3V13z")
}
