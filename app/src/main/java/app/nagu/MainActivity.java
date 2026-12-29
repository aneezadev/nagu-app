package app.nagu;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.app.TimePickerDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class MainActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout body;
    private int scrollY = 0;
    private ScrollView scroll;
    private final Runnable tick = new Runnable() {
        @Override public void run() { render(); h.postDelayed(this, 30_000); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        scroll = new ScrollView(this);
        scroll.setBackground(new Ui.Paper(this));
        body = Ui.col(this);
        int p = Ui.dp(this, 16);
        body.setPadding(p, p, p, Ui.dp(this, 40));
        scroll.addView(body);
        setContentView(scroll);
        Nagger.channels(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && Store.welcomed(this)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Nagger.scheduleAll(this);
        NaguWidget.updateAll(this);
        if (Store.bubble(this)) BubbleService.start(this);
        h.removeCallbacks(tick);
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    // ---------------- drawing ----------------
    private void render() {
        scrollY = scroll.getScrollY();
        body.removeAllViews();
        tapes = 0; tilt = 0;
        long now = System.currentTimeMillis();
        List<Item> all = Store.all(this);
        List<Item> live = Nagger.liveItems(this, now);

        LinearLayout head = Ui.row(this);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.nagu_calm);
        logo.setRotation(-6);
        head.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        LinearLayout ht = Ui.col(this);
        ht.addView(Ui.hand(this, "Nagu", 34, Ui.INK));
        ht.addView(Ui.text(this, "your stubborn reminder buddy", 13, false, Ui.MUTE));
        head.addView(ht, Ui.weight(this, 1, 10));
        body.addView(head);

        // hero
        int mood = -1; String say;
        List<Item> soon = new ArrayList<>();
        for (Item it : all) if (!it.isHabit() && "active".equals(it.status) && it.startAt > now) soon.add(it);
        soon.sort((a, c) -> Long.compare(a.startAt, c.startAt));
        int doneToday = 0;
        String tk = Parser.dayKey(now);
        for (Item it : all) {
            if (!it.isHabit() && "done".equals(it.status) && Parser.dayKey(it.doneAt).equals(tk)) doneToday++;
            if (it.isHabit() && Nagger.doneOn(it, tk)) doneToday++;
        }
        String name = Store.name(this);
        if (!live.isEmpty()) {
            Item t = live.get(0);
            mood = Nagger.level(this, t, now);
            int n = Nagger.nagsOf(t, now);
            say = (name.isEmpty() ? "" : name + "! ") + "\u201c" + t.title + "\u201d: "
                    + (Nagger.late(t, now) ? Nagger.dur(now - t.dueAt) + " late!" : t.dueAt > 0 ? Nagger.dur(t.dueAt - now) + " left." : "waiting for you.")
                    + (n > 0 ? " I've reminded you " + n + (n == 1 ? " time." : " times.") : " I start nagging now.");
        } else if (!soon.isEmpty()) {
            say = "All quiet\u2026 until " + Nagger.clock(this, soon.get(0).startAt) + ". Then \u201c" + soon.get(0).title + "\u201d begins.";
        } else if (doneToday > 0) {
            say = "You finished " + doneToday + (doneToday > 1 ? " things" : " thing") + " today. I'm almost proud. Got more?";
            mood = -2;
        } else say = "Nothing to nag about. Suspicious. Tell me what you need to do!";

        LinearLayout hero = Ui.row(this);
        ImageView face = new ImageView(this);
        face.setImageResource(mood == -2 ? R.drawable.nagu_proud : Ui.faceFor(Math.max(0, mood)));
        face.setRotation(-6);
        hero.addView(face, new LinearLayout.LayoutParams(Ui.dp(this, 100), Ui.dp(this, 100)));
        TextView bubble = Ui.hand(this, say, 22, Ui.INK);
        bubble.setLineSpacing(0, 0.92f);
        bubble.setBackground(Ui.sticker(this, Ui.CARD, 18, 3, 4, false));
        int p = Ui.dp(this, 14);
        bubble.setPadding(p, p, p + Ui.dp(this, 3), p + Ui.dp(this, 4));
        hero.addView(bubble, Ui.weight(this, 1, 10));
        body.addView(hero, Ui.full(this, 14));

        if (!Store.welcomed(this)) body.addView(welcomeCard(), Ui.full(this, 14));
        addFixes();

        LinearLayout acts = Ui.row(this);
        TextView add = Ui.text(this, "+   Scribble a task\u2026", 16, false, Ui.MUTE);
        add.setBackground(Ui.dashed(this, Ui.CARD, 16, Ui.MUTE));
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 12), 0);
        add.setMinHeight(Ui.dp(this, 56));
        add.setContentDescription("Add a task");
        add.setClickable(true);
        Button sayIt = Ui.button(this, "Say it", Ui.PINK_T, Ui.INK);
        sayIt.setMinHeight(Ui.dp(this, 56));
        acts.addView(add, Ui.weight(this, 1, 0));
        acts.addView(sayIt, Ui.wrap(this, 10));
        body.addView(acts, Ui.full(this, 16));
        add.setOnClickListener(v -> startActivity(new Intent(this, AddActivity.class)));
        sayIt.setOnClickListener(v -> startActivity(new Intent(this, AddActivity.class).putExtra("voice", true)));

        section("Nagging you now");
        if (live.isEmpty()) body.addView(empty("Nothing is nagging you right now. Enjoy it while it lasts."), Ui.full(this, 8));
        for (Item it : live) body.addView(row(it, now, true), Ui.full(this, 8));

        section("Coming up");
        if (soon.isEmpty()) body.addView(empty("Nothing scheduled for later. Add \u201cafter 7pm\u201d to plan ahead."), Ui.full(this, 8));
        for (Item it : soon) body.addView(row(it, now, false), Ui.full(this, 8));

        section("Daily habits");
        int habits = 0;
        for (Item it : all) if (it.isHabit()) { habits++; body.addView(habitRow(it, now), Ui.full(this, 8)); }
        if (habits == 0) body.addView(empty("No habits yet. Try \u201cPractice maths every day after 7pm\u201d."), Ui.full(this, 8));

        if (doneToday > 0) {
            section("Done today");
            for (Item it : all) {
                long at = it.isHabit() ? (it.log.optJSONObject(tk) != null ? it.log.optJSONObject(tk).optLong("done", 0) : 0) : ("done".equals(it.status) ? it.doneAt : 0);
                if (at > 0 && Parser.dayKey(at).equals(tk)) {
                    TextView t = Ui.text(this, "\u2713  " + it.title + "  \u00b7  " + Nagger.clock(this, at), 15, true, Ui.INK);
                    t.setBackground(Ui.box(this, Ui.SOFT, 12, 0));
                    t.setPadding(p, p / 2, p, p / 2);
                    body.addView(t, Ui.full(this, 6));
                }
            }
        }

        body.addView(weekCard(all, now), Ui.full(this, 18));
        body.addView(settingsCard(), Ui.full(this, 18));
        scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    private int tapes = 0, tilt = 0;
    private static final int[] TAPES = {Ui.MUSTARD, Ui.LILAC, Ui.MINT, Ui.SKY, Ui.PINK_T};
    private static final float[] TURNS = {-2f, 1.5f, -1f, 2f, -1.5f};

    private void section(String s) {
        TextView t = Ui.tape(this, s, TAPES[tapes % TAPES.length], TURNS[tapes % TURNS.length]);
        tapes++;
        LinearLayout.LayoutParams lp = Ui.wrap(this, 2);
        lp.topMargin = Ui.dp(this, 24);
        lp.bottomMargin = Ui.dp(this, 4);
        body.addView(t, lp);
    }

    private TextView empty(String s) {
        TextView t = Ui.hand(this, s, 20, Ui.MUTE);
        t.setBackground(Ui.dashed(this, (Ui.CARD & 0x00FFFFFF) | 0xAA000000, 16, Ui.MUTE));
        int p = Ui.dp(this, 14);
        t.setPadding(p, p, p, p);
        return t;
    }

    private LinearLayout row(Item it, long now, boolean nagging) {
        int lv = nagging ? Nagger.level(this, it, now) : 0;
        LinearLayout card = Ui.card(this, lv >= 2 ? Ui.BLUSH : Ui.CARD);
        card.setRotation(tilt++ % 2 == 0 ? -0.4f : 0.35f);
        LinearLayout top = Ui.row(this);
        ImageView f = new ImageView(this);
        f.setImageResource(Ui.faceFor(lv));
        top.addView(f, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        LinearLayout txt = Ui.col(this);
        txt.addView(Ui.text(this, it.title, 17, true, Ui.INK));
        String meta;
        if (nagging) {
            meta = (Nagger.late(it, now) ? Nagger.dur(now - it.dueAt) + " late \u00b7 " : it.dueAt > 0 ? Nagger.dur(it.dueAt - now) + " left \u00b7 " : "")
                    + "reminded " + Nagger.nagsOf(it, now) + "\u00d7 \u00b7 next in " + Nagger.dur(Nagger.nextFire(it, now) - now) + " \u00b7 every " + it.every + " min";
        } else {
            meta = "Starts " + Nagger.dateLabel(this, it.startAt) + (it.dueAt > 0 ? " \u00b7 deadline " + Nagger.clock(this, it.dueAt) : "") + " \u00b7 every " + it.every + " min";
        }
        if (!it.who.isEmpty()) meta += " \u00b7 " + it.who + " asked";
        TextView m = Ui.text(this, meta, 13, false, Nagger.late(it, now) ? Ui.WARN : Ui.MUTE);
        txt.addView(m);
        top.addView(txt, Ui.weight(this, 1, 10));
        card.addView(top);
        LinearLayout btns = Ui.row(this);
        if (nagging) {
            Button done = Ui.button(this, "Done", Ui.MINT, Ui.INK);
            btns.addView(done, Ui.weight(this, 1, 0));
            done.setOnClickListener(v -> { Nagger.done(this, it.id); Toast.makeText(this, "Done! Look at you.", Toast.LENGTH_SHORT).show(); render(); });
        }
        Button more = Ui.button(this, "Edit", Ui.CARD, Ui.INK);
        btns.addView(more, nagging ? Ui.wrap(this, 8) : Ui.weight(this, 1, 0));
        more.setOnClickListener(v -> edit(it));
        card.addView(btns, Ui.full(this, 10));
        return card;
    }

    private LinearLayout habitRow(Item it, long now) {
        String tk = Parser.dayKey(now);
        boolean done = Nagger.doneOn(it, tk), active = Nagger.activeOn(it, now), liveNow = Nagger.live(it, now);
        LinearLayout card = Ui.card(this, Ui.CARD);
        card.setRotation(tilt++ % 2 == 0 ? -0.4f : 0.35f);
        LinearLayout top = Ui.row(this);
        ImageView f = new ImageView(this);
        f.setImageResource(done ? R.drawable.nagu_proud : Ui.faceFor(liveNow ? Nagger.level(this, it, now) : 0));
        top.addView(f, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        LinearLayout txt = Ui.col(this);
        txt.addView(Ui.text(this, it.title, 17, true, Ui.INK));
        String status = it.paused ? "Paused" : !active ? "Day off today" : done ? "Done today" : liveNow ? "Nagging now \u00b7 reminded " + Nagger.nagsOf(it, now) + "\u00d7" : "Starts at " + Nagger.clock(this, Nagger.atTime(it.time, now));
        txt.addView(Ui.text(this, status + " \u00b7 every " + it.every + " min", 13, false, Ui.MUTE));
        top.addView(txt, Ui.weight(this, 1, 10));
        LinearLayout st = Ui.col(this);
        st.setGravity(Gravity.CENTER_HORIZONTAL);
        st.setBackground(Ui.box(this, Ui.MUSTARD, 2, 0));
        st.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        st.setRotation(4);
        st.addView(Ui.text(this, String.valueOf(Nagger.streak(it, now)), 26, true, Ui.TAPE_INK));
        st.addView(Ui.text(this, "day streak", 11, true, Ui.TAPE_INK));
        top.addView(st, Ui.wrap(this, 8));
        card.addView(top);
        LinearLayout btns = Ui.row(this);
        if (active && !done && !it.paused) {
            Button d = Ui.button(this, "Done today", Ui.MINT, Ui.INK);
            btns.addView(d, Ui.weight(this, 1, 0));
            d.setOnClickListener(v -> { Nagger.done(this, it.id); Toast.makeText(this, "Habit done! Streak safe.", Toast.LENGTH_SHORT).show(); render(); });
        }
        Button more = Ui.button(this, "Edit", Ui.CARD, Ui.INK);
        btns.addView(more, (active && !done && !it.paused) ? Ui.wrap(this, 8) : Ui.weight(this, 1, 0));
        more.setOnClickListener(v -> edit(it));
        card.addView(btns, Ui.full(this, 10));
        return card;
    }

    private void edit(Item it) {
        LinearLayout box = Ui.col(this);
        int p = Ui.dp(this, 20);
        box.setPadding(p, p / 2, p, 0);
        EditText title = new EditText(this);
        title.setText(it.title);
        title.setHint("Task");
        EditText every = new EditText(this);
        every.setInputType(InputType.TYPE_CLASS_NUMBER);
        every.setText(String.valueOf(it.every));
        box.addView(Ui.text(this, "Task", 13, true, Ui.MUTE));
        box.addView(title);
        box.addView(Ui.text(this, "Nag me every (minutes)", 13, true, Ui.MUTE), Ui.full(this, 8));
        box.addView(every);
        String other = it.isHabit() ? (it.paused ? "Resume" : "Pause") : "Give up";
        new AlertDialog.Builder(this)
                .setTitle("Edit")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    Item fresh = Store.get(this, it.id);
                    if (fresh == null) return;
                    String t = title.getText().toString().trim();
                    if (!t.isEmpty()) fresh.title = t;
                    try { fresh.every = Math.max(1, Math.min(240, Integer.parseInt(every.getText().toString().trim()))); } catch (NumberFormatException ignored) { }
                    Store.put(this, fresh);
                    Nagger.changed(this, fresh);
                    render();
                })
                .setNeutralButton(other, (d, w) -> {
                    Item fresh = Store.get(this, it.id);
                    if (fresh == null) return;
                    if (fresh.isHabit()) fresh.paused = !fresh.paused;
                    else { fresh.status = "dropped"; fresh.endAt = System.currentTimeMillis(); }
                    Store.put(this, fresh);
                    Nagger.silence(this, fresh);
                    Nagger.changed(this, fresh);
                    render();
                })
                .setNegativeButton("Delete", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Delete \u201c" + it.title + "\u201d for good?")
                        .setPositiveButton("Delete", (d2, w2) -> { Nagger.cancel(this, it); Store.remove(this, it.id); Nagger.changed(this, null); render(); })
                        .setNegativeButton("Keep it", null).show())
                .show();
    }

    private LinearLayout welcomeCard() {
        LinearLayout c = Ui.card(this, Ui.CARD);
        c.addView(Ui.hand(this, "Hi! I'm Nagu, an alarm clock with a personality problem.", 25, Ui.INK));
        c.addView(Ui.text(this, "Tell me what you need to do and I'll bug you until it's done. What should I call you?", 15, false, Ui.INK), Ui.full(this, 6));
        EditText n = new EditText(this);
        n.setHint("Your name");
        c.addView(n, Ui.full(this, 6));
        Button go = Ui.button(this, "Wake Nagu up", Ui.PINK_T, Ui.CARD);
        c.addView(go, Ui.full(this, 8));
        go.setOnClickListener(v -> {
            Store.setName(this, n.getText().toString().trim());
            Store.setWelcomed(this);
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            render();
        });
        return c;
    }

    // ---------------- permissions that make it work ----------------
    private void addFixes() {
        List<String[]> fixes = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            fixes.add(new String[]{"notif", "Notifications are off, so I can't reach you outside the app."});
        if (Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager.class).canScheduleExactAlarms())
            fixes.add(new String[]{"exact", "Exact alarms are off, so reminders may come late."});
        if (Build.VERSION.SDK_INT >= 34 && !getSystemService(NotificationManager.class).canUseFullScreenIntent())
            fixes.add(new String[]{"full", "I can't pop up over the lock screen yet."});
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName()))
            fixes.add(new String[]{"battery", "Battery saving can put me to sleep. Let me run in the background."});
        if (fixes.isEmpty()) return;
        LinearLayout c = Ui.card(this, Ui.BLUSH);
        c.addView(Ui.hand(this, "Help me nag you properly", 24, Ui.INK));
        for (String[] f : fixes) {
            LinearLayout r = Ui.row(this);
            r.addView(Ui.text(this, f[1], 14, false, Ui.INK), Ui.weight(this, 1, 0));
            Button b = Ui.button(this, "Fix", Ui.MINT, Ui.INK);
            r.addView(b, Ui.wrap(this, 8));
            b.setOnClickListener(v -> fix(f[0]));
            c.addView(r, Ui.full(this, 8));
        }
        body.addView(c, Ui.full(this, 14));
    }

    private void fix(String what) {
        Uri pkg = Uri.parse("package:" + getPackageName());
        try {
            switch (what) {
                case "notif":
                    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    break;
                case "exact":
                    startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg));
                    break;
                case "full":
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg));
                    break;
                case "battery":
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg));
                    break;
                case "overlay":
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg));
                    break;
            }
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
        }
    }

    // ---------------- weekly report ----------------
    private LinearLayout weekCard(List<Item> all, long now) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        int back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7; // Monday start
        c.add(Calendar.DAY_OF_YEAR, -back);
        long ws = c.getTimeInMillis();
        int done = 0, missed = 0, nags = 0;
        String tk = Parser.dayKey(now);
        for (Item it : all) {
            if (it.isHabit()) {
                Calendar d = Calendar.getInstance();
                d.setTimeInMillis(ws);
                for (int i = 0; i < 7; i++) {
                    String k = Parser.dayKey(d.getTimeInMillis());
                    if (k.compareTo(tk) > 0) break;
                    if (Nagger.activeOn(it, d.getTimeInMillis())) {
                        if (Nagger.doneOn(it, k)) { done++; nags += it.log.optJSONObject(k).optInt("nags", 0); }
                        else if (k.compareTo(tk) < 0) missed++;
                    }
                    d.add(Calendar.DAY_OF_YEAR, 1);
                }
            } else if ("done".equals(it.status) && it.doneAt >= ws) { done++; nags += it.nags; }
            else if (("missed".equals(it.status) || "dropped".equals(it.status)) && it.endAt >= ws) missed++;
        }
        int total = done + missed;
        String grade, verdict;
        int score = total == 0 ? -1 : Math.round(done * 100f / total);
        if (score < 0) { grade = "?"; verdict = "No tasks this week. Suspicious. Give me something to nag about!"; }
        else if (score >= 90) { grade = "A+"; verdict = "Who are you, and what did you do with the person who forgets everything?"; }
        else if (score >= 80) { grade = "A"; verdict = "Excellent. I barely had to shout."; }
        else if (score >= 65) { grade = "B"; verdict = "Good week! A few things needed my loud voice."; }
        else if (score >= 50) { grade = "C"; verdict = "Half done, half \u201clater\u201d. I'll be louder next week."; }
        else if (score >= 35) { grade = "D"; verdict = "My bells are tired. Next week we fix this together."; }
        else { grade = "F"; verdict = "I rang. You ignored. Next week I'm bringing a bigger bell."; }
        LinearLayout card = Ui.card(this, Ui.CARD);
        card.addView(Ui.hand(this, "This week", 28, Ui.INK));
        LinearLayout r = Ui.row(this);
        r.addView(Ui.hand(this, grade, 64, score >= 80 ? Ui.GOOD : score >= 50 ? Ui.STREAK : score < 0 ? Ui.MUTE : Ui.WARN));
        r.addView(Ui.hand(this, verdict, 21, Ui.INK), Ui.weight(this, 1, 14));
        card.addView(r, Ui.full(this, 4));
        String figs = (score < 0 ? "\u2014" : score + "%") + " score  \u00b7  " + done + " done  \u00b7  " + missed + " missed"
                + (done > 0 ? "  \u00b7  " + Math.round(nags * 10f / done) / 10f + " reminders per finished task" : "");
        card.addView(Ui.text(this, figs, 14, false, Ui.MUTE), Ui.full(this, 6));
        return card;
    }

    // ---------------- settings ----------------
    private LinearLayout settingsCard() {
        LinearLayout c = Ui.card(this, Ui.CARD);
        c.addView(Ui.hand(this, "Settings", 28, Ui.INK));

        c.addView(Ui.text(this, "What Nagu calls you", 13, true, Ui.MUTE), Ui.full(this, 10));
        EditText name = new EditText(this);
        name.setText(Store.name(this));
        name.setHint("Your name");
        name.setOnFocusChangeListener((v, has) -> { if (!has) Store.setName(this, name.getText().toString().trim()); });
        c.addView(name);

        c.addView(Ui.text(this, "How annoying?", 13, true, Ui.MUTE), Ui.full(this, 10));
        RadioGroup rg = new RadioGroup(this);
        String[][] lv = {{"gentle", "Gentle: every 15 min, polite"}, {"stubborn", "Stubborn: every 7 min, gets louder"}, {"unbearable", "Unbearable: every 4 min, loud fast"}};
        for (String[] l : lv) {
            RadioButton rb = new RadioButton(this);
            rb.setText(l[1]);
            rb.setTextColor(Ui.INK);
            rb.setId(l[0].hashCode() & 0xFFFFFF);
            rg.addView(rb);
            if (Store.level(this).equals(l[0])) rb.setChecked(true);
            rb.setOnCheckedChangeListener((v, on) -> { if (on) Store.setLevel(this, l[0]); });
        }
        c.addView(rg);

        c.addView(toggle("Alarm sound", Store.sound(this), on -> Store.setSound(this, on)), Ui.full(this, 8));
        c.addView(toggle("Read reminders out loud", Store.voice(this), on -> Store.setVoice(this, on)), Ui.full(this, 4));
        c.addView(toggle("No nagging at night (" + Store.quietFrom(this) + "\u2013" + Store.quietTo(this) + ")", Store.quiet(this), on -> Store.setQuiet(this, on)), Ui.full(this, 4));
        LinearLayout qr = Ui.row(this);
        Button from = Ui.button(this, "From " + Store.quietFrom(this), Ui.CARD, Ui.INK);
        Button to = Ui.button(this, "To " + Store.quietTo(this), Ui.CARD, Ui.INK);
        qr.addView(from, Ui.weight(this, 1, 0));
        qr.addView(to, Ui.weight(this, 1, 8));
        c.addView(qr, Ui.full(this, 6));
        from.setOnClickListener(v -> pick(Store.quietFrom(this), s -> { Store.setQuietFrom(this, s); render(); }));
        to.setOnClickListener(v -> pick(Store.quietTo(this), s -> { Store.setQuietTo(this, s); render(); }));

        c.addView(Ui.hand(this, "Buttons outside the app", 24, Ui.INK), Ui.full(this, 18));
        c.addView(toggle("Floating Nagu button over every app", Store.bubble(this) && Settings.canDrawOverlays(this), on -> {
            if (on && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Allow \u201cDisplay over other apps\u201d for Nagu, then come back.", Toast.LENGTH_LONG).show();
                Store.setBubble(this, true);
                fix("overlay");
                return;
            }
            Store.setBubble(this, on);
            if (on) BubbleService.start(this); else BubbleService.stop(this);
        }), Ui.full(this, 6));
        if (Build.VERSION.SDK_INT >= 33) {
            Button tile = Ui.button(this, "Add \u201cAdd task\u201d to Quick Settings", Ui.CARD, Ui.INK);
            c.addView(tile, Ui.full(this, 8));
            tile.setOnClickListener(v -> {
                StatusBarManager sbm = getSystemService(StatusBarManager.class);
                sbm.requestAddTileService(new ComponentName(this, QuickTile.class), "Add task",
                        Icon.createWithResource(this, R.drawable.ic_stat), getMainExecutor(), result -> { });
            });
        }
        c.addView(Ui.text(this, "Home screen widget: touch and hold your home screen, tap Widgets, find Nagu and drag it out. "
                + "Quick Settings: swipe down from the top in any app and tap \u201cAdd task\u201d (add it with the pencil button if it's not there).", 13, false, Ui.MUTE), Ui.full(this, 8));
        String ver = "";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        c.addView(Ui.text(this, "Nagu version " + ver, 13, true, Ui.MUTE), Ui.full(this, 14));
        return c;
    }

    interface OnBool { void set(boolean on); }
    interface OnText { void set(String s); }

    private LinearLayout toggle(String label, boolean on, OnBool cb) {
        LinearLayout r = Ui.row(this);
        r.addView(Ui.text(this, label, 15, true, Ui.INK), Ui.weight(this, 1, 0));
        Switch s = new Switch(this);
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, val) -> cb.set(val));
        r.addView(s, Ui.wrap(this, 8));
        r.setMinimumHeight(Ui.dp(this, 48));
        return r;
    }

    private void pick(String cur, OnText cb) {
        int m = Nagger.mins(cur);
        new TimePickerDialog(this, (v, hh, mm) -> cb.set(String.format(java.util.Locale.US, "%02d:%02d", hh, mm)),
                m / 60, m % 60, android.text.format.DateFormat.is24HourFormat(this)).show();
    }
}
