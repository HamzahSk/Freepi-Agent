package com.moviro.app.data.network

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.util.concurrent.TimeUnit

internal class DefaultUserAgent(
    private val userAgent: () -> String = { DEFAULT_USER_AGENT },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        return chain.proceed(
            if (request.header("User-Agent").isNullOrBlank()) {
                request.newBuilder().header("User-Agent", userAgent()).build()
            } else request,
        )
    }
}

internal class NetworkHttp(
    settings: () -> NetworkSettings,
    resolverFor: (DnsProvider, OkHttpClient) -> Dns = ::createResolver,
) {
    private val userAgent = DefaultUserAgent { settings().userAgent }
    private val resolverClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(userAgent)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
    private val resolvers = DnsProvider.entries.map { provider ->
        lazy { if (provider == DnsProvider.SYSTEM) Dns.SYSTEM else resolverFor(provider, resolverClient) }
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(userAgent)
        .dns { hostname -> resolvers[settings().dnsProvider.ordinal].value.lookup(hostname) }
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
}

private fun createResolver(provider: DnsProvider, client: OkHttpClient): Dns = DnsOverHttps.Builder()
    .client(client)
    .url(requireNotNull(provider.endpoint).toHttpUrl())
    .build()
