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
        List<Item> live = Nagger.liveItems(c, now);
        List<String> lines = new ArrayList<>();
        int top = 0;
        for (Item it : live) {
            top = Math.max(top, Nagger.level(c, it, now));
            String extra = Nagger.late(it, now) ? "LATE" : it.dueAt > 0 ? "by " + Nagger.clock(c, it.dueAt) : "reminded " + Nagger.nagsOf(it, now) + "\u00d7";
            lines.add("\u2022 " + it.title + " \u00b7 " + extra);
        }
        if (lines.size() < 3) {
            for (Item it : Store.all(c)) {
                if (lines.size() >= 3) break;
                if (!it.isHabit() && "active".equals(it.status) && it.startAt > now) lines.add("\u25cb " + it.title + " \u00b7 " + Nagger.dateLabel(c, it.startAt));
            }
        }
        v.setTextViewText(R.id.w_title, live.isEmpty() ? "Nagu \u00b7 all quiet" : "Nagu \u00b7 " + live.size() + " waiting");
        v.setImageViewResource(R.id.w_face, live.isEmpty() ? R.drawable.nagu_proud : Ui.faceFor(top));
        int[] ids = {R.id.w_line1, R.id.w_line2, R.id.w_line3};
        for (int i = 0; i < 3; i++) v.setTextViewText(ids[i], i < lines.size() ? lines.get(i) : (i == 0 && lines.isEmpty() ? "Nothing to nag about. Suspicious." : ""));

        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent add = new Intent(c, AddActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent say = new Intent(c, AddActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("voice", true).setAction("app.nagu.SAY");
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 101, open, f));
        v.setOnClickPendingIntent(R.id.w_add, PendingIntent.getActivity(c, 102, add, f));
        v.setOnClickPendingIntent(R.id.w_mic, PendingIntent.getActivity(c, 103, say, f));
        return v;
    }
}
