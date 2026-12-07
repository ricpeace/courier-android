package com.ricmakepeace.courier.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(
    message: String,
    val rateLimited: Boolean = false,
    /** Parcel refused the API key itself (401/403): revoked, mistyped or Premium lapsed. */
    val keyRejected: Boolean = false,
) : Exception(message)

/** The calls the app makes to Parcel; an interface so tests can stand in for the network. */
interface ParcelClient {
    /** The raw JSON, so it can be cached as-is. */
    suspend fun fetchDeliveriesJson(apiKey: String): String
    suspend fun addDelivery(apiKey: String, d: NewDelivery)
    suspend fun fetchCarriersJson(): String
}

/** Thin client for Parcel's official API (premium accounts). */
object ParcelApi : ParcelClient {
    private const val BASE = "https://api.parcel.app/external"

    override suspend fun fetchDeliveriesJson(apiKey: String): String = withContext(Dispatchers.IO) {
        val body = request("$BASE/deliveries/?filter_mode=recent", apiKey, postBody = null)
        checkSuccess(body)
        body
    }

    override suspend fun addDelivery(apiKey: String, d: NewDelivery): Unit = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("tracking_number", d.trackingNumber)
            put("carrier_code", d.carrierCode)
            put("description", d.description)
            put("send_push_confirmation", d.sendPushConfirmation)
            d.postcode?.let { put("postcode", it) }
            d.email?.let { put("email", it) }
        }
        checkSuccess(request("$BASE/add-delivery/", apiKey, payload.toString()))
    }

    override suspend fun fetchCarriersJson(): String = withContext(Dispatchers.IO) {
        request("$BASE/supported_carriers.json", apiKey = null, postBody = null)
    }

    private fun checkSuccess(body: String) {
        val json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw ApiException("Parcel sent an unexpected reply.")
        }
        if (!json.optBoolean("success")) {
            throw ApiException(json.stringOrNull("error_message") ?: "Parcel reported an error.")
        }
    }

    private fun errorMessageFrom(body: String): String? =
        runCatching { JSONObject(body).stringOrNull("error_message") }.getOrNull()

    private fun request(url: String, apiKey: String?, postBody: String?): String {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw ApiException("Couldn't reach Parcel. Check your connection.")
        }
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Courier-Android/1.0")
            apiKey?.let { conn.setRequestProperty("api-key", it) }
            if (postBody != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(postBody.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 429 -> throw ApiException(
                    errorMessageFrom(text) ?: "Parcel's request limit has been reached. Try again later.",
                    rateLimited = true,
                )
                code == 401 || code == 403 -> throw ApiException(
                    errorMessageFrom(text) ?: "Parcel didn't accept the API key. Check it in Settings.",
                    keyRejected = true,
                )
                code !in 200..299 -> throw ApiException(errorMessageFrom(text) ?: "Parcel server error ($code).")
            }
            return text
        } catch (e: IOException) {
            throw ApiException("Couldn't reach Parcel. Check your connection.")
        } finally {
            conn.disconnect()
        }
    }
}
