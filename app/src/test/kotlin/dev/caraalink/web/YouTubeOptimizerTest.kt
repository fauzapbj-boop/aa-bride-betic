package dev.caraalink.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeOptimizerTest {

    @Test
    fun blocksThirdPartyAdAndTrackerHosts() {
        assertTrue(YouTubeOptimizer.shouldBlockRequest("googleads.g.doubleclick.net", "/pagead/id"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("pagead2.googlesyndication.com", "/pagead/js/adsbygoogle.js"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("adservice.google.com", "/adsid/integrator.js"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("www.google-analytics.com", "/collect"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("ads.youtube.com", "/something"))
    }

    @Test
    fun blocksFirstPartyYouTubeAdAndTelemetryPaths() {
        assertTrue(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/pagead/adview"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("music.youtube.com", "/api/stats/ads?v=123"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("www.youtube.com", "/youtubei/v1/ad_break"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/youtubei/v1/log_event"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/ptracking"))
        assertTrue(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/get_midroll_info"))
    }

    @Test
    fun allowsCoreYouTubeMediaAndLoginRequests() {
        assertFalse(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/watch"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("music.youtube.com", "/"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("m.youtube.com", "/youtubei/v1/player"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("music.youtube.com", "/youtubei/v1/browse"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("rr1---sn-abc.googlevideo.com", "/videoplayback"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("i.ytimg.com", "/vi/abc/hqdefault.jpg"))
        assertFalse(YouTubeOptimizer.shouldBlockRequest("accounts.google.com", "/ServiceLogin"))
    }

    @Test
    fun bootstrapScriptReflectsFlags() {
        val script = YouTubeOptimizer.bootstrapScript(blockAds = true, forceH264 = true, hideShorts = true)
        assertTrue(script.contains("var BLOCK_ADS = true;"))
        assertTrue(script.contains("var FORCE_H264 = true;"))
        assertTrue(script.contains("var HIDE_SHORTS = true;"))
    }
}
