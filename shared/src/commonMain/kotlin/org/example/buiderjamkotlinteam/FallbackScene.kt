package org.example.buiderjamkotlinteam
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import builderjamkotlinteam.shared.generated.resources.Res
import builderjamkotlinteam.shared.generated.resources.allDrawableResources
import builderjamkotlinteam.shared.generated.resources.menu_forest
import org.example.buiderjamkotlinteam.game.*
import org.jetbrains.compose.resources.painterResource
@Composable
internal fun FallbackScene(game:RunnerGame,modifier:Modifier,menuArtwork: String?){
    if (menuArtwork != null) {
        val preview = Res.allDrawableResources[menuArtwork]
        BoxWithConstraints(modifier) {
            val wide = maxWidth > maxHeight * 1.4f
            if (preview == null) {
                Image(painterResource(Res.drawable.menu_forest), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            } else {
                val painter = painterResource(preview)
                if (wide) {
                    Image(painter, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .35f)
                }
                Image(
                    painter, null, Modifier.matchParentSize(),
                    contentScale = if (wide) ContentScale.Fit else ContentScale.Crop,
                )
            }
        }
        return
    }
    var frame by remember{mutableIntStateOf(0)}
    LaunchedEffect(game){while(true){withFrameNanos{frame++}}}
    Canvas(modifier){
        @Suppress("UNUSED_VARIABLE") val invalidate=frame
        val w=size.width;val h=size.height
        drawRect(Color(0xFF729A91));drawRect(Color(0xFF285A44),Offset(0f,h*.32f),Size(w,h*.68f))
        fun project(x:Float,z:Float,y:Float=0f):Offset {val f=1f/(1f+z.coerceAtLeast(-5f)*.045f);return Offset(w*.5f+x*w*.125f*f,h*.29f+h*.55f*f-y*h*.08f*f)}
        fun quad(a:Offset,b:Offset,c:Offset,d:Offset,color:Color){drawPath(Path().apply{moveTo(a.x,a.y);lineTo(b.x,b.y);lineTo(c.x,c.y);lineTo(d.x,d.y);close()},color)}
        for(s in game.segments.asReversed()){
            val z=s.index*10-game.distance
            if(z+10< -5||z>85)continue
            val a=z.coerceAtLeast(-5f);val b=z+10
            val color=if(s.track==Track.BRIDGE)Color(0xFF8F7049) else Color(0xFF53656A)
            quad(project(-3f,a),project(3f,a),project(3f,b),project(-3f,b),color)
            if(s.track==Track.GAP)quad(project(-3f,z+3.65f),project(3f,z+3.65f),project(3f,z+6.35f),project(-3f,z+6.35f),Color(0xFF184D65))
            for(i in listOf(-1f,1f))drawLine(Color(0xFFC7D8D4),project(i,a),project(i,b),strokeWidth=2f)
            for(o in s.obstacles){val q=project(o.lane*2f,o.at-game.distance);if(o.at-game.distance> -5)drawRect(Color(0xFFDD9941),Offset(q.x-12,q.y-28),Size(24f,28f))}
            for(c in s.coins)if(!c.collected&&c.at-game.distance> -5)drawCircle(Color(0xFFFFCA63),5f,project(c.lane*2f,c.at-game.distance,.65f))
        }
        val m=game.monsterPose;val p=game.playerPose
        drawCircle(Color(0xFF7858A6),w*.07f,project(m.x,-m.z,1.15f+m.jump))
        drawCircle(Color(0xFFFFA66B),w*.045f,project(p.x,0f,.6f+p.jump))
    }
}
