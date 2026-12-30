package app.nagu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Buttons on the reminder notification and the floating-button notification. */
public class ActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String id = intent.getStringExtra("id");
        String a = intent.getAction();
        if ("app.nagu.DONE".equals(a) && id != null) {
            Plan.act(c, id, "done");
            Toast.makeText(c, "Done! Finally, my bells can rest.", Toast.LENGTH_SHORT).show();
        } else if ("app.nagu.LATER".equals(a) && id != null) {
            Plan.act(c, id, "later");
            Toast.makeText(c, "OK. Exactly " + intent.getIntExtra("every", 7) + " min from now, I'm back.", Toast.LENGTH_SHORT).show();
        } else if ("app.nagu.REPLY".equals(a)) {
            Bundle res = RemoteInput.getResultsFromIntent(intent);
            CharSequence t = res == null ? null : res.getCharSequence("reply");
            if (t == null || t.toString().trim().isEmpty()) return;
            final String text = t.toString().trim();
            final PendingResult r = goAsync();
            final Context app = c.getApplicationContext();
            new Thread(() -> {
                try { Chat.reply(app, text); } finally { r.finish(); }
            }, "nagu-reply").start();
        } else if ("app.nagu.HIDE_BUBBLE".equals(a)) {
            Store.setBubble(c, false);
            BubbleService.stop(c);
        }
    }
}
