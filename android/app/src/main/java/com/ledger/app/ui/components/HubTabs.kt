package com.ledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.ChromaticAberrationMode
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.glass.GlassStyle as HazeGlassStyle
import com.ledger.app.ui.HistoryEntry
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.components.cards.AutoCard
import com.ledger.app.ui.components.cards.BackupCard
import com.ledger.app.ui.components.cards.BreakdownCard
import com.ledger.app.ui.components.cards.HistoryCard
import com.ledger.app.ui.components.cards.InsightsCard
import com.ledger.app.ui.components.cards.PiggyCard
import com.ledger.app.ui.components.cards.TrendCard
import com.ledger.app.ui.t
import com.ledger.app.util.fmt

/* ═══════════════════════════════════════════
   HUB TABS — the experimental tabbed navigation
   Opt-in from Theme → Experimental. Four destinations — Today · Spending · Budget · History —
   on a glass pill, with the Log action and Settings as their own round glass bubbles. The
   per-stat cards are reused inside each destination; the navigation is what changed.
   ═══════════════════════════════════════════ */

/* ─── Shared liquid-glass recipe for the bottom bars ───
   The pill, the bubbles and the nav bar are the same material: the captured scene bends through
   the shape (refraction + optional dispersion) over a depth blur, with a specular rim and a lift.
   Composable so the Haze Style is rebuilt only when one of its inputs actually changes. */
@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun Modifier.glassBar(
    haze: HazeState,
    shape: RoundedCornerShape,
    blurDp: Float,
    lensOn: Boolean,
    chromatic: Float,
    refraction: Float,
    refractionHeight: Float,
    containerColor: Color,
    dark: Boolean = false,
): Modifier {
    val style = remember(shape, blurDp, lensOn, chromatic, refraction, refractionHeight, containerColor, dark) {
        HazeGlassStyle {
            shape(shape)
            tint(containerColor)
            optics(
                blurRadius = blurDp.coerceIn(0f, 40f).dp,
                /* The slider's 0–40 range maps to Haze's refraction strength so the default (14)
                   lands near Haze's own Regular material (~0.7) rather than a barely-there 0.35. */
                refractionStrength = (if (lensOn) refraction / 20f else 0f).coerceIn(0.001f, 1f),
                refractionHeightFraction = (refractionHeight / 100f).coerceIn(0.001f, 1f),
                refractionDisplacement = (if (lensOn) refraction else 0f).dp,
                depth = 0.5f,
            )
            chromaticAberrationStrength(((if (lensOn) chromatic else 0f) * 1.8f).coerceIn(0f, 1f))
            chromaticAberrationMode(
                if (lensOn && chromatic > 0.001f) ChromaticAberrationMode.Full
                else ChromaticAberrationMode.Simple
            )
            /* A soft, broad specular shine — no tight highlight line and no dark rim, so it reads
               as gloss rather than as a thin stroke inside the button. On a dark theme the same
               shine and ambient lift brightened the black behind the bar into a flat grey slab,
               so they are toned down there. */
            specularIntensity(if (dark) BAR_DARK_SPECULAR else 0.4f)
            ambientResponse(if (dark) BAR_DARK_AMBIENT else 0.25f)
            if (dark) {
                /* The material's colour grading pulls toward white by default, which over a dark
                   scene lifted the pill to a flat grey slab. A small lift keeps it just lighter
                   than what's behind it, so it still reads as a surface. */
                whitePoint(BAR_DARK_WHITE_POINT)
                contrast(0f)
            }
            edgeShadow(Color.Transparent)
            edgeSoftness(1.dp)
        }
    }
    return this
        /* A small lift only — enough to feel the buttons float, not the deep shadow the cards cast. */
        .shadow(elevation = 4.dp, shape = shape, clip = false)
        .hazeGlass(input = HazeInput.Sources(haze), style = style)
}

/* ─── Destinations ───
   Today · Spending · Budget · History. Log and Settings are actions, carried by their bubbles. */
const val HUB_TODAY = 0
const val HUB_SPENDING = 1
const val HUB_BUDGET = 2
const val HUB_HISTORY = 3
const val HUB_TAB_COUNT = 4

/** Clearance kept at the top of a page for the floating Settings bubble. */
val HUB_TOP_CLEARANCE = 64.dp

/** The pages themselves start much closer to the top — the bubble is meant to float over their
corner, which is why the tappable things in those cards sit at their foot. */
val HUB_PAGE_CLEARANCE = 16.dp

/** The gap the bar and its bubbles leave at the bottom of a page. */
val HUB_BOTTOM_INSET = 132.dp

/** The round bubbles are the same size as the pill's height. */
internal val BUBBLE_SIZE = 58.dp

/** Room at the top of a page for the floating Settings bubble. */
@Composable
fun hubTopInset(): Dp =
    WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + HUB_PAGE_CLEARANCE

/** The bars take this share of the cards' colour splitting: at the cards' strength, the small
pill and bubbles turned the text under them into rainbow fringes. */
private const val BAR_CHROMATIC_SCALE = 0.3f

/** The bars take this share of the cards' lens bend. At full strength the pill's rim pulled the
card titles above it in as sharp, squashed text right behind the tab icons. */
private const val BAR_REFRACTION_SCALE = 0.5f

/** The least tint a bar gets on a dark theme. With none, the glass shine alone lifts the dark
scene behind it into a flat grey slab that the tab labels disappear into. */
private const val BAR_DARK_MIN_TINT = 0.3f

/** The bar's shine, ambient lift and white point on a dark theme (the light theme keeps the
material's own look: shine 0.4, ambient 0.25, default grading). */
private const val BAR_DARK_SPECULAR = 0.3f
private const val BAR_DARK_AMBIENT = 0.1f
private const val BAR_DARK_WHITE_POINT = 0.1f

/** Everything the glass bars read from the shared style, resolved once per bar. */
private class BarGlass(
    val haze: HazeState?,
    val blurDp: Float,
    val lensOn: Boolean,
    val chromatic: Float,
    val refraction: Float,
    val refractionHeight: Float,
    val containerColor: Color,
    /** Dark theme: tones the shine down so the bar isn't lifted to grey. */
    val dark: Boolean,
    /* Fallback fill for when the bar's glass is switched off: the tinted container is almost
       fully transparent by default, so an opaque surface is needed or the bar would vanish. */
    val solidColor: Color,
)

@Composable
private fun rememberBarGlass(sceneHaze: HazeState?): BarGlass {
    val cs = MaterialTheme.colorScheme
    val glass = LocalGlassStyle.current
    val dark = cs.surface.luminance() < 0.5f
    return BarGlass(
        haze = if (glass.barGlass) sceneHaze ?: LocalHazeState.current else null,
        /* The bars and bubbles have their own blur, so tuning the cards doesn't drag them along. */
        blurDp = glass.barBlur.coerceIn(0, 24).toFloat(),
        /* They always refract: the bar's material should not depend on whether the cards have theirs on. */
        lensOn = true,
        chromatic = (glass.chromaticAberration * BAR_CHROMATIC_SCALE).coerceIn(0f, 1f),
        refraction = glass.refraction.coerceIn(0, 40) * BAR_REFRACTION_SCALE,
        refractionHeight = glass.refractionHeight.coerceIn(0, 40).toFloat(),
        containerColor = cs.surface.copy(
            alpha = ((glass.barOpacity.coerceIn(0, 100) / 100f) * 0.5f).let { a ->
                if (dark) maxOf(a, BAR_DARK_MIN_TINT) else a
            }
        ),
        dark = dark,
        solidColor = cs.surface,
    )
}

@Composable
private fun Modifier.barGlass(g: BarGlass, shape: RoundedCornerShape): Modifier =
    if (g.haze != null) {
        glassBar(
            haze = g.haze,
            shape = shape,
            blurDp = g.blurDp,
            lensOn = g.lensOn,
            chromatic = g.chromatic,
            refraction = g.refraction,
            refractionHeight = g.refractionHeight,
            containerColor = g.containerColor,
            dark = g.dark,
        )
    } else {
        clip(shape).background(g.solidColor)
    }

/* ─── The bottom bar: a four-tab pill with the Log bubble beside it ─── */
@Composable
fun HubBottomBar(
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    onLogSpend: () -> Unit,
    leftHanded: Boolean = false,
    sceneHaze: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val g = rememberBarGlass(sceneHaze)
    val pillShape = RoundedCornerShape(100.dp)
    val round = RoundedCornerShape(50)
    val barH = 58.dp
    val gap = 10.dp

    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        /* Four tabs plus the Log bubble have to fit the narrowest phone, so the slot width is
           measured against the room actually available — and kept tight, so the whole group
           stays compact and lands dead centre. */
        val segW = minOf(64.dp, (maxWidth - BUBBLE_SIZE - gap) / HUB_TAB_COUNT)

        val pill: @Composable () -> Unit = {
            Box(
                Modifier
                    .width(segW * HUB_TAB_COUNT)
                    .height(barH)
                    .barGlass(g, pillShape)
                    .clip(pillShape),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    HubSlot(Icons.Outlined.Home, t("hub.today"), activeTab == HUB_TODAY, segW) {
                        onSelectTab(HUB_TODAY)
                    }
                    HubSlot(Icons.Outlined.PieChart, t("hub.spending"), activeTab == HUB_SPENDING, segW) {
                        onSelectTab(HUB_SPENDING)
                    }
                    HubSlot(Icons.Outlined.Savings, t("hub.budget"), activeTab == HUB_BUDGET, segW) {
                        onSelectTab(HUB_BUDGET)
                    }
                    HubSlot(Icons.Outlined.History, t("history.title"), activeTab == HUB_HISTORY, segW) {
                        onSelectTab(HUB_HISTORY)
                    }
                }
            }
        }

        val logBubble: @Composable () -> Unit = {
            HubRoundBubble(
                icon = Icons.Outlined.Add,
                label = t("app.nav.logSpend"),
                tint = MaterialTheme.colorScheme.primary,
                size = BUBBLE_SIZE,
                glass = g,
                shape = round,
                onClick = onLogSpend,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            /* Left-handed mode mirrors the group so the Log bubble sits within reach of the left thumb. */
            if (leftHanded) {
                logBubble()
                pill()
            } else {
                pill()
                logBubble()
            }
        }
    }
}

/* ─── The Settings bubble (top right). It becomes a back arrow while a screen is open. ─── */
@Composable
fun HubSettingsBubble(
    isBack: Boolean,
    onClick: () -> Unit,
    sceneHaze: HazeState? = null,
    modifier: Modifier = Modifier,
) {
    val g = rememberBarGlass(sceneHaze)
    HubRoundBubble(
        icon = if (isBack) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Settings,
        label = if (isBack) t("app.close") else t("app.nav.settings"),
        tint = MaterialTheme.colorScheme.onSurface,
        /* Same size and same glass as the Log bubble. */
        size = BUBBLE_SIZE,
        glass = g,
        shape = RoundedCornerShape(50),
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun HubRoundBubble(
    icon: ImageVector,
    label: String,
    tint: Color,
    size: Dp,
    glass: BarGlass,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tick = rememberHapticTick()
    Box(
        modifier
            .size(size)
            .barGlass(glass, shape)
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { tick(); onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/* ─── A tab ───
   No selection plate: the active destination's icon and label simply keep the theme's text
   colour at full strength while the others fade back, so in a dark theme the active tab reads
   lighter and its neighbours darker — and the reverse in a light theme. */
@Composable
private fun HubSlot(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    slotWidth: Dp,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val tick = rememberHapticTick()
    val color = if (selected) cs.onSurface else cs.onSurface.copy(alpha = 0.55f)
    Column(
        Modifier
            .width(slotWidth)
            .height(58.dp)
            .clip(RoundedCornerShape(100.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { tick(); onClick() },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(20.dp))
        Text(
            label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ─── Destination bodies ─── */
@Composable
fun HubTabBody(
    tab: Int,
    vm: LedgerViewModel,
    s: LedgerState,
    listState: LazyListState,
    progressFrozen: Boolean,
    onMoveMoney: () -> Unit,
    onEditBudget: () -> Unit,
    onEditEntry: (HistoryEntry) -> Unit,
    onEditCaptured: (com.ledger.app.data.Captured) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (tab) {
        HUB_SPENDING -> HubPage(listState, modifier) {
            item { BreakdownCard(vm, s) }
            item { TrendCard(vm, s) }
            item { InsightsCard(vm, s) }
        }

        HUB_BUDGET -> HubPage(listState, modifier) {
            item { AutoCard(vm, s) }
            item { PiggyCard(vm, s) }
            item { BackupCard(vm, s, onEditBudget, onMoveMoney) }
        }

        HUB_HISTORY -> {
            /* The list owns its own scroll, so it fills the page rather than sitting in one. */
            val top = hubTopInset()
            Column(
                modifier
                    .fillMaxSize()
                    .padding(top = top)
                    .padding(bottom = HUB_BOTTOM_INSET)
                    .padding(horizontal = 16.dp),
            ) {
                HistoryCard(vm, s, expand = true, onEditEntry = onEditEntry)
            }
        }

        else -> HubPage(listState, modifier) {
            /* Payments read from notifications sit on top, so they're seen as soon as the app opens. */
            if (s.captured.isNotEmpty()) {
                item(key = "captured") { com.ledger.app.ui.components.cards.CapturedCard(vm, s, onEditCaptured) }
            }
            if (s.travelActive) {
                /* Travel mode swaps the whole Today page for the trip's own. */
                item { TravelHero(s, onEnd = { vm.endTravel() }) }
                item { TravelListCard(vm, s) }
            } else {
                item { Hero(s, { fmt(it, s.cur) }, onMoveMoney, progressFrozen, onToggleSavedMonth = { vm.toggleSavedMonth(it) }) }
            }
        }
    }
}

@Composable
private fun HubPage(
    listState: LazyListState,
    modifier: Modifier,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = hubTopInset(),
            bottom = HUB_BOTTOM_INSET,
        ),
        content = content,
    )
}
