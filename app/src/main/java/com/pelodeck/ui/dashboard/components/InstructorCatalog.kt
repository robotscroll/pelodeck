package com.pelodeck.ui.dashboard.components

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.xml.parsers.SAXParserFactory

private const val ROOT = "https://raw.githubusercontent.com/robotscroll/pelodeck/main/instructors"
private const val YOUTUBE = "https://www.youtube.com"
private val channelPattern = Regex("UC[A-Za-z0-9_-]{22}")
private val videoPattern = Regex("[A-Za-z0-9_-]{11}")

sealed class ClassTarget {
    data class Search(val query: String) : ClassTarget()
    data class Video(val id: String) : ClassTarget() {
        init { require(videoPattern.matches(id)) }
    }
    data class Uploads(val channel: String) : ClassTarget() {
        init { require(channelPattern.matches(channel)) }
    }
}

internal data class Instructor(
    val id: String, val name: String, val welcome: String, val classes: String,
    val intros: List<ClassTarget.Video>
) {
    val cover get() = "$ROOT/covers/$id.jpg"
}

internal data class Upload(val title: String, val target: ClassTarget.Video)

private fun fetch(url: String): String {
    val connection = URL(url).openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        require(connection.responseCode == 200)
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val result = StringBuilder()
            val buffer = CharArray(4096)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(result.length + count <= 512000)
                result.append(buffer, 0, count)
            }
            result.toString()
        }
    } finally {
        connection.disconnect()
    }
}

internal suspend fun instructors(): List<Instructor> = withContext(Dispatchers.IO) {
    val array = JSONArray(fetch("$ROOT/catalog.json"))
    require(array.length() <= 300)
    List(array.length()) { i ->
        val item = array.getJSONObject(i)
        fun field(key: String, limit: Int) = (item.get(key) as String).also {
            require(it.isNotBlank() && it.length <= limit)
        }
        val channel = field("channel", 100)
        val id = channel.substringAfter("$YOUTUBE/channel/")
        require(channel == "$YOUTUBE/channel/$id" && channelPattern.matches(id))
        val videos = item.optJSONArray("introVideos") ?: JSONArray()
        require(videos.length() <= 2)
        val intros = List(videos.length()) { j ->
            val url = videos.getString(j)
            val video = url.substringAfter("$YOUTUBE/watch?v=")
            require(url == "$YOUTUBE/watch?v=$video")
            ClassTarget.Video(video)
        }
        Instructor(id, field("name", 60), field("welcome", 200), field("classes", 320), intros)
    }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
}

internal suspend fun uploads(channel: String) = withContext(Dispatchers.IO) {
    require(channelPattern.matches(channel))
    parseUploads(fetch("$YOUTUBE/feeds/videos.xml?channel_id=$channel"), channel)
}

internal fun parseUploads(xml: String, channel: String): List<Upload> {
    require(!xml.contains("<!DOCTYPE", ignoreCase = true))
    val results = mutableListOf<Upload>()
    val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
    parser.parse(xml.byteInputStream(), object : DefaultHandler() {
        var inEntry = false
        var id = ""
        var owner = ""
        var title = ""
        val value = StringBuilder()
        override fun startElement(uri: String, local: String, qName: String, attrs: Attributes) {
            value.clear()
            if (local == "entry") {
                inEntry = true
                id = ""
                owner = ""
                title = ""
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inEntry) value.append(ch, start, length)
        }
        override fun endElement(uri: String, local: String, qName: String) {
            if (!inEntry) return
            when (local) {
                "videoId" -> id = value.toString().trim()
                "channelId" -> owner = value.toString().trim()
                "title" -> if (uri == "http://www.w3.org/2005/Atom") title = value.toString().trim().take(180)
                "entry" -> {
                    if (owner == channel && videoPattern.matches(id) && title.isNotBlank()) {
                        results.add(Upload(title, ClassTarget.Video(id)))
                    }
                    inEntry = false
                }
            }
        }
    })
    return results.distinctBy { it.target }.take(15)
}
