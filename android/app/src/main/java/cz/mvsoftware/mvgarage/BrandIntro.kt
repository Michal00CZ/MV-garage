package cz.mvsoftware.mvgarage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val background = Color(0xFF080808)
private val red = Color(0xFFE83A32)
private val muted = Color(0xFFA4A4A4)

/**
 * Faithful Compose port of MV Fitness's MVSoftwareIntro.
 * Source: Michal00CZ/mv_fitness_app/lib/core/presentation/mvsoftware_intro.dart.
 * Uses the original identical MV Software PNG from that repository.
 */
@Composable
fun BrandIntro(onDone: () -> Unit) {
    val logoOpacity = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.88f) }
    val glow = remember { Animatable(0f) }
    val line = remember { Animatable(0f) }
    val labelOpacity = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        launch {
            delay(160) // interval 0.05
            logoOpacity.animateTo(1f, tween(896, easing = EaseOut)) // 0.33
        }
        launch {
            delay(160)
            logoScale.animateTo(1f, tween(1184, easing = EaseOutCubic)) // 0.42
        }
        launch {
            glow.animateTo(1f, tween(1443))
            glow.animateTo(0.4f, tween(1181))
        }
        launch {
            delay(960) // interval 0.30
            line.animateTo(1f, tween(1024, easing = EaseInOutCubic)) // 0.62
        }
        launch {
            delay(1376) // interval 0.43
            labelOpacity.animateTo(1f, tween(768, easing = EaseOut)) // 0.67
        }
        launch {
            delay(2624) // interval 0.82
            exit.animateTo(0f, tween(576, easing = EaseInOutCubic))
        }
        delay(3200)
        onDone()
    }

    Box(
        modifier = Modifier.fillMaxSize().background(background).alpha(exit.value),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(250.dp)
                .alpha(glow.value * 0.30f)
                .blur(80.dp)
                .background(red, CircleShape)
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.mvsoftware_logo),
                contentDescription = "MV Software",
                contentScale = ContentScale.Fit,
                modifier = Modifier.width(260.dp).alpha(logoOpacity.value).scale(logoScale.value)
            )
            Spacer(modifier = Modifier.height(30.dp))
            Box(
                modifier = Modifier.width(190.dp).height(2.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(line.value).fillMaxHeight()
                        .background(red, RoundedCornerShape(10.dp))
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "SOFTWARE  •  WEB  •  MOBILE",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 3.sp,
                color = muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(labelOpacity.value)
            )
        }
    }
}
