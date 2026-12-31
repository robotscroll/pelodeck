package com.pelodeck

import com.pelodeck.ui.dashboard.components.ClassTarget
import com.pelodeck.ui.dashboard.components.parseUploads
import org.junit.Assert.*
import org.junit.Test

class InstructorFeedTest {
    private val channel = "UC" + "a".repeat(22)
    private fun entry(id: String, owner: String = channel) = """
        <entry><yt:channelId>$owner</yt:channelId><yt:videoId>$id</yt:videoId>
        <title>Spin &amp; stretch</title><link href="https://example.org/"/></entry>
    """
    @Test fun onlyUniqueVideosFromSelectedChannel() {
        val feed = """<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015">
            ${entry("12345678901")}${entry("12345678901")}${entry("abcdefghijk", "other")}${entry("../bad")}
        </feed>"""
        val video = parseUploads(feed, channel).single()
        assertEquals("Spin & stretch", video.title)
        assertEquals(ClassTarget.Video("12345678901"), video.target)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDoctype() { parseUploads("<!DOCTYPE feed><feed/>", channel) }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonChannel() { ClassTarget.Uploads("https://example.com") }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsVideoParameters() { ClassTarget.Video("12345678901&x=y") }
}
