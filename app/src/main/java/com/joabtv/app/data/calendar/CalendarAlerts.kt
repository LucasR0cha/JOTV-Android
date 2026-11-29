package com.joabtv.app.data.calendar

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.joabtv.app.MainActivity
import com.joabtv.app.R
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Avisos de lançamento do celular. O app não tem WorkManager (nem no cache do Gradle), então a verificação periódica
 * é um alarme inexato a cada 6 horas com um BroadcastReceiver, mais uma verificação ao abrir o app. O alarme volta
 * depois de reiniciar o aparelho pelo BOOT_COMPLETED.
 */
object CalendarAlerts {
    const val CHANNEL = "calendar_releases"
    private const val EXTRA_TYPE = "cal_type"
    private const val EXTRA_ID = "cal_id"
    private const val INTERVAL = 6 * AlarmManager.INTERVAL_HOUR

    /** Título que o toque no aviso pediu para abrir (tipo do app, MOVIE ou SERIES, e o id do TMDB). */
    val pendingOpen = MutableStateFlow<Pair<String, Int>?>(null)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun calendar(): CalendarRepository }

    fun repo(ctx: Context): CalendarRepository =
        EntryPointAccessors.fromApplication(ctx.applicationContext, Deps::class.java).calendar()

    /** Guarda o pedido de abrir um título que veio no toque do aviso. */
    fun takeIntent(intent: Intent?) {
        if (intent == null) return
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val type = intent.getStringExtra(EXTRA_TYPE)
        if (id > 0 && type != null) {
            pendingOpen.value = type to id
            intent.removeExtra(EXTRA_ID)
        }
    }

    /** Ao abrir o app. Arma ou desarma o alarme e confere os avisos em segundo plano. */
    fun onAppOpen(ctx: Context) {
        val app = ctx.applicationContext
        val repo = repo(app)
        repo.scope.launch {
            val on = repo.anyNotifyOn()
            schedule(app, on)
            if (on) withTimeoutOrNull(60_000) { repo.runAlerts { post(app, it) } }
        }
    }

    fun canNotify(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    private fun alarmIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 7310, Intent(ctx, CalendarAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(ctx: Context, on: Boolean) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmIntent(ctx)
        if (on) am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + INTERVAL, INTERVAL, pi)
        else am.cancel(pi)
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lançamentos do calendário", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** Mostra um aviso. false quando o aparelho não deixa (permissão ou notificações desligadas). */
    fun post(ctx: Context, a: CalAlert): Boolean {
        if (!canNotify(ctx)) return false
        ensureChannel(ctx)
        val open = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_TYPE, if (a.type == T_SERIES) "SERIES" else "MOVIE")
            .putExtra(EXTRA_ID, a.tmdbId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(ctx, a.key.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_calendar)
            .setContentTitle(a.headline)
            .setContentText(a.body)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        return runCatching { NotificationManagerCompat.from(ctx).notify(a.key.hashCode(), n); true }.getOrDefault(false)
    }
}

/** Alarme de 6 em 6 horas e religamento depois de reiniciar o aparelho. */
class CalendarAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val repo = CalendarAlerts.repo(app)
        val pending = goAsync()
        repo.scope.launch {
            try {
                val on = repo.anyNotifyOn()
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) CalendarAlerts.schedule(app, on)
                if (on) withTimeoutOrNull(25_000) { repo.runAlerts { CalendarAlerts.post(app, it) } }
            } finally {
                pending.finish()
            }
        }
    }
}
