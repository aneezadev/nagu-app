package app.nagu;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;

/** Home screen widget: what's nagging you, plus Add and Say it buttons. */
public class NaguWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { updateAll(c); }

    static void updateAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (m == null) return;
        int[] ids = m.getAppWidgetIds(new ComponentName(c, NaguWidget.class));
        if (ids == null || ids.length == 0) return;
        m.updateAppWidget(ids, build(c));
    }

    private static RemoteViews build(Context c) {
        long now = System.currentTimeMillis();
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_nagu);
        List<Plan.P> live = Plan.liveNow(c, now);
        List<String> lines = new ArrayList<>();
        int top = 0;
        for (Plan.P it : live) {
            top = Math.max(top, Plan.levelNow(it, now));
            String extra = it.dueAt > 0 && now > it.dueAt ? "LATE" : it.dueAt > 0 ? "by " + Nagger.clock(c, it.dueAt) : it.kind.equals("habit") ? "habit" : "nagging";
            lines.add("\u2022 " + it.title + " \u00b7 " + extra);
        }
        java.util.Set<String> liveIds = new java.util.HashSet<>();
        for (Plan.P it : live) liveIds.add(it.id);
        if (lines.size() < 3) {
            for (Plan.P it : Plan.items(c)) {
                if (lines.size() >= 3) break;
                if (liveIds.contains(it.id)) continue;
                long next = Plan.nextRing(c, it, now);
                if (next > 0) lines.add("\u25cb " + it.title + " \u00b7 " + Nagger.clock(c, next));
            }
        }
        if (Api.token(c).isEmpty()) { lines.clear(); lines.add("Open Nagu and log in to see your reminders."); }
        v.setTextViewText(R.id.w_title, live.isEmpty() ? "Nagu \u00b7 all quiet" : "Nagu \u00b7 " + live.size() + " waiting");
        v.setImageViewResource(R.id.w_face, live.isEmpty() ? R.drawable.nagu_proud : Ui.faceFor(top));
        int[] ids = {R.id.w_line1, R.id.w_line2, R.id.w_line3};
        for (int i = 0; i < 3; i++) v.setTextViewText(ids[i], i < lines.size() ? lines.get(i) : (i == 0 && lines.isEmpty() ? "Nothing to nag about. Suspicious." : ""));

        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent add = new Intent(c, AddActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setAction("app.nagu.ADD");
        Intent say = new Intent(c, AddActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("voice", true).setAction("app.nagu.SAY");
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 101, open, f));
        v.setOnClickPendingIntent(R.id.w_add, PendingIntent.getActivity(c, 102, add, f));
        v.setOnClickPendingIntent(R.id.w_mic, PendingIntent.getActivity(c, 103, say, f));
        return v;
    }
}
