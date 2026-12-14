package org.example.buiderjamkotlinteam

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.example.buiderjamkotlinteam.game.*
import kotlin.math.abs

internal val Gold=Color(0xFFFFCA63)
internal val Pine=Color(0xFF112C2C)
internal val Ink=Color(0xFF061A1A)
internal val Mist=Color(0xFFBDD3C8)
internal val Ivory=Color(0xFFF6F6ED)
private val Red=Color(0xFFFF6650)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App() {
    MaterialTheme(colorScheme=darkColorScheme(primary=Gold,onPrimary=Ink,surface=Pine,onSurface=Ivory,background=Ink,onBackground=Ivory)) {
        val store=rememberBestStore()
        val progress=rememberProgress()
        val game=remember { RunnerGame(store.load()).apply{
            musicEnabled=progress.get("music",1)==1;soundEnabled=progress.get("sound",1)==1;vibrationEnabled=progress.get("vibration",1)==1;highQuality=progress.get("quality",1)==1;ualAnimations=progress.get("ual")==1
            magnetLevel=progress.get("magnet");shieldLevel=progress.get("shield")
            hero = Hero.entries.getOrNull(progress.get("hero")) ?: Hero.ROSIE
            enemy = Enemy.entries.getOrNull(progress.get("enemy")) ?: Enemy.NIGHTMARE
        } }
        GameSound(game)
        var page by remember { mutableStateOf("home") }
        var wallet by remember { mutableIntStateOf(progress.get("wallet")) }
        var gems by remember { mutableIntStateOf(progress.get("gems")) }
        var runs by remember { mutableIntStateOf(progress.get("runs")) }
        var total by remember { mutableIntStateOf(progress.get("total")) }
        var settled by remember { mutableStateOf(false) }
        var magnet by remember { mutableIntStateOf(game.magnetLevel) }
        var shield by remember { mutableIntStateOf(game.shieldLevel) }
        var settingsRevision by remember { mutableIntStateOf(0) }
        var missionClaimed by remember { mutableIntStateOf(progress.get("missionClaimed")) }
        fun persist(){progress.put("wallet",wallet);progress.put("gems",gems);progress.put("runs",runs);progress.put("total",total);progress.put("magnet",magnet);progress.put("shield",shield);progress.put("missionClaimed",missionClaimed)}
        fun buy(power:Power){val level=if(power==Power.MAGNET)magnet else shield;val cost=100*(level+1);if(level<3&&wallet>=cost){wallet-=cost;if(power==Power.MAGNET){magnet++;game.magnetLevel=magnet}else{shield++;game.shieldLevel=shield};persist()}}
        fun settings(){settingsRevision++;progress.put("music",if(game.musicEnabled)1 else 0);progress.put("sound",if(game.soundEnabled)1 else 0);progress.put("vibration",if(game.vibrationEnabled)1 else 0);progress.put("quality",if(game.highQuality)1 else 0);progress.put("ual",if(game.ualAnimations)1 else 0)}
        var hud by remember { mutableStateOf(game.hud()) }
        var hero by remember { mutableStateOf(game.hero) }
        var preview by remember { mutableStateOf<MenuPreview?>(null) }
        var saved by remember { mutableStateOf(game.best) }
        var viewportState by remember { mutableStateOf(ViewportState.LOADING) }
        fun showPage(next: String) {
            preview = if (next == "characters") MenuPreview(game.hero, game.enemy) else null
            game.menuPreview = preview
            game.menuCue = MenuCue.NAVIGATE
            page = next
        }
        fun select(next: MenuPreview) {
            if (preview == next) return
            preview = next
            game.menuPreview = next
            game.menuCue = MenuCue.NAVIGATE
        }
        fun confirm(selection: MenuPreview) {
            hero = selection.hero
            game.hero = selection.hero
            game.enemy = selection.enemy
            progress.put("hero", selection.hero.ordinal)
            progress.put("enemy", selection.enemy.ordinal)
            showPage("home")
            game.menuCue = MenuCue.CONFIRM
        }
        fun refresh(){hud=game.hud()}
        fun start(auto: Boolean = false) {
            if (viewportState != ViewportState.READY) return
            settled = false
            page = "home"
            game.start(auto)
            refresh()
        }
        LaunchedEffect(game){
            var last=withFrameNanos{it}
            var uiElapsed=0f
            while(true){
                val now=withFrameNanos{it};val dt=((now-last)/1_000_000_000.0).toFloat().coerceIn(0f,.10f);last=now
                game.advance(dt);uiElapsed+=dt
                if(uiElapsed>=.075f||hud.state!=game.state){refresh();uiElapsed=0f}
                if(game.best>saved&&!game.demo){saved=game.best;store.save(saved)}
                if(game.state==RunState.OVER&&!settled){settled=true;if(!game.demo){wallet+=game.coins;gems+=game.gems;runs++;total+=game.coins;persist();progress.put("lastScore",game.score);progress.put("lastDistance",game.distance.toInt())}}
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(Ink)){
            val onMenu = hud.state == RunState.MENU
            val selection = preview.takeIf { onMenu && page == "characters" }
            val onHome = onMenu && page == "home"
            val showStage = onHome || selection != null
            val wide = maxWidth >= 600.dp && maxWidth > maxHeight
            val panelWidth = (maxWidth * .43f).coerceIn(300.dp, 490.dp)
            val stageHeight = (maxHeight * if (selection == null) .57f else .61f).coerceIn(225.dp, 650.dp)
            val viewport = when {
                !showStage -> Modifier.fillMaxSize()
                wide -> Modifier.align(Alignment.CenterEnd).width(maxWidth - panelWidth).fillMaxHeight()
                else -> Modifier.align(Alignment.TopCenter).fillMaxWidth().height(stageHeight)
            }
            val menuArtwork = if (onMenu) {
                val actor = if (selection?.showEnemy == true) selection.enemy.file else (selection?.hero ?: hero).file
                val scene = if (selection == null) "home" else "preview"
                "${scene}_${actor.lowercase().replace('-', '_')}"
            } else null
            GameViewport(game, viewport, menuArtwork) { state ->
                viewportState = state
                if (state == ViewportState.UNAVAILABLE && game.state != RunState.MENU) {
                    game.menu()
                    showPage("home")
                    refresh()
                }
            }
            if(hud.state==RunState.RUNNING){
                Box(Modifier.fillMaxSize().pointerInput(game){
                    var drag=Offset.Zero
                    detectDragGestures(onDragStart={drag=Offset.Zero},onDragEnd={
                        if(abs(drag.x)>abs(drag.y)&&abs(drag.x)>32f)game.move(if(drag.x>0)Move.RIGHT else Move.LEFT)
                        else if(abs(drag.y)>32f)game.move(if(drag.y<0)Move.JUMP else Move.SLIDE)
                    },onDragCancel={drag=Offset.Zero}){change,amount->change.consume();drag+=amount}
                })
            }
            if (!onMenu) Column(Modifier.fillMaxSize().safeDrawingPadding().padding(14.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("SHADOW RUN",fontSize=17.sp,fontWeight=FontWeight.Black,fontStyle=FontStyle.Italic,color=Ivory)
                        Text(hud.biome.title.uppercase(),fontSize=9.sp,color=Mist,letterSpacing=1.2.sp)
                    }
                    Surface(color=Ink.copy(alpha=.88f),shape=RoundedCornerShape(12.dp)){
                        Row(Modifier.padding(horizontal=13.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(18.dp)){
                            Stat("SCORE",hud.score.toString().padStart(6,'0'))
                            Stat("PIÈCES",hud.coins.toString(),Gold)
                        }
                    }
                    if(hud.state==RunState.RUNNING){
                        Spacer(Modifier.width(8.dp));SmallButton("Ⅱ"){game.pause();refresh()}
                    }
                }
                if(hud.state==RunState.RUNNING||hud.state==RunState.PAUSED){
                    Spacer(Modifier.height(12.dp))
                    Surface(color=Ink.copy(alpha=.86f),shape=RoundedCornerShape(12.dp)){
                        Column(Modifier.width(172.dp).padding(12.dp)){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                Text("MENACE",fontSize=10.sp,fontWeight=FontWeight.Bold,color=Mist)
                                Text("${(hud.lead*10).toInt()/10f} m",fontSize=12.sp,color=Ivory)
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(8.dp)).background(Mist.copy(alpha=.18f))){
                                Box(Modifier.fillMaxWidth(((4.8f-hud.lead)/3.95f).coerceIn(.08f,1f)).fillMaxHeight().background(Brush.horizontalGradient(listOf(Gold,Red))))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(if(hud.lead<2.8f)"IL EST TOUT PRÈS !" else "Ne te retourne pas.",fontSize=10.sp,color=if(hud.lead<2.8f)Red else Mist)
                        }
                    }
                    if(hud.warning.isNotEmpty())Surface(color=Ink.copy(alpha=.9f),shape=RoundedCornerShape(9.dp)){Text(hud.warning,Modifier.padding(9.dp),color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp)}
                    if(hud.powers.isNotEmpty())FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp)){hud.powers.forEach{(p,t)->Surface(color=Pine,shape=RoundedCornerShape(8.dp)){Text("${p.label} ${t}s",Modifier.padding(7.dp),color=Gold,fontSize=11.sp)}}}
                    Text("DIAMANTS  ${hud.gems}",fontSize=10.sp,color=Gold,modifier=Modifier.padding(top=5.dp))
                    if(hud.demo)Text("DÉMONSTRATION • ${hud.seconds}s",color=Gold,fontSize=10.sp,modifier=Modifier.padding(top=8.dp))
                }
                Spacer(Modifier.weight(1f))
                if(hud.state==RunState.RUNNING){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){SmallButton("←"){game.move(Move.LEFT)};SmallButton("→"){game.move(Move.RIGHT)}}
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){SmallButton("↑"){game.move(Move.JUMP)};SmallButton("↓"){game.move(Move.SLIDE)}}
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text("${hud.meters} M",fontSize=12.sp,color=Mist,fontWeight=FontWeight.Bold)
                        Text("${hud.speed} M/S",fontSize=12.sp,color=Mist,fontWeight=FontWeight.Bold)
                    }
                }
            }
            if(hud.state==RunState.RUNNING){
                if(game.invulnerable>.8f)Box(Modifier.fillMaxSize().border(5.dp,Red.copy(alpha=.5f)))
                if(hud.powers.containsKey(Power.TURBO))Box(Modifier.fillMaxSize().border(3.dp,Gold.copy(alpha=.6f)))
                if(hud.powers.containsKey(Power.MAGNET))GameArt("vfx/spark_01",Modifier.align(Alignment.Center).size(90.dp))
                if(game.jumpTime<=0f&&game.slideTime>0f)GameArt("vfx/smoke_01",Modifier.align(Alignment.BottomCenter).offset(y=(-95).dp).size(60.dp))
            }
            if (onHome) {
                MainMenu(hero, wallet, gems, wide, panelWidth, stageHeight, viewportState, ::showPage, ::start)
            } else if (selection != null) {
                CharacterMenu(selection, wide, panelWidth, stageHeight, ::select, { showPage("home") }) {
                    confirm(selection)
                }
            } else if(hud.state!=RunState.RUNNING){
                Box(Modifier.fillMaxSize().background(Ink.copy(alpha=.82f)).safeDrawingPadding(),contentAlignment=Alignment.Center){
                    Surface(modifier=Modifier.padding(20.dp).widthIn(max=440.dp).fillMaxWidth(),color=Pine,shape=RoundedCornerShape(26.dp),border=androidx.compose.foundation.BorderStroke(1.dp,Mist.copy(alpha=.20f))){
                        Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            AdventureBanner("SHADOW RUN", Modifier.align(Alignment.CenterHorizontally))
                            when(hud.state){
                                RunState.MENU->{
                                    val title = when (page) {
                                        "shop" -> "Boutique"
                                        "missions" -> "Missions"
                                        "settings" -> "Paramètres"
                                        "records" -> "Records"
                                        "tutorial" -> "Tutoriel"
                                        else -> "Menu"
                                    }
                                    Text(title, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Black, color = Gold)
                                    Text("PORTEFEUILLE  $wallet pièces   •   $gems diamants",fontSize=12.sp,color=Mist)
                                    AdventureButton("← Accueil", onClick = { showPage("home") })
                                    when(page){
                                      "shop" -> {
                                          Text("Améliorations permanentes", color = Gold, fontWeight = FontWeight.Bold)
                                          Text("Aimant : niveau $magnet/3 • +3 s / niveau")
                                          AdventureButton(
                                              if (magnet >= 3) "Maximum" else "${100 * (magnet + 1)} pièces",
                                              enabled = magnet < 3 && wallet >= 100 * (magnet + 1),
                                              onClick = { buy(Power.MAGNET) },
                                          )
                                          Text("Bouclier : niveau $shield/3 • +4 s / niveau")
                                          AdventureButton(
                                              if (shield >= 3) "Maximum" else "${100 * (shield + 1)} pièces",
                                              enabled = shield < 3 && wallet >= 100 * (shield + 1),
                                              onClick = { buy(Power.SHIELD) },
                                          )
                                      }
                                      "missions" -> {
                                          Text("Défis de progression", color = Gold)
                                          val target = (missionClaimed + 1) * 100
                                          Text("Collecter $target pièces au total • $total / $target")
                                          LinearProgressIndicator(
                                              progress = { (total.toFloat() / target).coerceIn(0f, 1f) },
                                              modifier = Modifier.fillMaxWidth(),
                                          )
                                          AdventureButton("Réclamer 50 pièces", enabled = total >= target, onClick = {
                                              wallet += 50
                                              missionClaimed++
                                              persist()
                                          })
                                          Text("Courses terminées : $runs", color = Mist)
                                      }
                                      "settings" -> {
                                          Text("Son et graphismes", color = Gold)
                                          val options = remember(settingsRevision) {
                                              listOf(
                                                  Triple("Musique", game.musicEnabled, { enabled: Boolean -> game.musicEnabled = enabled }),
                                                  Triple("Effets sonores", game.soundEnabled, { enabled: Boolean -> game.soundEnabled = enabled }),
                                                  Triple("Vibrations", game.vibrationEnabled, { enabled: Boolean -> game.vibrationEnabled = enabled }),
                                                  Triple("Graphismes détaillés", game.highQuality, { enabled: Boolean -> game.highQuality = enabled }),
                                                  Triple("Animations alternatives", game.ualAnimations, { enabled: Boolean -> game.ualAnimations = enabled }),
                                              )
                                          }
                                          options.forEach { (label, enabled, update) ->
                                              Row(verticalAlignment = Alignment.CenterVertically) {
                                                  Text(label, Modifier.weight(1f))
                                                  Switch(checked = enabled, onCheckedChange = { checked ->
                                                      update(checked)
                                                      settings()
                                                  })
                                              }
                                          }
                                      }
                                      "records"->{Stat("RECORD",saved.toString(),Gold);Stat("DERNIER SCORE",progress.get("lastScore").toString());Stat("DISTANCE","${progress.get("lastDistance")} m");Text("$runs courses • $total pièces collectées")}
                                      "tutorial" -> {
                                          Text("COMMENT JOUER", color = Gold)
                                          listOf(
                                              "arrowLeft" to "Gauche : changer de voie",
                                              "arrowRight" to "Droite : changer de voie",
                                              "arrowUp" to "Haut : sauter",
                                              "arrowDown" to "Bas : glisser",
                                          ).forEach { (icon, label) ->
                                              Row(verticalAlignment = Alignment.CenterVertically) {
                                                  GameArt("ui/$icon", Modifier.size(28.dp))
                                                  Text(label, Modifier.padding(8.dp))
                                              }
                                          }
                                          Text("Les panneaux avertissent des obstacles. L’aimant attire les pièces, le bouclier absorbe un choc et le turbo accélère. Les trous exigent un saut.")
                                          AdventureButton(
                                              "Essayer en démonstration", primary = true,
                                              enabled = viewportState == ViewportState.READY,
                                              onClick = { start(true) },
                                          )
                                      }
                                    }
                                }
                                RunState.PAUSED->{
                                    Text("Pause",fontSize=40.sp,fontWeight=FontWeight.Black)
                                    AdventureButton("Reprendre", { game.resume(); refresh() }, Modifier.fillMaxWidth(), primary = true)
                                    AdventureButton("Menu principal", { game.menu(); refresh() }, Modifier.fillMaxWidth())
                                }
                                RunState.OVER->{
                                    Text("Course terminée",fontSize=36.sp,fontWeight=FontWeight.Black)
                                    Text(hud.reason,color=Mist)
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Stat("SCORE",hud.score.toString(),Gold);Stat("PIÈCES",hud.coins.toString());Stat("DISTANCE","${hud.meters} m")}
                                    Text("RECORD  ${saved}",color=Gold,fontWeight=FontWeight.Bold)
                                    Text("Diamants : ${hud.gems} • Coffres : ${hud.reward} pièces bonus")
                                    Text(if(hud.demo)"Démonstration : gains non crédités" else "Portefeuille : $wallet pièces")
                                    AdventureButton("Rejouer", { start(hud.demo) }, Modifier.fillMaxWidth(), primary = true)
                                    AdventureButton("Menu principal", { game.menu(); refresh() }, Modifier.fillMaxWidth())
                                }
                                else->Unit
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun Stat(label:String,value:String,color:Color=Ivory){
    Column{Text(label,fontSize=9.sp,color=Mist,letterSpacing=1.sp,fontWeight=FontWeight.Bold);Text(value,fontSize=19.sp,color=color,fontWeight=FontWeight.Black)}
}
@Composable private fun SmallButton(text:String,click:()->Unit){
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(Ink.copy(alpha=.80f)).border(1.dp,Mist.copy(alpha=.35f),RoundedCornerShape(13.dp)).clickable(onClick=click),contentAlignment=Alignment.Center){val icon=when(text){"←"->"arrowLeft";"→"->"arrowRight";"↑"->"arrowUp";"↓"->"arrowDown";"Ⅱ"->"pause";else->null};Text(text,fontSize=22.sp,fontWeight=FontWeight.Bold,color=Ivory);if(icon!=null)GameArt("ui/$icon",Modifier.size(24.dp).background(Ink))}
}
