package tv.streamhub.core.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities

/**
 * Ton-Renderer, der für bestimmte Formate kein Tunneling anbietet. Im Tunnel laufen Bild und Ton fest gekoppelt an Media3
 * vorbei zur Hardware - für durchgereichten Dolby-Ton richtig, aber das Tempo lässt sich dort nicht ändern, und
 * [LiveReserve] braucht genau das.
 */
@OptIn(UnstableApi::class)
internal class UntunneledAudioRenderer(
    renderer: Renderer,
    private val withoutTunnel: (Format) -> Boolean,
) : ForwardingRenderer(renderer) {
    private val original = renderer.capabilities

    private val capabilities = object : RendererCapabilities {
        override fun getName(): String = original.name
        override fun getTrackType(): Int = original.trackType
        override fun supportsMixedMimeTypeAdaptation(): Int = original.supportsMixedMimeTypeAdaptation()
        override fun setListener(listener: RendererCapabilities.Listener) = original.setListener(listener)
        override fun clearListener() = original.clearListener()

        override fun supportsFormat(format: Format): Int {
            val support = original.supportsFormat(format)
            return if (withoutTunnel(format)) support and RendererCapabilities.TUNNELING_SUPPORT_MASK.inv() else support
        }
    }

    override fun getCapabilities(): RendererCapabilities = capabilities
}
