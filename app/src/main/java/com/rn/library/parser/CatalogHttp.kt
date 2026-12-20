package com.rn.library.parser

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** HTTP for Shikimori and MAL: cancel obsolete searches, including their sockets. */
internal object CatalogHttp {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(
        url: String,
        userAgent: String,
        accept: String = "application/json",
        jsonBody: String? = null,
        referer: String? = null
    ): String? = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(url)
            .header("User-Agent", userAgent)
            .header("Accept", accept)
            .header("Accept-Language", "en-US,en;q=0.9")
        referer?.let { request.header("Referer", it) }
        jsonBody?.let { request.post(it.toRequestBody("application/json; charset=utf-8".toMediaType())) }
        val call = client.newCall(request.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val text = try {
                    response.use { if (it.isSuccessful) it.body?.string() else null }
                } catch (_: IOException) {
                    null
                }
                continuation.resume(text)
            }
        })
    }
}
