package de.kellerkino.tv

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import android.app.Activity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class NativePlayerActivity : Activity() {
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersiveFullscreen()

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        if (url.isBlank()) {
            finish()
            return
        }

        val view = PlayerView(this).apply {
            useController = true
            controllerAutoShow = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        playerView = view
        setContentView(view)

        val headers = mutableMapOf<String, String>()
        intent.getStringExtra(EXTRA_REFERER)?.takeIf { it.isNotBlank() }?.let {
            headers["Referer"] = it
            runCatching { headers["Origin"] = Uri.parse(it).let { uri -> "${uri.scheme}://${uri.host}" } }
        }
        intent.getStringExtra(EXTRA_COOKIE)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT)?.takeIf { it.isNotBlank() }
            ?: "Kellerkino Android TV"

        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)

        val mediaItemBuilder = MediaItem.Builder().setUri(url)
        intent.getStringExtra(EXTRA_MIME)?.takeIf { it.isNotBlank() }?.let {
            mediaItemBuilder.setMimeType(it)
        }

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSourceFactory)
            )
            .build().also { exo ->
                view.player = exo
                exo.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(this@NativePlayerActivity, "Stream kann nicht abgespielt werden: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                    }
                })
                exo.setMediaItem(mediaItemBuilder.build())
                exo.prepare()
                exo.playWhenReady = true
            }
        view.requestFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveFullscreen()
    }

    override fun onStop() {
        playerView?.player = null
        playerView = null
        player?.release()
        player = null
        super.onStop()
    }

    private fun enterImmersiveFullscreen() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
    }

    companion object {
        const val EXTRA_URL = "stream_url"
        const val EXTRA_MIME = "stream_mime"
        const val EXTRA_TITLE = "stream_title"
        const val EXTRA_REFERER = "stream_referer"
        const val EXTRA_COOKIE = "stream_cookie"
        const val EXTRA_USER_AGENT = "stream_user_agent"
    }
}
