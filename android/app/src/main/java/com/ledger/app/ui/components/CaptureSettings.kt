package com.ledger.app.ui.components

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.t
import com.ledger.app.data.CaptureLogItem
import com.ledger.app.util.AmountChoice
import com.ledger.app.util.CaptureService
import com.ledger.app.util.TNG_PKG
import com.ledger.app.util.alertText
import com.ledger.app.util.amountChoices
import com.ledger.app.util.isTransferAlert
import com.ledger.app.util.payeeChoices
import com.ledger.app.util.looksLikePaymentApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class InstalledApp(val pkg: String, val label: String, val payment: Boolean)

/* Settings → Payment capture: notification access, which apps to watch, and what was read. */
@Composable
fun CaptureSettings(vm: LedgerViewModel, s: LedgerState) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    /* Access is granted in system settings, so it is checked again whenever the app comes back. */
    var access by remember { mutableStateOf(CaptureService.hasAccess(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) access = CaptureService.hasAccess(context)
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    SectionDesc(t("capture.desc"))
    if (!access) {
        Btn(
            t("capture.grant"),
            onClick = {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        CaptureService.component(context).flattenToString(),
                    )
                else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .recoverCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
            },
            variant = "secondary",
            icon = Icons.Outlined.NotificationsActive,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionDesc(t("capture.restricted"))
        return
    }
    Text(t("capture.on"), fontSize = 12.5.sp, color = cs.primary, fontWeight = FontWeight.Medium)

    ToggleRow(
        t("capture.auto"),
        if (s.prefs.captureAuto) t("capture.autoOn") else t("capture.autoOff"),
        s.prefs.captureAuto,
    ) { vm.setCaptureAuto(it) }

    val ticked = s.prefs.captureApps.toSet()
    val taughtPkgs = s.prefs.captureTemplates.map { it.pkg }.distinct().filter { it != TNG_PKG }

    /* Apps: Touch 'n Go (read out of the box), then the apps taught from their own alerts. */
    FieldLabel(t("capture.apps"))
    SectionDesc(t("capture.appsDesc"))
    val tngInstalled = remember { isInstalled(context, TNG_PKG) }
    AppRow(
        label = "Touch 'n Go eWallet",
        sub = if (tngInstalled) t("capture.builtIn") else t("capture.notInstalled"),
        checked = TNG_PKG in ticked,
        onCheck = { vm.setCaptureApp(TNG_PKG, it) },
    )
    taughtPkgs.forEach { pkg ->
        val n = s.prefs.captureTemplates.count { it.pkg == pkg }
        val label = s.prefs.captureTemplates.first { it.pkg == pkg }.app
        AppRow(
            label = label,
            sub = t("capture.learnedCount", "count" to n),
            checked = pkg in ticked,
            onCheck = { vm.setCaptureApp(pkg, it) },
            trailing = { Btn(t("capture.forget"), onClick = { vm.forgetApp(pkg) }, variant = "ghost", small = true) },
        )
    }

    /* Apps picked to teach, still waiting for one of their alerts. */
    s.prefs.captureLearning.forEach { pkg ->
        val label = remember(pkg) { CaptureService.appLabel(context, pkg) }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(innerSurfaceColor())
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("capture.learning", "app" to label), Modifier.weight(1f), fontSize = 12.sp)
            Btn(t("capture.stopLearning"), onClick = { vm.stopLearning(pkg) }, variant = "ghost", small = true)
        }
    }

    var picking by remember { mutableStateOf(false) }
    if (!picking) {
        Btn(
            t("capture.teachNew"),
            onClick = { picking = true },
            variant = "secondary",
            small = true,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        TeachAppPicker(
            exclude = (listOf(TNG_PKG) + taughtPkgs + s.prefs.captureLearning).toSet(),
            onPick = { vm.startLearning(it); picking = false },
            onCancel = { picking = false },
        )
    }

    /* The last alerts from these apps. One Ledger couldn't read can be tapped to teach it. */
    var teaching by remember { mutableStateOf<CaptureLogItem?>(null) }
    if (s.captureLog.isNotEmpty()) {
        FieldLabel(t("capture.recent"))
        SectionDesc(t("capture.recentDesc"))
        val fmtTime = remember { SimpleDateFormat("d MMM HH:mm", Locale.getDefault()) }
        s.captureLog.take(10).forEach { item ->
            val teachable = !item.matched && item.pkg.isNotEmpty() && amountChoices(alertText(item.title, item.body)).isNotEmpty()
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .then(if (teachable) Modifier.clickable { teaching = item } else Modifier)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
            ) {
                Text(
                    "${if (item.matched) "✓" else "–"} ${item.app} · ${fmtTime.format(Date(item.time))}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (item.matched) cs.primary else cs.onSurfaceVariant,
                )
                Text(item.text, fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                if (teachable) {
                    Text(t("capture.tapToTeach"), fontSize = 11.5.sp, color = cs.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Btn(t("capture.clearRecent"), onClick = vm::clearCaptureLog, variant = "ghost", small = true)
    }
    teaching?.let { item -> TeachDialog(item, onDismiss = { teaching = null }) { amount, payee, transfer ->
        if (vm.teachCapture(item, amount, payee, transfer)) teaching = null
    } }
}

private fun isInstalled(context: android.content.Context, pkg: String): Boolean = runCatching {
    @Suppress("DEPRECATION")
    context.packageManager.getApplicationInfo(pkg, 0); true
}.getOrDefault(false)

@Composable
private fun AppRow(
    label: String,
    sub: String,
    checked: Boolean,
    onCheck: (Boolean) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable { onCheck(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheck)
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/* Choosing the app to teach: likely banks and wallets, or any app found by searching. */
@Composable
private fun TeachAppPicker(exclude: Set<String>, onPick: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .filter { it.first != context.packageName }
                .distinctBy { it.first }
                .map { (pkg, label) -> InstalledApp(pkg, label, looksLikePaymentApp(pkg, label)) }
        }
    }
    var query by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(innerSurfaceColor())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SectionDesc(t("capture.teachPick"))
        AppTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = t("capture.search"))
        val list = apps
        if (list == null) SectionDesc(t("capture.loading")) else {
            val q = query.trim().lowercase()
            /* Without a search only likely payment apps are offered, never the whole phone. */
            val shown = list
                .filter { it.pkg !in exclude }
                .filter { if (q.isEmpty()) it.payment else it.label.lowercase().contains(q) }
                .sortedBy { it.label.lowercase() }
                .take(12)
            shown.forEach { app ->
                Text(
                    app.label,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onPick(app.pkg) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    fontSize = 13.5.sp,
                    color = cs.onSurface,
                )
            }
            if (shown.isEmpty()) SectionDesc(t("capture.noApps"))
        }
        Btn(t("capture.cancel"), onClick = onCancel, variant = "ghost", small = true)
    }
}

/* Teach one alert: pick the amount, then who was paid. */
@Composable
private fun TeachDialog(
    item: CaptureLogItem,
    onDismiss: () -> Unit,
    onSave: (AmountChoice, String?, Boolean) -> Unit,
) {
    val text = remember(item) { alertText(item.title, item.body) }
    val amounts = remember(text) { amountChoices(text) }
    val payees = remember(text) { payeeChoices(text) }
    var amount by remember { mutableStateOf(amounts.singleOrNull()) }
    var payee by remember { mutableStateOf<String?>(null) }
    var payeeChosen by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf(isTransferAlert(text)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("capture.teachTitle"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(item.text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FieldLabel(t("capture.whichAmount"))
                ChoiceFlow(amounts.map { it.shown }, amounts.indexOf(amount)) { amount = amounts[it] }
                FieldLabel(t("capture.whichPayee"))
                val options = payees + t("capture.useAppName")
                val sel = if (!payeeChosen) -1 else payee?.let { payees.indexOf(it) } ?: payees.size
                ChoiceFlow(options, sel) { i ->
                    payeeChosen = true
                    payee = payees.getOrNull(i)
                }
                FieldLabel(t("capture.kind"))
                ChoiceFlow(
                    listOf(t("capture.kindPayment"), t("capture.kindTransfer")),
                    if (transfer) 1 else 0,
                ) { transfer = it == 1 }
                if (transfer) SectionDesc(t("capture.transferHint"))
            }
        },
        confirmButton = {
            Btn(
                t("capture.save"),
                onClick = { amount?.let { onSave(it, payee, transfer) } },
                enabled = amount != null && payeeChosen,
                small = true,
            )
        },
        dismissButton = { Btn(t("capture.cancel"), onClick = onDismiss, variant = "ghost", small = true) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceFlow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Text(
                o,
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) cs.primary else innerSurfaceColor())
                    .border(1.dp, if (on) cs.primary else cs.outline.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable { onSelect(i) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                fontSize = 13.sp,
                color = if (on) cs.onPrimary else cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
