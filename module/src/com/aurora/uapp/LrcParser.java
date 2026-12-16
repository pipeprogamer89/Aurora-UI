package com.aurora.uapp;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses standard LRC, Enhanced LRC (&lt;mm:ss.xx&gt; word tags) and unsynced lyrics. */
public final class LrcParser {
    private LrcParser() {}

    public static final class Word {
        public String text;
        public int startChar, endChar;
        public long startMs, endMs;
    }

    public static final class Line {
        public long timeMs, endMs;
        public String text = "";
        public final ArrayList<Word> words = new ArrayList<>();
        public boolean enhanced;
    }

    public static final class Song {
        public final ArrayList<Line> lines = new ArrayList<>();
        public boolean synced;
        public long durationMs;
        public String raw = "";
        public String source = "";
        public boolean isEmpty() { return lines.isEmpty(); }
    }

    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>");
    private static final Pattern OFFSET_TAG = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\s*]", Pattern.CASE_INSENSITIVE);
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private static final class Pending {
        Line line;
        String body;
    }

    public static Song parse(String raw, long durationMs, int pausePct) {
        Song song = new Song();
        song.raw = raw == null ? "" : raw;
        song.durationMs = Math.max(0, durationMs);
        if (raw == null || raw.trim().isEmpty()) return song;
        String text = raw;
        if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
        long offset = 0;
        try {
            Matcher om = OFFSET_TAG.matcher(text);
            if (om.find()) offset = Long.parseLong(om.group(1));
        } catch (Throwable ignored) {}

        String[] rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        ArrayList<Pending> pending = new ArrayList<>();
        ArrayList<String> plainLines = new ArrayList<>();
        for (String row : rawLines) {
            if (row == null) continue;
            String line = row.trim();
            if (line.isEmpty()) continue;
            Matcher tm = TIME_TAG.matcher(line);
            ArrayList<Long> times = new ArrayList<>();
            int lastEnd = 0;
            while (tm.find()) {
                if (tm.start() != lastEnd && lastEnd != 0) break;
                times.add(Math.max(0, tagToMs(tm) - offset));
                lastEnd = tm.end();
            }
            if (times.isEmpty()) {
                if (line.startsWith("[") && line.contains(":")) {
                    String plain = stripMeta(line);
                    if (!plain.isEmpty()) plainLines.add(plain);
                } else {
                    plainLines.add(line);
                }
                continue;
            }
            String body = line.substring(lastEnd).trim();
            if (body.isEmpty()) continue;
            for (Long t : times) {
                Pending p = new Pending();
                p.line = new Line();
                p.line.timeMs = Math.max(0, t);
                p.body = body;
                pending.add(p);
            }
        }
        if (!pending.isEmpty()) {
            Collections.sort(pending, (a, b) -> Long.compare(a.line.timeMs, b.line.timeMs));
            for (int i = 0; i < pending.size(); i++) {
                Line cur = pending.get(i).line;
                long next = i + 1 < pending.size() ? pending.get(i + 1).line.timeMs : -1;
                long end;
                if (next > cur.timeMs) end = next;
                else if (i == pending.size() - 1) {
                    if (song.durationMs > cur.timeMs + 300) end = song.durationMs;
                    else end = cur.timeMs + 5000;
                } else end = cur.timeMs + 3000;
                cur.endMs = Math.max(cur.timeMs + 100, end);
            }
            for (Pending p : pending) {
                parseBody(p.line, p.body);
                if (p.line.text != null && !p.line.text.trim().isEmpty()) song.lines.add(p.line);
            }
            song.synced = !song.lines.isEmpty();
            applyPauseMargin(song, pausePct);
            return song;
        }
        for (String p : plainLines) {
            Line l = new Line();
            l.timeMs = 0;
            l.endMs = 0;
            l.text = p;
            song.lines.add(l);
        }
        song.synced = false;
        return song;
    }

    private static String stripMeta(String line) {
        if (line.startsWith("[") && line.contains(":")) {
            int close = line.indexOf(']');
            if (close > 0 && close < line.length() - 1) return line.substring(close + 1).trim();
            return "";
        }
        return line;
    }

    private static long tagToMs(Matcher m) {
        long mm = Long.parseLong(m.group(1));
        long ss = Long.parseLong(m.group(2));
        String frac = m.groupCount() >= 3 ? m.group(3) : null;
        long ms = 0;
        if (frac != null) {
            if (frac.length() == 1) ms = Long.parseLong(frac) * 100;
            else if (frac.length() == 2) ms = Long.parseLong(frac) * 10;
            else ms = Long.parseLong(frac.substring(0, 3));
        }
        return mm * 60000L + ss * 1000L + ms;
    }

    private static void parseBody(Line line, String body) {
        Matcher wm = WORD_TAG.matcher(body);
        if (!wm.find()) {
            buildStandardLine(line, body);
            return;
        }
        line.enhanced = true;
        ArrayList<Integer> tagPositions = new ArrayList<>();
        ArrayList<Long> tagTimes = new ArrayList<>();
        Matcher m2 = WORD_TAG.matcher(body);
        while (m2.find()) {
            tagPositions.add(m2.start());
            tagTimes.add(tagToMs(m2));
        }
        ArrayList<Long> segTimes = new ArrayList<>();
        ArrayList<String> segTexts = new ArrayList<>();
        String head = tagPositions.get(0) > 0 ? body.substring(0, tagPositions.get(0)) : "";
        if (!head.isEmpty()) {
            segTimes.add(line.timeMs);
            segTexts.add(head);
        }
        for (int i = 0; i < tagPositions.size(); i++) {
            int start = tagPositions.get(i);
            int tagEnd = body.indexOf('>', start) + 1;
            int end = i + 1 < tagPositions.size() ? tagPositions.get(i + 1) : body.length();
            String seg = tagEnd <= end ? body.substring(tagEnd, end) : "";
            segTimes.add(tagTimes.get(i));
            segTexts.add(seg);
        }
        StringBuilder full = new StringBuilder();
        ArrayList<Integer> charSeg = new ArrayList<>();
        boolean pendingSpace = false;
        for (int s = 0; s < segTexts.size(); s++) {
            String seg = segTexts.get(s);
            for (int i = 0; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (Character.isWhitespace(c)) {
                    if (full.length() > 0) pendingSpace = true;
                } else {
                    if (pendingSpace && full.length() > 0) {
                        full.append(' ');
                        charSeg.add(s);
                        pendingSpace = false;
                    }
                    full.append(c);
                    charSeg.add(s);
                }
            }
        }
        line.text = full.toString().trim();
        if (line.text.isEmpty()) return;
        int len = line.text.length();
        int i = 0;
        while (i < len) {
            while (i < len && Character.isWhitespace(line.text.charAt(i))) i++;
            if (i >= len) break;
            int start = i;
            while (i < len && !Character.isWhitespace(line.text.charAt(i))) i++;
            int end = i;
            Word w = new Word();
            w.text = line.text.substring(start, end);
            w.startChar = start;
            w.endChar = end;
            int segIdx = start < charSeg.size() ? charSeg.get(start) : segTimes.size() - 1;
            w.startMs = segTimes.get(Math.max(0, Math.min(segIdx, segTimes.size() - 1)));
            line.words.add(w);
        }
        finalizeWords(line);
    }

    /** Assigns word durations after line.endMs is known. Works for enhanced and standard lines. */
    private static void finalizeWords(Line line) {
        int n = line.words.size();
        if (n == 0) return;
        if (line.enhanced) {
            long lineEnd = Math.max(line.timeMs + 100, line.endMs);
            int idx = 0;
            while (idx < n) {
                long groupStart = line.words.get(idx).startMs;
                int j = idx + 1;
                while (j < n && Math.abs(line.words.get(j).startMs - groupStart) < 1) j++;
                long groupEnd = lineEnd;
                if (j < n) groupEnd = Math.min(lineEnd, Math.max(groupStart + 10, line.words.get(j).startMs));
                float total = 0;
                for (int k = idx; k < j; k++) total += wordWeight(line.words.get(k).text);
                if (total <= 0) total = j - idx;
                long cursor = groupStart;
                for (int k = idx; k < j; k++) {
                    float wt = wordWeight(line.words.get(k).text);
                    long dur = Math.max(40, Math.round((groupEnd - groupStart) * (wt / total)));
                    line.words.get(k).startMs = cursor;
                    line.words.get(k).endMs = (k == j - 1) ? groupEnd : Math.min(groupEnd, cursor + dur);
                    cursor = line.words.get(k).endMs;
                }
                idx = j;
            }
            long prev = line.timeMs;
            for (Word w : line.words) {
                if (w.startMs < prev) w.startMs = prev;
                if (w.endMs <= w.startMs) w.endMs = w.startMs + 60;
                if (w.startMs > lineEnd) w.startMs = lineEnd;
                if (w.endMs > lineEnd) w.endMs = Math.max(w.startMs + 20, lineEnd);
                prev = w.startMs;
            }
            if (line.words.get(0).startMs != line.timeMs) line.words.get(0).startMs = line.timeMs;
        }
    }

    private static void buildStandardLine(Line line, String body) {
        line.enhanced = false;
        String norm = MULTI_SPACE.matcher(body.trim()).replaceAll(" ");
        line.text = norm;
        if (norm.isEmpty()) return;
        int len = norm.length();
        ArrayList<int[]> ranges = new ArrayList<>();
        boolean hasSpace = norm.indexOf(' ') >= 0;
        boolean cjk = !hasSpace && containsCjk(norm);
        if (cjk) {
            for (int i = 0; i < len; i++) {
                if (!Character.isWhitespace(norm.charAt(i))) ranges.add(new int[]{i, i + 1});
            }
        } else {
            int i = 0;
            while (i < len) {
                while (i < len && Character.isWhitespace(norm.charAt(i))) i++;
                if (i >= len) break;
                int s = i;
                while (i < len && !Character.isWhitespace(norm.charAt(i))) i++;
                ranges.add(new int[]{s, i});
            }
        }
        if (ranges.isEmpty()) return;
        for (int[] r : ranges) {
            Word w = new Word();
            w.text = norm.substring(r[0], r[1]);
            w.startChar = r[0];
            w.endChar = r[1];
            line.words.add(w);
        }
        // Provisional timing; applyPauseMargin() redistributes with the configured pause margin.
        long lineStart = line.timeMs;
        long lineEnd = Math.max(line.timeMs + 200, line.endMs);
        float total = 0;
        for (Word w : line.words) total += wordWeight(w.text);
        if (total <= 0) total = line.words.size();
        long cursor = lineStart;
        for (Word w : line.words) {
            w.startMs = cursor;
            long dur = Math.max(45, Math.round((lineEnd - lineStart) * (wordWeight(w.text) / total)));
            w.endMs = Math.min(lineEnd, cursor + dur);
            cursor = w.endMs;
        }
    }

    /** Parses a single lyric line whose duration window is already known. */
    public static Line parseSingle(long timeMs, long endMs, String body, int pausePct) {
        Line line = new Line();
        line.timeMs = Math.max(0, timeMs);
        line.endMs = Math.max(line.timeMs + 100, endMs);
        parseBody(line, body == null ? "" : body);
        if (!line.enhanced) {
            Song tmp = new Song();
            tmp.lines.add(line);
            tmp.synced = true;
            applyPauseMargin(tmp, pausePct);
        }
        return line;
    }

    /** Re-distributes standard lines with the user-selected pause margin percentage. */
    public static void applyPauseMargin(Song song, int pausePct) {
        if (song == null || !song.synced) return;
        float p = ColorUtils.clamp(pausePct / 100f, 0f, 0.45f);
        for (Line line : song.lines) {
            if (line.enhanced || line.words.isEmpty()) continue;
            long lineStart = line.timeMs;
            long lineEnd = Math.max(line.timeMs + 200, line.endMs);
            long activeDur = Math.max(160, Math.round((lineEnd - lineStart) * (1f - p)));
            float total = 0;
            for (Word w : line.words) total += wordWeight(w.text);
            if (total <= 0) total = line.words.size();
            long cursor = lineStart;
            for (Word w : line.words) {
                w.startMs = cursor;
                long dur = Math.max(45, Math.round(activeDur * (wordWeight(w.text) / total)));
                w.endMs = Math.min(lineEnd, cursor + dur);
                cursor = w.endMs;
            }
            if (!line.words.isEmpty()) {
                Word last = line.words.get(line.words.size() - 1);
                last.endMs = Math.min(lineEnd, lineStart + activeDur);
                if (last.endMs <= last.startMs) last.endMs = last.startMs + 40;
            }
        }
    }

    private static boolean containsCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x2E80 && c <= 0x9FFF || c >= 0xAC00 && c <= 0xD7AF || c >= 0x3040 && c <= 0x30FF) return true;
        }
        return false;
    }

    public static float wordWeight(String word) {
        if (word == null || word.isEmpty()) return 1f;
        int letters = 0, syllables = 0;
        boolean inVowel = false;
        for (int i = 0; i < word.length(); i++) {
            char c = Character.toLowerCase(word.charAt(i));
            char base = normalizeAccent(c);
            if (base >= 0x2E80 && base <= 0x9FFF) { letters++; syllables++; continue; }
            if (Character.isLetterOrDigit(base)) {
                letters++;
                boolean vowel = base == 'a' || base == 'e' || base == 'i' || base == 'o' || base == 'u' || base == 'y';
                if (vowel && !inVowel) { syllables++; inVowel = true; }
                else if (!vowel) inVowel = false;
            } else {
                inVowel = false;
            }
        }
        if (letters == 0) return 1f;
        return Math.max(1f, syllables + letters * 0.22f);
    }

    private static char normalizeAccent(char c) {
        switch (c) {
            case 'á': case 'à': case 'ä': case 'â': case 'ã': case 'å': return 'a';
            case 'é': case 'è': case 'ë': case 'ê': return 'e';
            case 'í': case 'ì': case 'ï': case 'î': return 'i';
            case 'ó': case 'ò': case 'ö': case 'ô': case 'õ': return 'o';
            case 'ú': case 'ù': case 'ü': case 'û': return 'u';
            case 'ñ': return 'n';
            case 'ç': return 'c';
            default: return c;
        }
    }

    public static int activeLineIndex(Song song, long posMs) {
        if (song == null || song.lines.isEmpty() || !song.synced) return -1;
        int lo = 0, hi = song.lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (song.lines.get(mid).timeMs <= posMs) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** Builds a Song from UAPP's LrcView line list (objects with long a = time ms, String b = text). */
    public static Song fromUappLines(List<?> uappLines, long durationMs, int pausePct) {
        Song out = new Song();
        out.durationMs = Math.max(0, durationMs);
        if (uappLines == null || uappLines.isEmpty()) return out;
        StringBuilder sb = new StringBuilder();
        for (Object o : uappLines) {
            if (o == null) continue;
            long t = 0;
            String text = null;
            try {
                Field fa = o.getClass().getField("a");
                t = fa.getLong(o);
                Field fb = o.getClass().getField("b");
                Object v = fb.get(o);
                text = v == null ? null : String.valueOf(v);
            } catch (Throwable ignored) {}
            if (text == null || text.trim().isEmpty()) continue;
            long mm = t / 60000L;
            long ss = (t / 1000L) % 60L;
            long cs = (t % 1000L) / 10L;
            sb.append(String.format(Locale.US, "[%02d:%02d.%02d]%s\n", mm, ss, cs, text.trim()));
        }
        Song parsed = parse(sb.toString(), durationMs, pausePct);
        parsed.source = "uapp";
        return parsed;
    }
}
