package tv.streamhub.feature.common

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Plakate der nächsten Reihen schon herunterladen, bevor sie ins Bild scrollen - beim Weiterscrollen
 * kommen sie dann aus dem Bildspeicher statt aus dem Netz. Nur auf die Platte (nicht in den
 * Arbeitsspeicher): der Fire TV hat 1,3 GB, und angezeigt wird ohnehin in Kachelgröße.
 */
@Composable
fun PrefetchGridImages(state: LazyGridState, count: Int, ahead: Int = 12, urlAt: (Int) -> String?) {
    val context = LocalContext.current
    val requested = remember { HashSet<String>() }
    LaunchedEffect(state, count) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { last ->
                if (last < 0) return@collect
                for (index in (last + 1)..minOf(last + ahead, count - 1)) {
                    val url = urlAt(index)?.takeIf { it.isNotBlank() } ?: continue
                    if (!requested.add(url)) continue
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context)
                            .data(url)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .build(),
                    )
                }
            }
    }
}
