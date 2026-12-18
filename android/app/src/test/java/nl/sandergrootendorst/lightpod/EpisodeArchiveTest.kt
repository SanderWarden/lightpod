package nl.sandergrootendorst.lightpod

import nl.sandergrootendorst.lightpod.Fixtures.DAY
import nl.sandergrootendorst.lightpod.Fixtures.FEED
import nl.sandergrootendorst.lightpod.Fixtures.episode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EpisodeArchiveTest {
    private val now = System.currentTimeMillis()
    private val sql = JdbcSql()
    private val archive = EpisodeArchive(sql)

    private fun follow(feed: String = FEED, title: String = "Test Cast", episodes: List<Episode>) =
        archive.setFollowed(true, FollowedPodcast(title, feed, episodes))

    @Test
    fun followingSurvivesARestart() {
        val file = File.createTempFile("lightpod", ".sqlite")
        try {
            JdbcSql(file).use { first ->
                EpisodeArchive(first).setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(episode(1, now))))
            }
            JdbcSql(file).use { second ->
                val reopened = EpisodeArchive(second)
                val follows = reopened.start()
                assertEquals(listOf("Test Cast"), follows.map { it.title })
                assertEquals(listOf("Episode 1"), follows[0].episodes.map { it.title })
                assertEquals(listOf("Episode 1"), reopened.recent(now, 51).map { it.title })
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun unfollowRemovesEpisodesAndValidators() {
        archive.setFollowed(true, FollowedPodcast("Test Cast", FEED, listOf(episode(1, now))), FeedValidators("\"e\"", null))
        assertEquals(1, archive.validators().size)
        val follows = archive.setFollowed(false, FollowedPodcast("Test Cast", FEED, emptyList()))
        assertTrue(follows.isEmpty())
        assertTrue(archive.validators().isEmpty())
        assertTrue(archive.episodes(FEED).isEmpty())
    }

    @Test
    fun followOrderIsKept() {
        follow("https://a.example.com/feed", "A", emptyList())
        val follows = follow("https://b.example.com/feed", "B", emptyList())
        assertEquals(listOf("A", "B"), follows.map { it.title })
    }

    @Test
    fun hiddenEpisodesLeaveRecentEpisodes() {
        val gone = episode(1, now - DAY)
        follow(episodes = listOf(gone, episode(2, now - 2 * DAY)))
        assertTrue(archive.hideFromRecent(gone.url))
        assertFalse("al verborgen", archive.hideFromRecent(gone.url))
        assertEquals(listOf("Episode 2"), archive.recent(now, 51).map { it.title })
        archive.markHeard(gone)
        assertEquals("ook beluisterd blijft hij weg", listOf("Episode 2"), archive.recent(now, 51).map { it.title })
        assertEquals("op de podcastpagina staat hij nog", 2, archive.episodes(FEED).size)
    }

    @Test
    fun recentHidesEpisodesOlderThanOneMonth() {
        follow(episodes = listOf(episode(1, now - 2 * DAY), episode(2, now - 45 * DAY), episode(3, now - 10 * DAY)))
        assertEquals(listOf("Episode 1", "Episode 3"), archive.recent(now, 51).map { it.title })
    }

    @Test
    fun episodeWithoutDateCountsFromFirstSeen() {
        follow(episodes = listOf(episode(1, published = null)))
        assertEquals(1, archive.recent(now, 51).size)
        assertEquals(0, archive.recent(now + 40 * DAY, 51).size)
        assertNotNull(archive.episodes(FEED).single().firstSeen)
    }

    @Test
    fun heardEpisodesStayVisible() {
        follow(episodes = listOf(episode(1, now - 90 * DAY), episode(2, now - 80 * DAY)))
        sql.execute("INSERT INTO history(audio,heard) VALUES(?,1)", listOf("https://cdn.example.com/audio/2.mp3"))
        assertEquals(listOf("Episode 2"), archive.recent(now, 51).map { it.title })
    }

    @Test
    fun sameAudioInTwoFeedsAppearsOnce() {
        val shared = "https://cdn.example.com/audio/shared.mp3"
        follow("https://a.example.com/feed", "A", listOf(episode(1, now - DAY, "https://a.example.com/feed", shared)))
        follow("https://b.example.com/feed", "B", listOf(episode(1, now - DAY, "https://b.example.com/feed", shared)))
        assertEquals(1, archive.recent(now, 51).size)
    }

    @Test
    fun recentPagesWithoutGapsOrRepeats() {
        // 120 afleveringen, één per uur; ook twee met dezelfde datum.
        val items = (1..120).map { episode(it, now - it * 60L * 60 * 1000) } +
            episode(500, now - 3 * 60L * 60 * 1000)
        follow(episodes = items)
        val seen = mutableListOf<Episode>()
        var page = archive.recent(now, 51)
        assertEquals(51, page.size)
        seen += page.take(50)
        page = archive.recent(now, 51, after = seen.last())
        assertEquals(51, page.size)
        seen += page.take(50)
        page = archive.recent(now, 51, after = seen.last())
        assertEquals(21, page.size)
        seen += page
        assertEquals(121, seen.size)
        assertEquals(121, seen.map { it.url }.toSet().size)
        val dates = seen.map { it.published!! }
        assertEquals(dates.sortedDescending(), dates)
    }

    @Test
    fun recentWorksForALargeArchive() {
        // Meer dan 255 afleveringen: de andere zoekweg in recent().
        follow(episodes = (1..300).map { episode(it, now - it * 60L * 1000) })
        val first = archive.recent(now, 51)
        assertEquals(51, first.size)
        assertEquals("Episode 1", first[0].title)
        val second = archive.recent(now, 51, after = first[49])
        assertEquals("Episode 51", second[0].title)
    }

    @Test
    fun podcastPagesOfFifty() {
        follow(episodes = (1..120).map { episode(it, now - it * DAY) })
        val first = archive.episodes(FEED)
        assertEquals(51, first.size)
        assertEquals("Episode 1", first[0].title)
        val second = archive.episodes(FEED, after = first[49])
        assertEquals("Episode 51", second[0].title)
        val third = archive.episodes(FEED, after = second[49])
        assertEquals(20, third.size)
    }

    @Test
    fun mergeRecognisesAnEpisodeByGuidWhenItsAudioLinkChanges() {
        follow(episodes = listOf(episode(1, now - DAY)))
        val firstSeen = archive.episodes(FEED).single().firstSeen
        val moved = episode(1, now - DAY, audio = "https://cdn.example.com/moved/1.mp3")
        val changed = archive.apply(listOf(FEED to FeedContent(listOf(moved), null, FeedValidators())))
        assertEquals(1, changed)
        val stored = archive.episodes(FEED).single()
        assertEquals("https://cdn.example.com/moved/1.mp3", stored.url)
        assertEquals(firstSeen, stored.firstSeen)
    }

    // Sinds iOS f81db92: een verhuisde aflevering neemt zijn luisterstand mee, en een dubbele GUID zegt niets.

    @Test
    fun aMovedEpisodeKeepsWhereYouWereHeardAndHidden() {
        val original = episode(1, now - DAY)
        follow(episodes = listOf(original, episode(2, now - 2 * DAY)))
        archive.savePosition(30.0, original.url)
        archive.markHeard(original)
        archive.hideFromRecent(original.url)
        val moved = episode(1, now - DAY, audio = "https://cdn.example.com/moved/1.mp3")
        archive.apply(listOf(FEED to FeedContent(listOf(moved, episode(2, now - 2 * DAY)), null, FeedValidators())))
        assertEquals(30.0, archive.position(moved.url), 0.0)
        assertFalse("al gehoord", archive.markHeard(moved))
        assertEquals("nog steeds weg uit Recent", listOf("Episode 2"), archive.recent(now, 51).map { it.title })
        // Downloads en de playlist kunnen nog naar de oude link wijzen: die houdt zijn stand.
        assertEquals(30.0, archive.position(original.url), 0.0)
    }

    @Test
    fun movingKeepsHeardOnTheNewLinkAndItsOwnPosition() {
        val original = episode(1, now - DAY)
        follow(episodes = listOf(original))
        archive.markHeard(original)
        val moved = episode(1, now - DAY, audio = "https://cdn.example.com/moved/1.mp3")
        archive.savePosition(12.0, moved.url)
        archive.apply(listOf(FEED to FeedContent(listOf(moved), null, FeedValidators())))
        assertFalse("gehoord telt ook op de nieuwe link", archive.markHeard(moved))
        assertEquals(12.0, archive.position(moved.url), 0.0)
    }

    @Test
    fun aGuidUsedTwiceInTheFeedIsNotAMatch() {
        val stored = episode(1, now - DAY).copy(guid = "same")
        follow(episodes = listOf(stored))
        archive.savePosition(30.0, stored.url)
        val update = listOf(
            episode(2, now).copy(guid = "same"),
            episode(3, now - 2 * DAY).copy(guid = "same"),
        )
        assertEquals(2, archive.apply(listOf(FEED to FeedContent(update, null, FeedValidators()))))
        assertEquals(listOf("Episode 2", "Episode 1", "Episode 3"), archive.episodes(FEED).map { it.title })
        assertEquals(0.0, archive.position(update[0].url), 0.0)
    }

    @Test
    fun aGuidOfTwoStoredEpisodesIsNotAMatch() {
        follow(episodes = listOf(episode(1, now - DAY).copy(guid = "same"), episode(2, now - 2 * DAY).copy(guid = "same")))
        val newer = episode(3, now).copy(guid = "same")
        assertEquals(1, archive.apply(listOf(FEED to FeedContent(listOf(newer), null, FeedValidators()))))
        assertEquals(listOf("Episode 3", "Episode 1", "Episode 2"), archive.episodes(FEED).map { it.title })
    }

    @Test
    fun aBrokenEpisodeIsSkippedAndTheListStaysFull() {
        follow(episodes = (1..5).map { episode(it, now - it * DAY) })
        sql.execute("UPDATE episodes SET payload='{' WHERE audio=?", listOf(episode(2, null).url))
        assertEquals(listOf("Episode 1", "Episode 3", "Episode 4"), archive.episodes(FEED, limit = 3).map { it.title })
        assertEquals(listOf("Episode 1", "Episode 3"), archive.recent(now, 2).map { it.title })
        assertEquals(4, archive.episodes(FEED).size)
        // Is de nieuwste kapot, dan blijft de podcast gewoon in de lijst, zonder hoesje.
        sql.execute("UPDATE episodes SET payload='{' WHERE audio=?", listOf(episode(1, null).url))
        val podcast = archive.start().single()
        assertEquals("Test Cast", podcast.title)
        assertTrue(podcast.episodes.isEmpty())
    }

    @Test
    fun unchangedEpisodesAreNotRewritten() {
        val items = listOf(episode(1, now - DAY), episode(2, now - 2 * DAY))
        follow(episodes = items)
        assertEquals(0, archive.apply(listOf(FEED to FeedContent(items, null, FeedValidators()))))
        val update = listOf(episode(1, now - DAY).copy(title = "Renamed"), episode(3, now))
        assertEquals(2, archive.apply(listOf(FEED to FeedContent(update, null, FeedValidators()))))
        assertEquals(listOf("Episode 3", "Renamed", "Episode 2"), archive.episodes(FEED).map { it.title })
    }

    @Test
    fun refreshOfAnUnfollowedFeedIsIgnored() {
        val count = archive.apply(listOf(FEED to FeedContent(listOf(episode(1, now)), null, FeedValidators("\"e\"", null))))
        assertEquals(0, count)
        assertTrue(archive.episodes(FEED).isEmpty())
        assertTrue(archive.validators().isEmpty())
    }

    @Test
    fun validatorsAreStoredUpdatedAndRemoved() {
        follow(episodes = emptyList())
        fun apply(validators: FeedValidators) =
            archive.apply(listOf(FEED to FeedContent(emptyList(), null, validators)))
        apply(FeedValidators("\"one\"", "Mon, 07 Dec 2026 10:00:00 GMT"))
        assertEquals(FeedValidators("\"one\"", "Mon, 07 Dec 2026 10:00:00 GMT"), archive.validators()[FEED])
        apply(FeedValidators("\"two\"", null))
        assertEquals(FeedValidators("\"two\"", null), archive.validators()[FEED])
        apply(FeedValidators())
        assertTrue(archive.validators().isEmpty())
    }

    private val audio = "https://cdn.example.com/audio/1.mp3"

    @Test
    fun positionIsZeroUntilSaved() {
        assertEquals(0.0, archive.position(audio), 0.0)
    }

    @Test
    fun savePositionCountsOnlyRealChanges() {
        assertEquals(1, archive.savePosition(12.5, audio))
        assertEquals(12.5, archive.position(audio), 0.0)
        assertEquals(0, archive.savePosition(12.5, audio))
        assertEquals(1, archive.savePosition(80.25, audio))
        assertEquals(80.25, archive.position(audio), 0.0)
    }

    // Sinds iOS 66903e2: "Recently played", de laatste tien, nieuwste eerst (zoals Tests/QueueRegression.swift).

    @Test
    fun recentlyPlayedKeepsTheLastTenNewestFirst() {
        val played = (1..12).map { episode(it, now - it * DAY) }
        for (item in played) archive.markHeard(item)
        assertFalse("opnieuw spelen is niet nieuw gehoord", archive.markHeard(played[3]))
        val expected = listOf(played[3]) + played.takeLast(10).reversed().filter { it.id != played[3].id }
        assertEquals(expected.map { it.title }, archive.recentlyPlayed().map { it.title })
        assertEquals("de hele aflevering komt terug", played[3], archive.recentlyPlayed().first())
    }

    @Test
    fun recentlyPlayedStartsEmpty() {
        assertEquals(emptyList<Episode>(), archive.recentlyPlayed())
    }

    // Sinds iOS 4a16bcc: eenmalig alle downloads achteraan in de playlist (migratie 5).

    @Test
    fun downloadsJoinThePlaylistOnlyOnce() {
        val queued = episode(3, now - 3 * DAY)
        val older = episode(1, now - DAY)
        val newer = episode(2, now - 2 * DAY)
        archive.insertItem(queued, EpisodeArchive.Collection.Playlist)
        val added = archive.migrateDownloadedPlaylistItems(listOf(newer, older, queued))
        assertEquals("wat er al in stond niet nog eens", listOf(newer.title, older.title), added.map { it.title })
        assertEquals(listOf(queued.title, newer.title, older.title), archive.restoreCollections().second.map { it.title })
        archive.removeItem(newer.id, EpisodeArchive.Collection.Playlist)
        assertEquals(emptyList<Episode>(), archive.migrateDownloadedPlaylistItems(listOf(newer, older, queued)))
        assertEquals(listOf(queued.title, older.title), archive.restoreCollections().second.map { it.title })
    }

    @Test
    fun markHeardIsNewOnlyOnce() {
        assertTrue(archive.markHeard(episode(1, null)))
        assertFalse(archive.markHeard(episode(1, null)))
    }

    @Test
    fun positionAndHeardDoNotOverwriteEachOther() {
        archive.savePosition(42.0, audio)
        assertTrue(archive.markHeard(episode(1, null)))
        assertEquals(42.0, archive.position(audio), 0.0)
        archive.savePosition(50.0, audio)
        assertFalse(archive.markHeard(episode(1, null)))
        assertEquals(50.0, archive.position(audio), 0.0)
    }

    @Test
    fun aHeardEpisodeWithoutPositionStartsAtZero() {
        archive.markHeard(episode(1, null))
        assertEquals(0.0, archive.position(audio), 0.0)
        assertEquals(1, archive.savePosition(3.0, audio))
    }
}
