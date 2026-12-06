package com.ledger.app.ui.components

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.EaseInOutSine
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import com.ledger.app.ui.parseColor
import com.ledger.app.ui.t
import com.ledger.app.util.dateKeyFromMillis
import com.ledger.app.util.millisFromDateKey
import com.ledger.app.util.monthLabel
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Light tap-style haptic feedback, reused across interactive controls. */
@Composable
fun rememberHapticTick(): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return remember(haptics) { { haptics.performHapticFeedback(HapticFeedbackType.LongPress) } }
}

/**
 * Animates a 0..1 value toward [target] and, while it climbs, taps out a volley of haptics that
 * quicken as the bar closes on the new figure — so a spend logged in a sheet is *felt* landing on
 * the budget bar once that sheet is dismissed, rather than only seen.
 *
 * Ticks fire on the way up (the bar grew); a drop just animates, quietly.
 *
 * [frozen] pins the displayed value where it is. Pass true while the log sheet is open so the
 * climb is spent in front of the user when it closes, instead of running unseen behind it.
 */
@Composable
fun rememberRampingProgress(target: Float, frozen: Boolean = false): Float {
    val haptics = LocalHapticFeedback.current
    val anim = remember { Animatable(target.coerceIn(0f, 1f)) }
    LaunchedEffect(target, frozen) {
        if (frozen) return@LaunchedEffect
        val to = target.coerceIn(0f, 1f)
        val from = anim.value
        val delta = to - from
        if (abs(delta) < 0.001f) {
            anim.snapTo(to)
            return@LaunchedEffect
        }
        val climbing = delta > 0f
        /* How far it has to travel, 0 for a sliver up to 1 from about a third of the bar. */
        val climb = min(1f, abs(delta) * 3f)
        val durationMs = 300f + 660f * climb
        /* Gaps shrink as it climbs and never close below ~26 ms, so a small move earns a couple
           of ticks while a big one earns a proper rising rattle. */
        val gapStart = 150f - 58f * climb
        val gapEnd = 88f - 62f * climb
        var nextTickAt = 0f
        var startNanos = 0L
        var elapsedMs = 0f
        while (elapsedMs < durationMs) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                elapsedMs = (now - startNanos) / 1_000_000f
            }
            val t = (elapsedMs / durationMs).coerceIn(0f, 1f)
            /* Ease-out: it leaps off the mark and settles onto the new figure. */
            anim.snapTo(from + delta * (1f - (1f - t) * (1f - t) * (1f - t)))
            if (climbing && elapsedMs >= nextTickAt) {
                haptics.performHapticFeedback(
                    if (t < 0.5f) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress
                )
                nextTickAt = elapsedMs + gapStart + (gapEnd - gapStart) * t
            }
        }
        anim.snapTo(to)
    }
    return anim.value
}

/**
 * Clicks like a watch dial: every [detent] of scrolling fires [onTick]. Attach it to the
 * scrollable itself.
 *
 * At most one tick is emitted per frame, so a fast fling clicks briskly instead of buzzing
 * through dozens of haptics at once.
 */
@Composable
fun Modifier.dialTicks(detent: Dp, onTick: () -> Unit): Modifier {
    val detentPx = with(LocalDensity.current) { detent.toPx() }
    val current by rememberUpdatedState(onTick)
    val connection = remember(detentPx) {
        object : NestedScrollConnection {
            private var pending = 0f
            private var lastTickAt = 0L
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                /* Only what the list itself scrolled: once it is at an end the surplus belongs to
                   the dashboard behind it, and shouldn't click. */
                pending += abs(consumed.y)
                if (pending >= detentPx) {
                    pending %= detentPx
                    /* A fling passes several detents per frame, and each tick is an IPC to the
                       system vibrator — a burst of those starts costing frames, which defeats
                       the point. Pace them. */
                    val now = System.nanoTime()
                    if (now - lastTickAt >= 60_000_000L) {
                        lastTickAt = now
                        current()
                    }
                }
                return Offset.Zero
            }
        }
    }
    return this.nestedScroll(connection)
}

/* ─── Month selector (previous/next month browsing, e.g. trend & breakdown) ─── */

@Composable
fun MonthSelector(
    base: String,
    monthOffset: Int,
    onOffset: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberHapticTick()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconButton(
            onClick = { tick(); onOffset(monthOffset + 1) },
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                t("app.prevMonth"),
                Modifier.size(18.dp),
                tint = cs.onSurfaceVariant
            )
        }
        Text(
            monthLabel(base, monthOffset),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
        )
        IconButton(
            onClick = {
                if (monthOffset > 0) {
                    tick(); onOffset(monthOffset - 1)
                }
            },
            enabled = monthOffset > 0,
            modifier = Modifier.size(28.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight, t("app.nextMonth"), Modifier.size(18.dp),
                tint = if (monthOffset > 0) cs.onSurfaceVariant else cs.outlineVariant,
            )
        }
    }
}

/* ─── Buttons ─── */

@Composable
fun Btn(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: String = "primary", // primary | secondary | ghost | danger
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberHapticTick()
    val colors = when (variant) {
        "secondary" -> ButtonDefaults.buttonColors(
            containerColor = innerSurfaceColor(),
            contentColor = cs.onSurfaceVariant
        )

        "ghost" -> ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = cs.onSurface)
        "danger" -> ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
        else -> ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary)
    }
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(if (small) 13.dp else 15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            fontSize = if (small) 12.5.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
    val shape = RoundedCornerShape(10.dp)
    val padding = if (small) PaddingValues(horizontal = 16.dp, vertical = 4.dp) else ButtonDefaults.ContentPadding
    if (variant == "ghost") {
        OutlinedButton(
            onClick = { tick(); onClick() }, modifier, enabled = enabled, shape = shape, contentPadding = padding,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
            border = BorderStroke(1.dp, cs.outline)
        ) { content() }
    } else {
        Button(
            onClick = { tick(); onClick() },
            modifier,
            enabled = enabled,
            shape = shape,
            colors = colors,
            contentPadding = padding
        ) { content() }
    }
}

/* ─── Text field ─── */

@Composable
fun AppTextField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    mono: Boolean = false,
    numeric: Boolean = false,
    onDone: (() -> Unit)? = null,
    readOnly: Boolean = false,
    label: String? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = label?.let { { Text(it) } },
        placeholder = placeholder.ifEmpty { null }?.let { { Text(it) } },
        singleLine = true,
        readOnly = readOnly,
        trailingIcon = trailingIcon,
        textStyle = if (mono) TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp
        ) else TextStyle(fontSize = 13.sp),
        /* Ask for a Done action whenever there is an onDone: left at Default, Enter did nothing
           (e.g. "Add a tag and press Enter"). */
        keyboardOptions = KeyboardOptions(
            keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = cs.primary,
            unfocusedBorderColor = cs.outline,
            cursorColor = cs.primary,
        ),
    )
}

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier,
        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/* ─── Chips ─── */

@Composable
fun CatChip(label: String, dotColor: String?, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dot = parseColor(dotColor) ?: MaterialTheme.colorScheme.primary
    val tick = rememberHapticTick()
    Surface(
        onClick = { tick(); onClick() }, modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (selected) dot.copy(alpha = 0.18f) else Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, if (selected) dot else MaterialTheme.colorScheme.outline),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

/* ─── Sections ─── */

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
fun SectionDesc(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ToggleRow(label: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val tick = rememberHapticTick()
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            Text(desc, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = { tick(); onChange(it) })
    }
}

@Composable
fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    val tick = rememberHapticTick()
    var lastValue by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp)
            Text(
                valueText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = {
                // Tick once per discrete step crossing (not on every micro-movement).
                if (kotlin.math.abs(it - lastValue) >= 0.5f) tick()
                lastValue = it
                onValueChange(it)
            },
            valueRange = range,
            steps = steps,
        )
    }
}

@Composable
fun ColorRow(label: String, hex: String, onChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberHapticTick()
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp)
        Text(
            hex,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        var open by remember { mutableStateOf(false) }
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(8.dp))
                .background(parseColor(hex) ?: Color.Transparent)
                .border(1.dp, cs.outline, RoundedCornerShape(8.dp))
                .clickable { tick(); open = true },
        )
        if (open) ColorPickerDialog(hex, onChange = { onChange(it); open = false }, onDismiss = { open = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerDialog(initial: String, onChange: (String) -> Unit, onDismiss: () -> Unit) {
    var hex by remember { mutableStateOf(initial) }
    val tick = rememberHapticTick()
    val initHsv = remember(initial) { hexToHsv(initial) }
    var hue by remember(initial) { mutableStateOf(initHsv[0]) }
    var sat by remember(initial) { mutableStateOf(initHsv[1]) }
    var value by remember(initial) { mutableStateOf(initHsv[2]) }
    val swatches = listOf(
        "#000000",
        "#ffffff",
        "#ff5c5c",
        "#e8c15a",
        "#5bd488",
        "#5b9fd4",
        "#a68bfa",
        "#ff8a3d",
        "#ff5c93",
        "#7ec6d1",
        "#4a5568",
        "#c04a30"
    )

    fun applyHsv() {
        hex = hsvToHex(hue, sat, value)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("app.pickColor")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Live preview
                Box(
                    Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp))
                        .background(parseColor(hex) ?: Color.Transparent)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                )
                Spacer(Modifier.height(10.dp))
                Text(t("app.hue"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = hue, valueRange = 0f..360f, onValueChange = { hue = it; applyHsv() })
                Text(t("app.saturation"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = sat, valueRange = 0f..1f, onValueChange = { sat = it; applyHsv() })
                Text(t("app.brightness"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(value = value, valueRange = 0f..1f, onValueChange = { value = it; applyHsv() })
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    swatches.forEach { c ->
                        val selected = c.equals(hex, ignoreCase = true)
                        Box(
                            Modifier.size(30.dp).clip(CircleShape)
                                .background(parseColor(c) ?: Color.Transparent)
                                .border(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    CircleShape
                                )
                                .clickable {
                                    tick(); hex = c
                                    val ca = hexToHsv(c)
                                    hue = ca[0]; sat = ca[1]; value = ca[2]
                                },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppTextField(value = hex, onChange = { hex = it }, mono = true, placeholder = "#rrggbb")
            }
        },
        confirmButton = { TextButton(onClick = { if (parseColor(hex) != null) onChange(hex) }) { Text(t("app.ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("app.cancel")) } },
    )
}

/** Convert HSV (hue 0–360, sat/value 0–1) to a "#rrggbb" hex string. */
private fun hsvToHex(h: Float, s: Float, v: Float): String {
    val c = v * s
    val hp = ((h % 360f) + 360f) % 360f / 60f
    val x = c * (1f - kotlin.math.abs((hp % 2f) - 1f))
    val (r1, g1, b1) = when (hp.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = v - c
    val r = (((r1 + m) * 255).roundToInt()).coerceIn(0, 255)
    val g = (((g1 + m) * 255).roundToInt()).coerceIn(0, 255)
    val b = (((b1 + m) * 255).roundToInt()).coerceIn(0, 255)
    return String.format("#%02x%02x%02x", r, g, b)
}

/** Parse "#rrggbb"/"#rgb"/"rgba(...)" into HSV (hue 0–360, sat 0–1, value 0–1). */
private fun hexToHsv(hex: String): FloatArray {
    val c = parseColor(hex) ?: Color.Black
    val r = c.red;
    val g = c.green;
    val b = c.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    var h = 0f
    if (d > 0f) {
        h = when (max) {
            r -> ((g - b) / d) % 6f
            g -> ((b - r) / d) + 2f
            else -> ((r - g) / d) + 4f
        } * 60f
        if (h < 0f) h += 360f
    }
    val s = if (max <= 0f) 0f else d / max
    return floatArrayOf(h, s, max)
}

/* ─── Tabs & selects ─── */

@Composable
fun RangeTabs(
    options: List<Pair<String, String>>,
    selected: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberHapticTick()
    val scroll = rememberScrollState()
    val band = with(LocalDensity.current) { 14.dp.toPx() }
    /* The row scrolls when the tabs don't all fit, which cut the end tab off hard. A short
       gradient dissolves whichever edge still has more to scroll to, and its strength follows
       the scroll: the left edge fades in only once you've scrolled away from the start (and back
       out as you return), the right edge mirrors it, so neither sits there permanently. Each
       ramps over the band width rather than snapping on. Offscreen so the DstIn masks only the
       tabs, not what's behind. The rects span the full row with stops placed as fractions of it:
       shader coordinates are canvas-relative, so band-sized rects drawn at an offset would sample
       the wrong slice of the gradient and the far edge would never dissolve. The strength rides
       the outer stop's alpha — the inner stop stays opaque so the fade stays seamless against the
       tabs — rather than the draw alpha, which would dim the whole row. */
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val w = size.width
                if (w > 0f && scroll.maxValue > 0) {
                    val f = (band / w).coerceIn(0f, 0.5f)
                    val left = (scroll.value / band).coerceIn(0f, 1f)
                    val right = ((scroll.maxValue - scroll.value) / band).coerceIn(0f, 1f)
                    if (left > 0f) drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 1f - left),
                            f to Color.Black,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                    if (right > 0f) drawRect(
                        brush = Brush.horizontalGradient(
                            (1f - f) to Color.Black,
                            1f to Color.Black.copy(alpha = 1f - right),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
    ) {
        Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (k, l) ->
                val active = k == selected
                Surface(
                    onClick = { tick(); onSelect(k) }, shape = RoundedCornerShape(8.dp),
                    color = if (active) cs.primary else Color.Transparent,
                    contentColor = if (active) cs.onPrimary else cs.onSurfaceVariant,
                    border = if (active) null else BorderStroke(1.dp, cs.outline),
                ) {
                    Text(
                        l,
                        Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun SelectField(
    value: String,
    options: List<Pair<String, String>>,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    disabled: Boolean = false
) {
    var open by remember { mutableStateOf(false) }
    val tick = rememberHapticTick()
    Box(modifier) {
        AppTextField(
            value = options.firstOrNull { it.first == value }?.second ?: value,
            onChange = {},
            modifier = Modifier.fillMaxWidth(),
            readOnly = true,
            trailingIcon = { Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(18.dp)) },
        )
        if (!disabled) {
            Box(Modifier.matchParentSize().clickable { tick(); open = true })
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (k, l) ->
                    DropdownMenuItem(
                        text = { Text(l, fontSize = 12.5.sp) },
                        onClick = { tick(); onChange(k); open = false })
                }
            }
        }
    }
}

/* ─── Date field ─── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxDate: String? = null,
    placeholder: String = "",
) {
    var open by remember { mutableStateOf(false) }
    val tick = rememberHapticTick()
    val maxMillis = maxDate?.let { millisFromDateKey(it) }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = millisFromDateKey(value),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    if (maxMillis != null && utcTimeMillis > maxMillis) return false
                    return true
                }
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    onChange(dateKeyFromMillis(state.selectedDateMillis)); open = false
                }) { Text(t("app.ok")) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(t("app.cancel")) } },
        ) {
            DatePicker(state = state)
        }
    }
    Box(modifier) {
        AppTextField(
            value = value,
            onChange = {},
            modifier = Modifier.fillMaxWidth(),
            readOnly = true,
            placeholder = placeholder
        )
        Box(Modifier.matchParentSize().clickable { tick(); open = true })
    }
}

@Composable
fun SmallChip(text: String) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(50), color = innerSurfaceColor(), contentColor = cs.onSurfaceVariant) {
        Text(
            text,
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/* ─── Card wrapper ─── */

@Composable
fun CardContainer(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    count: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    /* Space kept after [trailing], so a header action on a page's first card isn't hidden
       under the floating Settings bubble. */
    trailingClearance: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val glass = LocalGlassStyle.current
    val baseColor = if (glass.enabled) cs.surface else cs.surface
    val accentColor = cs.primary
    val shape = RoundedCornerShape(18.dp)

    GlassSurface(
        style = glass,
        baseColor = baseColor,
        accentColor = accentColor,
        shape = shape,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (icon != null) Icon(icon, null, Modifier.size(17.dp), tint = cs.primary)
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (count != null) Text(count, fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                }
                trailing?.invoke()
                if (trailing != null && trailingClearance > 0.dp) Spacer(Modifier.width(trailingClearance))
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/* ─── Toast overlay ─── */

@Composable
fun ToastOverlay(
    toast: com.ledger.app.ui.ToastMsg?,
    dotColor: Color,
    onDismiss: () -> Unit,
    /* Room kept clear at each end, so the toast stops short of a floating corner bubble. */
    reserveStart: Dp = 0.dp,
    reserveEnd: Dp = 0.dp,
) {
    val cs = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()
    // `toast` is nulled the instant it starts exiting, so remember the last non-null one
    // and animate the exit from that instead of rendering an empty subtree.
    var lastToast by remember { mutableStateOf<com.ledger.app.ui.ToastMsg?>(null) }
    if (toast != null) lastToast = toast
    val shown = toast ?: lastToast
    AnimatedVisibility(
        visible = toast != null,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
    ) {
        shown?.let { item ->
            val offsetX = remember(item.id) { Animatable(0f) }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp + reserveStart, end = 16.dp + reserveEnd, top = 12.dp, bottom = 12.dp)
                    .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                    .alpha((1f - (abs(offsetX.value) / 350f)).coerceIn(0f, 1f))
                    .pointerInput(item.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (abs(offsetX.value) > 180f) {
                                    coroutineScope.launch {
                                        val targetX = if (offsetX.value > 0) 1000f else -1000f
                                        offsetX.animateTo(targetX, tween(150))
                                        onDismiss()
                                    }
                                } else {
                                    coroutineScope.launch {
                                        offsetX.animateTo(0f, tween(200))
                                    }
                                }
                            },
                            onDragCancel = {
                                coroutineScope.launch { offsetX.animateTo(0f, tween(200)) }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                coroutineScope.launch {
                                    offsetX.snapTo(offsetX.value + dragAmount)
                                }
                            }
                        )
                    },
                shape = RoundedCornerShape(12.dp),
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outline),
                shadowElevation = 6.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(item.msg, Modifier.weight(1f), fontSize = 13.sp)
                    if (item.action != null) {
                        Spacer(Modifier.width(10.dp))
                        TextButton(onClick = {
                            item.action.run()
                            onDismiss()
                        }) {
                            Text(
                                item.action.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = cs.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ─── Confirm dialog ─── */

@Composable
fun ConfirmDialog(req: com.ledger.app.ui.ConfirmReq?) {
    if (req == null) return
    AlertDialog(
        onDismissRequest = req.onCancel,
        title = { Text(req.title, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = { Text(req.msg, fontSize = 13.5.sp) },
        confirmButton = {
            TextButton(onClick = req.onConfirm) {
                Text(
                    t("app.confirm"),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = req.onCancel) { Text(t("app.cancel")) } },
    )
}

/* ─── Empty state ─── */

@Composable
fun EmptyState(glyph: String, title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(glyph, fontSize = 34.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(title, fontSize = 13.sp)
        Text(sub, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/* ─── Progressive edge blur + fade ─── */

/**
 * Whether [ScreenEdgeBlur] can render the real progressive blur.
 *
 * It needs both the RenderEffect blur (Android 12 / API 31+) *and* the mask runtime shader
 * (Android 13 / API 33+). Below 13 `progressiveBlur` silently skips the mask, which turns
 * the band into a hard-edged, uniformly-blurred slab over the cards — that smears while
 * scrolling, so those devices are better off with the fade on its own.
 */
val progressiveEdgeBlurSupported: Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Blurs *and* fades the top and bottom edges of the scrolling content, so cards dissolve
 * into the background instead of hard-clipping at the viewport edge.
 *
 * The blur is a real gaussian blur: [hazeState] should be the Haze state the scrolling content
 * was captured into with `Modifier.hazeSource`. Haze's progressive mask makes it strongest at
 * the screen edge and fading to nothing further in, and a matching colour fade is layered on top
 * so the edge also dissolves into the background. Pass no [hazeState] to skip the blur entirely
 * and draw the colour fade alone.
 *
 * The colour fade is also what keeps the edge from flickering: the blurred band samples a
 * copy of the list that is re-captured every frame, so on a fast scroll it can lag the sharp
 * cards by a frame — and that lag is most visible exactly where the fade is most opaque.
 *
 * Where [progressiveEdgeBlurSupported] is false the fade is drawn alone (no blur), so those
 * devices get a clean gradient instead of an unmasked blur slab.
 *
 * Pass the same heights the list reserves as its top/bottom content padding, so content at
 * rest sits exactly where both the blur and the fade have already reached zero.
 * Draw it after the scrolling content and before the floating nav pill.
 */
@Composable
fun BoxScope.ScreenEdgeBlur(
    /* The captured content to blur. Leave null (the default) for a fade with no blur at all —
       the History list does this, because blurring the list samples the rows themselves and
       smears them into dark blobs instead of dissolving them, and a pure surface fade (which
       is also what the web draws) reads clean. */
    hazeState: HazeState? = null,
    topHeight: Dp,
    bottomHeight: Dp,
    radius: Dp = 24.dp,
    fade: Float = 0.55f,
    /* What the edge dissolves into: the page background for the dashboard, the card's own
       surface when the blur wraps a list that lives inside a card. */
    fadeColor: Color = MaterialTheme.colorScheme.background,
    /* Optional cap on how far in the *blur* reaches; the fade still spans the full height.
       The blur is almost the whole cost of this composable — it re-captures the content into a
       layer and runs a render effect over it every frame — and past the first few dp the fade is
       opaque enough that sharp content is indistinguishable from blurred. null = same band as
       the fade, which is the original behaviour. */
    blurHeight: Dp? = null,
) {
    val bg = fadeColor
    val topBlurHeight = (blurHeight ?: topHeight).coerceAtMost(topHeight)
    val bottomBlurHeight = (blurHeight ?: bottomHeight).coerceAtMost(bottomHeight)
    /* Blur only when a source was captured and the device can render it; otherwise this is a pure
       fade, so a caller that wants no blur simply passes no haze state. */
    val blurState = if (progressiveEdgeBlurSupported) hazeState else null
    val blurRadius = radius.coerceIn(0.dp, 100.dp)

    /* Top — fully blurred and faded at the very top, sharp and clear at topHeight. The blurred
       band is drawn first, with the colour fade layered over it. */
    if (blurState != null) {
        val topStyle = remember(blurRadius, topBlurHeight) {
            HazeBlurStyle {
                blurRadius(blurRadius)
                progressive(
                    /* EaseInOutSine has a zero slope at both ends, so the blur eases in from the
                       sharp content instead of meeting it at a hard line — the seam is the
                       derivative jump a linear gradient leaves. */
                    HazeProgressive.verticalGradient(
                        easing = EaseInOutSine,
                        startIntensity = 1f,
                        endIntensity = 0f,
                    ),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(topBlurHeight)
                .hazeBlur(input = HazeInput.Sources(blurState), style = topStyle)
        )
    }
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(topHeight)
            .background(
                Brush.verticalGradient(
                    0f to bg.copy(alpha = fade),
                    0.4f to bg.copy(alpha = fade * 0.74f),
                    1f to bg.copy(alpha = 0f),
                )
            )
    )

    /* Bottom — sharp and clear at the top of the band, blurred and faded at the screen edge. */
    if (blurState != null) {
        val bottomStyle = remember(blurRadius, bottomBlurHeight) {
            HazeBlurStyle {
                blurRadius(blurRadius)
                progressive(
                    HazeProgressive.verticalGradient(
                        easing = EaseInOutSine,
                        startIntensity = 0f,
                        endIntensity = 1f,
                    ),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomBlurHeight)
                .hazeBlur(input = HazeInput.Sources(blurState), style = bottomStyle)
        )
    }
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(bottomHeight)
            .background(
                Brush.verticalGradient(
                    0f to bg.copy(alpha = 0f),
                    0.6f to bg.copy(alpha = fade * 0.74f),
                    1f to bg.copy(alpha = fade),
                )
            )
    )
}
