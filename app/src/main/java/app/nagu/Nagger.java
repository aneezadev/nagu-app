package app.nagu;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.util.Date;

/** Phone alarms and the reminder notification. When to ring comes from the server's plan (see Plan). */
public final class Nagger {
    private Nagger() { }

    static final long MIN = 60_000L;
    static final String CH_LOUD = "nags_loud_v1", CH_QUIET = "nags_quiet_v1", CH_BUBBLE = "bubble_v1";

    static String clock(Context c, long ms) { return android.text.format.DateFormat.getTimeFormat(c).format(new Date(ms)); }

    static String dur(long ms) {
        long m = Math.max(1, Math.round(Math.abs(ms) / (double) MIN));
        if (m < 60) return m + " min";
        long h = m / 60, r = m % 60;
        return h + " h" + (r > 0 ? " " + r + " min" : "");
    }

    private static int code(String id, int kind) { return id.hashCode() * 8 + kind; }

    // ---------- alarms ----------
    private static PendingIntent firePi(Context c, String id, long at) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction("app.nagu.FIRE").setData(Uri.parse("nagu://item/" + Uri.encode(id)))
                .putExtra("id", id).putExtra("at", at);
        return PendingIntent.getBroadcast(c, code(id, 0), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void setAlarm(Context c, String id, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = firePi(c, id, at);
        long t = Math.max(at, System.currentTimeMillis() + 1000);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        try {
            if (exact) {
                PendingIntent show = PendingIntent.getActivity(c, 7, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(t, show), pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
        }
    }

    /** Nagu's next text: an exact alarm, but not shown as an alarm clock. */
    static void setMsgAlarm(Context c, long at) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = firePi(c, Plan.MSG_ID, at);
        long t = Math.max(at, System.currentTimeMillis() + 1000);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
        }
    }

    static void cancelAlarm(Context c, String id) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(firePi(c, id, 0));
    }

    // ---------- the notification ----------
    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        NotificationChannel loud = new NotificationChannel(CH_LOUD, "Reminders (loud)", NotificationManager.IMPORTANCE_HIGH);
        loud.setSound(sound, aa);
        loud.enableVibration(true);
        loud.setVibrationPattern(new long[]{0, 500, 250, 500, 250, 800});
        loud.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        NotificationChannel quiet = new NotificationChannel(CH_QUIET, "Reminders (vibrate only)", NotificationManager.IMPORTANCE_HIGH);
        quiet.setSound(null, null);
        quiet.enableVibration(true);
        quiet.setVibrationPattern(new long[]{0, 500, 250, 500});
        NotificationChannel bub = new NotificationChannel(CH_BUBBLE, "Floating button", NotificationManager.IMPORTANCE_MIN);
        bub.setShowBadge(false);
        nm.createNotificationChannel(loud);
        nm.createNotificationChannel(quiet);
        nm.createNotificationChannel(bub);
        Chat.channel(c);
    }

    static Intent nagIntent(Context c, Plan.P p, int lv, String say, String meta) {
        return new Intent(c, NagActivity.class)
                .putExtra("id", p.id).putExtra("title", p.title).putExtra("say", say).putExtra("meta", meta)
                .putExtra("level", lv).putExtra("every", p.every).putExtra("who", p.who)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    static void post(Context c, Plan.P p, int lv, String say, String meta) {
        channels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent fullPi = PendingIntent.getActivity(c, code(p.id, 2), nagIntent(c, p, lv, say, meta), f);
        PendingIntent donePi = PendingIntent.getBroadcast(c, code(p.id, 3),
                new Intent(c, ActionReceiver.class).setAction("app.nagu.DONE").putExtra("id", p.id), f);
        PendingIntent laterPi = PendingIntent.getBroadcast(c, code(p.id, 4),
                new Intent(c, ActionReceiver.class).setAction("app.nagu.LATER").putExtra("id", p.id).putExtra("every", p.every), f);
        Icon ic = Icon.createWithResource(c, R.drawable.ic_stat);
        Notification.Builder b = new Notification.Builder(c, Plan.sound(c) ? CH_LOUD : CH_QUIET)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFE8707D)
                .setContentTitle(p.title)
                .setContentText(say)
                .setStyle(new Notification.BigTextStyle().bigText(say + (meta.isEmpty() ? "" : "\n" + meta)))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(fullPi)
                .setFullScreenIntent(fullPi, true)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .addAction(new Notification.Action.Builder(ic, "I did it!", donePi).build())
                .addAction(new Notification.Action.Builder(ic, "Not yet (" + p.every + " min)", laterPi).build());
        Notification n = b.build();
        if (lv >= 2) n.flags |= Notification.FLAG_INSISTENT;
        try { nm.notify(code(p.id, 1), n); } catch (SecurityException ignored) { }
    }

    static void silence(Context c, String id) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(code(id, 1));
    }
}
