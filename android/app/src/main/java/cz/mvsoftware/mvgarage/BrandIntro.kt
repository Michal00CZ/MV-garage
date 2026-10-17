package cz.mvsoftware.mvgarage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** MV Fitness-style brand intro: 3.2 s, dark base, red sweep, fade/scale. */
@Composable
fun BrandIntro(onDone: () -> Unit) {
    val opacity = remember { Animatable(0f) }
    val scale = remember { Animatable(.88f) }
    val progress = remember { Animatable(0f) }
    val leaving = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { opacity.animateTo(1f, tween(650)) }
        launch { scale.animateTo(1f, tween(900)) }
        delay(1100)
        progress.animateTo(1f, tween(900))
        delay(600)
        leaving.animateTo(0f, tween(600))
        onDone()
    }
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xFF080808)).alpha(leaving.value),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Temporary textual rendering until original MV Software logo asset is available.
            Text("MV", modifier = Modifier.alpha(opacity.value).scale(scale.value),
                color = Color.White, fontSize = 88.sp, fontWeight = FontWeight.Black)
            Text("SOFTWARE", modifier = Modifier.alpha(opacity.value),
                color = Color(0xFFE83A32), fontSize = 22.sp, letterSpacing = 5.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.width(220.dp).height(2.dp).background(Color(0xFF171717))) {
                Box(Modifier.fillMaxWidth(progress.value).height(2.dp)
                    .background(Color(0xFFE83A32)))
            }
            Spacer(Modifier.height(16.dp))
            Text("SOFTWARE  •  WEB  •  MOBILE",
                color = Color(0xFFA4A4A4), fontSize = 10.sp, letterSpacing = 2.sp)
        }
    }
}
