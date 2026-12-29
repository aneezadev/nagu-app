package app.nagu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Buttons on the reminder notification and the floating-button notification. */
public class ActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String id = intent.getStringExtra("id");
        String a = intent.getAction();
        if ("app.nagu.DONE".equals(a) && id != null) {
            Nagger.done(c, id);
            Toast.makeText(c, "Done! Finally, my bells can rest.", Toast.LENGTH_SHORT).show();
        } else if ("app.nagu.LATER".equals(a) && id != null) {
            Item it = Store.get(c, id);
            Nagger.notYet(c, id);
            if (it != null) Toast.makeText(c, "OK. Exactly " + it.every + " min from now, I'm back.", Toast.LENGTH_SHORT).show();
        } else if ("app.nagu.HIDE_BUBBLE".equals(a)) {
            Store.setBubble(c, false);
            BubbleService.stop(c);
        }
    }
}
