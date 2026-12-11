package com.ledger.app.util

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.ledger.app.data.CaptureLogItem
import com.ledger.app.data.Captured
import com.ledger.app.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Reads notifications from the bank and wallet apps the user ticked in Settings → Payment capture
 * and turns payments into pending entries. Notifications from any other app are dropped at once
 * and never stored. Nothing is logged as spending until the user confirms it in the app.
 */
class CaptureService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        val text = big ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: lines.orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val pkg = sbn.packageName
        val posted = sbn.postTime
        /* The notification's own key tells a re-post of one alert apart from a new alert that
           happens to say the same thing. */
        val notifKey = sbn.key

        scope.launch {
            runCatching {
                val repo = Repository(applicationContext)
                val prefs = repo.loadPrefs() ?: return@launch
                val patterns = prefs.captureTemplates.filter { it.pkg == pkg }
                /* Touch 'n Go is read out of the box; any other app only once it has been taught. */
                val reading = pkg in prefs.captureApps && (pkg == TNG_PKG || patterns.isNotEmpty())
                if (!reading && pkg !in prefs.captureLearning) return@launch
                val app = appLabel(applicationContext, pkg)
                val parsed = if (!reading) null else
                    patterns.firstNotNullOfOrNull { matchPattern(it.pattern, alertText(title, text), app, it.transfer) }
                        ?: if (pkg == TNG_PKG) parsePayment(title, text, prefs.currency, app) else null
                val shown = listOf(title, text).filter { it.isNotBlank() }.joinToString(" · ").take(300)
                val payment = parsed?.let {
                    Captured(
                        id = uid(),
                        pkg = pkg,
                        app = app,
                        amount = it.amount,
                        note = it.note,
                        date = todayKey(),
                        time = posted,
                        text = shown,
                        transfer = it.transfer,
                    )
                }
                repo.recordCapture(
                    dedupeKey = "$notifKey|$title|$text".hashCode().toString(),
                    log = CaptureLogItem(app, shown, posted, payment != null, pkg, title.take(300), text.take(1000)),
                    payment = payment,
                )
            }.onFailure { Log.w(TAG, "Couldn't read a notification", it) }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CaptureService"

        /** Whether the user has given Ledger notification access in system settings. */
        fun hasAccess(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun component(context: Context) = ComponentName(context, CaptureService::class.java)

        @Suppress("DEPRECATION")
        fun appLabel(context: Context, pkg: String): String = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }
}
