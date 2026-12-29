package app.nagu;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;

/** Quick add: opened from the widget, the Quick Settings tile, the floating button or the app. */
public class AddActivity extends Activity {
    private static final int SPEECH = 7;
    private EditText q, every;
    private CheckBox daily;
    private TextView preview;
    private Button startBtn, dueBtn;
    private Parser.Result p = new Parser.Result();
    private boolean touchedEvery, touchedDaily, touchedStart, touchedDue, settingText;
    private long startAt = 0, dueAt = 0;   // chosen by hand
    private String habitTime = "19:00";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = Ui.col(this);
        int pad = Ui.dp(this, 20);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        root.addView(Ui.hand(this, "Tell Nagu what to do", 28, Ui.INK));

        LinearLayout qrow = Ui.row(this);
        q = new EditText(this);
        q.setHint("e.g. Mom said clean my room within 30 minutes");
        q.setTextSize(18);
        q.setTextColor(Ui.INK);
        q.setMinLines(2);
        q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        q.setImeOptions(EditorInfo.IME_ACTION_DONE);
        q.setBackground(Ui.box(this, Ui.CARD, 14, 3));
        q.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);
        qrow.addView(q, Ui.weight(this, 1, 0));
        Button mic = Ui.button(this, "Say it", Ui.PINK_T, Ui.CARD);
        qrow.addView(mic, Ui.wrap(this, 8));
        root.addView(qrow, Ui.full(this, 12));

        daily = new CheckBox(this);
        daily.setText("Every day (habit)");
        daily.setTextColor(Ui.INK);
        daily.setTextSize(16);
        root.addView(daily, Ui.full(this, 8));

        LinearLayout times = Ui.row(this);
        startBtn = Ui.button(this, "Starts: now", Ui.CARD, Ui.INK);
        dueBtn = Ui.button(this, "Deadline: none", Ui.CARD, Ui.INK);
        times.addView(startBtn, Ui.weight(this, 1, 0));
        times.addView(dueBtn, Ui.weight(this, 1, 8));
        root.addView(times, Ui.full(this, 8));

        LinearLayout er = Ui.row(this);
        er.addView(Ui.text(this, "Nag me every", 16, true, Ui.INK));
        every = new EditText(this);
        every.setInputType(InputType.TYPE_CLASS_NUMBER);
        every.setTextSize(18);
        every.setTextColor(Ui.INK);
        every.setGravity(Gravity.CENTER);
        every.setBackground(Ui.box(this, Ui.CARD, 12, 3));
        every.setText(String.valueOf(Nagger.defaultEvery(this, 0, System.currentTimeMillis())));
        er.addView(every, new LinearLayout.LayoutParams(Ui.dp(this, 72), Ui.dp(this, 48)));
        er.addView(Ui.text(this, "minutes", 16, true, Ui.INK), Ui.wrap(this, 8));
        root.addView(er, Ui.full(this, 10));

        preview = Ui.text(this, "", 15, true, Ui.INK);
        preview.setBackground(Ui.box(this, Ui.SOFT, 12, 2));
        preview.setPadding(pad / 2, pad / 2, pad / 2, pad / 2);
        root.addView(preview, Ui.full(this, 12));

        LinearLayout acts = Ui.row(this);
        Button add = Ui.button(this, "Add it. Nag me!", Ui.MINT, Ui.INK);
        Button cancel = Ui.button(this, "Cancel", Ui.CARD, Ui.INK);
        acts.addView(add, Ui.weight(this, 1, 0));
        acts.addView(cancel, Ui.wrap(this, 8));
        root.addView(acts, Ui.full(this, 14));
        setContentView(scroll);

        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable e) { reparse(); }
        });
        every.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable e) { if (!settingText) touchedEvery = true; updatePreview(); }
        });
        daily.setOnCheckedChangeListener((v, on) -> { if (!settingText) touchedDaily = true; updatePreview(); });
        startBtn.setOnClickListener(v -> pickTime(true));
        dueBtn.setOnClickListener(v -> pickTime(false));
        mic.setOnClickListener(v -> listen());
        add.setOnClickListener(v -> save());
        cancel.setOnClickListener(v -> finish());

        String shared = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        if (shared != null) q.setText(shared);
        reparse();
        if (getIntent().getBooleanExtra("voice", false)) listen();
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "What do you need to do?");
        try { startActivityForResult(i, SPEECH); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "Voice typing isn't available on this phone. Use the keyboard's mic instead.", Toast.LENGTH_LONG).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != SPEECH || res != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty()) return;
        String cur = q.getText().toString().trim();
        q.setText(cur.isEmpty() ? r.get(0) : cur + " " + r.get(0));
        q.setSelection(q.getText().length());
    }

    private int everyValue() {
        try { return Math.max(1, Math.min(240, Integer.parseInt(every.getText().toString().trim()))); }
        catch (NumberFormatException e) { return 7; }
    }

    private void reparse() {
        long now = System.currentTimeMillis();
        p = Parser.parse(q.getText().toString(), now);
        settingText = true;
        if (!touchedDaily && !q.getText().toString().trim().isEmpty()) daily.setChecked(p.daily);
        if (!touchedEvery) every.setText(String.valueOf(p.every > 0 ? p.every : Nagger.defaultEvery(this, p.dueAt, now)));
        settingText = false;
        if (!touchedStart) habitTime = p.startAt > 0 ? Nagger.hm(p.startAt) : "19:00";
        updatePreview();
    }

    private long start(long now) {
        if (touchedStart) return startAt;
        return p.startAt > now ? p.startAt : now;
    }

    private long due(long st) {
        long d = touchedDue ? dueAt : p.dueAt;
        if (d > 0 && d <= st) d += Parser.DAY;
        return d;
    }

    private void updatePreview() {
        long now = System.currentTimeMillis();
        int ev = everyValue();
        String s;
        if (daily.isChecked()) {
            startBtn.setText("Starts at " + Nagger.clock(this, Nagger.atTime(habitTime, now)));
            dueBtn.setVisibility(Button.GONE);
            s = "Every day from " + Nagger.clock(this, Nagger.atTime(habitTime, now)) + ", nagging every " + ev + " min until you tick it off.";
        } else {
            long st = start(now), du = due(st);
            dueBtn.setVisibility(Button.VISIBLE);
            startBtn.setText(st > now + Parser.MIN ? "Starts: " + Nagger.dateLabel(this, st) : "Starts: now");
            dueBtn.setText(du > 0 ? "Deadline: " + Nagger.clock(this, du) : "Deadline: none");
            s = (st > now + Parser.MIN ? "First reminder " + Nagger.dateLabel(this, st) : "First reminder in " + ev + " min")
                    + ", then every " + ev + " min" + (du > 0 ? ". Deadline " + Nagger.dateLabel(this, du) + "." : ". No deadline.");
        }
        if (!p.who.isEmpty()) s += " " + p.who + " asked, noted.";
        preview.setText(s);
    }

    private void pickTime(boolean forStart) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MINUTE, forStart ? 30 : 60);
        new TimePickerDialog(this, (v, h, m) -> {
            long now = System.currentTimeMillis();
            if (forStart) {
                touchedStart = true;
                habitTime = String.format(java.util.Locale.US, "%02d:%02d", h, m);
                startAt = Parser.nextClock(h, m, now, false);
            } else {
                touchedDue = true;
                dueAt = Parser.nextClock(h, m, Math.max(now, start(now)), false);
            }
            updatePreview();
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(this)).show();
    }

    private void save() {
        String text = q.getText().toString().trim();
        if (text.isEmpty()) { q.setError("Type what you need to do"); return; }
        long now = System.currentTimeMillis();
        p = Parser.parse(text, now);
        Item it = new Item();
        it.id = "a" + now + (int) (Math.random() * 1000);
        it.title = p.title;
        it.cat = p.cat;
        it.who = p.who;
        it.every = everyValue();
        it.createdAt = now;
        String msg;
        if (daily.isChecked()) {
            it.kind = "habit";
            it.time = touchedStart ? habitTime : (p.startAt > 0 ? Nagger.hm(p.startAt) : "19:00");
            msg = "Got it! Every day from " + Nagger.clock(this, Nagger.atTime(it.time, now)) + " I'll nag you about \u201c" + it.title + "\u201d.";
        } else {
            it.startAt = start(now);
            it.dueAt = due(it.startAt);
            it.nextAt = it.startAt > now + 30_000 ? it.startAt : now + it.every * Parser.MIN;
            msg = "Got it! \u201c" + it.title + "\u201d. First reminder " + (it.startAt > now + 30_000 ? Nagger.dateLabel(this, it.startAt) : "in " + it.every + " min") + ". Don't make me angry.";
        }
        Store.put(this, it);
        Nagger.changed(this, it);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        finish();
    }
}
