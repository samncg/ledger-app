package com.ledger.app.ui.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledger.app.data.Captured
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.components.Btn
import com.ledger.app.ui.components.CardContainer
import com.ledger.app.ui.components.SectionDesc
import com.ledger.app.ui.components.SmallChip
import com.ledger.app.ui.components.innerSurfaceColor
import com.ledger.app.ui.t
import com.ledger.app.util.fmt
import java.text.SimpleDateFormat
import java.util.Date

/* Payments read from bank and wallet notifications, waiting to be logged or dismissed. */
@Composable
fun CapturedCard(vm: LedgerViewModel, s: LedgerState, onEdit: (Captured) -> Unit) {
    CardContainer(
        title = t("capture.pendingTitle"),
        icon = Icons.Outlined.NotificationsActive,
        count = s.captured.size.toString(),
    ) {
        SectionDesc(t("capture.pendingDesc"))
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            /* Newest first: the payment just made is the one being looked for. */
            s.captured.asReversed().forEach { c -> CapturedRow(vm, s, c, onEdit) }
        }
        /* Transfers are left out: each one is looked at on its own. */
        val payments = s.captured.filter { !it.transfer }
        if (payments.size > 1) {
            Btn(
                t("capture.logAll", "count" to payments.size),
                onClick = { vm.logCaptured(payments) },
                variant = "secondary",
                small = true,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun CapturedRow(vm: LedgerViewModel, s: LedgerState, c: Captured, onEdit: (Captured) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val cat = vm.capturedCategory(c)
    val catLabel = s.cats.find { it.id == cat }?.label ?: cat
    val locale = LocalConfiguration.current.locales[0]
    val whenText = remember(c.time, locale, s.today) {
        val time = SimpleDateFormat("HH:mm", locale).format(Date(c.time))
        if (c.date == s.today) time else "${c.date} $time"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(innerSurfaceColor())
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    c.note.ifBlank { c.app },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${c.app} · $whenText",
                    fontSize = 11.5.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(fmt(c.amount, s.cur), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        /* What the notification actually said, so a wrong read is easy to spot. */
        Text(
            c.text,
            Modifier.padding(top = 6.dp),
            fontSize = 11.sp,
            color = cs.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        /* A transfer may not be spending at all, so say so before it is logged. */
        if (c.transfer) {
            Text(
                t("capture.transferCard"),
                Modifier.padding(top = 6.dp),
                fontSize = 11.5.sp,
                color = cs.primary,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SmallChip(if (c.transfer) t("capture.transfer") else catLabel)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                Btn(t("capture.dismiss"), onClick = { vm.dismissCaptured(c) }, variant = "ghost", small = true)
                Btn(t("capture.edit"), onClick = { onEdit(c) }, variant = "ghost", small = true)
                Btn(t("capture.log"), onClick = { vm.logCaptured(listOf(c), cat) }, small = true)
            }
        }
    }
}
