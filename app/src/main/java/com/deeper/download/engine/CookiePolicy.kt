package com.deeper.download.engine

import okhttp3.Interceptor

/**
 * Network interceptor that adds cookies for the address of each request, redirect hops included, and only to
 * that address. A request carrying [Http.NO_COOKIES_HEADER] (a download started in a private tab) gets none, and
 * the marker is removed so it is never sent to a server. A request that already has a Cookie header is left alone.
 */
fun cookieInterceptor(cookieFor: (String) -> String?): Interceptor = Interceptor { chain ->
    val original = chain.request()
    val noCookies = original.header(Http.NO_COOKIES_HEADER) != null
    val request = if (noCookies) original.newBuilder().removeHeader(Http.NO_COOKIES_HEADER).build() else original
    val cookie = if (!noCookies && request.header("Cookie") == null) {
        runCatching { cookieFor(request.url.toString()) }.getOrNull()
    } else {
        null
    }
    chain.proceed(if (cookie.isNullOrEmpty()) request else request.newBuilder().header("Cookie", cookie).build())
}
