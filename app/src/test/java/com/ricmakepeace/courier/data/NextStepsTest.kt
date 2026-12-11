package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextStepsTest {

    private fun d(status: DeliveryStatus) = Delivery(
        carrierCode = "rm", description = "Wool scarf", status = status, trackingNumber = "AB123456789GB",
        events = listOf(DeliveryEvent("To book a redelivery, please choose an option below", "2026-12-11 11:42", null, null)),
        extraInformation = null, dateExpected = null, dateExpectedEnd = null, timestampExpected = null, timestampExpectedEnd = null,
    )

    @Test
    fun aMissedDeliveryPointsToTheCarriersPage() {
        assertEquals(
            NextStep(
                "Royal Mail couldn't deliver this",
                "Book a redelivery, or choose another way to get it, on Royal Mail's website.",
                "Rearrange delivery",
            ),
            NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), "Royal Mail", hasLink = true),
        )
    }

    @Test
    fun withoutALinkItSaysWhereElseToLook() {
        val step = NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), "Royal Mail", hasLink = false)!!
        assertNull(step.action)
        assertEquals(
            "To rearrange it, use the card they left, or the carrier's own app or website. Courier doesn't have a link for this carrier.",
            step.body,
        )
    }

    @Test
    fun aProblemOffersTheCarriersOwnWords() {
        assertEquals(
            NextStep(
                "There's a problem with this delivery",
                "Royal Mail may need something from you. Its website has the details.",
                "See what Royal Mail says",
            ),
            NextSteps.forDelivery(d(DeliveryStatus.EXCEPTION), "Royal Mail", hasLink = true),
        )
    }

    @Test
    fun anUnnamedCarrierAndPossessives() {
        assertEquals("The carrier couldn't deliver this", NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), "  ", true)!!.title)
        assertEquals("See what the carrier says", NextSteps.forDelivery(d(DeliveryStatus.EXCEPTION), null, true)!!.action)
        assertEquals(
            "Book a redelivery, or choose another way to get it, on the carrier's website.",
            NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), null, true)!!.body,
        )
        assertEquals(
            "Book a redelivery, or choose another way to get it, on DHL Parcels' website.",
            NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), "DHL Parcels", true)!!.body,
        )
        assertEquals(
            "Book a redelivery, or choose another way to get it, on UPS's website.",
            NextSteps.forDelivery(d(DeliveryStatus.FAILED_ATTEMPT), "UPS", true)!!.body,
        )
    }

    @Test
    fun nothingForOtherStatuses() {
        for (status in DeliveryStatus.entries - setOf(DeliveryStatus.FAILED_ATTEMPT, DeliveryStatus.EXCEPTION)) {
            assertNull(status.name, NextSteps.forDelivery(d(status), "Royal Mail", hasLink = true))
            assertNull(status.name, NextSteps.notificationAction(d(status), hasLink = true))
        }
    }

    @Test
    fun theNotificationButtonIsForAMissedDeliveryWithALink() {
        assertEquals("Rearrange delivery", NextSteps.notificationAction(d(DeliveryStatus.FAILED_ATTEMPT), hasLink = true))
        assertNull(NextSteps.notificationAction(d(DeliveryStatus.FAILED_ATTEMPT), hasLink = false))
        assertNull(NextSteps.notificationAction(d(DeliveryStatus.EXCEPTION), hasLink = true))
    }
}
