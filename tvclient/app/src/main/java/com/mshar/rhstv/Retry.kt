package com.mshar.rhstv

import kotlinx.coroutines.delay
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException

/** The server turned the request away before processing it (HTTP/2 REFUSED_STREAM): safe to send again. */
fun isRefused(e: Throwable): Boolean = e is StreamResetException && e.errorCode == ErrorCode.REFUSED_STREAM

/**
 * Runs [block], and again after each wait in [waitsMs] while the server refuses it unprocessed.
 * RHS's server does so to some of the dozen requests the app starts at once (seen on the TV at
 * start-up: 6 of 13). Other failures are thrown at once; [onRetry] reports each new try.
 */
suspend fun <T> retryRefused(
    waitsMs: List<Long> = listOf(300, 1000),
    onRetry: (attempt: Int) -> Unit = {},
    block: suspend () -> T,
): T {
  for ((i, wait) in waitsMs.withIndex()) {
    try {
      return block()
    } catch (e: Exception) {
      if (!isRefused(e)) throw e
      onRetry(i + 2)
      delay(wait)
    }
  }
  return block()
}
