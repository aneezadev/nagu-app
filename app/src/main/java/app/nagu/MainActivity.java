package app.nagu;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

/** Nagu's home screen: the same app as on the laptop and iPhone, logged in to the same account.
 *  The phone adds real alarms, voice input, the widget, the tile and the floating bubble. */
public class MainActivity extends Activity {
    private static final int VOICE = 42;
    private WebView web;
    private LinearLayout offline;
    private boolean loaded = false;
    private String pendingJs = null;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        Nagger.channels(this);
        SyncJob.ensure(this);

        LinearLayout root = Ui.col(this);
        root.setBackground(new Ui.Paper(this));
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setBackgroundColor(Ui.PAPER);
        web.addJavascriptInterface(new Bridge(), "NaguNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (Api.HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) { loaded = false; }

            @Override
            public void onPageFinished(WebView v, String url) {
                loaded = true;
                if (pendingJs != null) { v.evaluateJavascript(pendingJs, null); pendingJs = null; }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) showOffline(true);
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        offline = offlineView();
        root.addView(offline, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        offline.setVisibility(View.GONE);
        setContentView(root);

        if (b != null) web.restoreState(b);
        else web.loadUrl(Api.BASE + "/");
        handle(getIntent());

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        Plan.scheduleAll(this);
        Plan.refreshAsync(this);
        if (Store.bubble(this)) BubbleService.start(this);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        js("window.naguPhone && naguPhone()");
        Plan.refreshAsync(this);
    }

    /** The widget, the tile or the bubble asked to add a task. */
    private void handle(Intent intent) {
        if (intent != null && intent.getBooleanExtra("chat", false)) {  // tapped one of Nagu's texts
            intent.removeExtra("chat");
            Chat.seen(this);
            js("location.hash = '#chat'");
            return;
        }
        if (intent == null || !intent.hasExtra("add")) return;
        String text = intent.getStringExtra("add");
        intent.removeExtra("add");
        js("window.naguAdd && naguAdd(" + JSONObject.quote(text == null ? "" : text) + ")");
    }

    private void js(String code) {
        if (web == null) return;
        if (loaded) web.evaluateJavascript(code, null);
        else pendingJs = code;
    }

    private void showOffline(boolean on) {
        offline.setVisibility(on ? View.VISIBLE : View.GONE);
        web.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private LinearLayout offlineView() {
        LinearLayout l = Ui.col(this);
        l.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 28);
        l.setPadding(p, p, p, p);
        ImageView face = new ImageView(this);
        face.setImageResource(R.drawable.nagu_calm);
        l.addView(face, new LinearLayout.LayoutParams(Ui.dp(this, 130), Ui.dp(this, 130)));
        TextView t = Ui.hand(this, "No internet right now", 30, Ui.INK);
        t.setGravity(Gravity.CENTER);
        l.addView(t, Ui.full(this, 14));
        TextView m = Ui.text(this, "Don't relax: your reminders still ring, because they're saved on this phone. Connect to see and change your list.", 15, false, Ui.MUTE);
        m.setGravity(Gravity.CENTER);
        l.addView(m, Ui.full(this, 8));
        Button retry = Ui.button(this, "Try again", Ui.MINT, Ui.INK);
        retry.setOnClickListener(v -> { showOffline(false); web.loadUrl(Api.BASE + "/"); });
        l.addView(retry, Ui.full(this, 18));
        return l;
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (offline.getVisibility() == View.VISIBLE || !loaded) { super.onBackPressed(); return; }
        web.evaluateJavascript("window.naguBack ? naguBack() : false", v -> {
            if (!"true".equals(v)) { if (web.canGoBack()) web.goBack(); else finish(); }
        });
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "What do you need to do?");
        try { startActivityForResult(i, VOICE); } catch (ActivityNotFoundException e) { js("window.naguVoice && naguVoice('')"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != VOICE || res != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty()) js("window.naguVoice && naguVoice(" + JSONObject.quote(r.get(0)) + ")");
    }

    private boolean notifOk() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm == null || nm.areNotificationsEnabled();
    }

    private void fix(String what) {
        Uri pkg = Uri.parse("package:" + getPackageName());
        try {
            switch (what) {
                case "notif":
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    break;
                case "exact":
                    if (Build.VERSION.SDK_INT >= 31) startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg));
                    break;
                case "full":
                    if (Build.VERSION.SDK_INT >= 34) startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg));
                    break;
                case "battery":
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg));
                    break;
                case "overlay":
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg));
                    break;
                default:
                    break;
            }
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
        }
    }

    /** What the web app can ask the phone to do. It only runs on Nagu's own page (other links open in the browser). */
    private void say(String text, boolean kid) {
        if (text.isEmpty()) return;
        if (tts != null && ttsReady) { speakNow(text, kid); return; }
        if (tts != null) tts.shutdown();
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady) speakNow(text, kid);
        });
    }

    private void speakNow(String text, boolean kid) {
        tts.setPitch(kid ? 1.8f : 1.0f);
        tts.setSpeechRate(kid ? 1.1f : 1.0f);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say");
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    private final class Bridge {
        @JavascriptInterface
        public void setToken(String t) {
            String was = Api.token(MainActivity.this);
            String now = t == null ? "" : t;
            Api.setToken(MainActivity.this, now);
            if (now.isEmpty()) Plan.clear(MainActivity.this);
            else { if (!now.equals(was)) Plan.clear(MainActivity.this); Plan.refreshAsync(MainActivity.this); }
        }

        @JavascriptInterface
        public void changed() { Plan.refreshAsync(MainActivity.this); }

        @JavascriptInterface
        public void voice() { runOnUiThread(MainActivity.this::listen); }

        @JavascriptInterface
        public String status() {
            JSONObject o = new JSONObject();
            try {
                AlarmManager am = getSystemService(AlarmManager.class);
                NotificationManager nm = getSystemService(NotificationManager.class);
                PowerManager pm = getSystemService(PowerManager.class);
                o.put("notif", notifOk());
                o.put("exact", Build.VERSION.SDK_INT < 31 || (am != null && am.canScheduleExactAlarms()));
                o.put("full", Build.VERSION.SDK_INT < 34 || (nm != null && nm.canUseFullScreenIntent()));
                o.put("battery", pm == null || pm.isIgnoringBatteryOptimizations(getPackageName()));
                o.put("overlay", Settings.canDrawOverlays(MainActivity.this));
                o.put("bubble", Store.bubble(MainActivity.this) && Settings.canDrawOverlays(MainActivity.this));
                o.put("version", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
            } catch (JSONException | PackageManager.NameNotFoundException ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void fix(String what) { runOnUiThread(() -> MainActivity.this.fix(what == null ? "" : what)); }

        @JavascriptInterface
        public void setBubble(boolean on) {
            runOnUiThread(() -> {
                Store.setBubble(MainActivity.this, on);
                if (on && !Settings.canDrawOverlays(MainActivity.this)) { MainActivity.this.fix("overlay"); return; }
                if (on) BubbleService.start(MainActivity.this); else BubbleService.stop(MainActivity.this);
            });
        }

        /** Nagu talks: a stubborn little kid's voice (high and quick), or a grown-up one. */
        @JavascriptInterface
        public void say(String text, boolean kid) {
            final String t = text == null ? "" : text;
            runOnUiThread(() -> MainActivity.this.say(t, kid));
        }

        @JavascriptInterface
        public void chatSeen() { Chat.seen(MainActivity.this); }

        @JavascriptInterface
        public String oldTasks() { return Store.oldItems(MainActivity.this); }

        @JavascriptInterface
        public void oldTasksDone() { Store.oldItemsDone(MainActivity.this); }
    }
}
