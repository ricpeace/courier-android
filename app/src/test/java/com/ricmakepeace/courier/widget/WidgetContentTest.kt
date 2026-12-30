package com.ricmakepeace.courier.widget

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.DpSize
import androidx.glance.GlanceId
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasAnyDescendant
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasTextEqualTo
import com.ricmakepeace.courier.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** Renders each widget size (Glance's unit-test host, no device) and checks the key text and taps. */
class WidgetContentTest {

    private lateinit var savedLocale: Locale

    @Before fun englishDates() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After fun restoreLocale() = Locale.setDefault(savedLocale)

    /** Monday 16 November 2026, 10:42: four on the way, a lamp delivered yesterday, and a digest. */
    private fun preview() = WidgetPreviewData.model(LocalDateTime.of(2026, 11, 16, 10, 42), ZoneId.of("Europe/London"))

    private fun render(
        size: DpSize,
        model: WidgetModel = preview(),
        fontScale: Float = 1f,
        checks: GlanceAppWidgetUnitTest.() -> Unit,
    ) = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(size)
        provideComposable {
            CompositionLocalProvider(LocalWidgetActions provides InspectableActions) {
                WidgetTheme { WidgetContent(model, fontScale) }
            }
        }
        checks()
    }

    /** Stand-in for the activity actions (which a JVM test can't look inside): same parameters, inspectable. */
    private class Tap : ActionCallback {
        override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = Unit
    }

    private object InspectableActions : WidgetActions {
        override fun openApp(): Action = actionRunCallback<Tap>()
        override fun openDelivery(id: String): Action = actionRunCallback<Tap>(deliveryParameters(id))
        override fun openAdd(): Action = actionRunCallback<Tap>(addParameters())
    }

    private fun opens(id: String) = hasRunCallbackClickAction<Tap>(deliveryParameters(id))

    private fun GlanceAppWidgetUnitTest.shows(text: String) = onNode(hasTextEqualTo(text)).assertExists()
    private fun GlanceAppWidgetUnitTest.hides(text: String) = onNode(hasTextEqualTo(text)).assertDoesNotExist()

    @Test fun largeHasHeaderAddButtonFourRowsAndDigest() = render(WidgetSizes.LARGE_4) {
        shows("Deliveries")
        shows("4 on the way · updated 10:30")
        // Glance's CircleIconButton: the label is on its icon, the tap on the circle around it.
        onNode(hasRunCallbackClickAction<Tap>(addParameters()) and hasAnyDescendant(hasContentDescriptionEqualTo("Add delivery")))
            .assertExists()
        for (name in listOf("Running shoes", "Coffee grinder", "Paperback books", "Phone case")) shows(name)
        shows("Today")
        shows("Until Thu")
        shows("Wed")
        shows("Shoes arrive today; grinder ready for pickup")
        // Each row is one tappable item that TalkBack reads in full, opening its own delivery.
        onNode(hasContentDescription("Running shoes. Out for delivery. Expected today")).assert(opens("preview|Running shoes"))
        onNode(hasContentDescription("Coffee grinder. Ready for pickup")).assert(opens("preview|Coffee grinder"))
        for (name in listOf("Running shoes", "Coffee grinder", "Paperback books", "Phone case")) {
            onAllNodes(opens("preview|$name")).assertCountEquals(1)
        }
        // Anywhere else opens the app.
        onAllNodes(hasRunCallbackClickAction<Tap>(actionParametersOf())).assertCountEquals(1)
    }

    @Test fun largerFontsShowFewerRowsAndNothingIsLost() {
        render(WidgetSizes.LARGE_4, fontScale = 1.3f) {
            shows("Paperback books")
            hides("Phone case")
            shows("Deliveries")
            shows("4 on the way · +1 more · updated 10:30") // the digest has the footer
        }
        render(WidgetSizes.LARGE_4, fontScale = 2f) {
            shows("Running shoes")
            hides("Coffee grinder")
            shows("4 on the way · +3 more · updated 10:30")
        }
        render(WidgetSizes.MEDIUM_2, fontScale = 2f) {
            shows("Running shoes")
            hides("Coffee grinder")
        }
        render(WidgetSizes.SMALL_MIN, fontScale = 2f) {
            shows("Running shoes")
            hides("Out for delivery") // no room for the status label; TalkBack still reads it
            onNode(hasContentDescription("Running shoes. Out for delivery")).assert(opens("preview|Running shoes"))
        }
    }

    @Test fun tapsCarryTheExtrasMainActivityReads() {
        assertEquals(MainActivity.EXTRA_DELIVERY_ID, DeliveryIdKey.name)
        assertEquals(MainActivity.EXTRA_ADD_DELIVERY, AddDeliveryKey.name)
        assertEquals("rm|AB1", deliveryParameters("rm|AB1")[DeliveryIdKey])
        assertEquals(true, addParameters()[AddDeliveryKey])
    }

    @Test fun shorterLargeShowsThreeRows() = render(WidgetSizes.LARGE_3) {
        shows("Deliveries")
        shows("Paperback books")
        hides("Phone case")
    }

    @Test fun largeWithoutADigestSaysHowManyMore() {
        val model = (preview() as WidgetModel.Connected).copy(digest = null)
        render(WidgetSizes.LARGE_3, model) { shows("+1 more · 1 delivered yesterday") }
    }

    @Test fun mediumHasCompactRowsAndNoHeader() = render(WidgetSizes.MEDIUM_3) {
        hides("Deliveries")
        onNode(hasContentDescriptionEqualTo("Add delivery")).assertDoesNotExist()
        shows("Running shoes")
        shows("Paperback books")
        hides("Phone case")
        onNode(hasText("Shoes arrive today")).assertDoesNotExist()
    }

    @Test fun shortMediumShowsTwoRows() = render(WidgetSizes.MEDIUM_2) {
        shows("Coffee grinder")
        hides("Paperback books")
        shows("+2")
    }

    @Test fun mediumSaysHowManyMoreInItsLastRow() {
        render(WidgetSizes.MEDIUM_3) {
            shows("+1")
            onNode(hasContentDescriptionEqualTo("1 more delivery")).assertExists()
            // The last row (books) says it for TalkBack too, and still opens the books.
            onNode(hasContentDescription("Paperback books")).assert(hasContentDescription("1 more delivery"))
            onNode(hasContentDescription("Paperback books")).assert(opens("preview|Paperback books"))
            onNode(hasContentDescription("Running shoes")).assert(hasContentDescription("more delivery").not())
        }
        render(WidgetSizes.MEDIUM_3, fontScale = 2f) { shows("+3") } // one row fits; nothing is lost silently
        val three = (preview() as WidgetModel.Connected).let { it.copy(active = it.active.take(3)) }
        render(WidgetSizes.MEDIUM_3, three) { onNode(hasText("+")).assertDoesNotExist() }
    }

    @Test fun onlyTheMediumLayoutHasThePlusLabel() {
        render(WidgetSizes.SMALL) { onNode(hasTextEqualTo("+3")).assertDoesNotExist() }
        render(WidgetSizes.LARGE_3) { onNode(hasTextEqualTo("+1")).assertDoesNotExist() }
    }

    @Test fun smallShowsTheNextDeliveryOnItsOwn() = render(WidgetSizes.SMALL) {
        // The grinder can be collected until Thursday; the shoes come today, so they're first (as in the app's list).
        shows("Running shoes")
        shows("Out for delivery")
        shows("Today")
        hides("Coffee grinder")
        onNode(hasContentDescription("Running shoes. Out for delivery. Expected today")).assert(opens("preview|Running shoes"))
    }

    @Test fun notConnectedAsksToConnect() {
        for (size in WidgetSizes.ALL) {
            render(size, WidgetModel.NotConnected) {
                shows("Connect Courier to Parcel")
                hides("Deliveries")
            }
        }
    }

    @Test fun rejectedKeySaysSoAtEverySize() {
        for (size in WidgetSizes.ALL) {
            render(size, WidgetModel.KeyRejected) {
                shows("Parcel rejected the API key")
                hides("Deliveries")
            }
        }
    }

    @Test fun nothingOnTheWayShowsTheLastDelivered() {
        val model = (preview() as WidgetModel.Connected).copy(active = emptyList(), digest = null)
        render(WidgetSizes.LARGE_4, model) {
            shows("No deliveries on the way")
            shows("Desk lamp")
            shows("Yesterday")
        }
        render(WidgetSizes.SMALL, model) {
            shows("No deliveries on the way")
            shows("Last: Desk lamp")
        }
    }
}
