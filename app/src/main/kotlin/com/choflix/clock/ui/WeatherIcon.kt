package com.choflix.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.choflix.clock.data.Weather
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class Sky { Clear, Partly, Cloudy, Fog, Drizzle, Rain, Snow, Thunder }

/**
 * 날씨 그림 한 벌. 모두 한 가지 색, 속이 꽉 찬 같은 구름 하나를 바탕으로 그린다.
 *  - 맑음: 해(낮) / 초승달(밤)
 *  - 구름 조금: 구름 뒤 오른쪽 위에 해·달이 걸침 (구름 둘레에 틈을 내 겹쳐도 갈라 보이게)
 *  - 흐림: 구름만
 *  - 비·이슬비·눈·뇌우·안개: 구름 아래에 빗줄기·짧은 빗방울·눈송이·번개·안개 줄.
 *    해·달은 넣지 않는다 — 비 오는 날 해가 같이 있으면 맑은 줄 안다.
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
        w.code in 51..57 -> Sky.Drizzle
        w.code in 61..67 || w.code in 80..82 -> Sky.Rain
        w.code in 71..77 || w.code in 85..86 -> Sky.Snow
        w.code in 95..99 -> Sky.Thunder
        else -> Sky.Cloudy
    }
    val cloud = rememberVectorPainter(Icons.Filled.Cloud)
    // NightsStay 는 달에 작은 구름이 붙어 있어 맑은 밤도 구름 낀 밤처럼 보였다 — 구름 없는 초승달.
    val moon = rememberVectorPainter(Icons.Filled.Bedtime)
    val tint = ColorFilter.tint(line)

    Canvas(modifier) {
        val s = size.minDimension
        translate((size.width - s) / 2, (size.height - s) / 2) {
            val icon = IconScope(this, s, line, tint, cloud, moon, w.isDay)
            when (sky) {
                Sky.Clear -> icon.orb(0.06f, 0.06f, 0.88f)
                // Filled.Cloud 는 24 칸 중 세로 4~20 만 쓴다 — 칸 위치를 그만큼 끌어올려 몸통을 맞춘다.
                Sky.Cloudy -> icon.cloud(0.04f, 0.04f, 0.92f)
                Sky.Partly -> icon.orbBehindCloud(0.40f, -0.02f, 0.62f, 0.0f, 0.14f, 0.84f)
                else -> {
                    // 구름은 위쪽(몸통 세로 0.07~0.65), 아래 3분의 1 에 비·눈 따위.
                    icon.cloud(0.07f, -0.07f, 0.86f)
                    when (sky) {
                        Sky.Rain -> icon.rain()
                        Sky.Drizzle -> icon.drizzle()
                        Sky.Snow -> icon.snow()
                        Sky.Thunder -> icon.bolt()
                        else -> icon.fog()
                    }
                }
            }
        }
    }
}

private class IconScope(
    val d: DrawScope,
    val s: Float,
    val line: Color,
    val tint: ColorFilter,
    val cloudPainter: Painter,
    val moonPainter: Painter,
    val isDay: Boolean,
) {
    fun cloud(x: Float, y: Float, side: Float) = d.drawPainterAt(cloudPainter, x * s, y * s, side * s, tint)

    /** 해는 직접 그린다 — WbSunny 는 작게 그리면 살이 점처럼 뭉개진다. */
    fun orb(x: Float, y: Float, side: Float) {
        if (!isDay) {
            d.drawPainterAt(moonPainter, x * s, y * s, side * s, tint)
            return
        }
        val r = side * s / 2
        val c = Offset(x * s + r, y * s + r)
        d.drawCircle(line, r * 0.44f, c)
        for (i in 0 until 8) {
            val a = (i * PI / 4).toFloat()
            val dir = Offset(cos(a), sin(a))
            d.drawLine(line, c + dir * (r * 0.66f), c + dir * (r * 0.92f), r * 0.15f, StrokeCap.Round)
        }
    }

    /** 해·달을 그리고, 구름보다 조금 큰 자리만큼 지운 뒤 구름을 얹는다. */
    fun orbBehindCloud(ox: Float, oy: Float, oSide: Float, cx: Float, cy: Float, cSide: Float) {
        val gap = 0.05f
        d.drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(0f, 0f, s, s), Paint())
            orb(ox, oy, oSide)
            canvas.saveLayer(Rect(0f, 0f, s, s), Paint().apply { blendMode = BlendMode.DstOut })
            cloud(cx - gap, cy - gap, cSide + gap * 2)
            canvas.restore()
            canvas.restore()
        }
        cloud(cx, cy, cSide)
    }

    private fun streak(x: Float, y: Float, len: Float, w: Float) = d.drawLine(
        line, Offset(x * s, y * s), Offset((x - len * 0.45f) * s, (y + len) * s), w * s, StrokeCap.Round,
    )

    fun rain() {
        for (x in listOf(0.32f, 0.52f, 0.72f)) streak(x, 0.70f, 0.11f, 0.065f)
        for (x in listOf(0.42f, 0.62f)) streak(x, 0.86f, 0.11f, 0.065f)
    }

    /** 이슬비: 짧은 빗방울. */
    fun drizzle() {
        for (x in listOf(0.32f, 0.52f, 0.72f)) streak(x, 0.72f, 0.05f, 0.065f)
        for (x in listOf(0.42f, 0.62f)) streak(x, 0.88f, 0.05f, 0.065f)
    }

    fun snow() {
        val r = 0.05f * s
        fun flake(x: Float, y: Float) {
            val c = Offset(x * s, y * s)
            for (i in 0 until 3) {
                val a = (PI / 2 + i * PI / 3).toFloat()
                val dir = Offset(cos(a), sin(a)) * r
                d.drawLine(line, c - dir, c + dir, 0.035f * s, StrokeCap.Round)
            }
        }
        for (x in listOf(0.30f, 0.50f, 0.70f)) flake(x, 0.76f)
        for (x in listOf(0.40f, 0.60f)) flake(x, 0.91f)
    }

    fun bolt() {
        val p = Path().apply {
            moveTo(0.58f * s, 0.62f * s)
            lineTo(0.38f * s, 0.84f * s)
            lineTo(0.51f * s, 0.84f * s)
            lineTo(0.43f * s, 1.00f * s)
            lineTo(0.68f * s, 0.76f * s)
            lineTo(0.55f * s, 0.76f * s)
            lineTo(0.64f * s, 0.62f * s)
            close()
        }
        d.drawPath(p, line)
    }

    fun fog() {
        val w = 0.07f * s
        d.drawLine(line, Offset(0.18f * s, 0.77f * s), Offset(0.72f * s, 0.77f * s), w, StrokeCap.Round)
        d.drawLine(line, Offset(0.30f * s, 0.91f * s), Offset(0.84f * s, 0.91f * s), w, StrokeCap.Round)
    }
}

private fun DrawScope.drawPainterAt(p: Painter, x: Float, y: Float, side: Float, tint: ColorFilter) {
    translate(x, y) { with(p) { draw(Size(side, side), colorFilter = tint) } }
}
