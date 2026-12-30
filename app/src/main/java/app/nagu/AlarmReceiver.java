package app.nagu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** An alarm went off: check the server quickly (it may be done on another device), then nag. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        final String id = intent.getStringExtra("id");
        final long at = intent.getLongExtra("at", System.currentTimeMillis());
        if (id == null) return;
        final PendingResult r = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                Plan.refresh(app, 4_000);
                if (Plan.MSG_ID.equals(id)) Plan.fireMsgs(app);
                else Plan.fire(app, id, at);
            } finally {
                r.finish();
            }
        }, "nagu-alarm").start();
    }
}
