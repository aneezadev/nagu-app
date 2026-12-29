package app.nagu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart, an update or a clock change: set every alarm again and get the latest plan. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        Plan.scheduleAll(c);
        SyncJob.ensure(c);
        Plan.refreshAsync(c);
        if (Store.bubble(c)) BubbleService.start(c);
    }
}
