package org.jellyfin.mobile.tt.auto

import kotlinx.coroutines.runBlocking
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

class TtMusicVoiceTest {
    @Test
    fun `Vergleich ignoriert Klammern, feat, Umlaute und The`() {
        assertEquals(100, TtMusicVoice.score("Bohemian Rhapsody", "Bohemian Rhapsody (Remastered 2011)"))
        assertEquals(100, TtMusicVoice.score("Hello", "Hello feat. Someone"))
        assertEquals(100, TtMusicVoice.score("Die Ärzte", "Die Arzte"))
        assertEquals(100, TtMusicVoice.score("Hörspiele", "Hoerspiele".replace("oe", "ö")))
        assertEquals(95, TtMusicVoice.score("Beatles", "The Beatles"))
        assertEquals(0, TtMusicVoice.score("Queen", "Metallica"))
    }

    // Integrationstest gegen die Testinstanz (nur wenn TT_URL/TT_TOKEN gesetzt sind)
    private val api by lazy {
        OkHttpFactory().create(
            System.getenv("TT_URL"), System.getenv("TT_TOKEN"),
            ClientInfo("test", "1"), DeviceInfo("test", "test"), HttpClientOptions(), OkHttpFactory(),
        )
    }

    private fun find(q: String): TtMusicVoice.Result? {
        assumeTrue(System.getenv("TT_URL") != null && System.getenv("TT_TOKEN") != null)
        return runBlocking { TtMusicVoice.find(api, q) }.also {
            println("„$q“ -> ${it?.kind} ${it?.label} [${it?.tracks?.joinToString { t -> t.name.orEmpty() }}] score=${it?.score}")
        }
    }

    @Test
    fun `Titel von Interpret`() {
        val r = find("Lied Zwei von Testband A")!!
        assertEquals(TtMusicVoice.Kind.TRACK, r.kind)
        assertEquals("Lied Zwei", r.tracks.first().name)
        assertEquals("Titel 2", find("spiele Titel 2 von Testband auf Watchify")!!.tracks.first().name)
        assertEquals("Lied Zwei", find("Lied Zwei Testband A")!!.tracks.first().name)
    }

    @Test
    fun `Interpret, Album, Titel`() {
        find("Testband B")!!.let { assertEquals(TtMusicVoice.Kind.ARTIST, it.kind); assertEquals("Testband B", it.label) }
        find("Testband")!!.let { assertEquals(TtMusicVoice.Kind.ARTIST, it.kind); assertEquals("Testband", it.label); assertEquals(3, it.tracks.size) }
        find("Erstes Album")!!.let { assertEquals(TtMusicVoice.Kind.ALBUM, it.kind); assertEquals(listOf("Lied Eins", "Lied Zwei"), it.tracks.map { t -> t.name }) }
        find("das Album Live")!!.let { assertEquals(TtMusicVoice.Kind.ALBUM, it.kind); assertEquals("Live", it.label) }
        find("Abendlied")!!.let { assertEquals(TtMusicVoice.Kind.TRACK, it.kind); assertEquals("Abendlied", it.tracks.first().name) }
        find("musik von Trio C")!!.let { assertEquals(TtMusicVoice.Kind.ARTIST, it.kind); assertTrue(it.tracks.isNotEmpty()) }
    }

    @Test
    fun `nichts gefunden`() {
        assertNull(find("Völlig unbekannter Interpret XYZ"))
    }
}
