package tv.streamhub.feature.player

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import tv.streamhub.core.player.PictureFormat
import tv.streamhub.core.player.pictureSize

/**
 * Stellt das Bildformat ein (siehe [PictureFormat]). Der Rahmen um das Bild wird dafür größer als die
 * Fläche; der Untertitel darin bekommt so viel Rand, dass er im sichtbaren Teil bleibt.
 */
@OptIn(UnstableApi::class)
internal class PictureFrame {
    private var playerView: PlayerView? = null
    private var format = PictureFormat.ORIGINAL
    private var videoAspect = 0f

    // Auch wenn sich die Fläche ändert: Vollbild ↔ Mini-Player.
    private val onLayout = View.OnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
        // Im laufenden Layoutdurchgang keine neuen Maße setzen.
        if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) view.post(::apply)
    }

    fun attach(view: PlayerView) {
        playerView = view
        view.addOnLayoutChangeListener(onLayout)
    }

    fun show(format: PictureFormat, videoAspect: Float) {
        if (format == this.format && videoAspect == this.videoAspect) return
        this.format = format
        this.videoAspect = videoAspect
        apply()
    }

    private fun apply() {
        val view = playerView ?: return
        val frame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame) ?: return
        val size = pictureSize(format, view.width, view.height, videoAspect)
        frame.resizeMode = if (size == null) AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_FILL
        frame.update<ViewGroup.LayoutParams> {
            width = size?.width ?: MATCH_PARENT
            height = size?.height ?: MATCH_PARENT
        }
        view.subtitleView?.update<FrameLayout.LayoutParams> {
            val side = size?.let { (it.width - view.width) / 2 } ?: 0
            val edge = size?.let { (it.height - view.height) / 2 } ?: 0
            setMargins(side, edge, side, edge)
        }
    }

    private inline fun <reified T : ViewGroup.LayoutParams> View.update(change: T.() -> Unit) {
        val params = layoutParams as? T ?: return
        params.change()
        layoutParams = params
    }
}
