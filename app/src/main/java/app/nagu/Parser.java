package app.nagu;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Understands tasks typed the way you'd say them: "clean my room within 30 minutes". */
public final class Parser {
    private Parser() { }

    public static final long MIN = 60_000L, HOUR = 3_600_000L, DAY = 86_400_000L;

    public static final class Result {
        public String title = "", cat = "other", who = "";
        public long startAt = 0, dueAt = 0;
        public int every = 0;
        public boolean daily = false, found = false;
    }

    private static final String NUMW = "(\\d+(?:\\.\\d+)?|an?|half an?|one|two|three|four|five|six|ten|fifteen|twenty|thirty|forty|forty-five|fifty|sixty)";
    private static final String UNW = "(minutes?|mins?|m|hours?|hrs?|hr|h)";
    private static final String WHORX = "(mom|mum|mother|mama|ammi|amma|ami|dad|father|abbu|abu|papa|baba|sister|brother|bhai|boss|manager|teacher)";
    private static final Map<String, Integer> WORDS = new HashMap<>();
    private static final Map<String, String> WHO = new HashMap<>();
    private static final String[][] CATS = {
        {"chore", "\\b(clean|wash|dish(es)?|laundry|room|cook|iron(ing)?|sweep|mop|tidy|groceries|grocery|chores?|bed|trash|garbage|kitchen|clothes|fold|vacuum)\\b"},
        {"email", "\\b(e-?mail|mail|reply|message|send|call|whats ?app|text|inbox|respond)\\b"},
        {"research", "\\b(research|search|google|look up|find out|topic|explore|compare|investigate)\\b"},
        {"study", "\\b(stud(y|ies)|practi[cs]e|maths?|revise|revision|learn|homework|exam|read(ing)?|course|lesson|quran|chapter|test|notes|assignment)\\b"},
        {"work", "\\b(work|job|cv|resume|apply|client|project|post|listing|marketplace|meeting|invoice|report|shop|order|customer)\\b"},
    };

    static {
        String[] w = {"one", "two", "three", "four", "five", "six", "ten", "fifteen", "twenty", "thirty", "forty", "forty-five", "fifty", "sixty"};
        int[] v = {1, 2, 3, 4, 5, 6, 10, 15, 20, 30, 40, 45, 50, 60};
        for (int i = 0; i < w.length; i++) WORDS.put(w[i], v[i]);
        String[][] who = {{"mom", "Mom"}, {"mum", "Mom"}, {"mother", "Mom"}, {"mama", "Mom"}, {"ammi", "Ammi"}, {"amma", "Amma"}, {"ami", "Ammi"},
            {"dad", "Dad"}, {"father", "Dad"}, {"abbu", "Abbu"}, {"abu", "Abbu"}, {"papa", "Papa"}, {"baba", "Baba"}, {"sister", "Your sister"},
            {"brother", "Your brother"}, {"bhai", "Bhai"}, {"boss", "Your boss"}, {"manager", "Your manager"}, {"teacher", "Your teacher"}};
        for (String[] p : who) WHO.put(p[0], p[1]);
    }

    private static double num(String w) {
        if (w.matches("[\\d.]+")) { try { return Double.parseDouble(w); } catch (NumberFormatException e) { return 1; } }
        if (w.contains("half")) return 0.5;
        if (w.equals("a") || w.equals("an")) return 1;
        Integer n = WORDS.get(w);
        return n != null ? n : 1;
    }

    private static long unitMs(String u) { return u.startsWith("h") ? HOUR : MIN; }

    /** The next time the clock shows h:mi (both am and pm if ambiguous). */
    public static long nextClock(int h, int mi, long now, boolean amb) {
        long best = Long.MAX_VALUE;
        int[] hours = (amb && h < 12) ? new int[]{h, h + 12} : new int[]{h};
        for (int add = 0; add <= 2; add++) {
            for (int hh : hours) {
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(now);
                c.add(Calendar.DAY_OF_YEAR, add);
                c.set(Calendar.HOUR_OF_DAY, hh);
                c.set(Calendar.MINUTE, mi);
                c.set(Calendar.SECOND, 0);
                c.set(Calendar.MILLISECOND, 0);
                long t = c.getTimeInMillis();
                if (t > now - MIN && t < best) best = t;
            }
        }
        return best;
    }

    public static String dayKey(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static Result parse(String text, long now) {
        Result r = new Result();
        String s = " " + text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ") + " ";
        boolean sc = false, dc = false;
        Matcher m;

        m = Pattern.compile("\\bevery\\s+" + NUMW + "\\s*" + UNW + "\\b").matcher(s);
        if (m.find()) { r.every = (int) Math.max(1, Math.round(num(m.group(1)) * unitMs(m.group(2)) / MIN)); r.found = true; }

        if (Pattern.compile("\\b(daily|every ?day|each day|every morning|every evening|every night)\\b").matcher(s).find()) { r.daily = true; r.found = true; }

        Matcher rem = Pattern.compile("\\bremind(?:ing)?\\s+me\\s+(?:again\\s+)?(?:in|after)\\s+" + NUMW + "\\s*" + UNW + "\\b").matcher(s);
        boolean remHit = rem.find();
        if (remHit) { r.startAt = now + (long) (num(rem.group(1)) * unitMs(rem.group(2))); r.found = true; }

        if (!remHit) {
            m = Pattern.compile("\\b(within|in|under|inside|next)\\s+(?:the\\s+)?(?:next\\s+)?" + NUMW + "\\s*" + UNW + "\\b").matcher(s);
            if (m.find()) { r.dueAt = now + (long) (num(m.group(2)) * unitMs(m.group(3))); r.found = true; }
        }

        m = Pattern.compile("\\bafter\\s+" + NUMW + "\\s*" + UNW + "\\b").matcher(s);
        if (m.find()) { r.startAt = now + (long) (num(m.group(1)) * unitMs(m.group(2))); r.found = true; }

        m = Pattern.compile("\\b(after|at|from|by|before|until|till|around)\\s+(\\d{1,2})(?:[:.](\\d{2}))?(?!\\s*(?:min|hour|hr|h\\b|m\\b|day|week))\\s*(am|pm|a\\.m\\.|p\\.m\\.)?(?![\\d\\w])").matcher(s);
        while (m.find()) {
            int h = Integer.parseInt(m.group(2));
            int mi = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;
            String ap = m.group(4) != null ? m.group(4).substring(0, 1) : "";
            if (h > 23 || mi > 59 || (!ap.isEmpty() && (h > 12 || h < 1))) continue;
            if (ap.equals("p") && h < 12) h += 12;
            if (ap.equals("a") && h == 12) h = 0;
            long t = nextClock(h, mi, now, ap.isEmpty());
            String word = m.group(1);
            if (word.equals("by") || word.equals("before") || word.equals("until") || word.equals("till")) { r.dueAt = t; dc = true; }
            else { r.startAt = t; sc = true; }
            r.found = true;
        }

        if (r.startAt == 0) {
            String[][] parts = {{"tonight", "20"}, {"this evening", "18"}, {"in the evening", "18"}, {"this afternoon", "15"}, {"in the afternoon", "15"}, {"this morning", "9"}, {"in the morning", "9"}};
            for (String[] p : parts) {
                if (s.contains(" " + p[0] + " ")) { r.startAt = nextClock(Integer.parseInt(p[1]), 0, now, false); sc = true; r.found = true; break; }
            }
        }

        if (Pattern.compile("\\btomorrow\\b").matcher(s).find()) {
            String today = dayKey(now);
            r.found = true;
            if (r.startAt > 0 && sc && dayKey(r.startAt).equals(today)) r.startAt += DAY;
            if (r.dueAt > 0 && dc && dayKey(r.dueAt).equals(today)) r.dueAt += DAY;
            if (r.startAt == 0 && r.dueAt == 0) {
                Calendar c = Calendar.getInstance();
                c.setTimeInMillis(now);
                c.add(Calendar.DAY_OF_YEAR, 1);
                c.set(Calendar.HOUR_OF_DAY, 10); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
                r.startAt = c.getTimeInMillis();
            }
        }

        if (r.dueAt == 0 && Pattern.compile("\\b(today|by tonight|by end of (the )?day)\\b").matcher(s).find()) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(now);
            c.set(Calendar.HOUR_OF_DAY, 23); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            if (c.getTimeInMillis() > now) { r.dueAt = c.getTimeInMillis(); r.found = true; }
        }
        if (r.startAt > 0 && r.dueAt > 0 && r.dueAt <= r.startAt) r.dueAt += DAY;

        m = Pattern.compile("\\b" + WHORX + "\\s+(told|asked|wants|said|needs|wanted)\\b").matcher(s);
        if (m.find()) { String w = WHO.get(m.group(1)); r.who = w != null ? w : ""; }

        for (String[] cat : CATS) {
            if (Pattern.compile(cat[1]).matcher(s).find()) { r.cat = cat[0]; break; }
        }

        String t = " " + text.replaceAll("\\s+", " ") + " ";
        List<Pattern> cut = new ArrayList<>();
        int ci = Pattern.CASE_INSENSITIVE;
        cut.add(Pattern.compile("\\bevery\\s+" + NUMW + "\\s*" + UNW + "\\b", ci));
        cut.add(Pattern.compile("\\b(within|in|under|inside|next)\\s+(?:the\\s+)?(?:next\\s+)?" + NUMW + "\\s*" + UNW + "\\b", ci));
        cut.add(Pattern.compile("\\bafter\\s+" + NUMW + "\\s*" + UNW + "\\b", ci));
        cut.add(Pattern.compile("\\b(after|at|from|by|before|until|till|around)\\s+\\d{1,2}(?:[:.]\\d{2})?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?(?![\\d\\w])", ci));
        cut.add(Pattern.compile("\\b(daily|every ?day|each day|every (morning|evening|night)|tonight|this (evening|afternoon|morning)|in the (evening|afternoon|morning)|tomorrow|today|by end of (the )?day)\\b", ci));
        cut.add(Pattern.compile("\\b(so\\s+)?(you\\s+)?(will\\s+|can\\s+|should\\s+)?(please\\s+)?(and\\s+)?(keep\\s+)?(reminding|remind)\\s+me(\\s+(again|about it|every time))?\\b", ci));
        cut.add(Pattern.compile("\\buntil (i('m| am)? (done|finish(ed)?|complete(d)?)( it)?|it'?s done)\\b", ci));
        cut.add(Pattern.compile("\\b(my\\s+)?" + WHORX + "\\s+(told|asked|wants|said|needs)(\\s+me)?(\\s+to)?\\b", ci));
        cut.add(Pattern.compile("^\\s*(please\\s+)?(i\\s+)?(have to|need to|must|should|want to|gotta|got to)\\b", ci));
        cut.add(Pattern.compile("^\\s*(don'?t let me forget( to)?|make sure i|remember to)\\b", ci));
        cut.add(Pattern.compile("\\b(and\\s+)?i have to do it\\b", ci));
        cut.add(Pattern.compile("\\bplease\\b", ci));
        for (Pattern p : cut) t = p.matcher(t).replaceAll(" ");
        t = t.replaceAll("\\s+([,.!?])", "$1").replaceAll("\\s{2,}", " ")
             .replaceAll("^[\\s,.;:!-]+|[\\s,.;:!-]+$", "")
             .replaceAll("(?i)^(to|that|and)\\s+", "")
             .replaceAll("(?i)\\s+(and|to|so|then)$", "").trim();
        if (t.length() < 2) t = text.trim();
        if (t.isEmpty()) t = "Task";
        t = Character.toUpperCase(t.charAt(0)) + t.substring(1);
        r.title = t.length() > 80 ? t.substring(0, 80) : t;
        return r;
    }
}
