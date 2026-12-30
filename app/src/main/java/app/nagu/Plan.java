package app.nagu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The server's reminder plan for this account, kept on the phone so alarms ring even offline.
 *  The server decides when each reminder rings (habits, prayer times, sleep, waiting tasks);
 *  the phone only sets alarms for those times and reports "I did it" / "Not yet" back. */
final class Plan {
    private Plan() { }

    static final long MIN = 60_000L, HOUR = 60 * MIN;

    /** One reminder in the plan. Each ring has a time, a level (0-3), what Nagu says and a meta line. */
    static final class P {
        String id = "", title = "", kind = "task", who = "", line = "", meta = "";
        int every = 7, level = 0;
        boolean live = false;
        long startAt = 0, dueAt = 0;
        long[] at = new long[0];
        int[] lv = new int[0];
        String[] say = new String[0], mt = new String[0];
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("nagu_plan", Context.MODE_PRIVATE);
    }

    private static JSONObject obj(String s) {
        try { return new JSONObject(s == null || s.isEmpty() ? "{}" : s); } catch (JSONException e) { return new JSONObject(); }
    }

    private static JSONArray arr(String s) {
        try { return new JSONArray(s == null || s.isEmpty() ? "[]" : s); } catch (JSONException e) { return new JSONArray(); }
    }

    // ---------- reading ----------
    static synchronized List<P> items(Context c) {
        List<P> out = new ArrayList<>();
        JSONObject done = obj(prefs(c).getString("doneLocal", "{}"));
        JSONArray a = obj(prefs(c).getString("plan", "{}")).optJSONArray("items");
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || done.has(o.optString("id"))) continue;
            out.add(parse(o));
        }
        return out;
    }

    static P get(Context c, String id) {
        if (id == null) return null;
        for (P p : items(c)) if (p.id.equals(id)) return p;
        return null;
    }

    static boolean sound(Context c) { return obj(prefs(c).getString("plan", "{}")).optBoolean("sound", true); }

    static boolean voice(Context c) { return obj(prefs(c).getString("plan", "{}")).optBoolean("voice", true); }

    static String name(Context c) { return obj(prefs(c).getString("plan", "{}")).optString("name", ""); }

    static boolean kidVoice(Context c) { return obj(prefs(c).getString("plan", "{}")).optBoolean("kidVoice", true); }

    // ---------- Nagu's own texts ----------
    static final String MSG_ID = "__msg";

    /** Nagu's planned texts (and ones the server already sent) that this phone hasn't shown yet, oldest first. */
    private static List<JSONObject> msgsDue(Context c, long from) {
        JSONObject plan = obj(prefs(c).getString("plan", "{}"));
        Set<String> shown = prefs(c).getStringSet("shownMsgs", Collections.emptySet());
        List<JSONObject> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (String k : new String[]{"recent", "msgs"}) {
            JSONArray a = plan.optJSONArray(k);
            if (a == null) continue;
            for (int i = 0; i < a.length(); i++) {
                JSONObject m = a.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("id");
                if (id.isEmpty() || shown.contains(id) || m.optLong("t") < from || !ids.add(id)) continue;
                out.add(m);
            }
        }
        Collections.sort(out, (x, y) -> Long.compare(x.optLong("t"), y.optLong("t")));
        return out;
    }

    /** The texts alarm went off: show what's due now (missed ones up to 15 min late too). */
    static void fireMsgs(Context c) {
        long now = System.currentTimeMillis();
        List<JSONObject> due = new ArrayList<>();
        synchronized (Plan.class) {
            for (JSONObject m : msgsDue(c, now - 15 * MIN)) if (m.optLong("t") <= now + 30_000) due.add(m);
            if (!due.isEmpty()) {
                Set<String> shown = new HashSet<>(prefs(c).getStringSet("shownMsgs", Collections.emptySet()));
                if (shown.size() > 300) shown.clear();
                for (JSONObject m : due) shown.add(m.optString("id"));
                prefs(c).edit().putStringSet("shownMsgs", shown).apply();
            }
        }
        if (!due.isEmpty()) Chat.nagu(c, due);
        scheduleAll(c);
    }

    static boolean loaded(Context c) { return prefs(c).getLong("planAt", 0) > 0; }

    private static P parse(JSONObject o) {
        P p = new P();
        p.id = o.optString("id");
        p.title = o.optString("title");
        p.kind = o.optString("kind", "task");
        p.who = o.optString("who", "");
        p.every = Math.max(1, o.optInt("every", 7));
        p.level = o.optInt("level", 0);
        p.live = o.optBoolean("live", false);
        p.startAt = o.optLong("startAt", 0);
        p.dueAt = o.optLong("dueAt", 0);
        p.line = o.optString("line", "");
        p.meta = o.optString("meta", "");
        JSONArray r = o.optJSONArray("rings");
        int n = r == null ? 0 : r.length();
        p.at = new long[n]; p.lv = new int[n]; p.say = new String[n]; p.mt = new String[n];
        for (int i = 0; i < n; i++) {
            JSONArray x = r.optJSONArray(i);
            if (x == null) continue;
            p.at[i] = x.optLong(0); p.lv[i] = x.optInt(1); p.say[i] = x.optString(2); p.mt[i] = x.optString(3);
        }
        return p;
    }

    /** Items nagging right now (started, not done), most urgent first. */
    static List<P> liveNow(Context c, long now) {
        List<P> out = new ArrayList<>();
        for (P p : items(c)) if (isLive(c, p, now)) out.add(p);
        Collections.sort(out, (a, b) -> {
            boolean la = a.dueAt > 0 && now > a.dueAt, lb = b.dueAt > 0 && now > b.dueAt;
            if (la != lb) return la ? -1 : 1;
            long da = a.dueAt > 0 ? a.dueAt : Long.MAX_VALUE, db = b.dueAt > 0 ? b.dueAt : Long.MAX_VALUE;
            return Long.compare(da, db);
        });
        return out;
    }

    /** Live at `now`: it was live when the plan came, or one of its reminders has rung since. */
    static boolean isLive(Context c, P p, long now) {
        if (p.live) return true;
        for (long t : p.at) if (t <= now) return true;
        return false;
    }

    /** Level at `now`: the level of the latest reminder that has rung. */
    static int levelNow(P p, long now) {
        int lv = p.level;
        for (int i = 0; i < p.at.length; i++) if (p.at[i] <= now) lv = p.lv[i];
        return lv;
    }

    /** The next reminder for this item strictly after `after`, or 0 for none. */
    static long nextRing(Context c, P p, long after) {
        long gap = p.every * MIN;
        long snooze = obj(prefs(c).getString("later", "{}")).optLong(p.id, 0);
        if (snooze > 0) {  // "Not yet" was pressed on this phone: exactly `every` minutes later, then the same rhythm
            long t = snooze;
            while (t <= after) t += gap;
            return t;
        }
        for (long t : p.at) if (t > after) return t;
        if (p.at.length > 0) {  // beyond the plan (offline for a long time): keep the rhythm for up to 12 hours
            long last = p.at[p.at.length - 1], t = last;
            while (t <= after) t += gap;
            if (t - last <= 12 * HOUR && isLive(c, p, after)) return t;
        }
        return 0;
    }

    /** Which planned reminder `at` belongs to, or -1. */
    static int ringIndex(P p, long at) {
        int best = -1;
        long bestD = 90_000;
        for (int i = 0; i < p.at.length; i++) { long d = Math.abs(p.at[i] - at); if (d <= bestD) { bestD = d; best = i; } }
        return best;
    }

    // ---------- alarms ----------
    static synchronized void scheduleAll(Context c) {
        long now = System.currentTimeMillis();
        Set<String> was = new HashSet<>(prefs(c).getStringSet("scheduled", Collections.emptySet()));
        Set<String> keep = new HashSet<>();
        for (P p : items(c)) {
            long t = nextRing(c, p, now);
            if (t > 0) { Nagger.setAlarm(c, p.id, t); keep.add(p.id); }
            else Nagger.cancelAlarm(c, p.id);
            if (isLive(c, p, now)) keep.add(p.id);
        }
        for (String id : was) if (!keep.contains(id)) { Nagger.cancelAlarm(c, id); Nagger.silence(c, id); }
        prefs(c).edit().putStringSet("scheduled", keep).apply();
        List<JSONObject> ms = msgsDue(c, now - 15 * MIN);
        if (!ms.isEmpty()) Nagger.setMsgAlarm(c, ms.get(0).optLong("t")); else Nagger.cancelAlarm(c, MSG_ID);
        NaguWidget.updateAll(c);
        BubbleService.refresh();
    }

    /** Logged out: forget the plan and stop every alarm. */
    static synchronized void clear(Context c) {
        for (String id : prefs(c).getStringSet("scheduled", Collections.emptySet())) { Nagger.cancelAlarm(c, id); Nagger.silence(c, id); }
        Nagger.cancelAlarm(c, MSG_ID);
        Chat.seen(c);
        prefs(c).edit().clear().apply();
        NaguWidget.updateAll(c);
        BubbleService.refresh();
    }

    // ---------- an alarm went off ----------
    static void fire(Context c, String id, long at) {
        P p = get(c, id);
        long now = System.currentTimeMillis();
        if (p == null) { Nagger.cancelAlarm(c, id); return; }
        int i = ringIndex(p, at);
        int lv = i >= 0 ? p.lv[i] : levelNow(p, now);
        String say = i >= 0 ? p.say[i] : (p.line.isEmpty() ? "Time for: " + p.title : p.line);
        String meta = i >= 0 ? p.mt[i] : p.meta;
        Nagger.post(c, p, lv, say, meta);
        long next = nextRing(c, p, Math.max(now, at) + 1000);
        if (next > 0) Nagger.setAlarm(c, id, next); else Nagger.cancelAlarm(c, id);
        NaguWidget.updateAll(c);
        BubbleService.refresh();
    }

    // ---------- answers: show them at once, tell the server when it can be reached ----------
    static void act(Context c, String id, String act) {
        P p = get(c, id);
        long now = System.currentTimeMillis();
        synchronized (Plan.class) {
            SharedPreferences sp = prefs(c);
            JSONObject done = obj(sp.getString("doneLocal", "{}")), later = obj(sp.getString("later", "{}"));
            JSONArray pend = arr(sp.getString("pending", "[]"));
            try {
                if ("done".equals(act)) done.put(id, now);
                else later.put(id, now + (p != null ? p.every : 7) * MIN);
                pend.put(new JSONObject().put("id", id).put("act", act).put("t", now));
            } catch (JSONException ignored) { }
            sp.edit().putString("doneLocal", done.toString()).putString("later", later.toString()).putString("pending", pend.toString()).apply();
        }
        Nagger.silence(c, id);
        scheduleAll(c);
        refreshAsync(c);
    }

    /** Send queued answers. Stops at the first network problem; the rest go next time. */
    private static void flush(Context c) throws java.io.IOException {
        while (true) {
            JSONObject a;
            synchronized (Plan.class) {
                JSONArray pend = arr(prefs(c).getString("pending", "[]"));
                if (pend.length() == 0) return;
                a = pend.optJSONObject(0);
            }
            boolean stale = a == null || ("later".equals(a.optString("act")) && System.currentTimeMillis() - a.optLong("t") > 30 * MIN);
            if (!stale) {
                try {
                    JSONObject body = new JSONObject();
                    try { body.put("id", a.optString("id")).put("act", a.optString("act")); } catch (JSONException ignored) { }
                    Api.post(c, "/api/act", body, 10_000);
                } catch (Api.Refused e) { /* the item is gone on the server: drop this answer */ }
            }
            synchronized (Plan.class) {
                JSONArray pend = arr(prefs(c).getString("pending", "[]")), rest = new JSONArray();
                for (int i = 1; i < pend.length(); i++) rest.put(pend.opt(i));
                prefs(c).edit().putString("pending", rest.toString()).apply();
            }
        }
    }

    /** Get the latest plan from the server and set every alarm. Blocking: call it off the main thread. */
    static boolean refresh(Context c, int timeoutMs) {
        if (Api.token(c).isEmpty()) return false;
        try {
            flush(c);
            Chat.flush(c);
            JSONObject d = Api.get(c, "/api/plan", timeoutMs);
            synchronized (Plan.class) {
                SharedPreferences sp = prefs(c);
                // keep local answers that haven't reached the server yet
                Set<String> waiting = new HashSet<>();
                JSONArray pend = arr(sp.getString("pending", "[]"));
                for (int i = 0; i < pend.length(); i++) { JSONObject a = pend.optJSONObject(i); if (a != null) waiting.add(a.optString("id")); }
                JSONObject done = obj(sp.getString("doneLocal", "{}")), later = obj(sp.getString("later", "{}"));
                JSONObject done2 = new JSONObject(), later2 = new JSONObject();
                try {
                    for (String k : waiting) { if (done.has(k)) done2.put(k, done.get(k)); if (later.has(k)) later2.put(k, later.get(k)); }
                } catch (JSONException ignored) { }
                sp.edit().putString("plan", d.toString()).putLong("planAt", System.currentTimeMillis())
                        .putString("doneLocal", done2.toString()).putString("later", later2.toString()).apply();
            }
            scheduleAll(c);
            return true;
        } catch (Api.AuthError e) {
            Api.setToken(c, "");
            clear(c);
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static volatile boolean running = false, again = false;

    static void refreshAsync(Context c) {
        final Context app = c.getApplicationContext();
        synchronized (Plan.class) {
            if (running) { again = true; return; }
            running = true;
        }
        new Thread(() -> {
            while (true) {
                again = false;
                refresh(app, 15_000);
                synchronized (Plan.class) { if (!again) { running = false; return; } }
            }
        }, "nagu-sync").start();
    }
}
