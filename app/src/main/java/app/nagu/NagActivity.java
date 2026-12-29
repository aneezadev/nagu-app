package app.nagu;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** The full-screen nag: rings, talks, and won't leave until you answer. */
public class NagActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private Ringtone ring;
    private Vibrator vib;
    private TextToSpeech tts;
    private boolean ringing = false;
    private String id;
    private LinearLayout buttons, confirm;

    private final Runnable keepRinging = new Runnable() {
        @Override public void run() {
            if (!ringing || ring == null) return;
            if (!ring.isPlaying()) ring.play();
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        show(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        stopAll();
        show(intent);
    }

    private void show(Intent intent) {
        id = intent.getStringExtra("id");
        Item it = id == null ? null : Store.get(this, id);
        long now = System.currentTimeMillis();
        if (it == null || !Nagger.live(it, now)) { finish(); return; }
        Nagger.silence(this, it);
        int lv = Nagger.level(this, it, now);
        String line = Nagger.line(this, it, now);

        int bg = lv >= 3 ? 0xFFD7263D : lv == 2 ? Ui.RED : Ui.SUN;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        LinearLayout root = Ui.col(this);
        root.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 20);
        root.setPadding(p, p * 2, p, p);
        scroll.addView(root);

        LinearLayout card = Ui.card(this, Ui.WHITE);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(card, Ui.full(this, 0));

        ImageView face = new ImageView(this);
        face.setImageResource(Ui.faceFor(lv));
        card.addView(face, new LinearLayout.LayoutParams(Ui.dp(this, 150), Ui.dp(this, 150)));

        TextView say = Ui.text(this, line, 22, true, Ui.INK);
        say.setGravity(Gravity.CENTER);
        card.addView(say, Ui.full(this, 10));

        TextView title = Ui.text(this, it.title, 30, true, Ui.INK);
        title.setGravity(Gravity.CENTER);
        title.setBackground(Ui.box(this, 0xFFFFE36E, 12, 3));
        title.setPadding(p, p / 4, p, p / 4);
        title.setRotation(-1.5f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = Ui.dp(this, 12);
        card.addView(title, tl);

        TextView meta = Ui.text(this, Nagger.meta(this, it, now), 15, true, Ui.MUTE);
        meta.setGravity(Gravity.CENTER);
        card.addView(meta, Ui.full(this, 10));

        buttons = Ui.col(this);
        Button done = Ui.button(this, "I did it!", Ui.TEAL, Ui.INK);
        done.setTextSize(22);
        done.setMinHeight(Ui.dp(this, 62));
        Button later = Ui.button(this, "Not yet. Remind me in " + it.every + " min", Ui.WHITE, Ui.INK);
        buttons.addView(done, Ui.full(this, 0));
        buttons.addView(later, Ui.full(this, 10));
        card.addView(buttons, Ui.full(this, 16));

        confirm = Ui.col(this);
        TextView q = Ui.text(this, "Really done? Nagu trusts you\u2026 mostly.", 20, true, Ui.INK);
        q.setGravity(Gravity.CENTER);
        Button yes = Ui.button(this, "Yes, it's really done", Ui.TEAL, Ui.INK);
        Button no = Ui.button(this, "Okay, not yet", Ui.WHITE, Ui.INK);
        confirm.addView(q, Ui.full(this, 0));
        confirm.addView(yes, Ui.full(this, 10));
        confirm.addView(no, Ui.full(this, 10));
        confirm.setVisibility(LinearLayout.GONE);
        card.addView(confirm, Ui.full(this, 16));

        done.setOnClickListener(v -> { buttons.setVisibility(LinearLayout.GONE); confirm.setVisibility(LinearLayout.VISIBLE); });
        no.setOnClickListener(v -> { confirm.setVisibility(LinearLayout.GONE); buttons.setVisibility(LinearLayout.VISIBLE); });
        yes.setOnClickListener(v -> {
            stopAll();
            Nagger.done(this, id);
            face.setImageResource(R.drawable.nagu_proud);
            say.setText(it.who.isEmpty() ? "Look at you! Done!" : it.who + " will be happy. Look at you!");
            confirm.setVisibility(LinearLayout.GONE);
            speak("Look at you! Done!", false);
            h.postDelayed(this::finish, 1800);
        });
        later.setOnClickListener(v -> {
            stopAll();
            Nagger.notYet(this, id);
            Toast.makeText(this, "OK. Exactly " + it.every + " min from now, I'm back.", Toast.LENGTH_SHORT).show();
            finish();
        });

        setContentView(scroll);
        startAlarm(line);
    }

    private void startAlarm(String line) {
        vib = getSystemService(Vibrator.class);
        try { if (vib != null) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 400, 600, 1200}, 0)); } catch (Exception ignored) { }
        if (Store.voice(this)) speak(line, true);
        else ringNow();
        h.postDelayed(this::stopAll, 60_000);
    }

    private void ringNow() {
        if (!Store.sound(this) || ringing) return;
        Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        ring = RingtoneManager.getRingtone(this, u);
        if (ring == null) return;
        ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        ringing = true;
        ring.play();
        h.postDelayed(keepRinging, 1000);
    }

    private void speak(String text, boolean ringAfter) {
        if (tts != null) { tts.shutdown(); tts = null; }
        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS || tts == null) { if (ringAfter) h.post(this::ringNow); return; }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String u) { }
                @Override public void onDone(String u) { if (ringAfter) h.post(NagActivity.this::ringNow); }
                @Override public void onError(String u) { if (ringAfter) h.post(NagActivity.this::ringNow); }
            });
            Bundle params = new Bundle();
            params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "nag");
        });
    }

    private void stopAll() {
        ringing = false;
        h.removeCallbacksAndMessages(null);
        if (ring != null) { try { ring.stop(); } catch (Exception ignored) { } ring = null; }
        if (vib != null) { try { vib.cancel(); } catch (Exception ignored) { } }
        if (tts != null) { try { tts.stop(); } catch (Exception ignored) { } }
    }

    @Override
    public void onBackPressed() {
        Toast.makeText(this, "Nope. You have to pick a button.", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        stopAll();
        if (tts != null) { tts.shutdown(); tts = null; }
        super.onDestroy();
    }
}
