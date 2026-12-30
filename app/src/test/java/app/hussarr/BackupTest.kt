package app.hussarr

import app.hussarr.data.Backup
import app.hussarr.data.ServerConfig
import app.hussarr.net.ArrEpisode
import app.hussarr.widget.WidgetRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class BackupTest {
    private val servers = listOf(
        ServerConfig(3, "SONARR", "Tévé", "https://nas:8989", "topsecret", certFingerprint = "AA:BB", altUrl = "http://vpn:8989"),
        ServerConfig(4, "QBITTORRENT", "", "http://nas:8080", username = "u", password = "p"),
    )

    @Test
    fun `backup round trip`() {
        val file = Backup.write(servers, "correct horse")
        assertFalse(file.contains("topsecret"))
        assertEquals(servers.map { it.copy(id = 0) }, Backup.read(file, "correct horse").map { it.server })
        assertThrows(Backup.WrongPassword::class.java) { Backup.read(file, "wrong") }
        assertThrows(Backup.NotABackup::class.java) { Backup.read("""{"a":1}""", "x") }
        assertThrows(Backup.NotABackup::class.java) { Backup.read("hello", "x") }
    }

    @Test
    fun `widget content round trip`() {
        val day = LocalDate.of(2026, 12, 30)
        val content = WidgetRows.of(
            listOf(ArrEpisode("B", 1, 2, "", day.plusDays(1), false), ArrEpisode("A", 1, 1, "Pilot", day, false, "https://img/a.jpg"), ArrEpisode("C", 1, 1, "", day, true)), "SERIES", "10:12",
        )
        assertEquals(listOf("A: S01E01 · Pilot", "B: S01E02"), content.rows.map { "${it.title}: ${it.detail}" })
        assertEquals(content, WidgetRows.fromJson(content.toJson()))
        assertEquals(null, WidgetRows.fromJson("{}"))
    }
}
