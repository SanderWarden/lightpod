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
    private lateinit var library: Library

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = sharedLibrary(this)
        // De app is altijd donker, dus de statusbalk krijgt altijd lichte iconen.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { LightpodApp(library) }
    }

    override fun onResume() {
        super.onResume()
        // Zoals scenePhase .active op iOS: de lijsten gelden vanaf nu.
        library.listDate = System.currentTimeMillis()
    }
}

@Volatile private var shared: Library? = null

/** Eén bibliotheek voor de hele app, zolang die draait. */
private fun sharedLibrary(context: Context): Library = shared ?: synchronized(Library::class.java) {
    shared ?: Library(EpisodeArchive(AndroidDatabase(context)), MainScope()).also { shared = it }
}
