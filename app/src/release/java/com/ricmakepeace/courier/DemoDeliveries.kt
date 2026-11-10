package com.ricmakepeace.courier

import android.content.Context
import com.ricmakepeace.courier.data.Delivery

/** Release builds never show demo deliveries (the debug version reads files/demo.json). */
object DemoDeliveries {
    @Suppress("UNUSED_PARAMETER", "RedundantSuspendModifier")
    suspend fun load(context: Context): List<Delivery> = emptyList()
}
