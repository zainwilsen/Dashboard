package com.system.dashboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Yellow = Color(0xFFFFDB58)
private val Ink = Color(0xFF181818)
private val Cream = Color(0xFFF5F4EE)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { DashboardOpening(savedInstanceState == null) } }
    }
}

@Composable
private fun DashboardOpening(play: Boolean) {
    var opening by remember { mutableStateOf(play) }
    val needle = remember { Animatable(-125f) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (opening) {
            needle.animateTo(0f, tween(1100, easing = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)))
            delay(300)
            opacity.animateTo(0f, tween(300))
            opening = false
        }
    }
    Box(Modifier.fillMaxSize().background(Cream), contentAlignment = Alignment.Center) {
        // Foundation only. The hardware and usage screens will replace this placeholder.
        Text("Hello World", color = Ink)
        if (opening) {
            Column(
                Modifier.fillMaxSize().graphicsLayer { alpha = opacity.value }.background(Yellow),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Canvas(Modifier.size(120.dp)) {
                    val s = size.width / 108f
                    val pivot = Offset(54f * s, 60f * s)
                    drawArc(Ink, 150f, 240f, false,
                        topLeft = Offset(20f * s, 21.25f * s),
                        size = Size(68f * s, 68f * s),
                        style = Stroke(10f * s, cap = StrokeCap.Round))
                    rotate(needle.value, pivot) {
                        drawLine(Ink, pivot, Offset(72f * s, 39f * s), 8f * s, StrokeCap.Round)
                    }
                    drawCircle(Ink, 6f * s, pivot)
                }
                Text("Dashboard.", color = Ink, fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.4).sp)
            }
        }
    }
}
