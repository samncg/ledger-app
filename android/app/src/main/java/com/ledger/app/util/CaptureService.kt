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
import com.ledger.app.data.Prefs
import com.ledger.app.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Reads notifications from the bank and wallet apps the user ticked in Settings → Payment capture
 * and turns payments into pending entries. Notifications from any other app are dropped at once
 * and never stored. Payments wait in the app to be logged, unless "Log automatically" is on.
 */
class CaptureService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repo by lazy { Repository(applicationContext) }

    /* The saved prefs, kept current, so an alert from an app that isn't watched is dropped
       without reading storage. Null until first read. */
    private lateinit var prefs: StateFlow<Prefs?>

    override fun onCreate() {
        super.onCreate()
        prefs = repo.prefsFlow().stateIn(scope, SharingStarted.Eagerly, null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName
        if (pkg == packageName) return
        val known = prefs.value
        if (known != null && !watches(known, pkg)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        val text = big ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: lines.orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val posted = sbn.postTime
        /* The notification's own key tells a re-post of one alert apart from a new alert that
           happens to say the same thing. */
        val dedupeKey = "${sbn.key}|$title|$text".hashCode().toString()

        scope.launch {
            runCatching {
                val p = known ?: repo.prefsFlow().first() ?: return@launch
                if (!watches(p, pkg)) return@launch
                val app = appLabel(applicationContext, pkg)
                val parsed = if (pkg !in p.captureApps) null else
                    p.captureTemplates.filter { it.pkg == pkg }
                        .firstNotNullOfOrNull { matchPattern(it.pattern, alertText(title, text), app, it.transfer) }
                        ?: if (pkg == TNG_PKG) parsePayment(title, text, p.currency, app) else null
                val shown = listOf(title, text).filter { it.isNotBlank() }.joinToString(" · ").take(300)
                val payment = parsed?.let {
                    Captured(uid(), pkg, app, it.amount, it.note, dayKeyOf(posted), posted, shown, it.transfer)
                }
                repo.recordCapture(
                    dedupeKey = dedupeKey,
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

        /** Touch 'n Go is read out of the box; any other app once taught, or while being taught. */
        fun watches(p: Prefs, pkg: String): Boolean =
            pkg in p.captureLearning ||
                pkg in p.captureApps && (pkg == TNG_PKG || p.captureTemplates.any { it.pkg == pkg })

        /** The app's name, or null when it isn't installed. */
        @Suppress("DEPRECATION")
        fun installedLabel(context: Context, pkg: String): String? = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()

        fun appLabel(context: Context, pkg: String): String = installedLabel(context, pkg) ?: pkg
    }
}
