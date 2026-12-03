package com.frito.music

import com.frito.music.data.network.yt.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class YouTubeHedgedRaceTest {

    @Test(timeout = 3000)
    fun primarySucceedsFast_returnsImmediatelyWithoutRunningHedges() = runBlocking {
        val hedgeStarted = AtomicBoolean(false)

        val result = YouTubeRepository.raceHedged(
            hedgeDelayMs = 450L,
            primary = {
                delay(20L)
                "primary-ok"
            },
            hedges = listOf(
                {
                    hedgeStarted.set(true)
                    "hedge-1"
                },
                {
                    hedgeStarted.set(true)
                    "hedge-2"
                }
            )
        )

        assertEquals("primary-ok", result)
        assertFalse(hedgeStarted.get())
    }

    @Test(timeout = 3000)
    fun primaryReturnsNullQuickly_launchesHedgesImmediatelyAndReturnsWinner() = runBlocking {
        val startMs = System.currentTimeMillis()
        val result = YouTubeRepository.raceHedged(
            hedgeDelayMs = 2_000L,
            primary = {
                delay(15L)
                null
            },
            hedges = listOf(
                {
                    delay(120L)
                    "hedge-slow"
                },
                {
                    delay(20L)
                    "hedge-fast"
                }
            )
        )
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals("hedge-fast", result)
        assertTrue("Expected immediate hedge trigger without waiting 2000ms, took ${elapsedMs}ms", elapsedMs < 800L)
    }

    @Test(timeout = 3000)
    fun primaryIsSlow_hedgeWinsAndPrimaryIsCancelled() = runBlocking {
        val primaryCancelled = AtomicBoolean(false)

        val result = YouTubeRepository.raceHedged(
            hedgeDelayMs = 50L,
            primary = {
                try {
                    delay(5_000L)
                    "primary-late"
                } catch (e: CancellationException) {
                    primaryCancelled.set(true)
                    throw e
                }
            },
            hedges = listOf(
                {
                    delay(20L)
                    "hedge-winner"
                }
            )
        )

        assertEquals("hedge-winner", result)
        assertTrue(primaryCancelled.get())
    }

    @Test(timeout = 3000)
    fun allReturnNull_returnsNullCleanlyWithoutHanging() = runBlocking {
        val runs = AtomicInteger(0)

        val result = YouTubeRepository.raceHedged<String>(
            hedgeDelayMs = 40L,
            primary = {
                runs.incrementAndGet()
                null
            },
            hedges = listOf(
                {
                    runs.incrementAndGet()
                    null
                },
                {
                    runs.incrementAndGet()
                    null
                }
            )
        )

        assertNull(result)
        assertEquals(3, runs.get())
    }

    @Test(timeout = 3000)
    fun primaryThrowsRuntimeException_hedgesStillRunAndReturnWinner() = runBlocking {
        val result = YouTubeRepository.raceHedged(
            hedgeDelayMs = 40L,
            primary = {
                throw IllegalStateException("simulated failure")
            },
            hedges = listOf(
                {
                    delay(15L)
                    "recovered-by-hedge"
                }
            )
        )

        assertEquals("recovered-by-hedge", result)
    }
}
