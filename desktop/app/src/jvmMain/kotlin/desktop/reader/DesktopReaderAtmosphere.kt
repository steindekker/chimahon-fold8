package desktop.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Live GPU-rendered atmospheric 3D backgrounds for the desktop manga reader.
 * Strictly zero glow/bloom around the pages; manga remains at 100% viewport height
 * while the scene fills the side margins and shows cleanly through the center page gap.
 */
enum class DesktopAtmosphereMode(val key: String, val label: String) {
    STARRY_SPHERE("starry_sphere", "Starry 3D Sphere"),
    ANCIENT_CHINA("ancient_china", "Ancient China"),
    TOKYO_RAIN("tokyo_rain", "Tokyo Rain"),
    SUMIE_MIST("sumie_mist", "Sumi-e Mountains"),
    MOE_MOE("moe_moe", "Moe Moe"),
    OFF("off", "Off (Black)"),
    ;

    fun next(): DesktopAtmosphereMode = entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromKey(key: String?): DesktopAtmosphereMode =
            entries.firstOrNull { it.key == key } ?: STARRY_SPHERE
    }
}

@Composable
fun DesktopReaderAtmosphere(
    mode: DesktopAtmosphereMode,
    parallaxX: Float,
    parallaxY: Float,
    modifier: Modifier = Modifier,
) {
    if (mode == DesktopAtmosphereMode.OFF) {
        Canvas(modifier.fillMaxSize()) {
            drawRect(Color.Black)
        }
        return
    }

    val state = remember { AtmosphereSceneData() }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var smoothPx by remember { mutableFloatStateOf(0f) }
    var smoothPy by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(mode) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSec += dt
                    val lerp = (1f - kotlin.math.exp(-6.5f * dt)).coerceIn(0f, 1f)
                    smoothPx += (parallaxX - smoothPx) * lerp
                    smoothPy += (parallaxY - smoothPy) * lerp
                }
                lastNs = now
            }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val t = elapsedSec
        val px = smoothPx
        val py = smoothPy
        when (mode) {
            DesktopAtmosphereMode.STARRY_SPHERE -> drawStarrySphere(state, t, px, py)
            DesktopAtmosphereMode.ANCIENT_CHINA -> drawAncientChina(state, t, px, py)
            DesktopAtmosphereMode.TOKYO_RAIN -> drawTokyoRain(state, t, px, py)
            DesktopAtmosphereMode.SUMIE_MIST -> drawSumieMist(state, t, px, py)
            DesktopAtmosphereMode.MOE_MOE -> drawMoeMoe(state, t, px, py)
            DesktopAtmosphereMode.OFF -> drawRect(Color.Black)
        }
    }
}

// =============================================================================
// Precomputed deterministic scene geometry (zero per-frame allocations)
// =============================================================================

private class Star3D(
    val x: Float,
    val y: Float,
    val z: Float,
    val size: Float,
    val color: Color,
    val phase: Float,
    val speed: Float,
    val bright: Boolean,
)

private class ShootingStar(
    val period: Float,
    val offset: Float,
    val startX: Float,
    val startY: Float,
    val dirX: Float,
    val dirY: Float,
    val length: Float,
)

private class RainDrop(
    val x: Float,
    val y: Float,
    val speed: Float,
    val len: Float,
    val depth: Float,
)

private class Building(
    val x: Float,
    val w: Float,
    val h: Float,
    val depth: Float,
    val seed: Int,
)

private class LeafParticle(
    val x: Float,
    val y: Float,
    val speedY: Float,
    val swayAmp: Float,
    val swayFreq: Float,
    val phase: Float,
    val size: Float,
    val depth: Float,
    val color: Color,
)

private class AtmosphereSceneData {
    val stars: List<Star3D>
    val meteors: List<ShootingStar>
    val rainDrops: List<RainDrop>
    val buildings: List<Building>
    val autumnLeaves: List<LeafParticle>
    val sakuraPetals: List<LeafParticle>

    init {
        val rng = Random(20261223)
        val spectralColors = arrayOf(
            Color(0xFFD6E6FF), // O/B crisp blue-white
            Color(0xFFF6F9FF), // A pure white
            Color(0xFFFFFFFF), // F crisp white
            Color(0xFFFFF2D6), // G warm white
            Color(0xFFFFDBA8), // K soft gold
            Color(0xFFC4DCFF), // crisp icy blue
        )

        // 1,600 stars on a true 3D unit celestial sphere (uniform + tilted Milky Way band)
        val starList = ArrayList<Star3D>(1600)
        for (i in 0 until 1600) {
            val inMilkyWay = i >= 1050
            val u: Float
            val v: Float
            if (inMilkyWay) {
                // Concentrated galactic plane tilted 38 deg
                val lon = rng.nextFloat() * (2f * PI.toFloat())
                val lat = ((rng.nextFloat() + rng.nextFloat() + rng.nextFloat()) / 3f - 0.5f) * 0.42f
                val gx = cos(lat) * cos(lon)
                val gy = sin(lat)
                val gz = cos(lat) * sin(lon)
                val tilt = 0.66f
                val ct = cos(tilt)
                val st = sin(tilt)
                val rx = gx
                val ry = gy * ct - gz * st
                val rz = gy * st + gz * ct
                val sz = 0.7f + rng.nextFloat() * 1.15f
                starList.add(
                    Star3D(
                        x = rx,
                        y = ry,
                        z = rz,
                        size = sz,
                        color = spectralColors[rng.nextInt(spectralColors.size)].copy(
                            alpha = 0.42f + rng.nextFloat() * 0.52f,
                        ),
                        phase = rng.nextFloat() * 6.283f,
                        speed = 0.6f + rng.nextFloat() * 1.6f,
                        bright = false,
                    ),
                )
            } else {
                u = rng.nextFloat() * 2f - 1f
                v = rng.nextFloat() * (2f * PI.toFloat())
                val r = sqrt((1f - u * u).coerceAtLeast(0f))
                val x = r * cos(v)
                val y = u
                val z = r * sin(v)
                val isBright = i < 28
                val sz = if (isBright) 2.2f + rng.nextFloat() * 1.3f else 0.75f + rng.nextFloat() * 1.6f
                starList.add(
                    Star3D(
                        x = x,
                        y = y,
                        z = z,
                        size = sz,
                        color = spectralColors[rng.nextInt(spectralColors.size)].copy(
                            alpha = if (isBright) 0.96f else 0.50f + rng.nextFloat() * 0.50f,
                        ),
                        phase = rng.nextFloat() * 6.283f,
                        speed = 0.5f + rng.nextFloat() * 2.1f,
                        bright = isBright,
                    ),
                )
            }
        }
        stars = starList

        meteors = listOf(
            ShootingStar(9.5f, 1.2f, 0.08f, 0.14f, 0.22f, 0.14f, 0.09f),
            ShootingStar(13.0f, 5.8f, 0.92f, 0.10f, -0.24f, 0.15f, 0.10f),
            ShootingStar(16.5f, 10.4f, 0.18f, 0.08f, 0.26f, 0.18f, 0.08f),
        )

        rainDrops = List(170) {
            val depth = 0.35f + rng.nextFloat() * 0.65f
            RainDrop(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                speed = 0.45f + depth * 0.95f,
                len = 0.022f + depth * 0.048f,
                depth = depth,
            )
        }

        // Crisp Tokyo skyline buildings concentrated on left & right wings
        val bList = mutableListOf<Building>()
        for (layer in 0..1) {
            val depth = if (layer == 0) 0.45f else 0.85f
            var x = -0.04f
            while (x < 1.04f) {
                val bw = 0.026f + rng.nextFloat() * 0.045f
                val inWing = x < 0.22f || x > 0.74f
                val bh = if (inWing) {
                    (if (layer == 0) 0.28f else 0.20f) + rng.nextFloat() * (if (layer == 0) 0.36f else 0.28f)
                } else {
                    0.12f + rng.nextFloat() * 0.18f
                }
                bList.add(Building(x, bw, bh, depth, rng.nextInt()))
                x += bw * (0.82f + rng.nextFloat() * 0.28f)
            }
        }
        buildings = bList

        val leafColors = arrayOf(
            Color(0xFFD63B32), // crimson maple
            Color(0xFFB82628), // deep red maple
            Color(0xFFE5B332), // golden ginkgo
            Color(0xFFC98B20), // warm ochre
            Color(0xFF337C52), // deep jade leaf
            Color(0xFFE07A8F), // plum petal
        )
        autumnLeaves = List(65) {
            val depth = 0.35f + rng.nextFloat() * 0.65f
            // Bias slightly toward outer wings so leaves frame the spread richly
            val x = if (it < 48) {
                if (it % 2 == 0) rng.nextFloat() * 0.28f else 0.72f + rng.nextFloat() * 0.28f
            } else {
                rng.nextFloat()
            }
            LeafParticle(
                x = x,
                y = rng.nextFloat(),
                speedY = 0.032f + depth * 0.048f,
                swayAmp = 0.012f + rng.nextFloat() * 0.024f,
                swayFreq = 0.7f + rng.nextFloat() * 1.1f,
                phase = rng.nextFloat() * 6.283f,
                size = 3.5f + depth * 5.0f,
                depth = depth,
                color = leafColors[rng.nextInt(leafColors.size)],
            )
        }

        val sakuraColors = arrayOf(
            Color(0xFFFFB7C5),
            Color(0xFFFFD1DC),
            Color(0xFFFF9EB5),
            Color(0xFFFDE2E8),
        )
        sakuraPetals = List(70) {
            val depth = 0.35f + rng.nextFloat() * 0.65f
            val x = if (it < 52) {
                if (it % 2 == 0) rng.nextFloat() * 0.28f else 0.72f + rng.nextFloat() * 0.28f
            } else {
                rng.nextFloat()
            }
            LeafParticle(
                x = x,
                y = rng.nextFloat(),
                speedY = 0.028f + depth * 0.042f,
                swayAmp = 0.015f + rng.nextFloat() * 0.025f,
                swayFreq = 0.8f + rng.nextFloat() * 1.2f,
                phase = rng.nextFloat() * 6.283f,
                size = 3.2f + depth * 4.6f,
                depth = depth,
                color = sakuraColors[rng.nextInt(sakuraColors.size)],
            )
        }
    }
}

// =============================================================================
// 1. CRYSTAL-CLEAR ROTATING 3D STARRY NIGHT SPHERE (zero glow)
// =============================================================================

private fun DrawScope.drawStarrySphere(
    data: AtmosphereSceneData,
    t: Float,
    px: Float,
    py: Float,
) {
    val w = size.width
    val h = size.height
    // Pure crystal-clear pitch night sky (zero glow)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF020308), Color(0xFF040712), Color(0xFF020308)),
        ),
    )

    // Smooth continuous 3D celestial sphere rotation + responsive 3D look-around
    val yaw = t * 0.042f + px * 0.26f
    val pitch = sin(t * 0.018f) * 0.14f + py * 0.18f
    val roll = t * 0.008f
    val cy = cos(yaw); val sy = sin(yaw)
    val cp = cos(pitch); val sp = sin(pitch)
    val cr = cos(roll); val sr = sin(roll)

    val cx = w * 0.5f
    val cyScreen = h * 0.5f
    // Focal length for crisp ~74-degree FOV inside the celestial sphere
    val focal = maxOf(w, h) * 0.68f

    for (star in data.stars) {
        // Rotate around Y (yaw)
        val x1 = star.x * cy + star.z * sy
        val z1 = -star.x * sy + star.z * cy
        // Rotate around X (pitch)
        val y2 = star.y * cp - z1 * sp
        val z2 = star.y * sp + z1 * cp
        if (z2 <= 0.12f) continue
        // Rotate around Z (gentle roll)
        val x3 = x1 * cr - y2 * sr
        val y3 = x1 * sr + y2 * cr

        val invZ = focal / z2
        val sx = cx + x3 * invZ
        val syScreen = cyScreen + y3 * invZ
        if (sx < -6f || sx > w + 6f || syScreen < -6f || syScreen > h + 6f) continue

        // Sharp scintillation (brightness modulation only, zero halo)
        val twinkle = 0.72f + 0.28f * sin(t * star.speed + star.phase)
        val depthFade = ((z2 - 0.12f) / 0.35f).coerceIn(0f, 1f)
        val alpha = (star.color.alpha * twinkle * depthFade).coerceIn(0f, 1f)
        val col = star.color.copy(alpha = alpha)
        val radius = star.size * (0.65f + 0.35f * depthFade)

        drawCircle(color = col, radius = radius, center = Offset(sx, syScreen))

        // Crystal-clear 4-point diffraction needles on 1st-magnitude stars (zero blur/glow)
        if (star.bright && depthFade > 0.5f) {
            val spike = radius * 3.1f * twinkle
            val spikeCol = col.copy(alpha = alpha * 0.65f)
            drawLine(spikeCol, Offset(sx - spike, syScreen), Offset(sx + spike, syScreen), strokeWidth = 0.9f)
            drawLine(spikeCol, Offset(sx, syScreen - spike), Offset(sx, syScreen + spike), strokeWidth = 0.9f)
        }
    }

    // Occasional razor-sharp shooting stars
    for (m in data.meteors) {
        val cycle = (t + m.offset) % m.period
        if (cycle < 0.65f) {
            val p = cycle / 0.65f
            val headX = (m.startX + m.dirX * p) * w
            val headY = (m.startY + m.dirY * p) * h
            val tailX = headX - m.dirX * (m.length * w) * (1f - p * 0.4f)
            val tailY = headY - m.dirY * (m.length * h) * (1f - p * 0.4f)
            val fade = sin(p * PI.toFloat()).coerceIn(0f, 1f)
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0f), Color(0xFFEAF4FF).copy(alpha = 0.92f * fade)),
                    start = Offset(tailX, tailY),
                    end = Offset(headX, headY),
                ),
                start = Offset(tailX, tailY),
                end = Offset(headX, headY),
                strokeWidth = 1.6f,
                cap = StrokeCap.Round,
            )
        }
    }
}

// =============================================================================
// 2. ANCIENT CHINA (Karst Peaks, Colorful Maple/Ginkgo/Pine Trees, Drifting Leaves)
// =============================================================================

private fun DrawScope.drawAncientChina(
    data: AtmosphereSceneData,
    t: Float,
    px: Float,
    py: Float,
) {
    val w = size.width
    val h = size.height

    // Moody twilight jade-indigo sky (dark & calm, zero glow)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF0A1219),
                Color(0xFF13222C),
                Color(0xFF1A2D34),
                Color(0xFF0E191E),
            ),
        ),
    )

    // Distant 3D parallax Guilin karst mountain spires (3 crisp atmospheric depth planes)
    drawKarstRange(
        w = w, h = h, baseY = 0.56f, peakHeight = 0.34f,
        shiftX = -px * w * 0.015f, shiftY = -py * h * 0.008f,
        color = Color(0xFF182933), seed = 11,
    )
    drawKarstRange(
        w = w, h = h, baseY = 0.68f, peakHeight = 0.30f,
        shiftX = -px * w * 0.028f, shiftY = -py * h * 0.014f,
        color = Color(0xFF122129), seed = 29,
    )
    // Subtle crisp drifting mountain mist ribbon between mid and foreground peaks (no glow)
    val mistDrift = sin(t * 0.14f) * w * 0.02f - px * w * 0.02f
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color(0xFF8FB3BA).copy(alpha = 0.08f),
                Color.Transparent,
            ),
            startY = h * 0.52f,
            endY = h * 0.72f,
        ),
        topLeft = Offset(mistDrift.coerceIn(-w * 0.05f, w * 0.05f), h * 0.52f),
        size = Size(w, h * 0.20f),
    )
    drawKarstRange(
        w = w, h = h, baseY = 0.80f, peakHeight = 0.22f,
        shiftX = -px * w * 0.042f, shiftY = -py * h * 0.020f,
        color = Color(0xFF0C171D), seed = 47,
    )

    // Tiny traditional curved-roof Chinese cliff pavilion silhouette on upper-left karst peak
    val pavX = w * 0.085f - px * w * 0.028f
    val pavY = h * 0.435f - py * h * 0.014f
    drawChinesePavilion(pavX, pavY, scale = h * 0.00075f, color = Color(0xFF0B1419))

    // Foreground colorful ancient trees framing left & right wings in strong 3D parallax
    val fgShiftX = -px * w * 0.055f
    val fgShiftY = -py * h * 0.025f
    val sway = sin(t * 0.7f) * 3.5f

    // Left wing: towering Crimson Maple (upper/mid) + Golden Ginkgo (lower) + Deep Pine
    drawAncientTree(
        trunkBaseX = -w * 0.01f + fgShiftX,
        trunkBaseY = h * 0.96f + fgShiftY,
        leanX = w * 0.105f + sway,
        topY = h * 0.16f + fgShiftY,
        trunkColor = Color(0xFF1F1614),
        foliageColors = listOf(Color(0xFF7D191F), Color(0xFFB52B2D), Color(0xFFD94A38), Color(0xFFEA764A)),
        scale = h * 0.001f,
        mirror = false,
    )
    drawAncientTree(
        trunkBaseX = w * 0.03f + fgShiftX * 1.15f,
        trunkBaseY = h * 1.04f + fgShiftY,
        leanX = w * 0.13f - sway * 0.7f,
        topY = h * 0.58f + fgShiftY,
        trunkColor = Color(0xFF231A14),
        foliageColors = listOf(Color(0xFF8C5D11), Color(0xFFC48A1E), Color(0xFFE0AD2E), Color(0xFFF0C94A)),
        scale = h * 0.00085f,
        mirror = false,
    )

    // Right wing: towering Golden Ginkgo (upper) + Ancient Emerald Pine & Plum Blossoms (lower)
    drawAncientTree(
        trunkBaseX = w * 1.01f + fgShiftX,
        trunkBaseY = h * 0.92f + fgShiftY,
        leanX = w * 0.895f - sway,
        topY = h * 0.14f + fgShiftY,
        trunkColor = Color(0xFF211813),
        foliageColors = listOf(Color(0xFF875A10), Color(0xFFBF881C), Color(0xFFDFAC2C), Color(0xFFF2CC50)),
        scale = h * 0.001f,
        mirror = true,
    )
    drawAncientTree(
        trunkBaseX = w * 0.96f + fgShiftX * 1.15f,
        trunkBaseY = h * 1.04f + fgShiftY,
        leanX = w * 0.865f + sway * 0.8f,
        topY = h * 0.54f + fgShiftY,
        trunkColor = Color(0xFF191D19),
        foliageColors = listOf(Color(0xFF143829), Color(0xFF1F543D), Color(0xFF2F7354), Color(0xFFD96F82)),
        scale = h * 0.00088f,
        mirror = true,
    )

    // Live drifting colorful autumn maple & golden ginkgo leaves in 3D parallax
    for (leaf in data.autumnLeaves) {
        val ly = ((leaf.y + t * leaf.speedY) % 1.12f - 0.06f) * h - py * h * 0.03f * leaf.depth
        val lx = (leaf.x + sin(t * leaf.swayFreq + leaf.phase) * leaf.swayAmp) * w - px * w * 0.05f * leaf.depth
        val rot = (t * 48f * leaf.depth + leaf.phase * 57f) % 360f
        rotate(degrees = rot, pivot = Offset(lx, ly)) {
            drawOval(
                color = leaf.color.copy(alpha = 0.78f * leaf.depth + 0.15f),
                topLeft = Offset(lx - leaf.size, ly - leaf.size * 0.55f),
                size = Size(leaf.size * 2f, leaf.size * 1.1f),
            )
        }
    }
}

private fun DrawScope.drawKarstRange(
    w: Float,
    h: Float,
    baseY: Float,
    peakHeight: Float,
    shiftX: Float,
    shiftY: Float,
    color: Color,
    seed: Int,
) {
    val path = Path()
    val steps = 48
    path.moveTo(-w * 0.1f, h * 1.1f)
    for (i in 0..steps) {
        val u = i.toFloat() / steps
        val x = -w * 0.08f + u * w * 1.16f + shiftX
        // Steep limestone karst pillars: sharp positive lobes
        val s1 = abs(sin(u * PI.toFloat() * 4.5f + seed * 0.7f))
        val s2 = abs(sin(u * PI.toFloat() * 9.2f + seed * 1.3f))
        val pillar = (s1 * s1 * 0.65f + s2 * s2 * 0.35f)
        // Frame taller peaks toward the left & right wings
        val wingBoost = 0.55f + 0.65f * abs(u - 0.5f) * 2f
        val y = h * baseY - pillar * h * peakHeight * wingBoost + shiftY
        if (i == 0) path.lineTo(x, y) else path.lineTo(x, y)
    }
    path.lineTo(w * 1.12f, h * 1.1f)
    path.close()
    drawPath(path, color = color)
}

private fun DrawScope.drawChinesePavilion(cx: Float, cy: Float, scale: Float, color: Color) {
    val s = scale.coerceAtLeast(0.4f)
    // Swept eaves roof
    val roof = Path().apply {
        moveTo(cx - 28f * s, cy)
        quadraticTo(cx - 10f * s, cy - 6f * s, cx, cy - 18f * s)
        quadraticTo(cx + 10f * s, cy - 6f * s, cx + 28f * s, cy)
        lineTo(cx + 22f * s, cy + 4f * s)
        lineTo(cx - 22f * s, cy + 4f * s)
        close()
    }
    drawPath(roof, color)
    drawRect(color, Offset(cx - 14f * s, cy + 4f * s), Size(4f * s, 16f * s))
    drawRect(color, Offset(cx + 10f * s, cy + 4f * s), Size(4f * s, 16f * s))
    drawRect(color, Offset(cx - 20f * s, cy + 18f * s), Size(40f * s, 5f * s))
}

private fun DrawScope.drawAncientTree(
    trunkBaseX: Float,
    trunkBaseY: Float,
    leanX: Float,
    topY: Float,
    trunkColor: Color,
    foliageColors: List<Color>,
    scale: Float,
    mirror: Boolean,
) {
    val dir = if (mirror) -1f else 1f
    val s = scale.coerceAtLeast(0.5f)
    // Gnarled curved main trunk
    val trunk = Path().apply {
        moveTo(trunkBaseX - 18f * s * dir, trunkBaseY)
        quadraticTo(trunkBaseX + 35f * s * dir, (trunkBaseY + topY) * 0.55f, leanX, topY + 70f * s)
        lineTo(leanX + 12f * s * dir, topY + 76f * s)
        quadraticTo(trunkBaseX + 58f * s * dir, (trunkBaseY + topY) * 0.58f, trunkBaseX + 26f * s * dir, trunkBaseY)
        close()
    }
    drawPath(trunk, trunkColor)

    // Reaching branches
    val midX = (trunkBaseX + leanX) * 0.52f
    val midY = (trunkBaseY + topY) * 0.52f
    drawLine(trunkColor, Offset(midX, midY), Offset(midX + 95f * s * dir, midY - 45f * s), strokeWidth = 10f * s, cap = StrokeCap.Round)
    drawLine(trunkColor, Offset(leanX, topY + 78f * s), Offset(leanX + 75f * s * dir, topY + 30f * s), strokeWidth = 8f * s, cap = StrokeCap.Round)
    drawLine(trunkColor, Offset(leanX, topY + 78f * s), Offset(leanX - 45f * s * dir, topY + 18f * s), strokeWidth = 7f * s, cap = StrokeCap.Round)

    // Rich layered colorful foliage clouds (crisp shaded clusters, zero blur/glow)
    val clusters = listOf(
        Triple(leanX - 30f * s * dir, topY + 30f * s, 72f * s),
        Triple(leanX + 28f * s * dir, topY + 18f * s, 80f * s),
        Triple(leanX + 86f * s * dir, topY + 46f * s, 66f * s),
        Triple(midX + 92f * s * dir, midY - 42f * s, 68f * s),
        Triple(midX + 42f * s * dir, midY - 68f * s, 60f * s),
        Triple(leanX + 10f * s * dir, topY + 76f * s, 58f * s),
    )
    for ((idx, cluster) in clusters.withIndex()) {
        val (cx, cy, r) = cluster
        // Deep shadow base
        drawOval(foliageColors[0], Offset(cx - r * 1.15f, cy - r * 0.65f), Size(r * 2.3f, r * 1.35f))
        // Mid tone
        drawOval(foliageColors[1], Offset(cx - r * 0.98f, cy - r * 0.78f), Size(r * 1.95f, r * 1.15f))
        // Brighter upper crown highlight
        val hiCol = foliageColors[if (idx % 2 == 0) 2 else foliageColors.lastIndex]
        drawOval(hiCol, Offset(cx - r * 0.72f, cy - r * 0.85f), Size(r * 1.45f, r * 0.82f))
    }
}

// =============================================================================
// 3. TOKYO RAIN (Midnight Skyline + 3D Parallax Rain Streaks, zero glow)
// =============================================================================

private fun DrawScope.drawTokyoRain(
    data: AtmosphereSceneData,
    t: Float,
    px: Float,
    py: Float,
) {
    val w = size.width
    val h = size.height

    // Deep rainy midnight sky (zero glow)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF070B12), Color(0xFF0D1522), Color(0xFF101B29), Color(0xFF080D14)),
        ),
    )

    // Layered Tokyo skyline silhouettes + crisp lit windows
    val windowColors = arrayOf(
        Color(0xFFE0A858), // warm apartment amber
        Color(0xFF68B6C8), // cool office cyan
        Color(0xFFD8DEE8), // neutral light
        Color(0xFFC95A6A), // muted signage red
    )
    for (b in data.buildings) {
        val bx = b.x * w - px * w * 0.035f * b.depth
        val bw = b.w * w
        val bh = b.h * h
        val by = h - bh - py * h * 0.015f * b.depth
        val bodyCol = if (b.depth < 0.6f) Color(0xFF0C121C) else Color(0xFF070B11)
        drawRect(bodyCol, Offset(bx, by), Size(bw, bh + h * 0.05f))

        // Crisp rooftop spire on select tall buildings
        if (b.seed % 3 == 0 && b.h > 0.34f) {
            drawLine(bodyCol, Offset(bx + bw * 0.5f, by), Offset(bx + bw * 0.5f, by - h * 0.045f), strokeWidth = 1.5f)
            // Tiny crisp aviation beacon dot (no glow)
            val blink = if (((t * 1.2f + (b.seed and 7)) % 2f) < 1f) 0.85f else 0.18f
            drawCircle(Color(0xFFD94444).copy(alpha = blink), radius = 2.0f, center = Offset(bx + bw * 0.5f, by - h * 0.046f))
        }

        // Crisp miniature lit windows
        val cols = ((bw / 11f).toInt()).coerceIn(2, 6)
        val rows = ((bh / 16f).toInt()).coerceIn(3, 24)
        val cellW = bw / (cols + 1)
        val cellH = bh / (rows + 1)
        for (r in 1 until rows) {
            for (c in 1..cols) {
                val hash = (b.seed * 31 + r * 17 + c * 13) and 0xFF
                if (hash < 44) {
                    val wc = windowColors[hash % windowColors.size].copy(
                        alpha = if (b.depth < 0.6f) 0.28f else 0.48f,
                    )
                    drawRect(
                        color = wc,
                        topLeft = Offset(bx + c * cellW - cellW * 0.32f, by + r * cellH),
                        size = Size((cellW * 0.55f).coerceAtLeast(2f), (cellH * 0.42f).coerceAtLeast(2f)),
                    )
                }
            }
        }
    }

    // Multi-depth 3D parallax rain streaks
    for (drop in data.rainDrops) {
        val ry = ((drop.y + t * drop.speed) % 1.15f - 0.08f) * h
        val rx = ((drop.x - t * drop.speed * 0.10f) % 1f + 1f) % 1f * w - px * w * 0.045f * drop.depth
        val dy = drop.len * h
        val dx = -dy * 0.11f
        val alpha = (0.14f + 0.32f * drop.depth)
        drawLine(
            color = Color(0xFFA8C6DC).copy(alpha = alpha),
            start = Offset(rx, ry),
            end = Offset(rx + dx, ry + dy),
            strokeWidth = 0.8f + drop.depth * 0.85f,
            cap = StrokeCap.Round,
        )
    }
}

// =============================================================================
// 4. SUMI-E MOUNTAINS (Layered 3D Ink-Wash Ridges + Drifting Mist, zero glow)
// =============================================================================

private fun DrawScope.drawSumieMist(
    data: AtmosphereSceneData,
    t: Float,
    px: Float,
    py: Float,
) {
    val w = size.width
    val h = size.height

    // Deep sumi-e night paper backdrop
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF0D1118), Color(0xFF171E29), Color(0xFF121720), Color(0xFF090C11)),
        ),
    )

    // Crisp crescent moon in upper-right wing (sharp disc, zero glow halo)
    val mx = w * 0.89f - px * w * 0.010f
    val my = h * 0.13f - py * h * 0.008f
    val mr = minOf(w, h) * 0.028f
    drawCircle(Color(0xFFE6EBF2), radius = mr, center = Offset(mx, my))
    drawCircle(Color(0xFF0F141D), radius = mr * 0.92f, center = Offset(mx - mr * 0.36f, my - mr * 0.14f))

    // 5 layered 3D parallax mountain silhouettes
    val ridgeConfigs = listOf(
        Triple(0.46f, 0.13f, Color(0xFF1C2330)),
        Triple(0.57f, 0.13f, Color(0xFF161C27)),
        Triple(0.68f, 0.12f, Color(0xFF11161F)),
        Triple(0.79f, 0.10f, Color(0xFF0B0F15)),
        Triple(0.90f, 0.07f, Color(0xFF06080C)),
    )
    ridgeConfigs.forEachIndexed { idx, (baseY, amp, col) ->
        val depth = (idx + 1) / 5f
        val sx = -px * w * 0.048f * depth
        val sy = -py * h * 0.022f * depth
        val path = Path()
        val steps = 64
        path.moveTo(-w * 0.1f, h * 1.1f)
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = -w * 0.08f + u * w * 1.16f + sx
            val ridge = sin(u * 6.28f * (1.4f + idx * 0.35f) + idx * 1.9f) * 0.55f +
                sin(u * 6.28f * (3.7f + idx * 0.4f) + idx * 0.8f) * 0.30f +
                sin(u * 6.28f * 8.5f + idx * 2.7f) * 0.15f
            val y = h * baseY - (0.5f + 0.5f * ridge) * h * amp + sy
            path.lineTo(x, y)
        }
        path.lineTo(w * 1.12f, h * 1.1f)
        path.close()
        drawPath(path, col)

        // Subtle crisp mist band hovering above ridges 2 & 3
        if (idx == 1 || idx == 2) {
            val drift = sin(t * (0.12f + idx * 0.05f) + idx) * w * 0.025f
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color(0xFFB0C0D4).copy(alpha = 0.06f), Color.Transparent),
                    startY = h * (baseY - 0.05f),
                    endY = h * (baseY + 0.09f),
                ),
                topLeft = Offset(drift, h * (baseY - 0.05f)),
                size = Size(w, h * 0.14f),
            )
        }
    }

    // Fine drifting snow / ink-mist specks in 3D depth
    for (p in data.sakuraPetals.take(40)) {
        val sy = ((p.y + t * p.speedY * 0.65f) % 1.08f - 0.04f) * h
        val sx = (p.x + sin(t * p.swayFreq + p.phase) * p.swayAmp) * w - px * w * 0.04f * p.depth
        drawCircle(
            color = Color(0xFFC8D4E2).copy(alpha = 0.16f + 0.28f * p.depth),
            radius = 1.1f + p.depth * 1.4f,
            center = Offset(sx, sy),
        )
    }
}

// =============================================================================
// 5. MOE MOE (Cute Cel-Shaded Anime Girls Peeking from Side Wings + Sakura Petals)
// =============================================================================

private fun DrawScope.drawMoeMoe(
    data: AtmosphereSceneData,
    t: Float,
    px: Float,
    py: Float,
) {
    val w = size.width
    val h = size.height

    // Deep cozy twilight berry-indigo backdrop (calm contrast, zero glow)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF120E1D), Color(0xFF1D1530), Color(0xFF231836), Color(0xFF140F22)),
        ),
    )

    // Subtle crisp pastel 4-point sparkles in the upper wings (zero glow)
    val sparkleCoords = listOf(
        Triple(0.05f, 0.12f, 6f), Triple(0.11f, 0.22f, 4.5f), Triple(0.04f, 0.34f, 5f),
        Triple(0.95f, 0.14f, 6f), Triple(0.89f, 0.25f, 4.5f), Triple(0.94f, 0.38f, 5f),
    )
    sparkleCoords.forEachIndexed { idx, (ux, uy, r) ->
        val sx = ux * w - px * w * 0.018f
        val sy = uy * h - py * h * 0.012f
        val pulse = 0.6f + 0.4f * sin(t * 2.2f + idx * 1.4f)
        val col = if (idx % 2 == 0) Color(0xFFFFC4D8) else Color(0xFFC9D8FF)
        drawCrispSparkle(sx, sy, r * pulse, col.copy(alpha = 0.72f))
    }

    // Background drifting sakura petals (behind the girls)
    for (i in 0 until data.sakuraPetals.size / 2) {
        drawSakuraPetal(data.sakuraPetals[i], t, px, py, w, h)
    }

    // Two adorable cel-shaded anime girls peeking in from left & right wings!
    val unit = minOf(w * 0.12f, h * 0.22f).coerceIn(72f, 220f)
    val bobL = sin(t * 1.9f) * unit * 0.025f
    val bobR = sin(t * 1.9f + 1.8f) * unit * 0.025f
    val blinkL = ((t % 4.2f) in 3.95f..4.10f)
    val blinkR = (((t + 2.1f) % 4.6f) in 4.35f..4.50f)

    // Left girl: Pink twin-tails + red ribbons + emerald eyes
    drawCuteAnimeGirl(
        cx = w * 0.055f - px * w * 0.022f,
        cy = h * 0.76f + bobL - py * h * 0.016f,
        unit = unit,
        hairMain = Color(0xFFFF9EBB),
        hairShadow = Color(0xFFD96F92),
        eyeColor = Color(0xFF28B59B),
        eyeHighlight = Color(0xFF9DF5E3),
        ribbonColor = Color(0xFFE63E62),
        outfitColor = Color(0xFF2B2D4E),
        collarColor = Color(0xFFFDF7FA),
        hasNekoEars = false,
        hasTwinTails = true,
        blinking = blinkL,
        facingRight = true,
    )

    // Right girl: Midnight-lavender bob + neko ears + golden bell + amber-rose eyes
    drawCuteAnimeGirl(
        cx = w * 0.945f - px * w * 0.022f,
        cy = h * 0.76f + bobR - py * h * 0.016f,
        unit = unit,
        hairMain = Color(0xFF6B65A8),
        hairShadow = Color(0xFF47417D),
        eyeColor = Color(0xFFE86A92),
        eyeHighlight = Color(0xFFFFC4D6),
        ribbonColor = Color(0xFFF2C14E),
        outfitColor = Color(0xFF3E294D),
        collarColor = Color(0xFFFFEEF4),
        hasNekoEars = true,
        hasTwinTails = false,
        blinking = blinkR,
        facingRight = false,
    )

    // Foreground sakura petals drifting in front
    for (i in data.sakuraPetals.size / 2 until data.sakuraPetals.size) {
        drawSakuraPetal(data.sakuraPetals[i], t, px, py, w, h)
    }
}

private fun DrawScope.drawCrispSparkle(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx, cy - r)
        quadraticTo(cx, cy, cx + r, cy)
        quadraticTo(cx, cy, cx, cy + r)
        quadraticTo(cx, cy, cx - r, cy)
        quadraticTo(cx, cy, cx, cy - r)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawSakuraPetal(
    p: LeafParticle,
    t: Float,
    px: Float,
    py: Float,
    w: Float,
    h: Float,
) {
    val pyPos = ((p.y + t * p.speedY) % 1.12f - 0.06f) * h - py * h * 0.03f * p.depth
    val pxPos = (p.x + sin(t * p.swayFreq + p.phase) * p.swayAmp) * w - px * w * 0.045f * p.depth
    val rot = (t * 55f * p.depth + p.phase * 57f) % 360f
    rotate(degrees = rot, pivot = Offset(pxPos, pyPos)) {
        val petal = Path().apply {
            moveTo(pxPos, pyPos - p.size)
            cubicTo(pxPos + p.size * 0.9f, pyPos - p.size * 0.5f, pxPos + p.size * 0.7f, pyPos + p.size * 0.7f, pxPos, pyPos + p.size)
            cubicTo(pxPos - p.size * 0.7f, pyPos + p.size * 0.7f, pxPos - p.size * 0.9f, pyPos - p.size * 0.5f, pxPos, pyPos - p.size)
            close()
        }
        drawPath(petal, p.color.copy(alpha = 0.72f * p.depth + 0.18f))
    }
}

private fun DrawScope.drawCuteAnimeGirl(
    cx: Float,
    cy: Float,
    unit: Float,
    hairMain: Color,
    hairShadow: Color,
    eyeColor: Color,
    eyeHighlight: Color,
    ribbonColor: Color,
    outfitColor: Color,
    collarColor: Color,
    hasNekoEars: Boolean,
    hasTwinTails: Boolean,
    blinking: Boolean,
    facingRight: Boolean,
) {
    val outline = Color(0xFF231829)
    val skin = Color(0xFFFFEFE6)
    val skinShadow = Color(0xFFF5D5C8)
    val strokeW = (unit * 0.022f).coerceIn(1.4f, 3.2f)
    val lookDir = if (facingRight) 1f else -1f

    // 1. Back hair / twin-tails
    if (hasTwinTails) {
        // Left & right flowing twin-tails
        for (side in listOf(-1f, 1f)) {
            val tail = Path().apply {
                moveTo(cx + side * unit * 0.40f, cy - unit * 0.25f)
                cubicTo(
                    cx + side * unit * 0.85f, cy - unit * 0.15f,
                    cx + side * unit * 0.88f, cy + unit * 0.55f,
                    cx + side * unit * 0.52f, cy + unit * 0.88f,
                )
                cubicTo(
                    cx + side * unit * 0.58f, cy + unit * 0.45f,
                    cx + side * unit * 0.54f, cy + unit * 0.12f,
                    cx + side * unit * 0.34f, cy - unit * 0.08f,
                )
                close()
            }
            drawPath(tail, hairShadow)
            drawPath(tail, outline, style = Stroke(strokeW))
            // Cute ribbon bow at twin-tail base
            drawCircle(ribbonColor, unit * 0.085f, Offset(cx + side * unit * 0.44f, cy - unit * 0.22f))
            drawCircle(outline, unit * 0.085f, Offset(cx + side * unit * 0.44f, cy - unit * 0.22f), style = Stroke(strokeW * 0.8f))
        }
    } else {
        // Fluffy bob back-hair silhouette
        drawOval(hairShadow, Offset(cx - unit * 0.56f, cy - unit * 0.52f), Size(unit * 1.12f, unit * 1.18f))
        drawOval(outline, Offset(cx - unit * 0.56f, cy - unit * 0.52f), Size(unit * 1.12f, unit * 1.18f), style = Stroke(strokeW))
    }

    // 2. Sailor-style cute shoulders & collar
    val body = Path().apply {
        moveTo(cx - unit * 0.46f, cy + unit * 0.95f)
        quadraticTo(cx - unit * 0.44f, cy + unit * 0.44f, cx - unit * 0.16f, cy + unit * 0.36f)
        lineTo(cx + unit * 0.16f, cy + unit * 0.36f)
        quadraticTo(cx + unit * 0.44f, cy + unit * 0.44f, cx + unit * 0.46f, cy + unit * 0.95f)
        close()
    }
    drawPath(body, outfitColor)
    drawPath(body, outline, style = Stroke(strokeW))

    // Crisp sailor collar + ribbon tie
    val collar = Path().apply {
        moveTo(cx - unit * 0.24f, cy + unit * 0.38f)
        lineTo(cx, cy + unit * 0.62f)
        lineTo(cx + unit * 0.24f, cy + unit * 0.38f)
        close()
    }
    drawPath(collar, collarColor)
    drawPath(collar, outline, style = Stroke(strokeW * 0.85f))
    // Ribbon or golden neko bell
    drawCircle(ribbonColor, unit * 0.068f, Offset(cx, cy + unit * 0.58f))
    drawCircle(outline, unit * 0.068f, Offset(cx, cy + unit * 0.58f), style = Stroke(strokeW * 0.75f))

    // Neck
    drawRect(skinShadow, Offset(cx - unit * 0.08f, cy + unit * 0.28f), Size(unit * 0.16f, unit * 0.14f))

    // 3. Cute Neko Ears (for right girl)
    if (hasNekoEars) {
        for (side in listOf(-1f, 1f)) {
            val ear = Path().apply {
                moveTo(cx + side * unit * 0.14f, cy - unit * 0.46f)
                lineTo(cx + side * unit * 0.44f, cy - unit * 0.76f)
                lineTo(cx + side * unit * 0.44f, cy - unit * 0.26f)
                close()
            }
            drawPath(ear, hairMain)
            drawPath(ear, outline, style = Stroke(strokeW))
            val innerEar = Path().apply {
                moveTo(cx + side * unit * 0.22f, cy - unit * 0.45f)
                lineTo(cx + side * unit * 0.39f, cy - unit * 0.66f)
                lineTo(cx + side * unit * 0.39f, cy - unit * 0.33f)
                close()
            }
            drawPath(innerEar, Color(0xFFFFB7C8))
        }
    }

    // 4. Rounded anime face with soft chin
    val face = Path().apply {
        moveTo(cx - unit * 0.38f, cy - unit * 0.12f)
        cubicTo(cx - unit * 0.38f, cy - unit * 0.48f, cx + unit * 0.38f, cy - unit * 0.48f, cx + unit * 0.38f, cy - unit * 0.12f)
        cubicTo(cx + unit * 0.38f, cy + unit * 0.18f, cx + unit * 0.18f, cy + unit * 0.34f, cx, cy + unit * 0.35f)
        cubicTo(cx - unit * 0.18f, cy + unit * 0.34f, cx - unit * 0.38f, cy + unit * 0.18f, cx - unit * 0.38f, cy - unit * 0.12f)
        close()
    }
    drawPath(face, skin)
    drawPath(face, outline, style = Stroke(strokeW))

    // 5. Big expressive anime eyes (or cute happy curved blink)
    val eyeY = cy + unit * 0.02f
    val eyeSpacing = unit * 0.175f
    val eyeW = unit * 0.135f
    val eyeH = unit * 0.165f
    for (side in listOf(-1f, 1f)) {
        val ex = cx + side * eyeSpacing + lookDir * unit * 0.02f
        if (blinking) {
            val blinkArc = Path().apply {
                moveTo(ex - eyeW * 0.62f, eyeY + eyeH * 0.08f)
                quadraticTo(ex, eyeY - eyeH * 0.25f, ex + eyeW * 0.62f, eyeY + eyeH * 0.08f)
            }
            drawPath(blinkArc, outline, style = Stroke(strokeW * 1.25f, cap = StrokeCap.Round))
        } else {
            // Crisp sclera
            drawOval(Color.White, Offset(ex - eyeW * 0.56f, eyeY - eyeH * 0.52f), Size(eyeW * 1.12f, eyeH * 1.04f))
            // Deep colored iris
            drawOval(eyeColor, Offset(ex - eyeW * 0.44f, eyeY - eyeH * 0.44f), Size(eyeW * 0.88f, eyeH * 0.90f))
            // Lower lighter iris crescent
            drawOval(eyeHighlight, Offset(ex - eyeW * 0.30f, eyeY + eyeH * 0.02f), Size(eyeW * 0.60f, eyeH * 0.34f))
            // Dark pupil
            drawOval(outline, Offset(ex - eyeW * 0.20f, eyeY - eyeH * 0.18f), Size(eyeW * 0.40f, eyeH * 0.38f))
            // Crisp white anime catchlights (large top + tiny bottom)
            drawCircle(Color.White, eyeW * 0.20f, Offset(ex - eyeW * 0.16f + lookDir * eyeW * 0.06f, eyeY - eyeH * 0.22f))
            drawCircle(Color.White, eyeW * 0.10f, Offset(ex + eyeW * 0.18f, eyeY + eyeH * 0.16f))
            // Thick upper eyelash curve
            val lash = Path().apply {
                moveTo(ex - eyeW * 0.64f, eyeY - eyeH * 0.28f)
                quadraticTo(ex, eyeY - eyeH * 0.68f, ex + eyeW * 0.64f, eyeY - eyeH * 0.26f)
            }
            drawPath(lash, outline, style = Stroke(strokeW * 1.6f, cap = StrokeCap.Round))
        }

        // Cute pastel pink blush oval + tiny slash marks
        val bx = ex + side * unit * 0.055f
        val by = eyeY + unit * 0.135f
        drawOval(Color(0xFFFF88AA).copy(alpha = 0.42f), Offset(bx - unit * 0.065f, by - unit * 0.032f), Size(unit * 0.13f, unit * 0.064f))
    }

    // Cute cat-smile (ω) or gentle smile
    val mouthY = cy + unit * 0.21f
    val mx = cx + lookDir * unit * 0.015f
    val mouth = Path().apply {
        if (hasNekoEars) {
            moveTo(mx - unit * 0.06f, mouthY)
            quadraticTo(mx - unit * 0.03f, mouthY + unit * 0.045f, mx, mouthY)
            quadraticTo(mx + unit * 0.03f, mouthY + unit * 0.045f, mx + unit * 0.06f, mouthY)
        } else {
            moveTo(mx - unit * 0.055f, mouthY)
            quadraticTo(mx, mouthY + unit * 0.055f, mx + unit * 0.055f, mouthY)
        }
    }
    drawPath(mouth, outline, style = Stroke(strokeW * 0.9f, cap = StrokeCap.Round))

    // 6. Layered anime hair crown + side locks + spiky bangs
    val hairCrown = Path().apply {
        moveTo(cx - unit * 0.44f, cy + unit * 0.12f)
        cubicTo(cx - unit * 0.52f, cy - unit * 0.35f, cx - unit * 0.26f, cy - unit * 0.56f, cx, cy - unit * 0.56f)
        cubicTo(cx + unit * 0.26f, cy - unit * 0.56f, cx + unit * 0.52f, cy - unit * 0.35f, cx + unit * 0.44f, cy + unit * 0.12f)
        // Right side-lock down to cheek
        lineTo(cx + unit * 0.38f, cy + unit * 0.32f)
        lineTo(cx + unit * 0.31f, cy - unit * 0.08f)
        // Crisp stylized anime bangs across forehead
        lineTo(cx + unit * 0.20f, cy - unit * 0.12f)
        lineTo(cx + unit * 0.14f, cy - unit * 0.25f)
        lineTo(cx + unit * 0.05f, cy - unit * 0.09f)
        lineTo(cx - unit * 0.04f, cy - unit * 0.26f)
        lineTo(cx - unit * 0.14f, cy - unit * 0.10f)
        lineTo(cx - unit * 0.22f, cy - unit * 0.24f)
        lineTo(cx - unit * 0.31f, cy - unit * 0.08f)
        // Left side-lock down to cheek
        lineTo(cx - unit * 0.38f, cy + unit * 0.32f)
        close()
    }
    drawPath(hairCrown, hairMain)
    drawPath(hairCrown, outline, style = Stroke(strokeW))

    // Crisp cel-shaded hair sheen band (zero glow)
    val sheen = Path().apply {
        moveTo(cx - unit * 0.22f, cy - unit * 0.32f)
        quadraticTo(cx, cy - unit * 0.39f, cx + unit * 0.22f, cy - unit * 0.32f)
    }
    drawPath(sheen, Color.White.copy(alpha = 0.45f), style = Stroke(strokeW * 1.4f, cap = StrokeCap.Round))
}
