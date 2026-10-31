package com.mshar.rhstv

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.internal.http2.ErrorCode
import okhttp3.internal.http2.StreamResetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RetryTest {
  private val refused = StreamResetException(ErrorCode.REFUSED_STREAM)

  @Test
  fun refusedRequestIsSentAgain() = runBlocking {
    var calls = 0
    val retries = mutableListOf<Int>()
    val result = retryRefused(listOf(0, 0), onRetry = { retries += it }) {
      calls++
      if (calls < 3) throw refused
      "ok"
    }
    assertEquals("ok", result)
    assertEquals(3, calls)
    assertEquals(listOf(2, 3), retries)
  }

  @Test
  fun otherFailuresAreNotRetried() = runBlocking {
    var calls = 0
    try {
      retryRefused(listOf(0, 0)) {
        calls++
        throw IOException("no network")
      }
      fail()
    } catch (e: IOException) {
      assertEquals("no network", e.message)
    }
    assertEquals(1, calls)
    // A reset for another reason (the stream was cancelled) is not a refusal either.
    assertTrue(!isRefused(StreamResetException(ErrorCode.CANCEL)))
  }

  @Test
  fun givesUpAfterTheLastTry() = runBlocking {
    var calls = 0
    try {
      retryRefused(listOf(0, 0)) {
        calls++
        throw refused
      }
      fail()
    } catch (e: StreamResetException) {
      assertTrue(isRefused(e))
    }
    assertEquals(3, calls)
  }
}
