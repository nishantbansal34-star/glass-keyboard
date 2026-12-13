package com.nishant.glasskeys;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Your month in typing: words, swipes, saves by autocorrect, favourite emoji, days typed. Kept on the phone only. */
final class TypingStats {
    private final Prefs prefs;
    private String month;
    int words, swiped, fixes, allWords, allFixes;
    private final Map<String, Integer> emoji = new HashMap<>();
    private final java.util.Set<String> days = new java.util.TreeSet<>();
    private int dirty;

    TypingStats(Prefs p) {
        prefs = p;
        month = p.str("st_month", "");
        words = p.integer("st_words", 0);
        swiped = p.integer("st_swiped", 0);
        fixes = p.integer("st_fix", 0);
        allWords = p.integer("st_allwords", 0);
        allFixes = p.integer("st_allfix", 0);
        for (String kv : p.str("st_emoji", "").split("\u0001")) {
            int i = kv.lastIndexOf('\u0002');
            if (i > 0) try { emoji.put(kv.substring(0, i), Integer.parseInt(kv.substring(i + 1))); } catch (Exception ignored) { }
        }
        for (String d : p.str("st_days", "").split(",")) if (!d.isEmpty()) days.add(d);
        rollover();
    }

    private void rollover() {
        Date now = new Date();
        String m = new SimpleDateFormat("yyyyMM", Locale.US).format(now);
        if (!m.equals(month)) {
            month = m; words = 0; swiped = 0; fixes = 0; emoji.clear(); days.clear();
            dirty = 99;
        }
        String d = new SimpleDateFormat("dd", Locale.US).format(now);
        if (days.add(d)) dirty = 99;
    }

    void word(boolean swipe) {
        if (prefs.incognito()) return;
        rollover();
        words++; allWords++;
        if (swipe) swiped++;
        touch();
    }

    void fix() {
        if (prefs.incognito()) return;
        fixes++; allFixes++;
        touch();
    }

    void emoji(String e) {
        if (prefs.incognito() || e == null || e.isEmpty() || e.length() > 16) return;
        rollover();
        emoji.put(e, (emoji.containsKey(e) ? emoji.get(e) : 0) + 1);
        touch();
    }

    private void touch() { if (++dirty >= 25) flush(); }

    void flush() {
        if (dirty == 0) return;
        dirty = 0;
        StringBuilder em = new StringBuilder();
        for (Map.Entry<String, Integer> e : emoji.entrySet()) {
            if (em.length() > 0) em.append('\u0001');
            em.append(e.getKey()).append('\u0002').append(e.getValue());
        }
        prefs.setStr("st_month", month);
        prefs.setInt("st_words", words);
        prefs.setInt("st_swiped", swiped);
        prefs.setInt("st_fix", fixes);
        prefs.setInt("st_allwords", allWords);
        prefs.setInt("st_allfix", allFixes);
        prefs.setStr("st_emoji", em.toString());
        prefs.setStr("st_days", String.join(",", days));
    }

    int daysTyped() { return days.size(); }

    String monthName() {
        try { return new SimpleDateFormat("MMMM", Locale.ENGLISH).format(new SimpleDateFormat("yyyyMM", Locale.US).parse(month)); }
        catch (Exception e) { return "This month"; }
    }

    /** Top emoji, most used first. */
    List<Map.Entry<String, Integer>> topEmoji(int n) {
        List<Map.Entry<String, Integer>> l = new ArrayList<>(emoji.entrySet());
        Collections.sort(l, (a, b) -> b.getValue() - a.getValue());
        return l.subList(0, Math.min(n, l.size()));
    }

    /** A rough "time saved": swiped and autocorrected words vs. tapping every letter of them. */
    int minutesSaved() { return Math.round((swiped * 1.6f + fixes * 2.5f) / 60f); }
}
