package app.nagu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** Keeps reminders and settings on this phone. */
public final class Store {
    private Store() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("nagu", Context.MODE_PRIVATE);
    }

    public static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("items", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Item.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignored) { }
        return out;
    }

    private static void write(Context c, List<Item> items) {
        JSONArray a = new JSONArray();
        for (Item it : items) a.put(it.toJson());
        prefs(c).edit().putString("items", a.toString()).apply();
    }

    public static synchronized Item get(Context c, String id) {
        for (Item it : all(c)) if (it.id.equals(id)) return it;
        return null;
    }

    public static synchronized void put(Context c, Item item) {
        List<Item> items = all(c);
        boolean found = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id.equals(item.id)) { items.set(i, item); found = true; break; }
        }
        if (!found) items.add(item);
        write(c, items);
    }

    public static synchronized void remove(Context c, String id) {
        List<Item> items = all(c);
        for (int i = items.size() - 1; i >= 0; i--) if (items.get(i).id.equals(id)) items.remove(i);
        write(c, items);
    }

    // ----- settings -----
    public static String name(Context c) { return prefs(c).getString("name", ""); }
    public static void setName(Context c, String v) { prefs(c).edit().putString("name", v).apply(); }
    public static String level(Context c) { return prefs(c).getString("level", "stubborn"); }
    public static void setLevel(Context c, String v) { prefs(c).edit().putString("level", v).apply(); }
    public static boolean sound(Context c) { return prefs(c).getBoolean("sound", true); }
    public static void setSound(Context c, boolean v) { prefs(c).edit().putBoolean("sound", v).apply(); }
    public static boolean voice(Context c) { return prefs(c).getBoolean("voice", true); }
    public static void setVoice(Context c, boolean v) { prefs(c).edit().putBoolean("voice", v).apply(); }
    public static boolean quiet(Context c) { return prefs(c).getBoolean("quiet", true); }
    public static void setQuiet(Context c, boolean v) { prefs(c).edit().putBoolean("quiet", v).apply(); }
    public static String quietFrom(Context c) { return prefs(c).getString("qFrom", "23:00"); }
    public static void setQuietFrom(Context c, String v) { prefs(c).edit().putString("qFrom", v).apply(); }
    public static String quietTo(Context c) { return prefs(c).getString("qTo", "07:00"); }
    public static void setQuietTo(Context c, String v) { prefs(c).edit().putString("qTo", v).apply(); }
    public static boolean bubble(Context c) { return prefs(c).getBoolean("bubble", false); }
    public static void setBubble(Context c, boolean v) { prefs(c).edit().putBoolean("bubble", v).apply(); }
    public static int bubbleX(Context c) { return prefs(c).getInt("bx", 0); }
    public static int bubbleY(Context c) { return prefs(c).getInt("by", 400); }
    public static void setBubblePos(Context c, int x, int y) { prefs(c).edit().putInt("bx", x).putInt("by", y).apply(); }
    public static boolean welcomed(Context c) { return prefs(c).getBoolean("welcomed", false); }
    public static void setWelcomed(Context c) { prefs(c).edit().putBoolean("welcomed", true).apply(); }
}
