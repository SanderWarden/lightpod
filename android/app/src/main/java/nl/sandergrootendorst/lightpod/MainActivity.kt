package nl.sandergrootendorst.lightpod

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Trace
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.MainScope
import nl.sandergrootendorst.lightpod.ui.LightpodApp
import java.io.File

// Tegenhanger van MyApp.swift.
class MainActivity : ComponentActivity() {
    private lateinit var app: Shared

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = shared(this)
        // De app is altijd donker, dus de statusbalk krijgt altijd lichte iconen.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { LightpodApp(app.library, app.playback) }
    }

    override fun onResume() {
        super.onResume()
        // Zoals scenePhase .active op iOS: de lijsten gelden vanaf nu, en de schuifbalk loopt mee.
        app.playback.setVisible(true)
        app.library.listDate = System.currentTimeMillis()
    }

    override fun onPause() {
        super.onPause()
        // Zoals scenePhase niet-.active op iOS: de luisterpositie bewaren en de schuifbalk stilzetten.
        app.playback.setVisible(false)
    }
}

/** Wat de hele app deelt, zolang die draait: de schermen en de mediadienst. */
class Shared(val library: Library, val playback: Playback, val player: MediaPlayer)

@Volatile private var shared: Shared? = null

/** Eén bibliotheek en één speler voor de hele app. Alleen aanroepen vanaf de hoofdthread. */
fun shared(context: Context): Shared = shared ?: synchronized(Shared::class.java) {
    shared ?: run {
        val app = context.applicationContext
        val archive = EpisodeArchive(AndroidDatabase(app))
        val scope = MainScope()
        val player = MediaPlayer(app)
        // Downloads in de opslag van de app (map Podcasts), niet in de back-up (res/xml/backup_rules.xml).
        // Sinds iOS b29ff40 telt een download alleen als het af te spelen audio is (AndroidAudioCheck).
        val downloads = Downloads(File(app.filesDir, "Podcasts"), File(app.cacheDir, "Transfers"), AndroidAudioCheck)
        val covers = Covers(app.cacheDir, ::shrinkCover)
        // De lijsten van niet-gevolgde podcasts waaruit je speelt, als "show-queue-…" in de opslag van de app.
        val playback = Playback(
            archive, player, PreferenceSettings(app), scope, trace = SystemTrace(), downloads = downloads, queues = app.filesDir,
        )
        player.playback = playback
        val library = Library(archive, scope, downloads, covers)
        playback.attach(library)
        Shared(library, playback, player).also { shared = it }
    }
}

/**
 * De tijdmeting "Play to player start" in Androids systeemtracering (OSSignposter op iOS), te zien in
 * de profiler van Android Studio of Perfetto. Doet niets als er niet gemeten wordt, en pas vanaf Android 10.
 */
private class SystemTrace : StartupTrace {
    private var cookie = 0

    override fun begin(media: String): StartupTrace.Interval {
        if (Build.VERSION.SDK_INT < 29) return StartupTrace.Interval {}
        // Zoals startupLog.isEnabled op iOS: zonder meting niets bijhouden.
        if (!Trace.isEnabled()) return StartupTrace.Interval {}
        // Elke meting een eigen nummer, zodat een tik op een regel er een kan beginnen terwijl de vorige nog loopt.
        cookie += 1
        val id = cookie
        Trace.beginAsyncSection(NAME, id)
        // Van het toestel of gestreamd, als kort merkteken bij het begin (Source op iOS).
        Trace.beginSection("$NAME source: $media")
        Trace.endSection()
        return StartupTrace.Interval { outcome ->
            Trace.endAsyncSection(NAME, id)
            // De uitkomst (playing, cancelled, failed, …) als een kort merkteken op hetzelfde moment.
            Trace.beginSection("$NAME: $outcome")
            Trace.endSection()
        }
    }

    private companion object {
        const val NAME = "Play to player start"
    }
}

/** De laatst gekozen aflevering, in Androids SharedPreferences (UserDefaults op iOS). */
private class PreferenceSettings(context: Context) : PlaybackSettings {
    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    override var episode: String?
        get() = preferences.getString("episode", null)
        set(value) = preferences.edit().putString("episode", value).apply()

    override var session: String?
        get() = preferences.getString("playbackSession", null)
        set(value) = preferences.edit().putString("playbackSession", value).apply()
}
