package com.akash.dot

import android.app.*
import android.content.*
import android.media.AudioManager
import java.time.*

class DailyRoutine : BroadcastReceiver() {
    companion object {
        private const val ACTION = "com.akash.dot.DAILY"
        private val names = listOf("Good morning","Driving","Study","Good night","Busy","Custom")
        internal fun next(now: ZonedDateTime, time: LocalTime): ZonedDateTime {
            val today = now.toLocalDate().atTime(time).atZone(now.zone)
            return if (today > now) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
        }
        internal fun volume(line: String) = Regex("""media volume (100|[0-9]{1,2})%""")
            .matchEntire(line.trim().lowercase())?.groupValues?.get(1)?.toInt()
        internal fun validDelivery(expected: Long, received: Long, now: Long): Boolean =
            expected > 0 && expected == received && now >= expected
        private fun alarm(c: Context, name: String, expected: Long) = PendingIntent.getBroadcast(c, 500 + names.indexOf(name),
            Intent(c, DailyRoutine::class.java).setAction(ACTION).putExtra("routine", name).putExtra("expected",expected),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun schedule(c: Context, name: String, time: LocalTime?, auto: Boolean = false) {
            require(name in names)
            val manager = c.getSystemService(AlarmManager::class.java)!!
            val due = time?.let { next(ZonedDateTime.now(),it).toInstant().toEpochMilli() } ?: 0L
            val token = alarm(c,name,due)
            manager.cancel(token)
            c.getSystemService(NotificationManager::class.java)?.cancel(500 + names.indexOf(name))
            if (time != null) {
                manager.setWindow(AlarmManager.RTC_WAKEUP, due, 600000L, token)
            }
            c.studio.edit().putLong("expected_$name",due).putString("daily_$name",time?.toString()).putBoolean("auto_$name",time != null && auto).apply()
        }
    }

    override fun onReceive(c: Context, intent: Intent) {
        val fired = intent.action == ACTION
        for (name in names) {
            if (fired && intent.getStringExtra("routine") != name) continue
            val expected = c.studio.getLong("expected_$name",0)
            if (fired && !validDelivery(expected,intent.getLongExtra("expected",0),System.currentTimeMillis())) continue
            val time = c.studio.getString("daily_$name",null) ?: continue
            val auto = c.studio.getBoolean("auto_$name",false)
            runCatching {
                schedule(c,name,LocalTime.parse(time),auto)
                if (!fired || c.studio.getBoolean("private",false)) return@runCatching
                val raw = GeminiConfig(c,"local_routine_$name").apiKey() ?: return@runCatching
                val level = volume(raw)
                val applied = auto && System.currentTimeMillis() - expected <= 3600000L && level != null && runCatching applyVolume@ {
                    val audio = c.getSystemService(AudioManager::class.java)!!
                    val stream = AudioManager.STREAM_MUSIC
                    if (audio.isVolumeFixed || audio.mode != AudioManager.MODE_NORMAL) return@applyVolume false
                    audio.setStreamVolume(stream,(audio.getStreamMaxVolume(stream)*level+50)/100,0)
                    true
                }.getOrDefault(false)
                val id = 500 + names.indexOf(name)
                val nm = c.getSystemService(NotificationManager::class.java)!!
                nm.createNotificationChannel(NotificationChannel("routines","Daily routines",NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(c,id,Intent(c,StudioActivity::class.java)
                    .putExtra("routine",name),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                if (nm.areNotificationsEnabled()) nm.notify(id, Notification.Builder(c,"routines")
                    .setSmallIcon(R.drawable.notification_cursor).setContentTitle("Dot · Daily routine")
                    .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
                    .setContentText(if (applied) "Media volume adjusted" else "Tap to review your steps")
                    .setContentIntent(open).build())
            }
        }
    }
}
