package app.torsher.androidtv

import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.graphics.ColorUtils
import androidx.core.view.descendants
import androidx.core.view.isVisible
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ru-w360dp-h640dp-port")
class ThemeUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ProfilePage.label(text: String) =
        descendants.filterIsInstance<TextView>().single { it.text.toString() == text }

    private fun ProfilePage.openSettings() {
        assertTrue((label("Настройки").parent as View).performClick())
    }

    private fun checkContrast() {
        fun readable(text: Color, background: Color) {
            assertTrue(ColorUtils.calculateContrast(text.toArgb(), background.toArgb()) >= 4.5)
        }
        with(Palette) {
            for (background in listOf(bg, surface, panel)) {
                for (foreground in listOf(text, muted, accent, bad)) readable(foreground, background)
            }
            readable(accentInk, accentFill)
        }
    }

    @Test fun profileChangesThemeInPlaceAndPersistsAcrossServerChanges() {
        compose.runOnIdle {
            val activity = compose.activity
            TouchTheme.restore(activity)
            assertFalse(TouchTheme.isLight)
            assertEquals(Color.Black, Palette.bg)
            checkContrast()
            val nav = MobileNav(activity)
            val page = ProfilePage(activity)
            var changes = 0
            page.onThemeChanged = { changes++; nav.update("/profile") }
            page.bind("""{"name":"Ирина"}""")
            page.bindStats("""{"watched":42}""")
            page.openSettings()
            val dark = page.label("Тёмная") as RadioButton
            val light = page.label("Светлая") as RadioButton
            assertTrue(dark.isChecked)
            assertFalse(light.isChecked)
            assertFalse(page.isVerticalScrollBarEnabled)
            val size = (320 * activity.resources.displayMetrics.density).toInt()
            val exact = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
            page.measure(exact, exact)
            page.layout(0, 0, size, size)
            assertTrue(page.canScrollVertically(1))
            page.scrollTo(0, 50)
            light.performClick()
            assertEquals(1, changes)
            assertTrue(light.isChecked)
            assertFalse(dark.isChecked)
            assertEquals(50, page.scrollY)
            assertEquals(Color.White, Palette.bg)
            assertEquals(Palette.bg.toArgb(), (page.background as ColorDrawable).color)
            assertEquals(Palette.bg.toArgb(), (nav.background as ColorDrawable).color)
            assertEquals(Palette.accent.toArgb(), (nav.getChildAt(4) as TextView).currentTextColor)
            assertTrue(page.closeSettings())
            assertEquals(Palette.text.toArgb(), page.label("Ирина").currentTextColor)
            assertEquals(Palette.text.toArgb(), page.label("42").currentTextColor)
            checkContrast()
            ServerStore(activity).save("https://example.invalid")
            TouchTheme.restore(activity)
            val restored = ProfilePage(activity)
            restored.openSettings()
            assertTrue((restored.label("Светлая") as RadioButton).isChecked)
            page.openSettings()
            dark.performClick()
            TouchTheme.restore(activity)
            assertEquals(2, changes)
            assertFalse(TouchTheme.isLight)
            assertEquals("https://example.invalid", ServerStore(activity).load())
        }
    }

    @Test fun playerGesturesAreOptInAndPersistOnTheDevice() {
        compose.runOnIdle {
            val activity = compose.activity
            fun openSwitch(page: ProfilePage): Switch {
                page.openSettings()
                return page.descendants.filterIsInstance<Switch>().single()
            }
            TouchTheme.restore(activity)
            val page = ProfilePage(activity)
            assertFalse(page.descendants.any { it is Switch })
            val gestures = openSwitch(page)
            assertFalse(gestures.isChecked)
            assertTrue(gestures.text.contains("Слева — громкость, справа — яркость"))
            assertTrue(gestures.isFocusable && gestures.isClickable)
            assertTrue(gestures.minimumHeight >= 48 * activity.resources.displayMetrics.density)
            assertFalse(PlayerPreferences.gesturesEnabled(activity))
            gestures.performClick()
            assertTrue(PlayerPreferences.gesturesEnabled(activity))
            page.label("Светлая").performClick()
            assertTrue(gestures.isChecked)
            assertEquals(Palette.text.toArgb(), gestures.currentTextColor)
            val restored = openSwitch(ProfilePage(activity).apply { guestMode = true })
            assertTrue(restored.isVisible && restored.isChecked)
            restored.performClick()
            assertFalse(PlayerPreferences.gesturesEnabled(activity))
            TouchTheme.setLight(activity, false)
        }
    }

    @Test fun openShellChangesColorWithoutLosingAddress() {
        compose.runOnIdle { TouchTheme.setLight(compose.activity, false) }
        compose.setContent {
            Column {
                Label("Оформление", 16)
                ShellApp(ShellScreen.Address(""), onConnect = {}, onChangeAddress = {}, onContinueOutdated = {})
            }
        }
        fun textColor(label: String): Color {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(results)
            }
            return results.single().layoutInput.style.color
        }
        val original = textColor("Torsher Touch")
        compose.onNode(hasSetTextAction()).performTextReplacement("media.local:8080")
        compose.runOnIdle { TouchTheme.setLight(compose.activity, true) }
        compose.onNodeWithText("media.local:8080").assertIsDisplayed()
        assertTrue(original != Palette.accent)
        assertEquals(Palette.accent, textColor("Torsher Touch"))
        assertEquals(Palette.text, textColor("Оформление"))
    }

    @Test fun profileShortcutsAreStableBeforeAndAfterStatsAndRespectGuestMode() {
        compose.runOnIdle {
            val actions = mutableListOf<TouchAction>()
            val page = ProfilePage(compose.activity, select = { actions.add(it) })
            page.bind("""{"name":"Ирина","color":"#2255BB"}""")
            val width = (320 * page.resources.displayMetrics.density).toInt()
            val exact = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            fun measure() {
                page.measure(exact, exact)
                page.layout(0, 0, width, width)
            }
            measure()
            val top = page.label("Медиатека").top
            val watched = page.label("Просмотрено").parent as View
            val watchlist = page.label("Буду смотреть").parent as View
            for (card in listOf(watched, watchlist)) {
                assertTrue(card.isClickable && card.isFocusable)
                assertTrue(card.height >= 48 * page.resources.displayMetrics.density)
                assertTrue(card.foreground is RippleDrawable)
                assertTrue(card.stateListAnimator != null)
                assertEquals(Button::class.java.name, card.accessibilityClassName)
            }
            assertTrue(page.descendants.filterIsInstance<ImageView>().single().drawable != null)
            for (action in listOf(TouchAction.Mine, TouchAction.Library, TouchAction.Movies, TouchAction.Series,
                    TouchAction.Catalog, TouchAction.Videos, TouchAction.Settings, TouchAction.Panel,
                    TouchAction.GuestDevices, TouchAction.Server)) {
                val row = page.label(page.context.getString(action.label))
                assertTrue(row.compoundDrawablesRelative[0] != null)
            }
            watched.performClick()
            page.bindStats("""{"watched":42,"watchlist":0,"minutes":65}""")
            measure()
            assertEquals(top, page.label("Медиатека").top)
            assertEquals("Просмотрено · 42", watched.contentDescription.toString())
            assertEquals("Буду смотреть · 0", watchlist.contentDescription.toString())
            assertTrue(page.label("По дневнику · 1 ч 5 мин").isVisible)
            watchlist.performClick()
            assertEquals(TouchAction.Profile, tabFor("/mine?section=watched"))
            page.guestMode = true
            watched.performClick()
            watchlist.performClick()
            assertEquals(listOf(TouchAction.Watched, TouchAction.Mine), actions)
            assertFalse(page.descendants.filterIsInstance<TextView>().any { it.text.contains("1 ч") })
        }
    }

    @Test fun settingsOwnTheThemeAndShortcutsAndReturnToTheSameProfile() {
        compose.runOnIdle {
            val actions = mutableListOf<TouchAction>()
            val page = ProfilePage(compose.activity, select = { actions.add(it) })
            val moved = listOf(TouchAction.Stock, TouchAction.Trailers, TouchAction.ImportRatings,
                TouchAction.ServerSettings)
            val settingsOnly = moved.map { page.context.getString(it.label) } + listOf("Тема", "Светлая", "Тёмная")
            fun measure() {
                val size = (320 * page.resources.displayMetrics.density).toInt()
                val exact = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
                page.measure(exact, exact)
                page.layout(0, 0, size, size)
            }
            measure()
            page.scrollTo(0, 180)
            val offset = page.scrollY
            assertTrue(offset > 0)
            assertFalse(page.descendants.filterIsInstance<TextView>().any { it.text in settingsOnly })
            page.openSettings()
            measure()
            assertEquals(0, page.scrollY)
            assertTrue(actions.isEmpty())
            assertTrue(page.label("Тёмная") is RadioButton)
            for (action in moved) {
                val label = page.label(page.context.getString(action.label))
                assertTrue(label.compoundDrawablesRelative[0] != null)
                (label.parent as View).performClick()
            }
            assertEquals(moved, actions)
            assertEquals("/settings", TouchAction.ServerSettings.path)
            page.bindStats("""{"watched":17}""")
            page.label(page.context.getString(R.string.touch_back_label, "Профиль")).performClick()
            measure()
            assertEquals(offset, page.scrollY)
            assertTrue(page.label("17").isVisible)
            assertFalse(page.closeSettings())
        }
    }

    @Test fun guestSeesDevicesInPlaceOfOwnerControls() {
        compose.runOnIdle {
            var selected: TouchAction? = null
            val page = ProfilePage(compose.activity, select = { selected = it })
            fun row(title: String) = page.label(title).parent as View
            page.bindStats("""{"watched":42}""")
            page.guestMode = true
            page.bindStats("""{"watched":43}""")
            assertFalse(page.descendants.filterIsInstance<TextView>().any { it.text.toString() in setOf("42", "43") })
            assertTrue(page.descendants.filterIsInstance<TextView>().any { it.isVisible && it.text.toString() == "Гость" })
            assertFalse(page.label("Сменить профиль").isVisible)
            assertFalse(row("Панель управления").isVisible)
            assertTrue(row("Настройки").isVisible)
            assertTrue(row("Устройства гостя").isVisible)
            row("Устройства гостя").performClick()
            assertEquals(TouchAction.GuestDevices, selected)
            assertEquals(TouchAction.Profile, tabFor("/guest/devices"))
            page.openSettings()
            assertTrue(page.label("Светлая").isVisible)
            assertTrue(row("Витрина сервера").isVisible)
            assertTrue(row("Трейлеры · TMDB").isVisible)
            for (title in listOf("Оценки из Кинопоиска", "Настройки сервера")) {
                assertFalse(row(title).isVisible)
                row(title).performClick()
                assertEquals(TouchAction.GuestDevices, selected)
            }
            page.guestMode = false
            assertTrue(row("Оценки из Кинопоиска").isVisible)
            assertTrue(row("Настройки сервера").isVisible)
            assertTrue(page.closeSettings())
            assertFalse(page.label("Гость").isVisible)
            assertTrue(page.label("Сменить профиль").isVisible)
            assertTrue(row("Панель управления").isVisible)
            assertTrue(row("Настройки").isVisible)
            assertFalse(row("Устройства гостя").isVisible)
        }
    }

    @Test fun guestContinueUsesHomeCardsWithoutPaginationOrReloadOnThemeChange() {
        val calls = AtomicInteger()
        val request = AtomicReference<URI>()
        val opened = AtomicReference<String>()
        val api = NativeCatalog("https://example.invalid", cookieFor = { null }, jsonLoader = { uri ->
            when (uri.path) {
                "/api/profiles" -> throw NativeCatalog.Failure(403)
                "/api/guests/me" -> JSONObject(
                    """{"profileId":"one","profile":{"id":"one","name":"Guest","language":"ru-RU"}}"""
                )
                "/api/home/continue" -> {
                    calls.incrementAndGet()
                    request.set(uri)
                    JSONObject("""{"items":[{"id":"movie:1","title":"Солярис"}],"total":10}""")
                }
                else -> throw AssertionError("Unexpected guest request ${uri.path}")
            }
        })
        compose.setContent { NativeMine(api, "continue", opened::set) {} }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Солярис").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            setOf("mode=all", "language=ru-RU", "personalContinue=1", "expectedProfileId=one"),
            request.get().query.split("&").toSet(),
        )
        compose.runOnIdle { TouchTheme.setLight(compose.activity, !TouchTheme.isLight) }
        compose.onNodeWithText("Показать ещё").assertDoesNotExist()
        compose.onNodeWithText("Солярис").assertIsDisplayed().performClick()
        assertEquals("movie:1", opened.get())
        assertEquals(1, calls.get())
    }
}
