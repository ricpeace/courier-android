package com.ricmakepeace.courier

import android.content.Context
import com.ricmakepeace.courier.data.Delivery
import com.ricmakepeace.courier.data.readDeliveriesFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Debug builds only. Made-up deliveries from files/demo.json (same format as Parcel's list), shown
 * alongside the real ones but never saved, notified or sent to Live Updates. See demo/demo.json.
 */
object DemoDeliveries {
    suspend fun load(context: Context): List<Delivery> = withContext(Dispatchers.IO) {
        readDeliveriesFile(File(context.filesDir, "demo.json")).orEmpty()
    }
}
