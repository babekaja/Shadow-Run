package org.example.buiderjamkotlinteam

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import builderjamkotlinteam.shared.generated.resources.Res
import builderjamkotlinteam.shared.generated.resources.adventure_banner_hanging
import builderjamkotlinteam.shared.generated.resources.adventure_button_brown
import builderjamkotlinteam.shared.generated.resources.adventure_button_red
import builderjamkotlinteam.shared.generated.resources.adventure_panel_brown
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.imageResource
import org.jetbrains.compose.resources.painterResource
import kotlin.math.roundToInt

internal val AdventureText = Color(0xFF19110D)
private val cream = Color(0xFFFFF1D2)
private val red = Color(0xFFCF5E53)
private val buttonShape = RoundedCornerShape(6.dp)

@Composable
internal fun AdventureButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: DrawableResource? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (primary) 54.dp else 48.dp)
            .adventureFrame(buttonImage(primary), if (primary) red else cream, alpha = if (enabled) 1f else .55f),
        enabled = enabled,
        shape = buttonShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = AdventureText,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = AdventureText,
        ),
        border = if (focused) BorderStroke(2.dp, Gold) else null,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
        interactionSource = interaction,
    ) {
        if (icon != null) {
            Image(
                painterResource(icon), contentDescription = null,
                modifier = Modifier.size(17.dp), colorFilter = ColorFilter.tint(AdventureText),
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            fontSize = if (primary) 17.sp else 14.sp,
            fontWeight = if (primary) FontWeight.Black else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun AdventureChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, Modifier.fillMaxWidth(), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) },
        modifier = modifier.heightIn(min = 48.dp).adventureFrame(buttonImage(selected), if (selected) red else cream),
        shape = buttonShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color.Transparent,
            labelColor = AdventureText,
            selectedContainerColor = Color.Transparent,
            selectedLabelColor = AdventureText,
        ),
        border = if (focused) BorderStroke(2.dp, Gold) else null,
        interactionSource = interaction,
    )
}

@Composable
internal fun AdventureArrow(label: String, icon: DrawableResource, onClick: () -> Unit) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).adventureFrame(buttonImage(false)),
        shape = buttonShape,
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Transparent),
    ) {
        Image(
            painterResource(icon), contentDescription = label,
            modifier = Modifier.size(21.dp), colorFilter = ColorFilter.tint(AdventureText),
        )
    }
}

@Composable
internal fun AdventurePanel(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.adventureFrame(imageResource(Res.drawable.adventure_panel_brown)), content = content)
}

@Composable
internal fun AdventureBanner(label: String, modifier: Modifier = Modifier) {
    val banner = painterResource(Res.drawable.adventure_banner_hanging)
    Box(modifier.widthIn(max = 260.dp).fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
        if (banner.intrinsicSize.width > 1f) {
            Image(banner, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        } else {
            Box(Modifier.matchParentSize().background(red, buttonShape))
        }
        Text(
            label, modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            color = AdventureText, fontSize = 12.sp, fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun buttonImage(primary: Boolean) = imageResource(
    if (primary) Res.drawable.adventure_button_red else Res.drawable.adventure_button_brown,
)

// Stretch the middle of each sprite and retain its original frame and corners.
private fun Modifier.adventureFrame(image: ImageBitmap, fallback: Color = cream, alpha: Float = 1f) = drawWithCache {
    val width = size.width.roundToInt()
    val height = size.height.roundToInt()
    val side = minOf(16.dp.roundToPx(), width / 3)
    val cap = minOf(10.dp.roundToPx(), height / 3)
    val sourceX = minOf(26, image.width / 3)
    val sourceY = minOf(13, image.height / 3)
    val srcX = intArrayOf(0, sourceX, image.width - sourceX, image.width)
    val srcY = intArrayOf(0, sourceY, image.height - sourceY, image.height)
    val dstX = intArrayOf(0, side, width - side, width)
    val dstY = intArrayOf(0, cap, height - cap, height)
    val fallbackRadius = CornerRadius(6.dp.toPx())

    onDrawBehind {
        if (sourceX == 0 || sourceY == 0 || side == 0 || cap == 0) {
            drawRoundRect(fallback, cornerRadius = fallbackRadius, alpha = alpha)
            return@onDrawBehind
        }
        for (row in 0..2) {
            for (column in 0..2) {
                drawImage(
                    image,
                    srcOffset = IntOffset(srcX[column], srcY[row]),
                    srcSize = IntSize(srcX[column + 1] - srcX[column], srcY[row + 1] - srcY[row]),
                    dstOffset = IntOffset(dstX[column], dstY[row]),
                    dstSize = IntSize(dstX[column + 1] - dstX[column], dstY[row + 1] - dstY[row]),
                    alpha = alpha,
                )
            }
        }
    }
}
