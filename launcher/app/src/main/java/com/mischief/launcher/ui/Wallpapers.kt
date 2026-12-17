package com.mischief.launcher.ui

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.HAnchor
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.data.WallpaperPalette
import com.mischief.launcher.data.WallpaperStyle
import com.mischief.launcher.data.isMadeFor
import com.mischief.launcher.data.suggestedWallpapers
import com.mischief.launcher.data.withAlpha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** What a wallpaper needs to know about the home screen: where the apps sit and in what shape. */
data class WallpaperLayout(val layout: HomeLayout, val h: HAnchor, val v: VAnchor) {
    /** The apps' spot as fractions of the screen. */
    val appsX: Float get() = when (h) { HAnchor.LEFT -> 0.12f; HAnchor.CENTER -> 0.5f; HAnchor.RIGHT -> 0.88f }
    val appsY: Float get() = when (v) { VAnchor.TOP -> 0.12f; VAnchor.CENTER -> 0.5f; VAnchor.BOTTOM -> 0.88f }
    /** Where the clock ends up: on the far side from the apps. */
    val clockY: Float get() = if (v == VAnchor.TOP) 0.74f else 0.24f

    companion object {
        fun of(settings: LauncherSettings) = WallpaperLayout(settings.homeLayout, settings.appsH, settings.appsV)
    }
}

/** Draws [style] in [palette] onto a [width]×[height] canvas. The same code makes previews and the real thing. */
fun drawWallpaper(canvas: Canvas, width: Int, height: Int, style: WallpaperStyle, palette: WallpaperPalette, where: WallpaperLayout) {
    val w = width.toFloat()
    val h = height.toFloat()
    val s = min(w, h)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawColor(palette.base)

    fun glow(cx: Float, cy: Float, r: Float, color: Int, alpha: Float) {
        if (r <= 0f) return
        paint.reset(); paint.isAntiAlias = true
        paint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(withAlpha(color, alpha), withAlpha(color, alpha * 0.45f), withAlpha(color, 0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
    }

    fun stroke(color: Int, alpha: Float, widthPx: Float, blur: Float = 0f) {
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = widthPx
        paint.color = withAlpha(color, alpha)
        if (blur > 0f) paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    }

    fun fill(color: Int, alpha: Float = 1f) {
        paint.reset(); paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(color, alpha)
    }

    // Faint stars, the same every time for the same size.
    fun stars(count: Int, avoidX: Float, avoidY: Float) {
        val random = Random(width * 31 + height)
        repeat(count) {
            val x = random.nextFloat() * w
            val y = random.nextFloat() * h
            val near = kotlin.math.hypot(x - avoidX, y - avoidY) < s * 0.45f
            fill(palette.light, if (near) 0.06f else 0.1f + random.nextFloat() * 0.25f)
            canvas.drawCircle(x, y, s * (0.0015f + random.nextFloat() * 0.0025f), paint)
        }
    }

    val appsX = where.appsX * w
    val appsY = where.appsY * h
    val clockX = (if (where.h == HAnchor.LEFT) 0.62f else 0.38f) * w
    val clockY = where.clockY * h

    when (style) {
        WallpaperStyle.HALO -> {
            glow(clockX, clockY, s * 1.05f, palette.accent, 0.55f)
            glow(appsX, appsY, s * 0.8f, palette.deep, 0.8f)
        }

        WallpaperStyle.ORBIT -> {
            // Rings around the corner the arc wraps, so the arc sits on one of them.
            val px = if (where.h == HAnchor.LEFT) 0f else w
            val py = if (where.v == VAnchor.TOP) 0f else h
            glow(px, py, s * 1.3f, palette.deep, 0.9f)
            stars(70, px, py)
            for (i in 1..16) {
                val r = s * 0.16f * i.toFloat().pow(0.92f)
                val major = i == 5
                stroke(palette.accent, if (major) 0.55f else 0.32f - i * 0.015f, if (major) s * 0.006f else s * 0.0022f)
                canvas.drawCircle(px, py, r, paint)
                if (major) {
                    stroke(palette.accent, 0.35f, s * 0.03f, blur = s * 0.025f)
                    canvas.drawCircle(px, py, r, paint)
                }
            }
            // A couple of "moons" riding the rings, away from the apps.
            for ((ring, angle) in listOf(7 to 0.78f, 10 to 0.55f, 13 to 0.86f)) {
                val r = s * 0.16f * ring.toFloat().pow(0.92f)
                val a = angle * (PI / 2).toFloat()
                val dx = if (px == 0f) 1f else -1f
                val dy = if (py == 0f) 1f else -1f
                val mx = px + dx * r * cos(a)
                val my = py + dy * r * sin(a)
                glow(mx, my, s * 0.05f, palette.light, 0.7f)
                fill(palette.light, 0.95f)
                canvas.drawCircle(mx, my, s * 0.008f, paint)
            }
        }

        WallpaperStyle.ECLIPSE -> {
            // A huge dark planet half off the side away from the apps, lit along its rim.
            val left = where.h != HAnchor.LEFT
            val cx = if (left) -0.18f * w else 1.18f * w
            val cy = h * 0.5f
            val r = max(w * 0.85f, h * 0.42f)
            stars(110, cx, cy)
            glow(cx, cy, r * 1.45f, palette.accent, 0.4f)
            paint.reset(); paint.isAntiAlias = true
            paint.shader = RadialGradient(
                cx + (if (left) r * 0.35f else -r * 0.35f), cy, r * 1.1f,
                intArrayOf(palette.deep, palette.base, 0xFF000000.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r, paint)
            stroke(palette.accent, 0.7f, s * 0.05f, blur = s * 0.04f)
            canvas.drawCircle(cx, cy, r, paint)
            stroke(palette.light, 0.9f, s * 0.005f)
            canvas.drawCircle(cx, cy, r, paint)
        }

        WallpaperStyle.HORIZON -> {
            // A sunset line just past the row, with a grid running off toward it.
            val bottom = where.v != VAnchor.TOP
            val horizonY = when (where.v) {
                VAnchor.BOTTOM -> h * 0.72f
                VAnchor.TOP -> h * 0.28f
                VAnchor.CENTER -> h * 0.62f
            }
            paint.reset()
            paint.shader = LinearGradient(
                0f, if (bottom) 0f else h, 0f, horizonY,
                palette.base, palette.deep, Shader.TileMode.CLAMP,
            )
            if (bottom) canvas.drawRect(0f, 0f, w, horizonY, paint) else canvas.drawRect(0f, horizonY, w, h, paint)
            paint.shader = null
            stars(60, w / 2, horizonY)
            // The sun, cut by the horizon.
            val sunR = s * 0.3f
            glow(w / 2, horizonY, s * 0.95f, palette.accent, 0.5f)
            canvas.save()
            if (bottom) canvas.clipRect(0f, 0f, w, horizonY) else canvas.clipRect(0f, horizonY, w, h)
            paint.reset(); paint.isAntiAlias = true
            paint.shader = LinearGradient(
                0f, horizonY + (if (bottom) -sunR else sunR), 0f, horizonY,
                palette.light, palette.accent, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(w / 2, horizonY, sunR, paint)
            paint.shader = null
            // Bands cut out of the sun (only the sun: the sky behind stays as it is).
            canvas.clipPath(Path().apply { addCircle(w / 2, horizonY, sunR, Path.Direction.CW) })
            fill(palette.deep)
            for (i in 0 until 5) {
                val t = 0.12f + i * 0.17f
                val y = horizonY + (if (bottom) -1 else 1) * sunR * (0.6f - t * 0.6f)
                val band = sunR * 0.02f * (i + 1)
                canvas.drawRect(0f, y - band, w, y + band, paint)
            }
            canvas.restore()
            // Ground with a grid going off into the distance.
            fill(0xFF000000.toInt())
            if (bottom) canvas.drawRect(0f, horizonY, w, h, paint) else canvas.drawRect(0f, 0f, w, horizonY, paint)
            val ground = if (bottom) h - horizonY else horizonY
            val dir = if (bottom) 1f else -1f
            stroke(palette.accent, 0.35f, s * 0.0025f)
            for (i in -12..12) {
                val xFar = w / 2 + i * w * 0.04f
                val xNear = w / 2 + i * w * 0.32f
                canvas.drawLine(xFar, horizonY, xNear, horizonY + dir * ground, paint)
            }
            var t = 0.02f
            while (t < 1f) {
                val y = horizonY + dir * ground * t
                stroke(palette.accent, (0.12f + 0.3f * t).coerceAtMost(0.4f), s * 0.0025f)
                canvas.drawLine(0f, y, w, y, paint)
                t = t * 1.55f + 0.02f
            }
            stroke(palette.accent, 0.8f, s * 0.006f, blur = s * 0.01f)
            canvas.drawLine(0f, horizonY, w, horizonY, paint)
            stroke(palette.light, 0.9f, s * 0.003f)
            canvas.drawLine(0f, horizonY, w, horizonY, paint)
        }

        WallpaperStyle.DUNES -> {
            // Rolling layers rising from the apps' edge, darkest in front where the icons sit.
            val flip = where.v == VAnchor.TOP
            canvas.save()
            if (flip) canvas.scale(1f, -1f, w / 2, h / 2)
            paint.reset()
            paint.shader = LinearGradient(0f, 0f, 0f, h * 0.6f, palette.base, palette.deep, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
            glow(w * (if (where.h == HAnchor.LEFT) 0.72f else 0.28f), h * 0.3f, s * 0.7f, palette.accent, 0.45f)
            fill(palette.light, 0.95f)
            canvas.drawCircle(w * (if (where.h == HAnchor.LEFT) 0.72f else 0.28f), h * 0.3f, s * 0.07f, paint)
            val layers = 5
            for (i in 0 until layers) {
                val t = i / (layers - 1f)
                val top = h * (0.5f + 0.09f * i)
                val amp = s * (0.06f - 0.008f * i)
                val phase = i * 1.7f
                val path = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    while (x <= w + 4f) {
                        val y = top + amp * sin((x / w) * 2.2f * PI.toFloat() + phase) + amp * 0.4f * sin((x / w) * 5.3f * PI.toFloat() + phase * 2)
                        lineTo(x, y)
                        x += w / 90f
                    }
                    lineTo(w, h)
                    close()
                }
                fill(com.mischief.launcher.data.mixArgb(palette.deep, 0xFF000000.toInt(), 0.25f + 0.75f * t))
                canvas.drawPath(path, paint)
                stroke(palette.accent, 0.5f - 0.08f * i, s * 0.003f)
                canvas.drawPath(path, paint)
            }
            canvas.restore()
        }

        WallpaperStyle.PILLAR -> {
            // A soft beam of light down the column's side of the screen.
            val x = when (where.h) { HAnchor.LEFT -> w * 0.14f; HAnchor.CENTER -> w * 0.5f; HAnchor.RIGHT -> w * 0.86f }
            stroke(palette.accent, 0.05f, s * 0.002f)
            var lx = w * 0.03f
            while (lx < w) {
                canvas.drawLine(lx, 0f, lx, h, paint)
                lx += w * 0.07f
            }
            val beam = s * 0.42f
            paint.reset()
            paint.shader = LinearGradient(
                x - beam, 0f, x + beam, 0f,
                intArrayOf(withAlpha(palette.accent, 0f), withAlpha(palette.accent, 0.32f), withAlpha(palette.accent, 0f)),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(x - beam, 0f, x + beam, h, paint)
            paint.shader = null
            stroke(palette.light, 0.55f, s * 0.004f, blur = s * 0.006f)
            canvas.drawLine(x, 0f, x, h, paint)
            glow(x, clockY, s * 0.9f, palette.deep, 0.9f)
            glow(x, if (where.v == VAnchor.TOP) h else 0f, s * 0.8f, palette.accent, 0.35f)
        }

        WallpaperStyle.GRID -> {
            // Dots that brighten toward a glow by the clock and fade out near the apps.
            glow(clockX, clockY, s * 1.1f, palette.deep, 0.9f)
            glow(clockX, clockY, s * 0.6f, palette.accent, 0.3f)
            val gap = s * 0.055f
            val reach = s * 1.15f
            var y = gap / 2
            while (y < h) {
                var x = gap / 2
                while (x < w) {
                    val d = kotlin.math.hypot(x - clockX, y - clockY) / reach
                    val a = (1f - d).coerceIn(0f, 1f).pow(1.4f)
                    if (a > 0.02f) {
                        fill(palette.light, 0.08f + 0.7f * a)
                        canvas.drawCircle(x, y, s * (0.0025f + 0.003f * a), paint)
                    }
                    x += gap
                }
                y += gap
            }
        }
    }

    // A gentle vignette so the edges, where icons and the status bar sit, stay dark.
    paint.reset()
    paint.shader = RadialGradient(
        w / 2, h / 2, max(w, h) * 0.75f,
        intArrayOf(0x00000000, 0x00000000, 0x8C000000.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w, h, paint)
}

/** The phone's full screen size in pixels, status and navigation bars included. */
fun screenPixels(context: Context): Pair<Int, Int> {
    val wm = context.getSystemService(WindowManager::class.java)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
        val bounds = wm.maximumWindowMetrics.bounds
        bounds.width() to bounds.height()
    } else {
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        if (metrics.widthPixels > 0) metrics.widthPixels to metrics.heightPixels
        else context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
    }
}

fun renderWallpaper(width: Int, height: Int, style: WallpaperStyle, palette: WallpaperPalette, where: WallpaperLayout): Bitmap {
    val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    drawWallpaper(Canvas(bitmap), bitmap.width, bitmap.height, style, palette, where)
    return bitmap
}

/** Draws [style] at screen size and sets it as the home (and maybe lock) wallpaper. */
suspend fun applyWallpaper(context: Context, style: WallpaperStyle, palette: WallpaperPalette, where: WallpaperLayout, lockToo: Boolean): Boolean =
    withContext(Dispatchers.Default) {
        runCatching {
            val (w, h) = screenPixels(context)
            val bitmap = renderWallpaper(w, h, style, palette, where)
            val flags = WallpaperManager.FLAG_SYSTEM or if (lockToo) WallpaperManager.FLAG_LOCK else 0
            WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, flags)
            bitmap.recycle()
            true
        }.getOrDefault(false)
    }

/** A small rendering of [style], drawn off the main thread. */
@Composable
private fun rememberWallpaperPreview(style: WallpaperStyle, palette: WallpaperPalette, where: WallpaperLayout, widthPx: Int, heightPx: Int): ImageBitmap? =
    produceState<ImageBitmap?>(null, style, palette, where, widthPx, heightPx) {
        value = withContext(Dispatchers.Default) { renderWallpaper(widthPx, heightPx, style, palette, where).asImageBitmap() }
    }.value

/** Little dots where the home apps go, so a preview shows how the wallpaper sits behind them. */
@Composable
private fun AppsOverlay(where: WallpaperLayout, modifier: Modifier = Modifier) {
    ComposeCanvas(modifier) {
        val w = size.width
        val h = size.height
        val dot = w * 0.045f
        val color = Color.White.copy(alpha = 0.85f)
        val points: List<Offset> = when (where.layout) {
            HomeLayout.ROW -> (0 until 5).map { i ->
                val span = w * 0.62f
                val start = when (where.h) { HAnchor.LEFT -> w * 0.08f; HAnchor.CENTER -> (w - span) / 2; HAnchor.RIGHT -> w * 0.92f - span }
                Offset(start + span * i / 4f, h * where.appsY)
            }
            HomeLayout.COLUMN -> (0 until 5).map { i ->
                val span = h * 0.32f
                val start = when (where.v) { VAnchor.TOP -> h * 0.08f; VAnchor.CENTER -> (h - span) / 2; VAnchor.BOTTOM -> h * 0.92f - span }
                Offset(w * where.appsX, start + span * i / 4f)
            }
            HomeLayout.ARC -> (0 until 5).map { i ->
                val px = if (where.h == HAnchor.LEFT) 0f else w
                val py = if (where.v == VAnchor.TOP) 0f else h
                val r = w * 0.66f
                val a = (0.12f + 0.76f * i / 4f) * (PI / 2).toFloat()
                Offset(px + (if (px == 0f) 1 else -1) * r * cos(a), py + (if (py == 0f) 1 else -1) * r * sin(a))
            }
        }
        points.forEach { drawCircle(color, dot, it) }
    }
}

/** A phone-shaped preview of [style] with the home apps sketched on top. */
@Composable
fun WallpaperCard(
    style: WallpaperStyle,
    palette: WallpaperPalette,
    where: WallpaperLayout,
    width: Dp,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val configuration = LocalConfiguration.current
    val aspect = (configuration.screenHeightDp.toFloat() / configuration.screenWidthDp.coerceAtLeast(1)).coerceIn(1.6f, 2.4f)
    val height = width * aspect
    val pxW = (width.value * 2).toInt()
    val image = rememberWallpaperPreview(style, palette, where, pxW, (pxW * aspect).toInt())
    Column(modifier.width(width)) {
        Box(
            Modifier
                .size(width, height)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(palette.base))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            if (image != null) Image(image, contentDescription = style.label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            AppsOverlay(where, Modifier.fillMaxSize())
        }
        if (showLabel) {
            val madeFor = isMadeFor(style, where.layout)
            Text(
                style.label,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = if (madeFor) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (madeFor) {
                Text("For ${layoutName(where.layout)}", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
            }
        }
    }
}

private fun layoutName(layout: HomeLayout) = when (layout) {
    HomeLayout.ARC -> "Arc"
    HomeLayout.COLUMN -> "Column"
    HomeLayout.ROW -> "Row"
}

/** Every wallpaper style in the current accent, the ones made for the current layout first. Tap one to set it. */
@Composable
fun WallpaperGallery(settings: LauncherSettings, accent: Color, modifier: Modifier = Modifier) {
    val palette = remember(accent) { WallpaperPalette.from(accent.toArgb()) }
    val where = WallpaperLayout.of(settings)
    var chosen by remember { mutableStateOf<WallpaperStyle?>(null) }
    LazyRow(
        modifier,
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(suggestedWallpapers(settings.homeLayout), key = { it.name }) { style ->
            WallpaperCard(style, palette, where, width = 92.dp, onClick = { chosen = style })
        }
    }
    chosen?.let { style -> ApplyWallpaperDialog(style, palette, where) { chosen = null } }
}

/** A bigger look at one wallpaper, with where to put it. */
@Composable
fun ApplyWallpaperDialog(style: WallpaperStyle, palette: WallpaperPalette, where: WallpaperLayout, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun apply(lockToo: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = applyWallpaper(context, style, palette, where, lockToo)
            Toast.makeText(context, if (ok) "Wallpaper set" else "Couldn't set the wallpaper", Toast.LENGTH_SHORT).show()
            busy = false
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = SheetColor,
        title = { Text(style.label, color = Color.White) },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                WallpaperCard(style, palette, where, width = 150.dp, onClick = null, showLabel = false)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { apply(lockToo = false) }, enabled = !busy) { Text("Home screen") }
                TextButton(onClick = { apply(lockToo = true) }, enabled = !busy) { Text("Home + lock") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}

/** The home menu's wallpaper sheet: matching wallpapers, or the phone's own picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WallpaperSheet(settings: LauncherSettings, accent: Color, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(
                "Wallpapers to match",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Text(
                "Drawn in your accent color, with room left for your apps",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
            )
            WallpaperGallery(settings, accent)
            Box(Modifier.height(8.dp))
            SheetRow("Choose your own", Icons.Default.Add) {
                onDismiss()
                runCatching {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
                }
            }
        }
    }
}
