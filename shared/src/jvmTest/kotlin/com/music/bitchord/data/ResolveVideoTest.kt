package com.music.bitchord.data

import com.music.bitchord.data.model.Song
import com.music.bitchord.data.proxy.ProxyConfig
import com.music.bitchord.data.proxy.ProxyProtocol
import com.music.bitchord.data.proxy.ProxyRouter
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResolveVideoTest {
    @Test
    fun `a search that failed is no video for now and is asked again`() = runBlocking {
        val refusing = MockWebServer()
        refusing.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(502)
        }
        refusing.start()
        ProxyRouter.setGlobal(ProxyConfig(enabled = true, protocol = ProxyProtocol.HTTP, host = "127.0.0.1", port = refusing.port))
        try {
            val song = Song(videoId = "resolve-video-test", title = "Title", artist = "Artist", thumbnailUrl = null, fromAutoplay = false)
            assertNull(YtMusicRepository.resolveVideo(song))
            val asked = refusing.requestCount
            assertTrue(asked > 0)
            assertNull(YtMusicRepository.resolveVideo(song))
            assertTrue(refusing.requestCount > asked)
        } finally {
            ProxyRouter.setGlobal(ProxyConfig())
            Http.evictConnections()
            refusing.shutdown()
        }
    }
}
