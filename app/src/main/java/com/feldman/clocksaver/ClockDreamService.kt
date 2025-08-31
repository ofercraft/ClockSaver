package com.feldman.clocksaver

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.BatteryManager
import android.service.dreams.DreamService
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.cos
import kotlin.math.sin

// ---------- DataStore ----------
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.PaintingStyle.Companion.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlin.math.PI

val Context.dataStore by preferencesDataStore("clock_prefs")
object Prefs {
    val STYLE = intPreferencesKey("style")                  // 0 = digital, 1 = analog
    val WIRELESS_ONLY = booleanPreferencesKey("wireless")   // only run on Qi
    val ROTATION_MODE = intPreferencesKey("rotation_mode")  // 0 = Auto, 1 = Portrait, 2 = Landscape
    val BG_COLOR = intPreferencesKey("bg_color")            // ARGB int (default black)
    val TEXT_COLOR = intPreferencesKey("text_color")        // ARGB int (default white)
    val FONT_WEIGHT = intPreferencesKey("font_weight")      // 100..900 (default 400)
    val TEXT_SIZE_SP = intPreferencesKey("text_size_sp")    // 16..120 (default 64)
    val FONT_ID = intPreferencesKey("font_id")             // 0..N (default 0)
    val SHOW_SECONDS = booleanPreferencesKey("show_seconds")         // default true
    val MULTICOLOR_DIGITS = booleanPreferencesKey("multicolor")      // default false
    val ROTATE_CHARS = booleanPreferencesKey("rotate_chars")   // default false
    val TILT_ANIMATED = booleanPreferencesKey("tilt_animated")   //breathing animation
    val ANIM_INTENSITY = intPreferencesKey("anim_intensity") // percent 0..200, default 100
    val ANIM_SPEED     = intPreferencesKey("anim_speed")     // percent 50..300, default 100
    val SCALE_PERCENT = intPreferencesKey("scale_percent")
}

data class FontOption(
    val id: Int,
    val label: String,
    val family: FontFamily,
    val isTall: Boolean,
    val info: String
)
private val STANDBY_COLORS = listOf(
    Color(0xFFFF3B30), // red
    Color(0xFFFF9500), // orange
    Color(0xFFFFCC00), // yellow
    Color(0xFF34C759), // green
    Color(0xFF30B0C7), // teal
    Color(0xFF007AFF), // blue
    Color(0xFFAF52DE), // purple
    Color(0xFFFF2D55)  // pink
)
@Composable
private fun rememberGoogleFontProvider(): GoogleFont.Provider {
    val ctx = LocalContext.current
    return remember {
        GoogleFont.Provider(
            providerAuthority = "com.google.android.gms.fonts",
            providerPackage = "com.google.android.gms",
            certificates = R.array.com_google_android_gms_fonts_certs
        )
    }
}

private fun gf(name: String, provider: GoogleFont.Provider, weights: List<FontWeight> = listOf(FontWeight.Normal, FontWeight.Bold)): FontFamily {
    val family = weights.map { w -> Font(googleFont = GoogleFont(name), fontProvider = provider, weight = w) }
    return FontFamily(family)
}

/** Mix of default + tall condensed faces */
@Composable
fun rememberFontOptions(): List<FontOption> {
    val provider = rememberGoogleFontProvider()
    return remember(provider) {
        listOf(
            FontOption(0, "System Sans", FontFamily.SansSerif, isTall = false, info = "normal"),
            FontOption(1, "Monospace",   FontFamily.Monospace, isTall = false, info = "normal"),

            // “Tall” condensed picks (excellent for clocks):
            FontOption(2, "Teko", gf("Teko", provider), isTall = true, info = "tall, pixelated"),
            FontOption(3, "Oswald", gf("Oswald", provider), isTall = true, info = "tall"),
            FontOption(4, "Bebas Neue", gf("Bebas Neue", provider), isTall = true, info = "tall"),
            FontOption(5, "Roboto Condensed", gf("Roboto Condensed", provider), isTall = true, info = "tall"),
            FontOption(6, "Anton", gf("Anton", provider), isTall = true, info = "bold"),
            FontOption(7, "Oi", gf("Oi", provider), isTall = true, info = "extra bold"),
            FontOption(8, "Stint Ultra Condensed", gf("Stint Ultra Condensed", provider), isTall = true, info = "thin"),
            FontOption(9, "Baloo 2", gf("Baloo 2", provider), isTall = false, info = "round"),
            FontOption(10, "Fredoka", gf("Fredoka", provider), isTall = false, info = "round"),
            FontOption(11, "Titan One", gf("Titan One", provider), isTall = false, info = "bold, round"),
            FontOption(12, "Jua", gf("Jua", provider), isTall = false, info = "round"),

            )
    }
}

private object DreamRuntime {
    @Volatile var isPreview: Boolean = false
}
// ---------- DreamService host ----------

private fun DreamService.isInPreviewModeSafe(): Boolean {
    return try {
        val m = DreamService::class.java.getMethod("isPreviewMode")
        (m.invoke(this) as? Boolean) ?: true
    } catch (_: Throwable) {
        true
    }
}
private const val BASE_TILT_DEG = 4f       // small, classy tilt
private const val WAVE_AMPLITUDE_DEG = 1f  // subtle motion on top
private const val WAVE_PERIOD_MS = 8000      // slow, “breathing” vibe
const val REQUEST_PICK_APPWIDGET = 1
const val REQUEST_CREATE_APPWIDGET = 2
private const val APPWIDGET_HOST_ID = 1024
class ClockDreamService : DreamService(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    lateinit var appWidgetHost: AppWidgetHost
    lateinit var appWidgetManager: AppWidgetManager

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true


        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, APPWIDGET_HOST_ID) // any int you pick
        appWidgetHost.startListening()

        val inPreview = isInPreviewModeSafe()
        DreamRuntime.isPreview = inPreview
        val rotationMode = runBlocking {
            applicationContext.dataStore.data
                .map { RotationMode.from(it[Prefs.ROTATION_MODE] ?: 0) }
                .first()
        }

        // Only try to orient the dream when not in the Settings preview
        if (!inPreview) {
            val lp = window?.attributes
            lp?.screenOrientation = when (rotationMode) {
                RotationMode.Auto      -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                RotationMode.Portrait  -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                RotationMode.Landscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            if (lp != null) window?.attributes = lp
        }
        // Enforce "wireless only" only when NOT previewing
        val wirelessOnly = runBlocking {
            applicationContext.dataStore.data.map { it[Prefs.WIRELESS_ONLY] ?: true }.first()
        }
        if (!inPreview && wirelessOnly && !isWirelessCharging()) {
            finish()
            return
        }

        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED

        val root = FrameLayout(this).apply {
            setViewTreeLifecycleOwner(this@ClockDreamService)
            setViewTreeSavedStateRegistryOwner(this@ClockDreamService)
        }
        val composeView = ComposeView(this).apply { setContent { ClockScreensaver() } }
        root.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        appWidgetHost.stopListening()
        val state = lifecycleRegistry.currentState
        if (state.isAtLeast(Lifecycle.State.CREATED) && state != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }
    }

    private fun isWirelessCharging(): Boolean {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0
    }
}
private fun clamp01(v: Float) = v.coerceIn(0f, 1f)

/** Build N pleasant variations from a base color by shifting hue/sat/light slightly. */
private fun derivedPalette(base: Color, count: Int): List<Color> {
    val baseHsl = FloatArray(3)
    ColorUtils.colorToHSL(base.toArgb(), baseHsl)

    // if base is near gray, bump saturation so variations are visible
    if (baseHsl[1] < 0.25f) baseHsl[1] = 0.25f

    // Nice, subtle hue offsets (degrees). Will cycle if count > offsets.size.
    val hueOffsets = floatArrayOf(-22f, -10f, 0f, 14f, 26f, 38f, -34f, 18f)

    return List(maxOf(1, count)) { i ->
        val h = (baseHsl[0] + hueOffsets[i % hueOffsets.size] + 360f) % 360f
        val s = clamp01(baseHsl[1] * (0.95f + 0.12f * ((i % 3) - 1)))   // ± saturation
        val l = clamp01(baseHsl[2] * (0.96f - 0.08f * (i % 2)))         // slight lightness swing
        val out = floatArrayOf(h, s, l)
        Color(ColorUtils.HSLToColor(out))
    }
}

/** Rotation pattern (degrees) for a playful look. */
private val ROTATION_PATTERN = floatArrayOf(-8f, 0f, 6f, -4f, 8f, -6f, 3f, 0f)

// ---------- Settings ----------


enum class ClockStyle(val id: Int) { Digital(0), Analog(1);
    companion object { fun from(id: Int) = entries.firstOrNull { it.id == id } ?: Digital }
}
enum class RotationMode(val id: Int) { Auto(0), Portrait(1), Landscape(2);
    companion object { fun from(id: Int) = entries.firstOrNull { it.id == id } ?: Auto }
}

// ---------- Compose UI (dream) ----------
//
//@Composable
//fun ClockScreensaver1() {
//    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 }) // 2 pages: Clock + Edit
//
//    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
//        when (page) {
//            0 -> ClockPage() // existing clock (digital/analog)
//            1 -> EditPage()  // new edit screen
//        }
//    }
//}
@Composable
fun ClockScreensaver() {
    val ctx = LocalContext.current

    val scalePercent by ctx.dataStore.data.map { it[Prefs.SCALE_PERCENT] ?: 100 }
        .collectAsState(initial = 100)
    val userScale = (scalePercent.coerceIn(0, 100)) / 100f


    val style by ctx.dataStore.data.map { ClockStyle.from(it[Prefs.STYLE] ?: 0) }
        .collectAsState(initial = ClockStyle.Digital)

    val rotationPref by ctx.dataStore.data.map { RotationMode.from(it[Prefs.ROTATION_MODE] ?: 0) }
        .collectAsState(initial = RotationMode.Auto)

    val bgColor by ctx.dataStore.data.map { (it[Prefs.BG_COLOR] ?: 0xFF000000.toInt()).toComposeColor() }
        .collectAsState(initial = Color.Black)

    val textColor by ctx.dataStore.data.map { (it[Prefs.TEXT_COLOR] ?: 0xFFFFFFFF.toInt()).toComposeColor() }
        .collectAsState(initial = Color.White)

    val fontWeightVal by ctx.dataStore.data.map { it[Prefs.FONT_WEIGHT] ?: 400 }
        .collectAsState(initial = 400)

    val textSizeSp by ctx.dataStore.data.map { it[Prefs.TEXT_SIZE_SP] ?: 64 }
        .collectAsState(initial = 64)

    val scheme = UiColors(
        background = bgColor,
        primary = textColor,
        secondary = textColor,
        surfaceVariant = blend(bgColor, Color.White, 0.15f) // subtle dial/background contrast
    )
    val fontId by ctx.dataStore.data.map { it[Prefs.FONT_ID] ?: 0 }.collectAsState(initial = 0)
    val fontOptions = rememberFontOptions()
    val selectedFont = fontOptions.firstOrNull { it.id == fontId }?.family ?: FontFamily.SansSerif
    val showSeconds by ctx.dataStore.data
        .map { it[Prefs.SHOW_SECONDS] ?: true }
        .collectAsState(initial = true)
    val multicolorDigits by ctx.dataStore.data.map { it[Prefs.MULTICOLOR_DIGITS] ?: false }.collectAsState(initial = false)
    val rotateChars by ctx.dataStore.data.map { it[Prefs.ROTATE_CHARS] ?: false }.collectAsState(initial = false)
    val tiltAnimated by ctx.dataStore.data.map { it[Prefs.TILT_ANIMATED] ?: false }.collectAsState(initial = false)
    val animIntensity by ctx.dataStore.data.map { it[Prefs.ANIM_INTENSITY] ?: 100 }.collectAsState(initial = 100)
    val animSpeed by ctx.dataStore.data.map { it[Prefs.ANIM_SPEED] ?: 100 }.collectAsState(initial = 100)


    var time by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = LocalTime.now()
            kotlinx.coroutines.delay(1000)
        }
    }


    val scope = rememberCoroutineScope()
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight

        val rotation = when {
            rotationPref == RotationMode.Portrait  && w > h -> -90f
            rotationPref == RotationMode.Landscape && w < h ->  90f
            else -> 0f
        }

        // When rotating, let the child lay out as if width/height were swapped.
        val rotating = rotation != 0f
        val childConstraints = if (!rotating) {
            constraints
        } else {
            Constraints(
                minWidth = 0, // don't force exact; allow content to size naturally
                minHeight = 0,
                maxWidth = h,
                maxHeight = w
            )
        }

        val placeables = subcompose("dream") {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (style) {
                    ClockStyle.Digital -> DigitalClock(
                        time, scheme, fontWeightVal, textSizeSp, selectedFont,
                        showSeconds = showSeconds,
                        multicolor = multicolorDigits,
                        rotateChars = rotateChars,
                        tiltAnimated = tiltAnimated,
                        intensityPercent = animIntensity,
                        speedPercent = animSpeed,
                        userScale = userScale
                    )
                    ClockStyle.Analog  -> AnalogClock(time, scheme)
                }
//                Spacer(
//                    Modifier
//                        .matchParentSize()
//                        .background(Color.Transparent)
//                        .clickable {
//                            val next = if (style == ClockStyle.Digital) ClockStyle.Analog else ClockStyle.Digital
//                            scope.launch { ctx.dataStore.edit { it[Prefs.STYLE] = next.id } }
//                        }
//                )
            }
        }.map { it.measure(childConstraints) }

        val childW = placeables.maxOf { it.width }
        val childH = placeables.maxOf { it.height }

        // ✅ Correct scale: use swapped sides when rotated 90°
        val scale = when {
            !rotating -> 1f
            else -> kotlin.math.min(
                w / childH.toFloat(),    // <- width vs childH after rotation
                h / childW.toFloat()     // <- height vs childW after rotation
            )
        }

        layout(w, h) {
            val cx = w / 2
            val cy = h / 2
            placeables.forEach { p ->
                val left = cx - p.width / 2
                val top  = cy - p.height / 2
                p.placeWithLayer(left, top) {
                    rotationZ = rotation
                    scaleX = scale * userScale
                    scaleY = scale * userScale
                    transformOrigin = TransformOrigin.Center
                }
            }
        }
    }

}

@Composable
fun DigitalClock(
    time: LocalTime,
    scheme: UiColors,
    weight: Int,
    sizeSp: Int,
    fontFamily: FontFamily,
    showSeconds: Boolean,
    multicolor: Boolean,
    rotateChars: Boolean,
    tiltAnimated: Boolean,
    intensityPercent: Int,
    speedPercent: Int,
    userScale: Float
) {
    val pattern = if (showSeconds) "HH:mm:ss" else "HH:mm"
    val display = time.format(DateTimeFormatter.ofPattern(pattern))
    val intensityScale = intensityPercent.coerceIn(0, 200) / 100f
    val speedScale = speedPercent.coerceIn(50, 300) / 100f

    val baseTiltDeg = BASE_TILT_DEG * intensityScale
    val waveAmpDeg  = WAVE_AMPLITUDE_DEG * intensityScale
    val periodMs    = (WAVE_PERIOD_MS / speedScale).toInt().coerceIn(400, 60000)

    // --- simple path: one BasicText, centered, no forced width ---
    if (!multicolor && !rotateChars) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
//                BasicText(
//                    text = display,
//                    style = TextStyle(
//                        fontFamily = fontFamily,
//                        fontWeight = FontWeight(weight.coerceIn(100, 900)),
//                        fontSize = sizeSp.coerceIn(16, 1000).sp,
//                        platformStyle = PlatformTextStyle(includeFontPadding = true),
//                        color = scheme.primary,
//                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
//                    ),
//                    maxLines = 1,
//                    overflow = TextOverflow.Clip,
//                    autoSize = TextAutoSize.StepBased(
//                        minFontSize = 8.sp,
//                        maxFontSize = 2000.sp,
//                        stepSize = 1.sp
//                    ),
//
//                    modifier = Modifier.fillMaxWidth()
//                )

                Text(
                    text = display,
                    style = TextStyle(
                        fontFamily = fontFamily,
                        color = scheme.primary,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 8.sp,
                        maxFontSize = 2000.sp,
                        stepSize = 1.sp
                    ),
                    overflow = TextOverflow.Clip,
                )
            }
        }
        return
    }

    // --- per-char path: compute one fitted size, keep the row intrinsic & centered ---
    val palette = derivedPalette(scheme.primary, display.length)

    val tiltTransition = if (tiltAnimated) rememberInfiniteTransition(label = "tilt") else null
    val phase by (tiltTransition?.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(periodMs, easing = LinearEasing)),
        label = "phase"
    ) ?: remember { mutableStateOf(0f) })

    // spacing between characters (0.dp = max width usage)
    val interCharPadding = 0.dp

    BoxWithConstraints(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val density = LocalDensity.current
        val maxWpx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }
        val maxHpx = with(density) { maxHeight.toPx().toInt().coerceAtLeast(1) }
        val extraBetweenCharsPx = with(density) { interCharPadding.toPx().toInt() } * (display.length - 1)

        val fittedSp by rememberFittedSingleLineSize(
            text = display,
            maxWidthPx = maxWpx,
            maxHeightPx = maxHpx,
            fontFamily = fontFamily,
            fontWeight = FontWeight(weight.coerceIn(100, 900)),
            extraHorizontalPx = extraBetweenCharsPx
        )
        val isPortrait = maxHpx > maxWpx

        val baseSp = fittedSp
        val adjustedSp = if (isPortrait) {
            baseSp / display.length
        } else {
            baseSp
        }
        val finalSp = (adjustedSp * userScale)
        Row( // intrinsic width; we center the whole row via the Box above
            horizontalArrangement = Arrangement.Center
        ) {
            var logicalIndex = 0
            display.forEachIndexed { idx, ch ->
                val isColon = ch == ':'
                val color = if (multicolor) palette[idx % palette.size] else scheme.primary

                val staticTilt = if (rotateChars && !isColon) {
                    val sign = if (logicalIndex % 2 == 0) -1f else 1f
                    sign * baseTiltDeg
                } else 0f
                val waveTilt = if (tiltAnimated && !isColon) {
                    (kotlin.math.sin(phase + logicalIndex * 0.7f) * waveAmpDeg).toFloat()
                } else 0f
                if (!isColon) logicalIndex++

                Text(
                    text = ch.toString(),
                    fontSize = finalSp,
                    fontWeight = FontWeight(weight.coerceIn(100, 900)),
                    fontFamily = fontFamily,
                    color = if (isColon) color.copy(alpha = 0.75f) else color,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    style = LocalTextStyle.current.copy(
                        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                    ),
                    modifier = Modifier
                        .alignByBaseline()
                        .graphicsLayer {
                            rotationZ = staticTilt + waveTilt
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                )
            }
        }
    }
}




@Composable
fun AnalogClock(
    time: LocalTime,
    scheme: UiColors,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 260.dp
) {
    // Smooth seconds sweep (resets each second update)
    val sweep by rememberInfiniteTransition(label = "secSweep")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
            label = "sec"
        )

    Canvas(modifier = modifier.size(sizeDp)) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        fun toRad(deg: Float) = ((deg - 90f) * PI / 180f).toFloat()
        fun pointAt(angleDeg: Float, length: Float): Offset {
            val r = toRad(angleDeg)
            return Offset(center.x + cos(r) * length, center.y + sin(r) * length)
        }

        // Colors & strokes
        val dialColor = scheme.surfaceVariant
        val tickColor = scheme.primary.copy(alpha = 0.25f)
        val majorTickColor = scheme.primary.copy(alpha = 0.55f)
        val hourMinColor = scheme.primary
        val secondColor = scheme.secondary

        val ring = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
        val minorTickStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        val majorTickStroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)

        // Dial background & outer ring
        drawCircle(color = dialColor, radius = radius)
        drawCircle(color = hourMinColor.copy(alpha = 0.15f), radius = radius - 3.dp.toPx(), style = ring)

        // Minute (60) / Hour (12) ticks
        val outer = radius - 10.dp.toPx()
        val minorLen = 10.dp.toPx()
        val majorLen = 18.dp.toPx()
        for (i in 0 until 60) {
            val angle = i * 6f
            val isMajor = i % 5 == 0
            val start = outer - if (isMajor) majorLen else minorLen
            val p1 = pointAt(angle, start)
            val p2 = pointAt(angle, outer)
            drawLine(
                color = if (isMajor) majorTickColor else tickColor,
                start = p1,
                end = p2,
                strokeWidth = if (isMajor) majorTickStroke.width else minorTickStroke.width,
                cap = StrokeCap.Round
            )
        }

        // Angles with smooth second contribution
        val sec = time.second + sweep
        val secAngle = (sec / 60f) * 360f
        val minAngle = ((time.minute + sec / 60f) / 60f) * 360f
        val hourAngle = (((time.hour % 12) + (time.minute / 60f) + (sec / 3600f)) / 12f) * 360f

        // Hands (rounded caps)
        val hourLen = radius * 0.52f
        val minLen = radius * 0.74f
        val secLen = radius * 0.86f

        // Hour hand
        drawLine(
            color = hourMinColor,
            start = center,
            end = pointAt(hourAngle, hourLen),
            strokeWidth = 8.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Minute hand
        drawLine(
            color = hourMinColor,
            start = center,
            end = pointAt(minAngle, minLen),
            strokeWidth = 6.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Second hand with counterweight
        val secEnd = pointAt(secAngle, secLen)
        val counterLen = radius * 0.18f
        val secBack = pointAt(secAngle + 180f, counterLen)
        drawLine(
            color = secondColor,
            start = secBack,
            end = secEnd,
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        // Counterweight dot
        drawCircle(color = secondColor, radius = 3.5.dp.toPx(), center = secBack)

        // Center pin
        drawCircle(color = hourMinColor, radius = 4.5.dp.toPx(), center = center)
        drawCircle(color = scheme.background, radius = 2.dp.toPx(), center = center)
    }
}

data class UiColors(val background: Color, val primary: Color, val secondary: Color, val surfaceVariant: Color)

private fun blend(a: Color, b: Color, ratio: Float): Color {
    val r = ratio.coerceIn(0f, 1f)
    val inv = 1f - r
    return Color(
        red = a.red * inv + b.red * r,
        green = a.green * inv + b.green * r,
        blue = a.blue * inv + b.blue * r,
        alpha = a.alpha * inv + b.alpha * r
    )
}

fun Int.toComposeColor(): Color {
    val a = (this shr 24 and 0xFF) / 255f
    val r = (this shr 16 and 0xFF) / 255f
    val g = (this shr 8 and 0xFF) / 255f
    val b = (this and 0xFF) / 255f
    return Color(r, g, b, a)
}
@Composable
fun rememberFittedSingleLineSize(
    text: String,
    maxWidthPx: Int,
    maxHeightPx: Int,
    fontFamily: FontFamily,
    fontWeight: FontWeight,
    minSp: Float = 8f,
    maxSp: Float = 1000f,
    extraHorizontalPx: Int = 0
): State<TextUnit> {
    val measurer = rememberTextMeasurer()
    val fitted = remember { mutableStateOf(minSp.sp) }

    LaunchedEffect(text, maxWidthPx, maxHeightPx, fontFamily, fontWeight, extraHorizontalPx) {
        var lo = minSp
        var hi = maxSp
        var best = minSp
        repeat(18) {
            val mid = (lo + hi) / 2f
            val layout = measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(
                    fontSize = mid.sp,
                    fontFamily = fontFamily,
                    fontWeight = fontWeight,
                    platformStyle = PlatformTextStyle(includeFontPadding = false) // important
                ),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                constraints = Constraints(maxWidth = maxWidthPx)
            )

            val totalW = layout.size.width + extraHorizontalPx
            val textHeight = layout.size.height
            val fits = totalW <= maxWidthPx && textHeight <= maxHeightPx

            if (fits) {
                best = mid
                lo = mid + 0.5f
            } else {
                hi = mid - 0.5f
            }
        }
        fitted.value = best.sp
    }
    return fitted
}
