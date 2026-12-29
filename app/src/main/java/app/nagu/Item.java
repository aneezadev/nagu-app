package app.nagu;

import org.json.JSONException;
import org.json.JSONObject;

/** One reminder: a task for today or a daily habit. */
public final class Item {
    public String id = "";
    public String kind = "task";          // "task" or "habit"
    public String title = "";
    public String cat = "other";
    public String who = "";
    public String status = "active";      // task: active, done, missed, dropped
    public String time = "19:00";         // habit: when nagging starts each day
    public long startAt, dueAt, nextAt, createdAt, doneAt, endAt;
    public int every = 7;                 // minutes between reminders
    public int nags = 0;                  // task: reminders sent so far
    public int daysMask = 127;            // habit: bit 0 = Sunday ... bit 6 = Saturday
    public boolean paused = false;
    public JSONObject log = new JSONObject(); // habit: "yyyy-MM-dd" -> {done, nags, nextAt}

    public boolean isHabit() { return "habit".equals(kind); }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("kind", kind); o.put("title", title); o.put("cat", cat); o.put("who", who);
            o.put("status", status); o.put("time", time); o.put("startAt", startAt); o.put("dueAt", dueAt);
            o.put("nextAt", nextAt); o.put("createdAt", createdAt); o.put("doneAt", doneAt); o.put("endAt", endAt);
            o.put("every", every); o.put("nags", nags); o.put("daysMask", daysMask); o.put("paused", paused);
            o.put("log", log);
        } catch (JSONException ignored) { }
        return o;
    }

    public static Item fromJson(JSONObject o) {
        Item it = new Item();
        it.id = o.optString("id", "");
        it.kind = o.optString("kind", "task");
        it.title = o.optString("title", "");
        it.cat = o.optString("cat", "other");
        it.who = o.optString("who", "");
        it.status = o.optString("status", "active");
        it.time = o.optString("time", "19:00");
        it.startAt = o.optLong("startAt", 0);
        it.dueAt = o.optLong("dueAt", 0);
        it.nextAt = o.optLong("nextAt", 0);
        it.createdAt = o.optLong("createdAt", 0);
        it.doneAt = o.optLong("doneAt", 0);
        it.endAt = o.optLong("endAt", 0);
        it.every = Math.max(1, o.optInt("every", 7));
        it.nags = o.optInt("nags", 0);
        it.daysMask = o.optInt("daysMask", 127);
        it.paused = o.optBoolean("paused", false);
        JSONObject lg = o.optJSONObject("log");
        it.log = lg != null ? lg : new JSONObject();
        return it;
    }

    /** Today's habit log entry, created if missing. */
    public JSONObject day(String key) {
        JSONObject d = log.optJSONObject(key);
        if (d == null) {
            d = new JSONObject();
            try { log.put(key, d); } catch (JSONException ignored) { }
        }
        return d;
    }
}
