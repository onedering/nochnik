package app.nochnik

import java.io.IOException
import java.net.URI
import java.nio.charset.Charset
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RuTrackerTest {
    @Test
    fun readsDownloadableReleasesAndKeepsTrackerOrder() {
        val html = searchPage(
            row(13, "Учебное видео &amp; субтитры", "8.1&nbsp;GB", "1&nbsp;020") +
                row(7, "Демонстрация", "860&nbsp;MB", "0") +
                row(13, "Повтор", "8.1&nbsp;GB", "1") +
                row(15, "На модерации", "", "0", download = ""),
        )

        assertEquals(
            listOf(Release(13, "Учебное видео & субтитры", "8.1 GB", 1020), Release(7, "Демонстрация", "860 MB", 0)),
            parseReleases(Jsoup.parse(html)),
        )
    }

    @Test
    fun discardsMismatchedAndOffOriginDownloadLinks() {
        val html = searchPage(
            row(21, "Чужой адрес", "1 GB", "4", download = "/forum/dl.php?t=9") +
                row(22, "Другой сайт", "1 GB", "4", download = "https://example.test/forum/dl.php?t=22") +
                row(23, "Доступная раздача", "1 GB", "4"),
        )

        assertEquals(listOf(Release(23, "Доступная раздача", "1 GB", 4)), parseReleases(Jsoup.parse(html)))
        assertThrows(IOException::class.java) {
            parseReleases(Jsoup.parse(searchPage(row(21, "Чужой адрес", "1 GB", "4", download = "/forum/dl.php?t=9"))))
        }
    }

    @Test
    fun separatesEmptyResultsFromUnexpectedPages() {
        val empty = "$signedIn<p class='med bold'>Результатов поиска: 0 (max: 500)</p>"
        assertEquals(emptyList<Release>(), parseReleases(Jsoup.parse(empty)))
        assertThrows(IOException::class.java) { parseReleases(Jsoup.parse("$signedIn<p>Служебное сообщение</p>")) }
    }

    @Test
    fun refusesGuestPagesAndHumanVerification() {
        assertThrows(TrackerLoginRequired::class.java) {
            parseReleases(Jsoup.parse("<form><input name=login_username><input name=login_password></form>"))
        }
        assertThrows(TrackerChallenge::class.java) {
            parseReleases(Jsoup.parse("$signedIn<input name=cap_sid><input name=cap_code_19>"))
        }
        assertThrows(TrackerChallenge::class.java) {
            parseReleases(Jsoup.parse("<form id='challenge-form'></form>"))
        }
    }

    @Test
    fun encodesCyrillicCredentialsAndDelimitersForTheForm() {
        val charset = Charset.forName("windows-1251")
        val form = encodeLogin("Я +", "а&=", charset).toString(Charsets.US_ASCII)

        assertEquals("login_username=%DF+%2B&login_password=%E0%26%3D&login=Login", form)
        assertThrows(IOException::class.java) { encodeLogin("Я", "🌙", charset) }
    }

    @Test
    fun allowsOnlyHttpsRedirectsOnTheTrackerOrigin() {
        val login = URI("https://rutracker.org/forum/login.php")
        assertEquals(URI("https://rutracker.org/forum/index.php"), safeRedirect(login, "index.php"))

        listOf("//example.test/forum/", "http://rutracker.org/forum/", "https://rutracker.org:444/", "https://u@rutracker.org/")
            .forEach { location -> assertThrows(IOException::class.java) { safeRedirect(login, location) } }
    }

    @Test
    fun rejectsHtmlAndTruncatedTorrentResponses() {
        val metadata = "d4:infod4:name4:demoe".toByteArray()
        requireTorrentResponse("application/x-bittorrent", metadata + 'e'.code.toByte())
        assertThrows(IOException::class.java) { requireTorrentResponse("application/x-bittorrent", metadata.copyOf(12)) }
        assertThrows(IOException::class.java) {
            requireTorrentResponse("application/octet-stream", "<html>Вход</html>".toByteArray())
        }
        assertThrows(IOException::class.java) { requireTorrentResponse("text/html", metadata + 'e'.code.toByte()) }
    }

    private val signedIn = "<a id='logged-in-username'>Example</a>"

    private fun searchPage(rows: String) = "$signedIn<table id='tor-tbl'><tbody>$rows</tbody></table>"

    private fun row(id: Long, title: String, size: String, seeds: String, download: String = "dl.php?t=$id"): String {
        val sizeLink = if (download.isEmpty()) "" else "<a class='tr-dl' href='$download'>$size&nbsp;↓</a>"
        return """
            <tr>
                <td></td><td></td><td></td>
                <td class='t-title-col'><div class='t-title'><a class='tLink' href='viewtopic.php?t=$id'>$title</a></div></td>
                <td></td><td class='tor-size'>$sizeLink</td><td><b>$seeds</b></td>
            </tr>
        """.trimIndent()
    }
}
