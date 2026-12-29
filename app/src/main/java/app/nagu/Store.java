package app.nagu;

import android.content.Context;
import android.content.SharedPreferences;

/** Phone-only settings (the floating bubble), and the tasks from the old offline version for moving into the account. */
public final class Store {
    private Store() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("nagu", Context.MODE_PRIVATE);
    }

    public static boolean bubble(Context c) { return prefs(c).getBoolean("bubble", false); }
    public static void setBubble(Context c, boolean v) { prefs(c).edit().putBoolean("bubble", v).apply(); }
    public static int bubbleX(Context c) { return prefs(c).getInt("bx", 0); }
    public static int bubbleY(Context c) { return prefs(c).getInt("by", 400); }
    public static void setBubblePos(Context c, int x, int y) { prefs(c).edit().putInt("bx", x).putInt("by", y).apply(); }

    /** The old version's tasks as JSON, or "[]" once they've been moved (or declined). */
    public static String oldItems(Context c) { return prefs(c).getBoolean("oldMoved", false) ? "[]" : prefs(c).getString("items", "[]"); }
    public static void oldItemsDone(Context c) { prefs(c).edit().putBoolean("oldMoved", true).apply(); }
}
