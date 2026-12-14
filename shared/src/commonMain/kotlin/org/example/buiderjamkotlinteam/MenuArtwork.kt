package org.example.buiderjamkotlinteam

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import builderjamkotlinteam.shared.generated.resources.Res
import builderjamkotlinteam.shared.generated.resources.allDrawableResources
import builderjamkotlinteam.shared.generated.resources.menu_forest
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun MenuArtwork(name: String?, modifier: Modifier) {
    if (name == null) {
        Box(modifier)
        return
    }
    val artwork = Res.allDrawableResources[name]
    BoxWithConstraints(modifier) {
        val wide = maxWidth > maxHeight * 1.4f
        val painter = painterResource(artwork ?: Res.drawable.menu_forest)
        if (artwork != null && wide) {
            Image(painter, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .35f)
        }
        Image(
            painter, null, Modifier.matchParentSize(),
            contentScale = if (artwork != null && wide) ContentScale.Fit else ContentScale.Crop,
        )
    }
}
