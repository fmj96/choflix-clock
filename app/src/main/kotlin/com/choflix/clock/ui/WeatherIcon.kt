package com.choflix.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Dehaze
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.choflix.clock.data.Weather

private enum class Sky { Clear, Partly, Cloudy, Fog, Rain, Snow, Thunder }

/**
 * 테두리 구름 + 해/달. 큰 그림 하나에 작은 덧그림 하나. 모두 설정한 한 가지 색으로 그린다.
 *
 * 날씨 코드만 믿지 않는다: open-meteo 의 current 는 모델 예보를 보간한 값이라 갑자기 오는 비를
 * 놓칠 때가 있다. 같이 오는 강수량·구름양으로 앞뒤를 맞춘다.
 */
@Composable
fun WeatherIcon(w: Weather, modifier: Modifier, line: Color) {
    val sky = when {
        w.precipitation > 0.05 && w.code in 0..3 -> if (w.currentC <= 0.5) Sky.Snow else Sky.Rain
        w.code in 0..2 && w.cloudPercent >= 80 -> Sky.Cloudy
        w.code == 0 -> Sky.Clear
        w.code in 1..2 -> Sky.Partly
        w.code == 3 -> Sky.Cloudy
        w.code in 45..48 -> Sky.Fog
        w.code in 51..67 || w.code in 80..82 -> Sky.Rain
        w.code in 71..77 || w.code in 85..86 -> Sky.Snow
        w.code in 95..99 -> Sky.Thunder
        else -> Sky.Cloudy
    }
    // NightsStay 는 달에 작은 구름이 붙어 있어 맑은 밤도 구름 낀 밤처럼 보였다 — 구름 없는 초승달.
    val sunMoon: Pair<ImageVector, Color> = (if (w.isDay) Icons.Filled.WbSunny else Icons.Filled.Bedtime) to line
    val drop = line

    Box(modifier) {
        when (sky) {
            Sky.Clear -> Icon(sunMoon.first, null, tint = sunMoon.second, modifier = Modifier.fillMaxSize())
            Sky.Thunder -> Icon(Icons.Filled.Thunderstorm, null, tint = line, modifier = Modifier.fillMaxSize())
            Sky.Fog -> Icon(Icons.Outlined.Dehaze, null, tint = line, modifier = Modifier.fillMaxSize())
            Sky.Rain -> RainIcon(sunMoon.first, line, Modifier.fillMaxSize())
            else -> {
                // 구름은 왼쪽 아래, 덧그림은 오른쪽 위(해·달) 또는 아래(비·눈).
                if (sky == Sky.Partly) {
                    Icon(
                        sunMoon.first, null, tint = sunMoon.second,
                        modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.5f).fillMaxHeight(0.5f),
                    )
                }
                Icon(
                    Icons.Outlined.Cloud, null, tint = line,
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.9f).fillMaxHeight(0.9f),
                )
                if (sky == Sky.Snow) {
                    Icon(
                        Icons.Filled.AcUnit, null, tint = drop,
                        modifier = Modifier.align(Alignment.BottomEnd).fillMaxWidth(0.35f).fillMaxHeight(0.35f),
                    )
                }
            }
        }
    }
}

/**
 * 비: 꽉 찬 구름 뒤로 해·달이 오른쪽 위에 걸치고, 아래로 비스듬한 빗줄기 다섯 개.
 * 한 가지 색이라 구름과 달이 붙어 보이지 않게, 구름보다 조금 큰 테두리만큼 달을 지워 틈을 낸다.
 */
@Composable
private fun RainIcon(sunMoon: ImageVector, line: Color, modifier: Modifier) {
    val cloud = rememberVectorPainter(Icons.Filled.Cloud)
    val orb = rememberVectorPainter(sunMoon)
    val tint = ColorFilter.tint(line)
    Canvas(modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2
        val oy = (size.height - s) / 2
        translate(ox, oy) {
            // Filled.Cloud 는 24 칸 중 세로 4~20 을 쓴다 — 구름 몸통이 그림 위쪽 0.1~0.6 에 오게.
            val c = s * 0.78f
            val cx = s * 0.02f
            val cy = s * -0.02f
            val gap = s * 0.06f
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, s, s), Paint())
                drawPainterAt(orb, s * 0.50f, s * -0.03f, s * 0.52f, tint)
                canvas.saveLayer(Rect(0f, 0f, s, s), Paint().apply { blendMode = BlendMode.DstOut })
                drawPainterAt(cloud, cx - gap, cy - gap, c + gap * 2, tint)
                canvas.restore()
                canvas.restore()
            }
            drawPainterAt(cloud, cx, cy, c, tint)

            val w = s * 0.065f
            val len = s * 0.11f
            val dx = -len * 0.45f
            fun streak(x: Float, y: Float) = drawLine(
                line, Offset(x * s, y * s), Offset(x * s + dx, y * s + len), w, StrokeCap.Round,
            )
            streak(0.26f, 0.68f); streak(0.46f, 0.68f); streak(0.66f, 0.68f)
            streak(0.36f, 0.85f); streak(0.56f, 0.85f)
        }
    }
}

private fun DrawScope.drawPainterAt(p: Painter, x: Float, y: Float, side: Float, tint: ColorFilter) {
    translate(x, y) { with(p) { draw(Size(side, side), colorFilter = tint) } }
}
