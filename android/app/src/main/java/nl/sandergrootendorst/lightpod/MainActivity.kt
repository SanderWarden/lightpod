package nl.sandergrootendorst.lightpod

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.MainScope
import nl.sandergrootendorst.lightpod.ui.LightpodApp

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
        val playback = Playback(archive, player, PreferenceSettings(app), scope)
        player.playback = playback
        Shared(Library(archive, scope), playback, player).also { shared = it }
    }
}

/** De laatst gekozen aflevering, in Androids SharedPreferences (UserDefaults op iOS). */
private class PreferenceSettings(context: Context) : PlaybackSettings {
    private val preferences = context.getSharedPreferences("playback", Context.MODE_PRIVATE)

    override var episode: String?
        get() = preferences.getString("episode", null)
        set(value) = preferences.edit().putString("episode", value).apply()
}
