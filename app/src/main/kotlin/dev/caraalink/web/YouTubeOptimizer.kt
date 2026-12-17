package dev.caraalink.web

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Lightweight, performance-focused ad blocking and codec optimization for
 * `m.youtube.com` and `music.youtube.com`.
 *
 * Combines network-level blocking of ad/tracking endpoints (in `shouldInterceptRequest`)
 * with NouTube-inspired client-side interception of YouTube's player/browse payloads
 * (`ytInitialPlayerResponse`, `ytInitialData`, `fetch`, `XHR`), plus optional `h264ify`
 * (forcing hardware H.264 over CPU-heavy VP9/AV1) and lightweight CSS cleanup.
 */
object YouTubeOptimizer {

    private val BLOCKED_HOSTS = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "google-analytics.com",
        "googletagmanager.com",
        "2mdn.net",
        "ads.youtube.com",
    )

    private val BLOCKED_YT_PATH_PREFIXES = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/api/stats/atr",
        "/ptracking",
        "/youtubei/v1/ad_break",
        "/youtubei/v1/log_event",
        "/get_midroll_info",
    )

    fun isYouTubeHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "youtube.com" || h.endsWith(".youtube.com")
    }

    /**
     * Pure host+path check so it can be unit tested on the JVM without Android's Uri.
     */
    fun shouldBlockRequest(host: String?, path: String?): Boolean {
        val h = host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        if (isBlockedHost(h)) return true
        if (isYouTubeHost(h)) {
            val p = path?.lowercase() ?: return false
            if (BLOCKED_YT_PATH_PREFIXES.any { p.startsWith(it) }) return true
        }
        return false
    }

    fun shouldBlockUri(uri: Uri?): Boolean =
        uri != null && shouldBlockRequest(uri.host, uri.encodedPath)

    private fun isBlockedHost(host: String): Boolean {
        var cur = host
        while (cur.isNotEmpty()) {
            if (cur in BLOCKED_HOSTS) return true
            val dot = cur.indexOf('.')
            if (dot < 0) break
            cur = cur.substring(dot + 1)
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    /**
     * Idempotent script injected on `onPageStarted` and `onPageFinished` for YouTube
     * and YouTube Music pages.
     */
    fun bootstrapScript(
        blockAds: Boolean,
        forceH264: Boolean,
        hideShorts: Boolean,
    ): String = """
        (function(){
          if (window.__aaBridgeYtOpt) return;
          window.__aaBridgeYtOpt = true;

          var BLOCK_ADS = $blockAds;
          var FORCE_H264 = $forceH264;
          var HIDE_SHORTS = $hideShorts;
          var NO_AD_PARAMS = 'oAEBogYBLg';

          // 1. h264ify: reject VP8/VP9/AV1 so YouTube serves hardware-decoded H.264.
          if (FORCE_H264) {
            var badCodec = /vp0?8|vp0?9|av0?1/i;
            try {
              if (window.MediaSource && typeof MediaSource.isTypeSupported === 'function') {
                var origIsType = MediaSource.isTypeSupported.bind(MediaSource);
                MediaSource.isTypeSupported = function(type) {
                  if (typeof type === 'string' && badCodec.test(type)) return false;
                  return origIsType(type);
                };
              }
              if (window.HTMLMediaElement && HTMLMediaElement.prototype.canPlayType) {
                var origCanPlay = HTMLMediaElement.prototype.canPlayType;
                HTMLMediaElement.prototype.canPlayType = function(type) {
                  if (typeof type === 'string' && badCodec.test(type)) return '';
                  return origCanPlay.call(this, type);
                };
              }
            } catch (e) {}
          }

          // 2. Strip ads from YouTube player & browse JSON payloads.
          var AD_KEYS = {
            adPlacements: 1,
            playerAds: 1,
            adSlots: 1,
            adBreakHeartbeatParams: 1,
            adBreakParams: 1
          };
          var AD_RENDERERS = {
            adSlotRenderer: 1,
            promotedSparklesWebRenderer: 1,
            promotedSparklesTextSearchRenderer: 1,
            promotedVideoRenderer: 1,
            displayAdRenderer: 1,
            inFeedAdLayoutRenderer: 1,
            compactPromotedItemRenderer: 1,
            statementBannerRenderer: 1,
            mealbarPromoRenderer: 1,
            adBreakServiceRenderer: 1
          };

          function isAdItem(item) {
            if (!item || typeof item !== 'object') return false;
            for (var k in AD_RENDERERS) {
              if (Object.prototype.hasOwnProperty.call(item, k)) return true;
            }
            return false;
          }

          function stripAds(obj, depth) {
            if (!obj || typeof obj !== 'object' || depth > 14) return obj;
            if (Array.isArray(obj)) {
              for (var i = obj.length - 1; i >= 0; i--) {
                if (isAdItem(obj[i])) {
                  obj.splice(i, 1);
                } else {
                  stripAds(obj[i], depth + 1);
                }
              }
              return obj;
            }
            for (var key in obj) {
              if (!Object.prototype.hasOwnProperty.call(obj, key)) continue;
              if (AD_KEYS[key]) {
                delete obj[key];
              } else {
                stripAds(obj[key], depth + 1);
              }
            }
            return obj;
          }

          function patchPlayerBody(pathname, bodyText) {
            try {
              var data = JSON.parse(bodyText);
              var target = pathname.indexOf('/get_watch') >= 0 ? data && data.playerRequest : data;
              if (!target || typeof target !== 'object' || Array.isArray(target)) return null;
              target.params = NO_AD_PARAMS;
              return JSON.stringify(data);
            } catch (e) {
              return null;
            }
          }

          if (BLOCK_ADS) {
            // Filter server-rendered initial objects.
            try {
              var _initPlayer = window.ytInitialPlayerResponse;
              if (_initPlayer) stripAds(_initPlayer, 0);
              Object.defineProperty(window, 'ytInitialPlayerResponse', {
                configurable: true,
                get: function() { return _initPlayer; },
                set: function(v) { _initPlayer = stripAds(v, 0); }
              });
            } catch (e) {}

            try {
              var _initData = window.ytInitialData;
              if (_initData) stripAds(_initData, 0);
              Object.defineProperty(window, 'ytInitialData', {
                configurable: true,
                get: function() { return _initData; },
                set: function(v) { _initData = stripAds(v, 0); }
              });
            } catch (e) {}

            // Intercept fetch for /youtubei/v1/(player|get_watch|next|browse|search).
            try {
              var origFetch = window.fetch;
              if (typeof origFetch === 'function') {
                window.fetch = function(input, init) {
                  var urlStr = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                  var isPlayerReq = /\/youtubei\/v1\/(player|get_watch)\b/.test(urlStr);
                  var isFilterResp = /\/youtubei\/v1\/(player|get_watch|next|browse|search)\b/.test(urlStr);

                  var reqPromise;
                  if (isPlayerReq) {
                    reqPromise = (async function() {
                      try {
                        if (init && typeof init.body === 'string') {
                          var patched = patchPlayerBody(urlStr, init.body);
                          if (patched !== null) {
                            var nextInit = Object.assign({}, init, { body: patched });
                            return origFetch.call(window, input, nextInit);
                          }
                        } else if (input instanceof Request && input.method === 'POST') {
                          var text = await input.clone().text();
                          var patched2 = patchPlayerBody(urlStr, text);
                          if (patched2 !== null) {
                            return origFetch.call(window, new Request(input, { body: patched2 }));
                          }
                        }
                      } catch (e) {}
                      return origFetch.call(window, input, init);
                    })();
                  } else {
                    reqPromise = origFetch.call(window, input, init);
                  }

                  if (!isFilterResp) return reqPromise;
                  return reqPromise.then(function(resp) {
                    try {
                      var ct = resp.headers && resp.headers.get('content-type') || '';
                      if (ct.indexOf('application/json') < 0) return resp;
                      return resp.clone().json().then(function(json) {
                        stripAds(json, 0);
                        return new Response(JSON.stringify(json), {
                          status: resp.status,
                          statusText: resp.statusText,
                          headers: resp.headers
                        });
                      }).catch(function() { return resp; });
                    } catch (e) {
                      return resp;
                    }
                  });
                };
              }
            } catch (e) {}

            // Intercept XHR for /youtubei/v1/(player|get_watch).
            try {
              var origOpen = XMLHttpRequest.prototype.open;
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(method, url) {
                this.__aaUrl = (typeof url === 'string') ? url : '';
                return origOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function(body) {
                if (this.__aaUrl && /\/youtubei\/v1\/(player|get_watch)\b/.test(this.__aaUrl) && typeof body === 'string') {
                  var patched = patchPlayerBody(this.__aaUrl, body);
                  if (patched !== null) return origSend.call(this, patched);
                }
                return origSend.apply(this, arguments);
              };
            } catch (e) {}

            // Add no-ad parameter on /watch link clicks.
            document.addEventListener('click', function(ev) {
              try {
                var path = ev.composedPath ? ev.composedPath() : [ev.target];
                for (var i = 0; i < path.length; i++) {
                  var el = path[i];
                  if (el && el.tagName === 'A' && el.href) {
                    var u = new URL(el.href, location.href);
                    if (u.hostname.endsWith('youtube.com') && u.pathname === '/watch') {
                      u.searchParams.set('pp', NO_AD_PARAMS);
                      el.href = u.href;
                    }
                    break;
                  }
                }
              } catch (e) {}
            }, true);
          }

          // 3. Dark mode + lightweight CSS cleanup (hide Open App, ad slots, clutter, and optional Shorts).
          function injectCss() {
            try {
              document.documentElement.setAttribute('dark', '');
              document.documentElement.style.colorScheme = 'dark';
            } catch (e) {}
            if (document.getElementById('__aaBridgeYtCss')) return;
            var rules = [
              // Native-looking dark theme for m.youtube.com so it never blinds the driver at night.
              'html, body, ytm-app, ytm-watch, ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer, ' +
              'ytm-slim-video-metadata-section-renderer, ytm-item-section-renderer { ' +
              'background-color: #0F0F0F !important; color: #F1F1F1 !important; }',
              'ytm-mobile-topbar-renderer { border-bottom: 1px solid #222 !important; }',
              'ytm-pivot-bar-renderer { border-top: 1px solid #222 !important; }',
              // Darken the bottom "Next:" playlist bar so no bright white card remains at night.
              'ytm-playlist-panel-renderer, .playlist-entrypoint-background, .playlist-entrypoint-header, ' +
              '.playlist-entrypoint-container, ytm-playlist-panel-video-renderer, ' +
              '.watch-below-the-player .playlist-entrypoint-background { ' +
              'background-color: #1E1E1E !important; color: #F1F1F1 !important; border-color: #333 !important; }',
              '.playlist-entrypoint-header *, ytm-playlist-panel-renderer * { color: #F1F1F1 !important; }',
              '.playlist-entrypoint-header svg, ytm-playlist-panel-renderer svg { fill: #F1F1F1 !important; }',
              // Hide "Open App" button, app-install upsells, and non-essential action clutter.
              'ytm-mobile-topbar-renderer ytm-button-renderer, ytm-open-app-button, .topbar-open-app-button, ' +
              'a[href^="intent://"], a[href*="play.google.com"], ' +
              '[aria-label*="Open App" i], [aria-label*="Buka Aplikasi" i], ' +
              'ytm-upsell-dialog-renderer, ytm-mealbar-promo-renderer, ' +
              'ytm-slim-video-action-bar-renderer, slim-video-action-bar-renderer, ' +
              'ytm-comments-entry-point-header-renderer { display: none !important; }'
            ];
            if (BLOCK_ADS) {
              rules.push(
                'ad-slot-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-video-renderer, ' +
                'ytm-companion-ad-renderer, ytm-statement-banner-renderer, ytmusic-mealbar-promo-renderer, ' +
                '.ytp-ad-overlay-container, .ytp-ad-message-container, .ad-interrupting .video-ads { display: none !important; }'
              );
            }
            if (HIDE_SHORTS) {
              rules.push(
                'ytm-reel-shelf-renderer, ytd-reel-shelf-renderer, ytm-shorts-lockup-view-model, ' +
                'ytm-pivot-bar-item-renderer:has(.pivot-shorts) { display: none !important; }'
              );
            }
            var style = document.createElement('style');
            style.id = '__aaBridgeYtCss';
            style.textContent = rules.join('\n');
            (document.head || document.documentElement).appendChild(style);
          }

          if (document.head || document.documentElement) {
            injectCss();
          } else {
            document.addEventListener('DOMContentLoaded', injectCss, { once: true });
          }
        })();
    """.trimIndent()
}
