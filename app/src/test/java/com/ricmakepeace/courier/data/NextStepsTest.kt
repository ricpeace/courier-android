package com.ricmakepeace.courier.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextStepsTest {

    private fun d(status: DeliveryStatus, latest: String = "Your item is out for delivery") = Delivery(
        carrierCode = "rm", description = "Wool scarf", status = status, trackingNumber = "AB123456789GB",
        events = listOf(DeliveryEvent(latest, "2026-12-11 11:42", null, null)),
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
    fun theWordingCountsWhenParcelHasntCaughtUp() {
        // Royal Mail's words on Ric's parcel, 11 Dec 2026, while Parcel still said "In transit".
        val royalMail = "Sorry, we tried to deliver your parcel on Fri 11 Dec but there didn't seem to be anyone in. " +
            "You need to be 18 or over to take delivery of your parcel. So, if you look under 25, please have your " +
            "valid passport or driving licence ready. To book a redelivery, please choose an option below."
        val step = NextSteps.forDelivery(d(DeliveryStatus.IN_TRANSIT, royalMail), "Royal Mail", hasLink = true)
        assertEquals("Royal Mail couldn't deliver this", step?.title)
        assertEquals("Rearrange delivery", NextSteps.notificationAction(d(DeliveryStatus.IN_TRANSIT, royalMail), hasLink = true))
        for (missed in listOf(
            "To book a redelivery, please choose an option below",
            "Sorry we missed you", "We attempted delivery but nobody was home", "Delivery attempted",
            "We couldn’t deliver your parcel", "Unable to deliver", "We've been unable to deliver your parcel",
            "We weren't able to deliver", "Your parcel could not be delivered", "Delivery attempt made", "Delivery unsuccessful",
            "Customer not in", "Carded", "Sorry, you were out", "Sorry we missed you. If you want it sooner, collect it.",
            "Unsuccessful delivery attempt", "We were unable to deliver your parcel", "No one was available to sign",
        )) assertEquals(missed, true, NextSteps.looksMissed(d(DeliveryStatus.OUT_FOR_DELIVERY, missed)))
    }

    @Test
    fun otherWordingDoesNot() {
        for (fine in listOf(
            "Your item is out for delivery", "We'll try to deliver it tomorrow",
            "Your parcel arrived at Docklands DO on Fri 11 Dec and is due for delivery today.",
            "Delivery window 11:00 - 12:00", "Attempting delivery today", "In delivery van",
            "Out for delivery. If we're unable to deliver, we'll leave it with a neighbour",
            "Unable to deliver today, we'll try to deliver again tomorrow", "Delivery not attempted yet",
        )) assertEquals(fine, false, NextSteps.looksMissed(d(DeliveryStatus.IN_TRANSIT, fine)))
        // Delivered since, or a problem (its own card): not "missed".
        assertNull(NextSteps.forDelivery(d(DeliveryStatus.DELIVERED, "Sorry we missed you"), "Royal Mail", true))
        assertEquals(
            "There's a problem with this delivery",
            NextSteps.forDelivery(d(DeliveryStatus.EXCEPTION, "Sorry we missed you"), "Royal Mail", true)?.title,
        )
    }

    @Test
    fun anUpdateThatPointsBelowGetsALink() {
        val royalMail = "Sorry, we tried to deliver your parcel. To book a redelivery, please choose an option below."
        assertEquals("See the options on Royal Mail's website", NextSteps.linkUnder(royalMail, "Royal Mail", hasLink = true))
        assertEquals("See the options on the carrier's website", NextSteps.linkUnder("Use the link below to pay", null, hasLink = true))
        assertNull(NextSteps.linkUnder(royalMail, "Royal Mail", hasLink = false))
        for (fine in listOf("Out for delivery", "Kept below 5 degrees", "Choose a slot. Temperatures are below zero")) {
            assertNull(fine, NextSteps.linkUnder(fine, "Royal Mail", hasLink = true))
        }
    }

    @Test
    fun aBookedRedeliveryEndsIt() {
        // Royal Mail's next words on Ric's parcel, 11 Dec 2026: they contain "arrange a Redelivery".
        val royalMail = "As requested, we'll arrange a Redelivery for your item on Sat 12 Dec. You need to be 18 or " +
            "over to take delivery of your item. Please have your valid passport or driving licence ready."
        for (status in listOf(DeliveryStatus.IN_TRANSIT, DeliveryStatus.FAILED_ATTEMPT)) {
            assertNull(status.name, NextSteps.forDelivery(d(status, royalMail), "Royal Mail", hasLink = true))
            assertNull(status.name, NextSteps.notificationAction(d(status, royalMail), hasLink = true))
        }
        for (booked in listOf(
            "Redelivery booked for Monday", "Your redelivery has been scheduled", "You've booked a redelivery",
            "We’ll arrange a redelivery", "Your parcel will be redelivered tomorrow", "We'll try again tomorrow",
            "As requested, we're holding your item at the Docklands DO",
        )) assertEquals(booked, false, NextSteps.looksMissed(d(DeliveryStatus.FAILED_ATTEMPT, booked)))
        // Asking for one is still a miss.
        assertEquals(true, NextSteps.looksMissed(d(DeliveryStatus.IN_TRANSIT, "Please arrange a redelivery online")))
    }

    @Test
    fun theNotificationButtonIsForAMissedDeliveryWithALink() {
        assertEquals("Rearrange delivery", NextSteps.notificationAction(d(DeliveryStatus.FAILED_ATTEMPT), hasLink = true))
        assertNull(NextSteps.notificationAction(d(DeliveryStatus.FAILED_ATTEMPT), hasLink = false))
        assertNull(NextSteps.notificationAction(d(DeliveryStatus.EXCEPTION), hasLink = true))
    }
}
