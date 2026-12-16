package com.aurora.uapp;

import android.content.Context;
import android.graphics.Color;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Editable rules engine (JSON or CSS-like syntax) for the live UI overrides.
 * Both the settings app and the hooked UAPP process use this parser; invalid input is
 * rejected as a whole and the caller keeps the last valid RuleSet (safe fallback).
 */
public final class RuleEngine {
    private RuleEngine() {}

    public static final class Rule {
        public final LinkedHashMap<String, String> props = new LinkedHashMap<>();

        public boolean isEmpty() { return props.isEmpty(); }

        public String get(String... keys) {
            for (String k : keys) {
                String v = props.get(k);
                if (v != null) return v;
            }
            return null;
        }

        public boolean has(String... keys) {
            return get(keys) != null;
        }
    }

    public static final class RuleSet {
        public final LinkedHashMap<String, Rule> rules = new LinkedHashMap<>();
        public int count;

        public Rule resolve(String... names) {
            Rule out = null;
            Rule global = rules.get("*");
            if (global != null) {
                out = new Rule();
                out.props.putAll(global.props);
            }
            for (String raw : names) {
                if (raw == null) continue;
                String key = normalizeSelector(raw);
                if (key.isEmpty()) continue;
                Rule r = rules.get(key);
                if (r == null) continue;
                if (out == null) out = new Rule();
                out.props.putAll(r.props);
            }
            if (out != null && out.props.isEmpty()) return null;
            return out;
        }

        public Rule get(String selector) {
            return rules.get(normalizeSelector(selector));
        }

        public boolean isEmpty() {
            return rules.isEmpty();
        }
    }

    public static final class Result {
        public final RuleSet rules;
        public final String error;
        public final int count;
        public Result(RuleSet rules, String error, int count) {
            this.rules = rules;
            this.error = error;
            this.count = count;
        }
        public boolean ok() { return rules != null && error == null; }
    }

    public static String normalizeSelector(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.US);
        while (t.startsWith("#") || t.startsWith(".")) t = t.substring(1);
        return t;
    }

    public static Result parse(String text) {
        if (text == null) return new Result(null, "Contenido vacío", 0);
        String t = text.trim();
        if (t.isEmpty()) {
            // Empty file = no overrides, not an error.
            return new Result(new RuleSet(), null, 0);
        }
        try {
            RuleSet set = t.startsWith("{") || t.startsWith("[") ? parseJson(t) : parseCss(t);
            return new Result(set, null, set.count);
        } catch (Throwable e) {
            String msg = e.getMessage();
            if (msg == null) msg = e.getClass().getSimpleName();
            return new Result(null, msg, 0);
        }
    }

    private static RuleSet parseJson(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        RuleSet set = new RuleSet();
        Map<String, String> vars = new LinkedHashMap<>();
        JSONObject variables = root.optJSONObject("variables");
        if (variables != null) {
            Iterator<String> it = variables.keys();
            while (it.hasNext()) {
                String k = it.next();
                vars.put(k.startsWith("--") ? k : "--" + k, variables.optString(k, ""));
            }
        }
        JSONObject rulesObj = root.optJSONObject("rules");
        if (rulesObj == null) {
            // Accept a flat object of selectors, ignoring metadata keys.
            rulesObj = new JSONObject();
            Iterator<String> it = root.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("version".equalsIgnoreCase(k) || "variables".equalsIgnoreCase(k) || "rules".equalsIgnoreCase(k)) continue;
                Object v = root.opt(k);
                if (v instanceof JSONObject) rulesObj.put(k, v);
            }
        }
        Iterator<String> selIt = rulesObj.keys();
        while (selIt.hasNext()) {
            String selectorGroup = selIt.next();
            Object v = rulesObj.opt(selectorGroup);
            if (!(v instanceof JSONObject)) continue;
            JSONObject props = (JSONObject) v;
            Rule rule = new Rule();
            Iterator<String> pit = props.keys();
            while (pit.hasNext()) {
                String pk = pit.next();
                String pv = String.valueOf(props.opt(pk));
                rule.props.put(pk.trim().toLowerCase(Locale.US), substituteVars(pv, vars));
            }
            addRulesForSelectorGroup(set, selectorGroup, rule);
        }
        return set;
    }

    private static RuleSet parseCss(String text) throws Exception {
        String clean = text.replaceAll("/\\*[\\s\\S]*?\\*/", "");
        // Strip // comments only at line start to avoid breaking content:// strings.
        clean = clean.replaceAll("(?m)^\\s*//.*$", "");
        RuleSet set = new RuleSet();
        Map<String, String> vars = new LinkedHashMap<>();
        List<String[]> rawBlocks = new ArrayList<>();
        int i = 0;
        int n = clean.length();
        while (i < n) {
            int open = clean.indexOf('{', i);
            if (open < 0) break;
            String sel = clean.substring(i, open).trim();
            int close = clean.indexOf('}', open + 1);
            if (close < 0) throw new Exception("Bloque sin cerrar: " + (sel.length() > 30 ? sel.substring(0, 30) : sel));
            String body = clean.substring(open + 1, close).trim();
            if (!sel.startsWith("@")) rawBlocks.add(new String[]{sel, body});
            i = close + 1;
        }
        // First pass: variables from :root / root / variables.
        for (String[] b : rawBlocks) {
            String selLower = b[0].toLowerCase(Locale.US);
            if (selLower.contains(":root") || selLower.equals("root") || selLower.equals("variables")) {
                for (String decl : b[1].split(";")) {
                    int c = decl.indexOf(':');
                    if (c <= 0) continue;
                    String k = decl.substring(0, c).trim();
                    String v = decl.substring(c + 1).trim();
                    if (k.startsWith("--")) vars.put(k, v);
                }
            }
        }
        for (String[] b : rawBlocks) {
            String selLower = b[0].toLowerCase(Locale.US);
            if (selLower.contains(":root") || selLower.equals("root") || selLower.equals("variables")) continue;
            Rule rule = new Rule();
            for (String decl : b[1].split(";")) {
                int c = decl.indexOf(':');
                if (c <= 0) continue;
                String k = decl.substring(0, c).trim().toLowerCase(Locale.US);
                String v = decl.substring(c + 1).trim();
                if (k.isEmpty() || v.isEmpty()) continue;
                if (v.endsWith("!important")) v = v.substring(0, v.length() - 10).trim();
                rule.props.put(k, substituteVars(v, vars));
            }
            if (rule.isEmpty()) continue;
            addRulesForSelectorGroup(set, b[0], rule);
        }
        return set;
    }

    private static void addRulesForSelectorGroup(RuleSet set, String selectorGroup, Rule rule) {
        for (String sel : selectorGroup.split(",")) {
            String key = normalizeSelector(sel);
            if (key.isEmpty()) continue;
            Rule existing = set.rules.get(key);
            if (existing == null) {
                Rule copy = new Rule();
                copy.props.putAll(rule.props);
                set.rules.put(key, copy);
            } else {
                existing.props.putAll(rule.props);
            }
            set.count = set.rules.size();
        }
    }

    private static String substituteVars(String value, Map<String, String> vars) {
        if (value == null || vars.isEmpty()) return value;
        String out = value;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            out = out.replace("var(" + e.getKey() + ")", e.getValue());
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Value helpers
    // ---------------------------------------------------------------------------------------------

    public static int color(String value, ThemePalette p, int fallback) {
        if (value == null) return fallback;
        String v = value.trim().toLowerCase(Locale.US);
        if (v.isEmpty() || "auto".equals(v) || "default".equals(v) || "inherit".equals(v)) return fallback;
        if (v.startsWith("#")) {
            try {
                if (v.length() == 4) {
                    int r = Integer.parseInt(v.substring(1, 2), 16) * 17;
                    int g = Integer.parseInt(v.substring(2, 3), 16) * 17;
                    int b = Integer.parseInt(v.substring(3, 4), 16) * 17;
                    return Color.rgb(r, g, b);
                }
                if (v.length() == 7) return 0xFF000000 | Integer.parseInt(v.substring(1), 16);
                if (v.length() == 9) {
                    long argb = Long.parseLong(v.substring(1), 16);
                    return (int) (argb & 0xFFFFFFFFL);
                }
            } catch (Throwable ignored) {}
            return fallback;
        }
        if (v.startsWith("rgb")) {
            try {
                int a = v.indexOf('('), b = v.lastIndexOf(')');
                if (a > 0 && b > a) {
                    String[] parts = v.substring(a + 1, b).split(",");
                    if (parts.length >= 3) {
                        int r = clamp255(parseChannel(parts[0]));
                        int g = clamp255(parseChannel(parts[1]));
                        int bl = clamp255(parseChannel(parts[2]));
                        int alpha = 255;
                        if (parts.length >= 4) {
                            float af = Float.parseFloat(parts[3].trim().replace("%", ""));
                            if (parts[3].contains("%")) af /= 100f;
                            else if (af > 1f) af /= 255f;
                            alpha = Math.round(ColorUtils.clamp(af, 0f, 1f) * 255f);
                        }
                        return Color.argb(alpha, r, g, bl);
                    }
                }
            } catch (Throwable ignored) {}
            return fallback;
        }
        if (p != null) {
            switch (v) {
                case "primary": case "accent": return p.primary;
                case "onprimary": return p.onPrimary;
                case "primarycontainer": return p.primaryContainer;
                case "onprimarycontainer": return p.onPrimaryContainer;
                case "secondary": return p.secondary;
                case "onsecondary": return p.onSecondary;
                case "secondarycontainer": return p.secondaryContainer;
                case "onsecondarycontainer": return p.onSecondaryContainer;
                case "tertiary": return p.tertiary;
                case "ontertiary": return p.onTertiary;
                case "tertiarycontainer": return p.tertiaryContainer;
                case "ontertiarycontainer": return p.onTertiaryContainer;
                case "background": case "bg": return p.background;
                case "bgtop": return p.bgTop;
                case "bgmid": return p.bgMid;
                case "bgbottom": return p.bgBottom;
                case "surface": return p.surface;
                case "surfacecontainer": case "card": return p.surfaceContainer;
                case "surfacecontainerhigh": return p.surfaceContainerHigh;
                case "surfacevariant": return p.surfaceVariant;
                case "onsurface": case "text": return p.onSurface;
                case "onsurfacevariant": case "textmuted": case "subtitle": return p.onSurfaceVariant;
                case "outline": return p.outline;
                case "glass": return p.glass;
                case "glassstrong": return p.glassStrong;
                case "glassnav": return p.glassNav;
                case "glasslist": return p.glassList;
                case "aurora1": return p.aurora1;
                case "aurora2": return p.aurora2;
                case "aurora3": return p.aurora3;
                case "trackinactive": return p.trackInactive;
                case "divider": return p.divider;
                case "scrim": return p.scrim;
                case "error": return p.error;
                default: break;
            }
        }
        if ("transparent".equals(v) || "none".equals(v)) return Color.TRANSPARENT;
        if ("white".equals(v)) return 0xFFFFFFFF;
        if ("black".equals(v)) return 0xFF000000;
        try { return Color.parseColor(value.trim()); } catch (Throwable ignored) {}
        return fallback;
    }

    private static int parseChannel(String s) {
        s = s.trim();
        if (s.endsWith("%")) return Math.round(Float.parseFloat(s.substring(0, s.length() - 1)) * 2.55f);
        return Math.round(Float.parseFloat(s));
    }

    private static int clamp255(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    public static float number(String value, float fallback) {
        if (value == null) return fallback;
        String v = value.trim().toLowerCase(Locale.US)
                .replace("dp", "").replace("dip", "").replace("px", "")
                .replace("sp", "").replace("ms", "").replace("deg", "").replace("em", "").trim();
        try { return Float.parseFloat(v); } catch (Throwable ignored) { return fallback; }
    }

    public static boolean bool(String value, boolean fallback) {
        if (value == null) return fallback;
        String v = value.trim().toLowerCase(Locale.US);
        if ("true".equals(v) || "on".equals(v) || "yes".equals(v) || "1".equals(v) || "visible".equals(v)) return true;
        if ("false".equals(v) || "off".equals(v) || "no".equals(v) || "0".equals(v) || "gone".equals(v) || "none".equals(v)) return false;
        return fallback;
    }

    public static int visibility(String value, int fallback) {
        if (value == null) return fallback;
        String v = value.trim().toLowerCase(Locale.US);
        if ("gone".equals(v) || "false".equals(v) || "hide".equals(v) || "hidden".equals(v) || "0".equals(v)) return android.view.View.GONE;
        if ("invisible".equals(v)) return android.view.View.INVISIBLE;
        if ("visible".equals(v) || "true".equals(v) || "show".equals(v) || "1".equals(v)) return android.view.View.VISIBLE;
        return fallback;
    }
}
