package app.nagu;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

/** The floating Nagu button that stays on top of every app. */
public class BubbleService extends Service {
    private static BubbleService instance;
    private WindowManager wm;
    private FrameLayout view;
    private ImageView face;
    private TextView badge;
    private WindowManager.LayoutParams lp;

    static void start(Context c) {
        if (!Settings.canDrawOverlays(c)) return;
        try { c.startForegroundService(new Intent(c, BubbleService.class)); } catch (Exception ignored) { }
    }

    static void stop(Context c) { c.stopService(new Intent(c, BubbleService.class)); }

    static void refresh() { new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { if (instance != null) instance.update(); }); }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        Ui.init(this);
        Nagger.channels(this);
        PendingIntent hide = PendingIntent.getBroadcast(this, 301, new Intent(this, ActionReceiver.class).setAction("app.nagu.HIDE_BUBBLE"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 302, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, Nagger.CH_BUBBLE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Nagu's floating button is on")
                .setContentText("Tap it from any app to add a task.")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Hide button", hide).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(9, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(9, n);
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        addBubble();
        instance = this;
        update();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }

    @SuppressLint("ClickableViewAccessibility")
    private void addBubble() {
        wm = getSystemService(WindowManager.class);
        int size = Ui.dp(this, 64);
        view = new FrameLayout(this);
        face = new ImageView(this);
        face.setImageResource(R.drawable.nagu_calm);
        face.setBackground(Ui.box(this, Ui.CARD, 32, 3));
        int p = Ui.dp(this, 6);
        face.setPadding(p, p, p, p);
        face.setContentDescription("Add a task");
        view.addView(face, new FrameLayout.LayoutParams(size, size));
        badge = Ui.text(this, "", 13, true, Ui.TAPE_INK);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Ui.box(this, Ui.PINK_T, 12, 2));
        badge.setMinWidth(Ui.dp(this, 24));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 24), Gravity.TOP | Gravity.END);
        view.addView(badge, bl);
        lp = new WindowManager.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 72),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Store.bubbleX(this);
        lp.y = Store.bubbleY(this);

        view.setOnTouchListener(new android.view.View.OnTouchListener() {
            float downX, downY; int startX, startY; long downAt; boolean moved;
            @Override public boolean onTouch(android.view.View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY(); startX = lp.x; startY = lp.y; downAt = System.currentTimeMillis(); moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - downX), dy = (int) (e.getRawY() - downY);
                        if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true;
                        if (moved) { lp.x = startX + dx; lp.y = startY + dy; try { wm.updateViewLayout(view, lp); } catch (Exception ignored) { } }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) Store.setBubblePos(BubbleService.this, lp.x, lp.y);
                        else if (System.currentTimeMillis() - downAt > 600) openApp(MainActivity.class, false);
                        else openApp(AddActivity.class, false);
                        return true;
                    default:
                        return false;
                }
            }
        });
        try { wm.addView(view, lp); } catch (Exception e) { view = null; }
    }

    private void openApp(Class<?> cls, boolean voice) {
        Intent i = new Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (voice) i.putExtra("voice", true);
        try { startActivity(i); } catch (Exception ignored) { }
    }

    void update() {
        if (view == null) return;
        long now = System.currentTimeMillis();
        List<Plan.P> live = Plan.liveNow(this, now);
        int top = 0;
        for (Plan.P it : live) top = Math.max(top, Plan.levelNow(it, now));
        face.setImageResource(live.isEmpty() ? R.drawable.nagu_calm : Ui.faceFor(top));
        badge.setText(String.valueOf(live.size()));
        badge.setVisibility(live.isEmpty() ? TextView.GONE : TextView.VISIBLE);
        face.setBackground(Ui.box(this, top >= 2 ? Ui.PINK_T : Ui.CARD, 32, 3));
    }

    @Override
    public void onDestroy() {
        instance = null;
        if (view != null && wm != null) { try { wm.removeView(view); } catch (Exception ignored) { } }
        super.onDestroy();
    }
}
