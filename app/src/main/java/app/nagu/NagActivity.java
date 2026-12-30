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
        // The task may have been finished here or on another device since the alarm was set.
        if (id == null || Plan.get(this, id) == null) { finish(); return; }
        Nagger.silence(this, id);
        final String titleText = intent.getStringExtra("title") != null ? intent.getStringExtra("title") : "";
        final String line = intent.getStringExtra("say") != null ? intent.getStringExtra("say") : "Time for: " + titleText;
        final String metaText = intent.getStringExtra("meta") != null ? intent.getStringExtra("meta") : "";
        final String who = intent.getStringExtra("who") != null ? intent.getStringExtra("who") : "";
        final int lv = intent.getIntExtra("level", 0);
        final int every = intent.getIntExtra("every", 7);

        Ui.init(this);
        ScrollView scroll = new ScrollView(this);
        if (lv >= 3) scroll.setBackgroundColor(Ui.CORAL);
        else if (lv == 2) scroll.setBackgroundColor(Ui.PINK_T);
        else scroll.setBackground(new Ui.Paper(this));
        scroll.setFillViewport(true);
        LinearLayout root = Ui.col(this);
        root.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 20);
        root.setPadding(p, p * 2, p, p);
        scroll.addView(root);

        LinearLayout card = Ui.card(this, Ui.CARD);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(card, Ui.full(this, 0));

        TextView heyYou = Ui.tape(this, lv >= 3 ? "HEY! YOU!" : "hey, you!", Ui.MUSTARD, -3f);
        LinearLayout.LayoutParams hl = Ui.wrap(this, 0);
        hl.topMargin = Ui.dp(this, 4);
        card.addView(heyYou, hl);

        ImageView face = new ImageView(this);
        face.setImageResource(Ui.faceFor(lv));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(Ui.dp(this, 160), Ui.dp(this, 160));
        fl.topMargin = Ui.dp(this, 12);
        card.addView(face, fl);

        TextView title = Ui.hand(this, titleText, 40, Ui.INK);
        title.setGravity(Gravity.CENTER);
        title.setLineSpacing(0, 0.9f);
        card.addView(title, Ui.full(this, 10));

        TextView say = Ui.text(this, line, 17, true, Ui.INK);
        say.setGravity(Gravity.CENTER);
        say.setBackground(Ui.sticker(this, Ui.CARD, 16, 3, 4, false));
        say.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 19), Ui.dp(this, 16));
        card.addView(say, Ui.full(this, 12));

        TextView meta = Ui.text(this, metaText, 14, false, Ui.MUTE);
        meta.setGravity(Gravity.CENTER);
        card.addView(meta, Ui.full(this, 10));

        buttons = Ui.col(this);
        Button done = Ui.button(this, "I did it!", Ui.MINT, Ui.INK);
        Ui.useHand(done, 28);
        done.setMinHeight(Ui.dp(this, 64));
        done.setMinimumHeight(Ui.dp(this, 64));
        Button later = Ui.button(this, "Not yet. Remind me in " + every + " min", Ui.CARD, Ui.INK);
        buttons.addView(done, Ui.full(this, 0));
        buttons.addView(later, Ui.full(this, 10));
        card.addView(buttons, Ui.full(this, 16));

        confirm = Ui.col(this);
        TextView q = Ui.hand(this, "Really done? Nagu trusts you\u2026 mostly.", 24, Ui.INK);
        q.setGravity(Gravity.CENTER);
        Button yes = Ui.button(this, "Yes, it's really done", Ui.MINT, Ui.INK);
        Button no = Ui.button(this, "Okay, not yet", Ui.CARD, Ui.INK);
        confirm.addView(q, Ui.full(this, 0));
        confirm.addView(yes, Ui.full(this, 10));
        confirm.addView(no, Ui.full(this, 10));
        confirm.setVisibility(LinearLayout.GONE);
        card.addView(confirm, Ui.full(this, 16));

        done.setOnClickListener(v -> { buttons.setVisibility(LinearLayout.GONE); confirm.setVisibility(LinearLayout.VISIBLE); });
        no.setOnClickListener(v -> { confirm.setVisibility(LinearLayout.GONE); buttons.setVisibility(LinearLayout.VISIBLE); });
        yes.setOnClickListener(v -> {
            stopAll();
            Plan.act(this, id, "done");
            face.setImageResource(R.drawable.nagu_proud);
            say.setText(who.isEmpty() ? "Look at you! Done!" : who + " will be happy. Look at you!");
            confirm.setVisibility(LinearLayout.GONE);
            speak("Look at you! Done!", false);
            h.postDelayed(this::finish, 1800);
        });
        later.setOnClickListener(v -> {
            stopAll();
            Plan.act(this, id, "later");
            Toast.makeText(this, "OK. Exactly " + every + " min from now, I'm back.", Toast.LENGTH_SHORT).show();
            finish();
        });

        setContentView(scroll);
        startAlarm(line);
    }

    private void startAlarm(String line) {
        vib = getSystemService(Vibrator.class);
        try { if (vib != null) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 400, 600, 1200}, 0)); } catch (Exception ignored) { }
        if (Plan.voice(this)) speak(line, true);
        else ringNow();
        h.postDelayed(this::stopAll, 60_000);
    }

    private void ringNow() {
        if (!Plan.sound(this) || ringing) return;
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
            boolean kid = Plan.kidVoice(this);  // a stubborn little kid, unless you picked the grown-up voice
            tts.setPitch(kid ? 1.8f : 1.0f);
            tts.setSpeechRate(kid ? 1.1f : 1.0f);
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
