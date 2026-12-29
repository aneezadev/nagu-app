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

import org.json.JSONException;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/** The nagging brain: when to remind, what to say, and the alarms that make it happen. */
public final class Nagger {
    private Nagger() { }

    static final long MIN = Parser.MIN, DAY = Parser.DAY;
    static final String CH_LOUD = "nags_loud_v1", CH_QUIET = "nags_quiet_v1", CH_BUBBLE = "bubble_v1";
    static final String[] MOODS = {"calm", "nudge", "angry", "furious"};

    // ---------- time helpers ----------
    static String today(long now) { return Parser.dayKey(now); }

    static long atTime(String hhmm, long base) {
        int h = 9, m = 0;
        try { String[] p = hhmm.split(":"); h = Integer.parseInt(p[0]); m = Integer.parseInt(p[1]); } catch (Exception ignored) { }
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(base);
        c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String hm(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(java.util.Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    static String clock(Context c, long ms) { return android.text.format.DateFormat.getTimeFormat(c).format(new Date(ms)); }

    static String dur(long ms) {
        long m = Math.max(1, Math.round(Math.abs(ms) / (double) MIN));
        if (m < 60) return m + " min";
        long h = m / 60, r = m % 60;
        return h + " h" + (r > 0 ? " " + r + " min" : "");
    }

    static boolean activeOn(Item h, long dayMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayMs);
        int bit = c.get(Calendar.DAY_OF_WEEK) - 1; // Sunday = 0
        return (h.daysMask & (1 << bit)) != 0 && Parser.dayKey(dayMs).compareTo(Parser.dayKey(h.createdAt)) >= 0;
    }

    static boolean doneOn(Item h, String key) {
        JSONObject d = h.log.optJSONObject(key);
        return d != null && d.optLong("done", 0) > 0;
    }

    // ---------- the rules ----------
    static boolean live(Item it, long now) {
        if (it.isHabit()) return !it.paused && activeOn(it, now) && !doneOn(it, today(now)) && now >= atTime(it.time, now);
        return "active".equals(it.status) && now >= it.startAt;
    }

    static int nagsOf(Item it, long now) {
        if (!it.isHabit()) return it.nags;
        JSONObject d = it.log.optJSONObject(today(now));
        return d != null ? d.optInt("nags", 0) : 0;
    }

    static boolean late(Item it, long now) { return !it.isHabit() && it.dueAt > 0 && now > it.dueAt; }

    static int level(Context c, Item it, long now) {
        int n = nagsOf(it, now);
        int b = n <= 1 ? 0 : n <= 3 ? 1 : n <= 5 ? 2 : 3;
        if (late(it, now)) b = Math.max(b, 2);
        String lv = Store.level(c);
        if (lv.equals("gentle")) b = Math.min(2, Math.max(0, b - 1));
        if (lv.equals("unbearable")) b = Math.min(3, b + 1);
        return b;
    }

    static int defaultEvery(Context c, long dueAt, long now) {
        String lv = Store.level(c);
        int b = lv.equals("gentle") ? 15 : lv.equals("unbearable") ? 4 : 7;
        return (dueAt > 0 && dueAt - now <= 60 * MIN) ? Math.min(b, 5) : b;
    }

    static int streak(Item h, long now) {
        if (!h.isHabit()) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 12);
        if (!doneOn(h, Parser.dayKey(c.getTimeInMillis()))) c.add(Calendar.DAY_OF_YEAR, -1);
        String created = Parser.dayKey(h.createdAt);
        int s = 0;
        for (int i = 0; i < 400; i++) {
            long d = c.getTimeInMillis();
            String k = Parser.dayKey(d);
            if (k.compareTo(created) < 0) break;
            int bit = c.get(Calendar.DAY_OF_WEEK) - 1;
            if ((h.daysMask & (1 << bit)) != 0) { if (doneOn(h, k)) s++; else break; }
            c.add(Calendar.DAY_OF_YEAR, -1);
        }
        return s;
    }

    /** When the next reminder for this item should ring, or 0 for never. */
    static long nextFire(Item it, long now) {
        if (it.isHabit()) {
            if (it.paused) return 0;
            for (int add = 0; add <= 8; add++) {
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(now);
                c.add(Calendar.DAY_OF_YEAR, add);
                long day = c.getTimeInMillis();
                if (!activeOn(it, day)) continue;
                String key = Parser.dayKey(day);
                if (doneOn(it, key)) continue;
                long t = atTime(it.time, day);
                JSONObject d = it.log.optJSONObject(key);
                if (add == 0 && d != null && d.optLong("nextAt", 0) > 0) t = d.optLong("nextAt", t);
                return Math.max(t, now + 2000);
            }
            return 0;
        }
        if (!"active".equals(it.status)) return 0;
        long t = it.nextAt > 0 ? it.nextAt : it.startAt;
        return Math.max(t, now + 2000);
    }

    static void setNext(Item it, long when, long now) {
        if (it.isHabit()) {
            try { it.day(today(now)).put("nextAt", when); } catch (JSONException ignored) { }
        } else it.nextAt = when;
    }

    static boolean inQuiet(Context c, long now) {
        if (!Store.quiet(c)) return false;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        int m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int f = mins(Store.quietFrom(c)), t = mins(Store.quietTo(c));
        return f > t ? (m >= f || m < t) : (m >= f && m < t);
    }

    static long quietEnd(Context c, long now) {
        String to = Store.quietTo(c);
        int t = mins(to);
        return Parser.nextClock(t / 60, t % 60, now + MIN, false);
    }

    static int mins(String hhmm) {
        try { String[] p = hhmm.split(":"); return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]); } catch (Exception e) { return 0; }
    }

    static List<Item> liveItems(Context c, long now) {
        List<Item> out = new ArrayList<>();
        for (Item it : Store.all(c)) if (live(it, now)) out.add(it);
        Collections.sort(out, (a, b) -> {
            boolean la = late(a, now), lb = late(b, now);
            if (la != lb) return la ? -1 : 1;
            long da = a.dueAt > 0 ? a.dueAt : Long.MAX_VALUE, db = b.dueAt > 0 ? b.dueAt : Long.MAX_VALUE;
            if (da != db) return da < db ? -1 : 1;
            return Long.compare(nextFire(a, now), nextFire(b, now));
        });
        return out;
    }

    // ---------- what Nagu says ----------
    private static final String[][] LINES = {
        {"Hey {N}! Time for: {t}. You've got this.", "Psst, {N}. {t}. Gentle reminder from your favourite alarm clock.", "Knock knock. It's me. About \u201c{t}\u201d."},
        {"Still waiting on \u201c{t}\u201d. I'm patient. For now.", "Reminder number {c}: {t}. I'm not going anywhere.", "Did you forget \u201c{t}\u201d? Because I didn't.", "{N}, I can see you. {t}, please."},
        {"{N}. Seriously. {t}. Now.", "I've asked {c} times. {t}. Don't make me ring louder.", "Phone down. Get up. {t}. Go!", "This is your annoying alarm clock speaking: {t}!"},
        {"REMINDER NUMBER {c}! {t}! I will NOT stop!", "I have no other hobbies. I will ring until \u201c{t}\u201d is done.", "Every minute you wait, a tiny alarm clock cries. {t}!", "{N}!!! {t}!!! The whole house can hear me!"},
    };
    private static final String[] LATE = {"\u201c{t}\u201d was due {late} ago. I'm not angry. I'm just very, very loud.", "LATE by {late}! {t}! Do it right now!", "The deadline is gone. Me? Still here. {t}!"};
    private static final String[] WHO = {"{who} asked you to do this: {t}. {who} is waiting!", "What will you tell {who}? Do \u201c{t}\u201d now!"};
    private static final String[] HABIT = {"Daily mission: {t}. Don't break your {streak}-day streak!", "Habit time! {t}. Future you says thanks."};

    static String line(Context c, Item it, long now) {
        int n = nagsOf(it, now), lv = level(c, it, now), st = streak(it, now);
        boolean isLate = late(it, now);
        List<String> pool = new ArrayList<>();
        if (isLate) Collections.addAll(pool, LATE); else Collections.addAll(pool, LINES[lv]);
        if (!it.who.isEmpty() && lv >= 1) Collections.addAll(pool, WHO);
        if (it.isHabit() && lv <= 1 && st > 0) Collections.addAll(pool, HABIT);
        String s = pool.get(Math.abs(n + it.title.length()) % pool.size());
        String name = Store.name(c).isEmpty() ? "friend" : Store.name(c);
        return s.replace("{t}", it.title).replace("{N}", name).replace("{c}", String.valueOf(n))
                .replace("{who}", it.who).replace("{late}", it.dueAt > 0 ? dur(now - it.dueAt) : "")
                .replace("{streak}", String.valueOf(st));
    }

    static String meta(Context c, Item it, long now) {
        StringBuilder b = new StringBuilder("Reminder #").append(nagsOf(it, now));
        if (late(it, now)) b.append(" \u00b7 ").append(dur(now - it.dueAt)).append(" late");
        else if (it.dueAt > 0) b.append(" \u00b7 ").append(dur(it.dueAt - now)).append(" left");
        if (it.isHabit()) { int st = streak(it, now); b.append(" \u00b7 ").append(st > 0 ? st + "-day streak at stake" : "daily habit"); }
        if (!it.who.isEmpty()) b.append(" \u00b7 ").append(it.who).append(" asked");
        return b.toString();
    }

    // ---------- alarms ----------
    private static int code(Item it, int kind) { return it.id.hashCode() * 8 + kind; }

    private static PendingIntent firePi(Context c, Item it) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction("app.nagu.FIRE").setData(Uri.parse("nagu://item/" + it.id)).putExtra("id", it.id);
        return PendingIntent.getBroadcast(c, code(it, 0), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void schedule(Context c, Item it) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = firePi(c, it);
        am.cancel(pi);
        long t = nextFire(it, System.currentTimeMillis());
        if (t <= 0) return;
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

    static void cancel(Context c, Item it) {
        c.getSystemService(AlarmManager.class).cancel(firePi(c, it));
        c.getSystemService(NotificationManager.class).cancel(code(it, 1));
    }

    static void scheduleAll(Context c) {
        long now = System.currentTimeMillis();
        for (Item it : Store.all(c)) {
            if (!it.isHabit() && "active".equals(it.status) && now > (it.dueAt > 0 ? it.dueAt : it.startAt + DAY) + DAY) {
                it.status = "missed"; it.endAt = now; Store.put(c, it); cancel(c, it); continue;
            }
            schedule(c, it);
        }
    }

    /** Everything that must follow a change: alarms, widget, bubble. */
    static void changed(Context c, Item it) {
        if (it != null) schedule(c, it);
        NaguWidget.updateAll(c);
        BubbleService.refresh();
    }

    // ---------- ringing ----------
    static void fire(Context c, String id) {
        Item it = Store.get(c, id);
        long now = System.currentTimeMillis();
        if (it == null) return;
        if (!live(it, now)) { schedule(c, it); return; }
        if (inQuiet(c, now)) { setNext(it, quietEnd(c, now), now); Store.put(c, it); schedule(c, it); return; }
        if (it.isHabit()) {
            JSONObject d = it.day(today(now));
            try { d.put("nags", d.optInt("nags", 0) + 1); } catch (JSONException ignored) { }
        } else it.nags++;
        setNext(it, now + it.every * MIN, now);
        Store.put(c, it);
        schedule(c, it);
        post(c, it, now);
        NaguWidget.updateAll(c);
        BubbleService.refresh();
    }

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
    }

    static void post(Context c, Item it, long now) {
        channels(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        String ln = line(c, it, now), mt = meta(c, it, now);
        int lv = level(c, it, now);
        Intent full = new Intent(c, NagActivity.class).putExtra("id", it.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent fullPi = PendingIntent.getActivity(c, code(it, 2), full, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent donePi = PendingIntent.getBroadcast(c, code(it, 3),
                new Intent(c, ActionReceiver.class).setAction("app.nagu.DONE").putExtra("id", it.id), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent laterPi = PendingIntent.getBroadcast(c, code(it, 4),
                new Intent(c, ActionReceiver.class).setAction("app.nagu.LATER").putExtra("id", it.id), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Icon ic = Icon.createWithResource(c, R.drawable.ic_stat);
        Notification.Builder b = new Notification.Builder(c, Store.sound(c) ? CH_LOUD : CH_QUIET)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFFF4B3E)
                .setContentTitle(it.title)
                .setContentText(ln)
                .setStyle(new Notification.BigTextStyle().bigText(ln + "\n" + mt))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(fullPi)
                .setFullScreenIntent(fullPi, true)
                .setAutoCancel(true)
                .setWhen(now)
                .setShowWhen(true)
                .addAction(new Notification.Action.Builder(ic, "I did it!", donePi).build())
                .addAction(new Notification.Action.Builder(ic, "Not yet (" + it.every + " min)", laterPi).build());
        Notification n = b.build();
        if (lv >= 2) n.flags |= Notification.FLAG_INSISTENT;
        try { nm.notify(code(it, 1), n); } catch (SecurityException ignored) { }
    }

    static void silence(Context c, Item it) { c.getSystemService(NotificationManager.class).cancel(code(it, 1)); }

    // ---------- answers ----------
    static void done(Context c, String id) {
        Item it = Store.get(c, id);
        if (it == null) return;
        long now = System.currentTimeMillis();
        if (it.isHabit()) {
            try { it.day(today(now)).put("done", now); } catch (JSONException ignored) { }
        } else { it.status = "done"; it.doneAt = now; }
        Store.put(c, it);
        silence(c, it);
        changed(c, it);
    }

    static void notYet(Context c, String id) {
        Item it = Store.get(c, id);
        if (it == null) return;
        long now = System.currentTimeMillis();
        setNext(it, now + it.every * MIN, now);
        Store.put(c, it);
        silence(c, it);
        changed(c, it);
    }

    static String dateLabel(Context c, long ms) {
        String t = clock(c, ms);
        long now = System.currentTimeMillis();
        if (Parser.dayKey(ms).equals(Parser.dayKey(now))) return "today " + t;
        if (Parser.dayKey(ms).equals(Parser.dayKey(now + DAY))) return "tomorrow " + t;
        return DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(ms)) + " " + t;
    }
}
