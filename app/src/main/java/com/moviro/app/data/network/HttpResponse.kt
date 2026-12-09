package com.moviro.app.data.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

internal suspend fun <T> OkHttpClient.readResponse(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWith(Result.failure(e))

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use { if (!continuation.isActive) return else Result.success(read(it)) }
                } catch (error: Exception) {
                    Result.failure(error)
                }
                continuation.resumeWith(result)
            }
        })
    }
