package app.nagu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;

/** Nagu's own texts (good morning, "what are you doing?") as chat notifications that pop with the
 *  phone's message sound, and replies typed straight into the notification. */
final class Chat {
    private Chat() { }

    static final String CH_MSG = "nagu_msgs_v1";
    private static final int NOTIF = 0x4E4147;

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("nagu_chat", Context.MODE_PRIVATE);
    }

    private static JSONArray arr(String s) {
        try { return new JSONArray(s == null || s.isEmpty() ? "[]" : s); } catch (JSONException e) { return new JSONArray(); }
    }

    static void channel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CH_MSG, "Messages from Nagu", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Good morning texts and Nagu asking what you're doing");
        ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 120, 80, 120});
        ch.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
        nm.createNotificationChannel(ch);
    }

    // ---------- the conversation shown in the notification ----------
    private static synchronized void addLine(Context c, String who, String text) {
        JSONArray a = arr(prefs(c).getString("thread", "[]")), out = new JSONArray();
        try { a.put(new JSONObject().put("who", who).put("text", text).put("t", System.currentTimeMillis())); } catch (JSONException ignored) { }
        for (int i = Math.max(0, a.length() - 6); i < a.length(); i++) out.put(a.opt(i));
        prefs(c).edit().putString("thread", out.toString()).apply();
    }

    /** You opened the chat in the app: the notification has done its job. */
    static synchronized void seen(Context c) {
        prefs(c).edit().putString("thread", "[]").apply();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF);
    }

    private static Icon naguIcon(Context c) {
        try {
            Drawable d = c.getDrawable(R.drawable.nagu_calm);
            if (d == null) return null;
            Bitmap bm = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            d.setBounds(8, 8, 152, 152);
            d.draw(cv);
            return Icon.createWithBitmap(bm);
        } catch (Exception e) { return null; }
    }

    /** Nagu texted: add his lines and pop the notification (sound and vibration if alert). */
    static void nagu(Context c, List<JSONObject> msgs) {
        String[] quick = new String[0];
        for (JSONObject m : msgs) {
            addLine(c, "nagu", m.optString("text"));
            JSONArray q = m.optJSONArray("quick");
            if (q != null && q.length() > 0) { quick = new String[q.length()]; for (int i = 0; i < q.length(); i++) quick[i] = q.optString(i); }
        }
        prefs(c).edit().putString("quick", new JSONArray(java.util.Arrays.asList(quick)).toString()).apply();
        show(c, true);
    }

    @android.annotation.TargetApi(28)
    private static Notification.MessagingStyle styleWithPeople(Context c, JSONArray thread) {
        Icon ic = naguIcon(c);
        Person.Builder pb = new Person.Builder().setName("Nagu").setKey("nagu");
        if (ic != null) pb.setIcon(ic);
        Person nagu = pb.build();
        Notification.MessagingStyle style = new Notification.MessagingStyle(new Person.Builder().setName("You").setKey("me").build());
        for (int i = 0; i < thread.length(); i++) {
            JSONObject m = thread.optJSONObject(i);
            if (m == null) continue;
            boolean me = "me".equals(m.optString("who"));
            style.addMessage(new Notification.MessagingStyle.Message(m.optString("text"), m.optLong("t"), me ? null : nagu));
        }
        return style;
    }

    static void show(Context c, boolean alert) {
        channel(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        JSONArray thread = arr(prefs(c).getString("thread", "[]")), q = arr(prefs(c).getString("quick", "[]"));
        if (thread.length() == 0) { nm.cancel(NOTIF); return; }
        Notification.MessagingStyle style = Build.VERSION.SDK_INT >= 28 ? styleWithPeople(c, thread) : new Notification.MessagingStyle("You");
        String lastNagu = "";
        for (int i = 0; i < thread.length(); i++) {
            JSONObject m = thread.optJSONObject(i);
            if (m == null) continue;
            boolean me = "me".equals(m.optString("who"));
            if (!me) lastNagu = m.optString("text");
            if (Build.VERSION.SDK_INT < 28) style.addMessage(m.optString("text"), m.optLong("t"), me ? "You" : "Nagu");
        }
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(c, NOTIF, new Intent(c, MainActivity.class).putExtra("chat", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), f);
        CharSequence[] choices = new CharSequence[Math.min(q.length(), 5)];
        for (int i = 0; i < choices.length; i++) choices[i] = q.optString(i);
        RemoteInput ri = new RemoteInput.Builder("reply").setLabel("Reply to Nagu").setChoices(choices.length > 0 ? choices : null).build();
        int mf = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent replyPi = PendingIntent.getBroadcast(c, NOTIF + 1, new Intent(c, ActionReceiver.class).setAction("app.nagu.REPLY"), mf);
        Icon small = Icon.createWithResource(c, R.drawable.ic_stat);
        Notification.Action reply = new Notification.Action.Builder(small, "Reply", replyPi).addRemoteInput(ri).setAllowGeneratedReplies(true).build();
        Notification.Builder b = new Notification.Builder(c, CH_MSG)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFFE8707D)
                .setContentTitle("Nagu")
                .setContentText(lastNagu)
                .setStyle(style)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setOnlyAlertOnce(!alert)
                .setShowWhen(true)
                .addAction(reply);
        if (alert) nm.cancel(NOTIF);  // a new text pops again, even if an older one is still showing
        try { nm.notify(NOTIF, b.build()); } catch (SecurityException ignored) { }
    }

    // ---------- your replies ----------
    /** A reply typed in the notification. Blocking: call it off the main thread. */
    static void reply(Context c, String text) {
        String id = "a" + Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1e6), 36);
        addLine(c, "me", text);
        show(c, false);
        try {
            String r = send(c, id, text);
            if (r != null) addLine(c, "nagu", r);
        } catch (IOException e) {
            queue(c, id, text);
            addLine(c, "nagu", "No internet! I'll read it as soon as you're back online.");
        }
        prefs(c).edit().putString("quick", "[]").apply();
        show(c, false);
        Plan.refreshAsync(c);
    }

    private static String send(Context c, String id, String text) throws IOException {
        JSONObject body = new JSONObject();
        try { body.put("id", id).put("text", text); } catch (JSONException ignored) { }
        JSONObject d = Api.post(c, "/api/chat", body, 12_000);
        JSONArray ms = d.optJSONArray("messages");
        if (ms != null) for (int i = 0; i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m != null && "nagu".equals(m.optString("who"))) return m.optString("text");
        }
        return null;
    }

    private static synchronized void queue(Context c, String id, String text) {
        JSONArray a = arr(prefs(c).getString("out", "[]"));
        try { a.put(new JSONObject().put("id", id).put("text", text)); } catch (JSONException ignored) { }
        prefs(c).edit().putString("out", a.toString()).apply();
    }

    /** Send replies typed while offline. Stops at the first network problem. */
    static void flush(Context c) throws IOException {
        while (true) {
            JSONObject a;
            synchronized (Chat.class) {
                JSONArray out = arr(prefs(c).getString("out", "[]"));
                if (out.length() == 0) return;
                a = out.optJSONObject(0);
            }
            if (a != null) {
                try { send(c, a.optString("id"), a.optString("text")); } catch (Api.Refused e) { /* drop it */ }
            }
            synchronized (Chat.class) {
                JSONArray out = arr(prefs(c).getString("out", "[]")), rest = new JSONArray();
                for (int i = 1; i < out.length(); i++) rest.put(out.opt(i));
                prefs(c).edit().putString("out", rest.toString()).apply();
            }
        }
    }

}
