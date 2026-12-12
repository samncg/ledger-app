package com.ledger.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.ledger.app.ui.components.cards.SplitCard
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledger.app.ui.HistoryEntry
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.components.GlassScreenBackground
import com.ledger.app.ui.components.cards.HistoryCard
import com.ledger.app.ui.components.cards.LogCard
import com.ledger.app.ui.t

/* ─── Log a spend — full-screen view with a glass backdrop ─── */
@Composable
fun LogScreen(vm: LedgerViewModel, s: LedgerState, onClose: () -> Unit) {
    DisposableEffect(Unit) { onDispose { vm.leftLogScreen() } }
    GlassScreenBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 88.dp),
            ) {
                var splitting by rememberSaveable { mutableStateOf(false) }
                /* Back closes the split first, then the screen. */
                BackHandler(enabled = splitting) { splitting = false }
                if (splitting) SplitCard(vm, s, onBack = { splitting = false })
                else LogCard(vm, s, onSplit = if (vm.editingId == null) ({ splitting = true }) else null)
            }
        }
    }
}

/* ─── Spending history — full-screen view with a glass backdrop ─── */
@Composable
fun HistoryScreen(
    vm: LedgerViewModel,
    s: LedgerState,
    onClose: () -> Unit,
    onEditEntry: (HistoryEntry) -> Unit,
) {
    GlassScreenBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenHeader(t("history.title"))
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 88.dp)
                    .weight(1f),
            ) {
                HistoryCard(vm, s, expand = true, onEditEntry = onEditEntry)
            }
        }
    }
}

@Composable
private fun ScreenHeader(title: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.padding(start = 4.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
