package com.sniffbrowser.app.data

import android.net.Uri
import java.util.Locale

object YouTubeEnhancer {
    fun isYouTube(url: String?): Boolean {
        val host = runCatching { Uri.parse(url).host?.lowercase(Locale.ROOT) }.getOrNull()
        return host == "youtube.com" || host == "www.youtube.com" ||
            host == "m.youtube.com" || host == "youtu.be" ||
            host == "youtube-nocookie.com" || host == "www.youtube-nocookie.com"
    }

    fun shouldBlockAdRequest(url: String?): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
        return (host == "youtube.com" || host == "www.youtube.com" ||
            host == "m.youtube.com" || host.endsWith(".youtube.com")) &&
            (path.startsWith("/api/stats/ads") || path.startsWith("/pagead/") ||
                path.startsWith("/ptracking")) ||
            host == "googleads.g.doubleclick.net"
    }

    fun backgroundScript(): String = """
        (function() {
          try {
            Object.defineProperty(document, 'hidden', { configurable:true, get:() => false });
            Object.defineProperty(document, 'visibilityState', { configurable:true, get:() => 'visible' });
            document.addEventListener('visibilitychange', e => e.stopImmediatePropagation(), true);
          } catch (_) {}
          let previousPlaying = false;
          setInterval(() => {
            const players = Array.from(document.querySelectorAll('video,audio'));
            if (!players.length || !window.SniffMedia) return;
            const playing = players.some(el => !el.paused && !el.ended);
            if (playing !== previousPlaying) {
              previousPlaying = playing;
              window.SniffMedia.playback(playing, document.title || '');
            }
          }, 1200);
        })();
    """.trimIndent()

    fun script(): String = """
        (function() {
          if (window.__sniffBrowserEnhancerInstalled) return;
          window.__sniffBrowserEnhancerInstalled = true;
          const removeAds = () => {
            document.querySelectorAll('ytm-promoted-sparkles-web-renderer, .video-ads, .ytp-ad-module, .ytp-ad-overlay-container, .ytp-ad-text, ytd-display-ad-renderer, ytd-promoted-sparkles-web-renderer').forEach(el => el.remove());
            const video = document.querySelector('video');
            if (video && document.querySelector('.ad-showing, .ytp-ad-player-overlay')) {
              const skip = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern');
              if (skip) skip.click();
              const duration = Number(video.duration);
              if (Number.isFinite(duration) && duration > 0 && video.currentTime < duration) {
                video.currentTime = duration;
              }
            }
          };
          removeAds();
          new MutationObserver(removeAds).observe(document.documentElement, {subtree:true, childList:true, attributes:true, attributeFilter:['class']});
          setInterval(removeAds, 1500);
        })();
    """.trimIndent()
}
