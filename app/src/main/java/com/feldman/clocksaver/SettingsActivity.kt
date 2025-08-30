package com.feldman.clocksaver

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.edit
import com.feldman.clocksaver.theme.ui.ClockSaverTheme
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

class SettingsActivity : ComponentActivity() {

    companion object {
        private const val APPWIDGET_HOST_ID = 1024
        private const val REQ_PICK = 1
        private const val REQ_BIND = 2
        private const val REQ_CONFIGURE = 3
    }

    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: AppWidgetHost

    private var pendingAppWidgetId: Int? = null
    private val widgetIds = mutableStateListOf<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR

        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = AppWidgetHost(this, APPWIDGET_HOST_ID)
        appWidgetHost.startListening()
        logInstalledProviders()
        setContent {
            ClockSaverTheme {
                SettingsRoot(
                    activity = this,
                    appWidgetHost = appWidgetHost,
                    appWidgetManager = appWidgetManager,
                    widgetIds = widgetIds
                )
            }
        }
    }

    fun startPickWidget() {
        pendingAppWidgetId = appWidgetHost.allocateAppWidgetId()

        val pick = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingAppWidgetId)
            // Some implementations expect these present (even if empty)
            putParcelableArrayListExtra(AppWidgetManager.EXTRA_CUSTOM_INFO, arrayListOf())
            putParcelableArrayListExtra(AppWidgetManager.EXTRA_CUSTOM_EXTRAS, arrayListOf())
        }

        if (packageManager.resolveActivity(pick, 0) == null) {
            // Toast.makeText(this, "No widget picker available on this device", Toast.LENGTH_LONG).show()
            return
        }

        startActivityForResult(pick, REQ_PICK)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        Log.d(
            "Widgets",
            "onActivityResult rc=$requestCode result=$resultCode dataHasId=${data?.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID)}"
        )

        super.onActivityResult(requestCode, resultCode, data)

        when (requestCode) {
            REQ_PICK -> {
                if (resultCode != RESULT_OK) {
                    // user backed out of picker
                    val maybeId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: pendingAppWidgetId
                    if (maybeId != null && maybeId != -1) cleanupAppWidgetId(maybeId)
                    return
                }

                val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    ?: pendingAppWidgetId ?: return
                val info = appWidgetManager.getAppWidgetInfo(id) ?: run { cleanupAppWidgetId(id); return }
                if (!isProviderInstalled(info)) { cleanupAppWidgetId(id); return }

                val opts = defaultOptionsFor(info)
                val bound = try {
                    appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider, opts)
                } catch (_: NoSuchMethodError) {
                    appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider)
                }

                if (!bound) {
                    startActivityForResult(
                        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                            putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, opts)
                        },
                        REQ_BIND
                    )
                } else {
                    // Bound immediately → push options and configure if needed
                    proceedAfterBound(id, info, opts)
                }
            }

            REQ_BIND -> {
                if (resultCode != RESULT_OK) {
                    // User denied bind permission
                    val maybeId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: pendingAppWidgetId
                    if (maybeId != null && maybeId != -1) cleanupAppWidgetId(maybeId)
                    return
                }

                val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    ?: pendingAppWidgetId ?: return
                val info = appWidgetManager.getAppWidgetInfo(id)
                if (info == null || !isProviderInstalled(info)) { cleanupAppWidgetId(id); return }

                val opts = defaultOptionsFor(info)
                proceedAfterBound(id, info, opts)
            }

            REQ_CONFIGURE -> {
                // Many providers headless-configure or incorrectly return RESULT_CANCELED.
                val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    ?: pendingAppWidgetId ?: return

                val info = appWidgetManager.getAppWidgetInfo(id)
                if (info == null) {
                    // If the ID no longer resolves, discard it.
                    cleanupAppWidgetId(id)
                    return
                }

                // Consider config done regardless of resultCode as long as info is still valid.
                finishAdd(id, info)
            }
        }
    }

    private fun proceedAfterBound(id: Int, info: AppWidgetProviderInfo, opts: Bundle) {
        // Give providers host category + size before config
        appWidgetManager.updateAppWidgetOptions(id, opts)

        if (info.configure != null) {
            startConfigure(id, info, opts)
        } else {
            finishAdd(id, info, opts)
        }
    }

    private fun startConfigure(appWidgetId: Int, info: AppWidgetProviderInfo, opts: Bundle) {
        // Ensure provider sees realistic options before config opens
        appWidgetManager.updateAppWidgetOptions(appWidgetId, opts)

        try {
            // Modern API (compile SDK expects this 5-arg overload)
            appWidgetHost.startAppWidgetConfigureActivityForResult(
                this,              // Activity
                appWidgetId,
                0,                 // intentFlags
                REQ_CONFIGURE,     // requestCode
                opts               // options Bundle
            )
        } catch (_: NoSuchMethodError) {
            // Very old runtime that lacks the 5-arg overload → explicit intent fallback
            val explicit = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setComponent(info.configure)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, opts)
            startActivityForResult(explicit, REQ_CONFIGURE)
        } catch (_: android.content.ActivityNotFoundException) {
            // Provider declared configure but no Activity available → just finish add
            finishAdd(appWidgetId, info, opts)
        }
    }

    private fun finishAdd(
        appWidgetId: Int,
        info: AppWidgetProviderInfo,
        opts: Bundle = defaultOptionsFor(info)
    ) {
        appWidgetManager.updateAppWidgetOptions(appWidgetId, opts)
        if (!widgetIds.contains(appWidgetId)) widgetIds.add(appWidgetId)
        try {
            appWidgetHost.createView(this, appWidgetId, info).apply {
                setAppWidget(appWidgetId, info)
            }
        } catch (_: Throwable) {
            // Some providers may throw if view can't be created yet; we still keep the ID
        }
        pendingAppWidgetId = null
    }

    private fun isProviderInstalled(info: AppWidgetProviderInfo): Boolean =
        runCatching { packageManager.getApplicationInfo(info.provider.packageName, 0) }.isSuccess

    private fun cleanupAppWidgetId(appWidgetId: Int) {
        try { appWidgetHost.deleteAppWidgetId(appWidgetId) } catch (_: Exception) {}
        if (pendingAppWidgetId == appWidgetId) pendingAppWidgetId = null
    }

    override fun onDestroy() {
        super.onDestroy()
        appWidgetHost.stopListening()
    }

    private fun installedProviders(): List<AppWidgetProviderInfo> =
        appWidgetManager.getInstalledProviders().filter { isProviderInstalled(it) }

    private fun defaultOptionsFor(info: AppWidgetProviderInfo): Bundle {
        val minW = maxOf(info.minWidth, 180)   // dp (these fields are already in dp)
        val minH = maxOf(info.minHeight, 120)

        return Bundle().apply {
            // Third-party hosts should declare "home screen" category for most widgets
            putInt(
                AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            )
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,  minW)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minH)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,  minW * 2)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH * 2)
        }
    }

    private fun logInstalledProviders(tag: String = "Widgets") {
        val list = installedProviders()
        if (list.isEmpty()) {
            Log.w(tag, "No installed widget providers on this device/emulator.")
        } else {
            list.forEachIndexed { i, p ->
                Log.d(tag, "[$i] ${p.loadLabel(packageManager)}  -> ${p.provider}")
            }
        }
    }

    /** Programmatic add that skips the picker and binds a specific installed provider. */
    fun addProviderDirect(info: AppWidgetProviderInfo) {
        val id = appWidgetHost.allocateAppWidgetId()
        val opts = defaultOptionsFor(info)
        val bound = try {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider, opts)
        } catch (_: NoSuchMethodError) {
            appWidgetManager.bindAppWidgetIdIfAllowed(id, info.provider)
        }

        if (!bound) {
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, opts)
                },
                REQ_BIND
            )
            return
        }

        proceedAfterBound(id, info, opts)
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ClockStylePicker(
    style: ClockStyle,
    onStyleChange: (ClockStyle) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(
            ButtonGroupDefaults.ConnectedSpaceBetween
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToggleButton(
            checked = style == ClockStyle.Digital,
            onCheckedChange = { if (it) onStyleChange(ClockStyle.Digital) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes()
        ) {
            Icon(painterResource(R.drawable.ic_digital_clock), null)
            Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
            Text("Digital")
        }

        ToggleButton(
            checked = style == ClockStyle.Analog,
            onCheckedChange = { if (it) onStyleChange(ClockStyle.Analog) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes()
        ) {
            Icon(painterResource(R.drawable.ic_analog_clock), null)
            Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
            Text("Analog")
        }
    }
}

@Composable
fun SettingsRoot(
    activity: Activity,
    appWidgetHost: AppWidgetHost,
    appWidgetManager: AppWidgetManager,
    widgetIds: SnapshotStateList<Int>
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })

    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
        when (page) {
            0 -> SettingsScreenOnlyPrefs() // your big prefs screen, no FAB for widgets here
            1 -> EditPage(activity, appWidgetHost, appWidgetManager, widgetIds) // ⬅️ show widgets here
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreenOnlyPrefs() {
    val ctx = LocalContext.current
    val style by ctx.dataStore.data.map { ClockStyle.from(it[Prefs.STYLE] ?: 0) }
        .collectAsState(initial = ClockStyle.Digital)
    val wirelessOnly by ctx.dataStore.data.map { it[Prefs.WIRELESS_ONLY] ?: true }
        .collectAsState(initial = true)
    val rotation by ctx.dataStore.data.map { RotationMode.from(it[Prefs.ROTATION_MODE] ?: 0) }
        .collectAsState(initial = RotationMode.Auto)
    val bgColor by ctx.dataStore.data.map { (it[Prefs.BG_COLOR] ?: 0xFF000000.toInt()).toComposeColor() }
        .collectAsState(initial = Color.Black)
    val textColor by ctx.dataStore.data.map { (it[Prefs.TEXT_COLOR] ?: 0xFFFFFFFF.toInt()).toComposeColor() }
        .collectAsState(initial = Color.White)
    val fontWeightVal by ctx.dataStore.data.map { it[Prefs.FONT_WEIGHT] ?: 400 }
        .collectAsState(initial = 400)
    val textSizeSp by ctx.dataStore.data.map { it[Prefs.TEXT_SIZE_SP] ?: 64 }
        .collectAsState(initial = 64)
    val fontId by ctx.dataStore.data.map { it[Prefs.FONT_ID] ?: 0 }.collectAsState(initial = 0)
    val fontOptions = rememberFontOptions()
    val showSeconds by ctx.dataStore.data.map { it[Prefs.SHOW_SECONDS] ?: true }
        .collectAsState(initial = true)
    val multicolorDigits by ctx.dataStore.data.map { it[Prefs.MULTICOLOR_DIGITS] ?: false }
        .collectAsState(initial = false)
    val rotateChars by ctx.dataStore.data.map { it[Prefs.ROTATE_CHARS] ?: false }.collectAsState(initial = false)
    val tiltAnimated by ctx.dataStore.data.map { it[Prefs.TILT_ANIMATED] ?: false }.collectAsState(initial = false)
    val animIntensity by ctx.dataStore.data
        .map { it[Prefs.ANIM_INTENSITY] ?: 100 }
        .collectAsState(initial = 100)
    val animSpeed by ctx.dataStore.data
        .map { it[Prefs.ANIM_SPEED] ?: 100 }
        .collectAsState(initial = 100)
    println(style)
    println(style)
    println(style)
    println(style)
    println(style)
    println(style)
    println(style)

    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    Scaffold(
        floatingActionButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExtendedFloatingActionButton(
                    onClick = { ctx.startActivity(Intent(ctx, PreviewActivity::class.java)) },
                    icon = { Icon(Icons.Filled.Visibility, contentDescription = "Preview") },
                    text = { Text("Preview") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            ActionRow(spacing = 8.dp) {
                addText(
                    text = "Clocksaver Settings",
                    fontSize = 24,
                    style = MaterialTheme.typography.titleLarge,
                    align = TextAlign.Center,
                    weight = FontWeight.Bold
                )
            }
            // Style
            SectionTitle("Clock style")

            val styleState = remember { mutableStateOf(ClockStyle.Digital) }
            LaunchedEffect(style) { style.let { styleState.value = it } }

            ActionRow {
                addSegmentedToggleGroup(
                    state = styleState,  // ← pass the MutableState
                    SegmentedOption(ClockStyle.Digital, "Digital", R.drawable.ic_digital_clock),
                    SegmentedOption(ClockStyle.Analog,  "Analog",  R.drawable.ic_analog_clock),
                    onSelectedChange = { newStyle ->
                        scope.launch { ctx.dataStore.edit { it[Prefs.STYLE] = newStyle.id } }
                    }
                )
            }


            // Rotation (applies to screensaver only)
            SectionTitle("Rotation (screensaver)")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadioItem("Auto", rotation == RotationMode.Auto) {
                    scope.launch { ctx.dataStore.edit { it[Prefs.ROTATION_MODE] = RotationMode.Auto.id } }
                }
                RadioItem("Vertical", rotation == RotationMode.Portrait) {
                    scope.launch { ctx.dataStore.edit { it[Prefs.ROTATION_MODE] = RotationMode.Portrait.id } }
                }
                RadioItem("Horizontal", rotation == RotationMode.Landscape) {
                    scope.launch { ctx.dataStore.edit { it[Prefs.ROTATION_MODE] = RotationMode.Landscape.id } }
                }
            }
            Text(
                "Settings screen stays auto-rotate. The dream rotates its content to match this preference.",
                fontSize = 12.sp, color = Color.Gray
            )

            // Background color
            SectionTitle("Background color")
            ColorGrid(
                colors = BG_SWATCHES,
                selected = bgColor,
                onSelect = { c -> scope.launch { ctx.dataStore.edit { it[Prefs.BG_COLOR] = c.toArgb() } } }
            )

            // Text color (more options)
            SectionTitle("Text color")
            ColorGrid(
                colors = TEXT_SWATCHES,
                selected = textColor,
                onSelect = { c -> scope.launch { ctx.dataStore.edit { it[Prefs.TEXT_COLOR] = c.toArgb() } } }
            )

            // Font weight slider
            SectionTitle("Font weight")
            var weightSlider by remember { mutableStateOf(fontWeightVal.toFloat()) }
            LaunchedEffect(fontWeightVal) { weightSlider = fontWeightVal.toFloat() }
            Slider(
                value = weightSlider,
                onValueChange = { weightSlider = it.coerceIn(100f, 900f) },
                valueRange = 100f..900f,
                steps = 7,
                onValueChangeFinished = {
                    val snapped = ((weightSlider / 100f).toInt() * 100).coerceIn(100, 900)
                    weightSlider = snapped.toFloat()
                    scope.launch { ctx.dataStore.edit { it[Prefs.FONT_WEIGHT] = snapped } }
                }
            )
            Text(weightLabel(((weightSlider / 100f).toInt() * 100).coerceIn(100, 900)))

            // Text size slider
            SectionTitle("Text size")
            var sizeSlider by remember { mutableStateOf(textSizeSp.toFloat()) }
            LaunchedEffect(textSizeSp) { sizeSlider = textSizeSp.toFloat() }
            Slider(
                value = sizeSlider,
                onValueChange = { sizeSlider = it.coerceIn(16f, 300f) },
                valueRange = 16f..300f,
                steps = 103, // whole-number steps (approx)
                onValueChangeFinished = {
                    val snapped = sizeSlider.toInt().coerceIn(16, 300)
                    sizeSlider = snapped.toFloat()
                    scope.launch { ctx.dataStore.edit { it[Prefs.TEXT_SIZE_SP] = snapped } }
                }
            )
            Text("${sizeSlider.toInt()} sp")

            // Wireless-only
            SectionTitle("Charging condition")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Start only when wirelessly charging")
                    Text(if (wirelessOnly) "Enabled" else "Disabled", fontSize = 12.sp, color = Color.Gray)
                }
                Switch(
                    checked = wirelessOnly,
                    onCheckedChange = { enabled ->
                        scope.launch { ctx.dataStore.edit { it[Prefs.WIRELESS_ONLY] = enabled } }
                    }
                )
            }

            Spacer(Modifier.height(24.dp))
            SectionTitle("Font")
            FontPicker(
                options = fontOptions,
                selectedId = fontId,
                onSelect = { id ->
                    scope.launch { ctx.dataStore.edit { it[Prefs.FONT_ID] = id } }
                }
            )

            // Time options
            SectionTitle("Time options")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Show seconds")
                    Text(if (showSeconds) "Format: HH:mm:ss" else "Format: HH:mm", fontSize = 12.sp, color = Color.Gray)
                }
                Switch(
                    checked = showSeconds,
                    onCheckedChange = { enabled ->
                        scope.launch { ctx.dataStore.edit { it[Prefs.SHOW_SECONDS] = enabled } }
                    }
                )
            }

            // Color style
            SectionTitle("Color style")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Per-character colors (StandBy)")
                    Text("Rainbow digits; overrides Text color", fontSize = 12.sp, color = Color.Gray)
                }
                Switch(
                    checked = multicolorDigits,
                    onCheckedChange = { enabled ->
                        scope.launch { ctx.dataStore.edit { it[Prefs.MULTICOLOR_DIGITS] = enabled } }
                    }
                )
            }

            // Effects
            SectionTitle("Effects")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Rotate characters")
                    Text("Subtle alternating tilt", fontSize = 12.sp, color = Color.Gray)
                }
                Switch(
                    checked = rotateChars,
                    onCheckedChange = { enabled -> scope.launch { ctx.dataStore.edit { it[Prefs.ROTATE_CHARS] = enabled } } }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("Animate tilt")
                    Text("Gentle breathing on top of static tilt", fontSize = 12.sp, color = Color.Gray)
                }
                Switch(
                    checked = tiltAnimated,
                    onCheckedChange = { enabled -> scope.launch { ctx.dataStore.edit { it[Prefs.TILT_ANIMATED] = enabled } } }
                )
            }

            // Animation tuning
            SectionTitle("Animation")

            // Intensity slider
            Column {
                Text("Intensity")
                Text("Scales static tilt and wave amplitude", fontSize = 12.sp, color = Color.Gray)
            }
            var intensitySlider by remember { mutableStateOf(animIntensity.toFloat()) }
            LaunchedEffect(animIntensity) { intensitySlider = animIntensity.toFloat() }
            Slider(
                value = intensitySlider,
                onValueChange = { intensitySlider = it.coerceIn(0f, 200f) },
                valueRange = 0f..200f,
                steps = 100,
                onValueChangeFinished = {
                    val v = intensitySlider.toInt().coerceIn(0, 200)
                    intensitySlider = v.toFloat()
                    scope.launch { ctx.dataStore.edit { it[Prefs.ANIM_INTENSITY] = v } }
                }
            )
            Text("${intensitySlider.toInt()}%")

            Spacer(Modifier.height(8.dp))

            // Speed slider
            Column {
                Text("Speed")
                Text("100% = normal. Higher = faster.", fontSize = 12.sp, color = Color.Gray)
            }
            var speedSlider by remember { mutableStateOf(animSpeed.toFloat()) }
            LaunchedEffect(animSpeed) { speedSlider = animSpeed.toFloat() }
            Slider(
                value = speedSlider,
                onValueChange = { speedSlider = it.coerceIn(50f, 300f) },
                valueRange = 50f..300f,
                steps = 100,
                onValueChangeFinished = {
                    val v = speedSlider.toInt().coerceIn(50, 300)
                    speedSlider = v.toFloat()
                    scope.launch { ctx.dataStore.edit { it[Prefs.ANIM_SPEED] = v } }
                }
            )
            Text("${speedSlider.toInt()}%")

        }
    }
}

@Composable
fun FontPicker(
    options: List<FontOption>,
    selectedId: Int,
    onSelect: (Int) -> Unit
) {
    val perRow = 3
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        options.chunked(perRow).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { opt ->
                    val selected = (opt.id == selectedId)
                    Surface(
                        tonalElevation = if (selected) 6.dp else 1.dp,
                        shadowElevation = if (selected) 4.dp else 0.dp,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .weight(1f)
                            .height(84.dp)
                            .clickable { onSelect(opt.id) }
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.DarkGray,
                                shape = MaterialTheme.shapes.medium
                            )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "12:34",
                                fontFamily = opt.family,
                                fontWeight = FontWeight.Medium,
                                fontSize = 28.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(opt.label, fontSize = 12.sp)
                                if (opt.isTall) {
                                    AssistChip(label = { Text("Tall", fontSize = 11.sp) }, onClick = { onSelect(opt.id) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- Small UI helpers ----------
@Composable
fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun RadioItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.clickable(onClick = onClick).padding(start = 4.dp))
    }
}

@Composable
fun ColorGrid(colors: List<Color>, selected: Color, onSelect: (Color) -> Unit) {
    val perRow = 6
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        colors.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { c ->
                    val isSelected = nearlySameColor(c, selected)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(c, CircleShape)
                            .border(
                                width = if (isSelected) 3.dp else 1.dp,
                                color = if (isSelected) Color.White else Color.DarkGray,
                                shape = CircleShape
                            )
                            .clickable { onSelect(c) }
                    )
                }
            }
        }
    }
}



private fun nearlySameColor(a: Color, b: Color): Boolean {
    val d = kotlin.math.abs(a.red - b.red) +
            kotlin.math.abs(a.green - b.green) +
            kotlin.math.abs(a.blue - b.blue) +
            kotlin.math.abs(a.alpha - b.alpha)
    return d < 0.05f
}
// Palettes
val BG_SWATCHES = listOf(
    Color(0xFF000000), Color(0xFF101010), Color(0xFF1B1B2F), Color(0xFF002B36), Color(0xFF001F3F), Color(0xFF003300),
    Color(0xFF212121), Color(0xFF263238), Color(0xFF311B92), Color(0xFF3E2723), Color(0xFF000033), Color(0xFF004D40)
)

val TEXT_SWATCHES = listOf(
    Color(0xFFFFFFFF), Color(0xFFCFD8DC), Color(0xFFB0BEC5), Color(0xFF90A4AE),
    Color(0xFF000000),
    Color(0xFFFF5252), Color(0xFFFF6D00), Color(0xFFFFD600),
    Color(0xFF00E676), Color(0xFF00E5FF), Color(0xFF40C4FF), Color(0xFF2962FF),
    Color(0xFF7C4DFF), Color(0xFFE040FB), Color(0xFFFF80AB)
)

fun weightLabel(w: Int): String = when (w) {
    100 -> "100 — Thin"
    200 -> "200 — ExtraLight"
    300 -> "300 — Light"
    400 -> "400 — Normal"
    500 -> "500 — Medium"
    600 -> "600 — SemiBold"
    700 -> "700 — Bold"
    800 -> "800 — ExtraBold"
    900 -> "900 — Black"
    else -> "$w"
}
class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR

        setContent {
            ClockSaverTheme {
                Box(Modifier.fillMaxSize()) {
                    ClockScreensaver()

                    Box(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(8.dp)
                    ) {
                        FilledTonalIconButton(onClick = { finish() }) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun CloseButton(
    modifier: Modifier = Modifier,
    onClose: () -> Unit
) {
    FilledTonalIconButton(
        onClick = onClose,
        modifier = modifier
    ) {
        Icon(Icons.Filled.Close, contentDescription = "Close")
    }
}
