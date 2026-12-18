package nl.sandergrootendorst.lightpod

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Tegenhanger van CoverImageCache in ContentView.swift (sinds iOS babe014, build 19): de kleine hoesjes
 * in de lijsten, met een grens aan het laden.
 * - Hooguit twee hoesjes tegelijk ophalen en inlezen, in de volgorde waarin de regels erom vragen.
 * - Vragen meer regels om hetzelfde hoesje, dan wordt het één keer opgehaald.
 * - Schuift een regel uit beeld voordat zijn hoesje aan de beurt is, dan vervalt de aanvraag;
 *   een hoesje dat al geladen wordt, gaat wel door.
 * - Lukt een hoesje niet, dan wordt het een minuut lang niet opnieuw geprobeerd (de laatste 256).
 * - De laatste 96 hoesjes blijven in het geheugen.
 *
 * Alleen gebruiken vanaf de hoofdthread (of in de tests vanaf één thread); [scope] moet daar ook draaien.
 */
class CoverQueue<T : Any>(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Request<T>(val load: suspend () -> T?) {
        val result = CompletableDeferred<T?>()
        var waiters = 0
    }

    private val images = Recent<T>(IMAGES)
    private val failures = Recent<Long>(FAILURES)
    private val requests = HashMap<String, Request<T>>()
    private val queued = ArrayDeque<String>()
    private val running = HashSet<String>()

    /** Het hoesje [key] als het al in het geheugen staat. */
    fun cached(key: String): T? = images[key]

    /** Bewaart een hoesje dat buiten de rij om geladen is (localOnly op iOS, sinds 4a16bcc) in het geheugen. */
    fun store(key: String, image: T) {
        images[key] = image
    }

    /**
     * Het hoesje [key]: uit het geheugen, of in de rij om te laden met [load]. Geeft null als het niet
     * lukte, of als het kort geleden ook al niet lukte.
     */
    suspend fun image(key: String, load: suspend () -> T?): T? {
        currentCoroutineContext().ensureActive()
        images[key]?.let { return it }
        failures[key]?.let { retry -> if (retry > clock()) return null }
        val request = requests.getOrPut(key) {
            queued.addLast(key)
            Request(load)
        }
        request.waiters += 1
        startQueued()
        try {
            return request.result.await()
        } finally {
            request.waiters -= 1
            // Wacht niemand meer en is het nog niet aan de beurt geweest, dan vervalt de aanvraag.
            if (request.waiters == 0 && key !in running && requests[key] === request) {
                requests.remove(key)
                queued.remove(key)
            }
        }
    }

    private fun startQueued() {
        while (running.size < CONCURRENT && queued.isNotEmpty()) {
            val key = queued.removeFirst()
            val request = requests[key] ?: continue
            running += key
            scope.launch {
                val image = try {
                    request.load()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (image != null) images[key] = image else failures[key] = clock() + RETRY_MS
                requests.remove(key)
                running.remove(key)
                request.result.complete(image)
                startQueued()
            }
        }
    }

    /** Onthoudt de laatst gebruikte [limit] waarden (countLimit van NSCache op iOS). */
    private class Recent<V>(private val limit: Int) : LinkedHashMap<String, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?) = size > limit
    }

    internal companion object {
        /** Zoveel hoesjes tegelijk ophalen en inlezen (twee op iOS). */
        const val CONCURRENT = 2

        /** Na een mislukt hoesje zo lang niet opnieuw proberen (60 seconden op iOS). */
        const val RETRY_MS = 60_000L

        const val IMAGES = 96
        const val FAILURES = 256
    }
}
