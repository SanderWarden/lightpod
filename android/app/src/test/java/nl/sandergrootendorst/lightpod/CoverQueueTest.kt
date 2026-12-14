package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Hooguit twee hoesjes tegelijk, één keer per hoesje, en een minuut niet opnieuw na een mislukking (iOS babe014). */
class CoverQueueTest {
    private var now = 0L

    /** Laadt hoesjes pas als de test ze vrijgeeft, en schrijft op welke er begonnen zijn. */
    private class Loads {
        val started = mutableListOf<String>()
        val gates = HashMap<String, CompletableDeferred<String?>>()

        fun load(key: String): suspend () -> String? = {
            started += key
            gates.getOrPut(key) { CompletableDeferred() }.await()
        }

        fun finish(key: String, image: String? = key.uppercase()) {
            gates.getOrPut(key) { CompletableDeferred() }.complete(image)
        }
    }

    private fun CoroutineScope.queue() = CoverQueue<String>(this, clock = { now })

    /** Laat alles lopen wat kan lopen. */
    private suspend fun settle() = repeat(10) { yield() }

    @Test
    fun atMostTwoLoadAtATimeInTheOrderAsked() = runBlocking {
        val queue = queue()
        val loads = Loads()
        val results = mutableMapOf<String, String?>()
        for (key in listOf("a", "b", "c", "d")) launch { results[key] = queue.image(key, loads.load(key)) }
        settle()
        assertEquals(listOf("a", "b"), loads.started)
        loads.finish("b")
        settle()
        assertEquals(listOf("a", "b", "c"), loads.started)
        loads.finish("a")
        settle()
        assertEquals(listOf("a", "b", "c", "d"), loads.started)
        loads.finish("c")
        loads.finish("d")
        settle()
        assertEquals(mapOf("a" to "A", "b" to "B", "c" to "C", "d" to "D"), results)
    }

    @Test
    fun theSameCoverLoadsOnceForEveryRow() = runBlocking {
        val queue = queue()
        val loads = Loads()
        val first = launch { assertEquals("A", queue.image("a", loads.load("a"))) }
        val second = launch { assertEquals("A", queue.image("a", loads.load("a"))) }
        settle()
        loads.finish("a")
        first.join()
        second.join()
        assertEquals(listOf("a"), loads.started)
        assertEquals("uit het geheugen", "A", queue.cached("a"))
        assertEquals("A", queue.image("a", loads.load("a")))
        assertEquals(listOf("a"), loads.started)
    }

    @Test
    fun aRowThatScrollsAwayBeforeItsTurnDropsItsCover() = runBlocking {
        val queue = queue()
        val loads = Loads()
        launch { queue.image("a", loads.load("a")) }
        launch { queue.image("b", loads.load("b")) }
        val gone = launch { queue.image("c", loads.load("c")) }
        launch { queue.image("d", loads.load("d")) }
        settle()
        gone.cancel()
        settle()
        loads.finish("a")
        settle()
        assertEquals("c vervalt, d is aan de beurt", listOf("a", "b", "d"), loads.started)
        loads.finish("b")
        loads.finish("d")
    }

    @Test
    fun aCoverThatIsLoadingGoesOnWhenItsRowScrollsAway() = runBlocking {
        val queue = queue()
        val loads = Loads()
        val gone = launch { queue.image("a", loads.load("a")) }
        settle()
        gone.cancel()
        loads.finish("a")
        settle()
        assertEquals("A", queue.cached("a"))
    }

    @Test
    fun aFailedCoverIsNotTriedAgainForAMinute() = runBlocking {
        val queue = queue()
        val loads = Loads()
        loads.finish("a", image = null)
        assertNull(queue.image("a", loads.load("a")))
        now += 59_000
        assertNull(queue.image("a", loads.load("a")))
        assertEquals(listOf("a"), loads.started)
        now += 2_000
        loads.gates.remove("a")
        loads.finish("a")
        assertEquals("A", queue.image("a", loads.load("a")))
        assertEquals(listOf("a", "a"), loads.started)
    }
}
