package org.example.buiderjamkotlinteam

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import builderjamkotlinteam.shared.generated.resources.Res
import builderjamkotlinteam.shared.generated.resources.gdg_on_campus_bukavu
import builderjamkotlinteam.shared.generated.resources.menu_arrowleft
import builderjamkotlinteam.shared.generated.resources.menu_arrowright
import builderjamkotlinteam.shared.generated.resources.menu_demo
import builderjamkotlinteam.shared.generated.resources.menu_missions
import builderjamkotlinteam.shared.generated.resources.menu_runner
import builderjamkotlinteam.shared.generated.resources.menu_settings
import builderjamkotlinteam.shared.generated.resources.menu_shop
import builderjamkotlinteam.shared.generated.resources.menu_trophy
import builderjamkotlinteam.shared.generated.resources.menu_tutorial
import org.example.buiderjamkotlinteam.game.Enemy
import org.example.buiderjamkotlinteam.game.Hero
import org.example.buiderjamkotlinteam.game.MenuPreview
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun MainMenu(
    hero: Hero,
    wallet: Int,
    gems: Int,
    wide: Boolean,
    panelWidth: Dp,
    stageHeight: Dp,
    viewportState: ViewportState,
    navigate: (String) -> Unit,
    start: (Boolean) -> Unit,
) {
    MenuFrame(wide, panelWidth, stageHeight, header = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "SHADOW RUN",
                fontSize = if (wide) 55.sp else 39.sp,
                lineHeight = if (wide) 54.sp else 40.sp,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                color = Gold,
            )
            Text(
                "Build Jam 2026 · Track mobile",
                color = Mist,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text("$wallet pièces   •   $gems diamants", color = Ivory, fontSize = 13.sp)
        }
    }) {
        val canStart = viewportState == ViewportState.READY
        AdventureButton(
            "Jouer",
            onClick = { start(false) },
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            enabled = canStart,
        )
        if (!canStart) {
            Text(
                if (viewportState == ViewportState.LOADING) "Chargement de la scène 3D…" else "La scène 3D est indisponible.",
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = Mist,
                fontSize = 13.sp,
            )
        }
        AdventureButton(
            "Personnages · ${hero.title}",
            onClick = { navigate("characters") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            icon = Res.drawable.menu_runner,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdventureButton("Boutique", { navigate("shop") }, Modifier.weight(1f), icon = Res.drawable.menu_shop)
            AdventureButton("Missions", { navigate("missions") }, Modifier.weight(1f), icon = Res.drawable.menu_missions)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdventureButton("Paramètres", { navigate("settings") }, Modifier.weight(1f), icon = Res.drawable.menu_settings)
            AdventureButton("Records", { navigate("records") }, Modifier.weight(1f), icon = Res.drawable.menu_trophy)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdventureButton("Tutoriel", { navigate("tutorial") }, Modifier.weight(1f), icon = Res.drawable.menu_tutorial)
            AdventureButton("Démonstration", { start(true) }, Modifier.weight(1f), enabled = canStart, icon = Res.drawable.menu_demo)
        }
        Image(
            painter = painterResource(Res.drawable.gdg_on_campus_bukavu),
            contentDescription = "Google Developer Groups On Campus · Université Catholique de Bukavu",
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .padding(top = 4.dp)
                .widthIn(max = 336.dp)
                .fillMaxWidth()
                .aspectRatio(6f)
                .clip(RoundedCornerShape(7.dp)),
        )
    }
}

@Composable
internal fun CharacterMenu(
    selection: MenuPreview,
    wide: Boolean,
    panelWidth: Dp,
    stageHeight: Dp,
    choose: (MenuPreview) -> Unit,
    back: () -> Unit,
    confirm: () -> Unit,
) {
    val showEnemy = selection.showEnemy
    val index = if (showEnemy) selection.enemy.ordinal else selection.hero.ordinal
    val count = if (showEnemy) Enemy.entries.size else Hero.entries.size

    fun step(delta: Int) {
        val next = (index + delta + count) % count
        choose(
            if (showEnemy) selection.copy(enemy = Enemy.entries[next])
            else selection.copy(hero = Hero.entries[next]),
        )
    }

    MenuFrame(wide, panelWidth, stageHeight, header = {
        Column {
            AdventureButton("Accueil", back, icon = Res.drawable.menu_arrowleft)
            Text(
                "Personnages",
                fontSize = if (wide) 45.sp else 30.sp,
                lineHeight = if (wide) 49.sp else 35.sp,
                fontWeight = FontWeight.Black,
                color = Gold,
            )
        }
    }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AdventureChip(
                "Héros",
                selected = !showEnemy,
                onClick = { choose(selection.copy(showEnemy = false)) },
                modifier = Modifier.weight(1f),
            )
            AdventureChip(
                "Poursuivant",
                selected = showEnemy,
                onClick = { choose(selection.copy(showEnemy = true)) },
                modifier = Modifier.weight(1f),
            )
        }
        AdventurePanel(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AdventureArrow("Personnage précédent", Res.drawable.menu_arrowleft) { step(-1) }
                Column(
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (showEnemy) selection.enemy.title else selection.hero.title,
                        fontSize = 21.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = AdventureText,
                    )
                    Text("${index + 1} / $count", color = AdventureText, fontSize = 13.sp)
                }
                AdventureArrow("Personnage suivant", Res.drawable.menu_arrowright) { step(1) }
            }
        }
        AdventureButton(
            "Confirmer",
            onClick = confirm,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
        )
    }
}

@Composable
private fun MenuFrame(
    wide: Boolean,
    panelWidth: Dp,
    stageHeight: Dp,
    header: @Composable () -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
) {
    if (wide) {
        Box(Modifier.width(panelWidth).fillMaxHeight().background(Ink), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                header()
                Spacer(Modifier.height(10.dp))
                actions()
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = stageHeight - 12.dp)
                    .background(
                        Brush.verticalGradient(
                            .0f to Ink.copy(alpha = .98f),
                            .30f to Ink.copy(alpha = .30f),
                            .58f to Color.Transparent,
                            .95f to Ink.copy(alpha = .29f),
                            1f to Ink,
                        ),
                    ).safeDrawingPadding().padding(start = 20.dp, top = 10.dp, end = 20.dp),
            ) {
                header()
            }
            Column(
                Modifier.fillMaxWidth().background(Ink).safeDrawingPadding()
                    .padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = actions,
            )
        }
    }
}

