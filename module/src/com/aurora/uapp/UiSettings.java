package com.aurora.uapp;

import org.json.JSONObject;

/** Plain data object with every user-facing UI preference. */
public class UiSettings {
    public boolean enabled = true;
    /** auto | wallpaper | album | custom */
    public String colorSource = "auto";
    /** auto | light | dark */
    public String themeMode = "auto";
    public int customSeed = 0xFF7C6CF6;

    // Individual colour overrides. 0 means "automatic from palette".
    public int colorAccent = 0;
    public int colorText = 0;
    public int colorSubtitle = 0;
    public int colorBackground = 0;
    public int colorCard = 0;
    public int colorNav = 0;
    public int colorButton = 0;
    public int colorLyrics = 0;
    public int colorLyricsActive = 0;
    public int colorProgress = 0;

    public int cornerCards = 28;   // dp
    public int cornerAlbum = 24;   // dp
    public int cornerNav = 28;     // dp
    public int cornerButtons = 18; // dp
    public int cornerLyrics = 24;  // dp
    public int cornerMini = 28;    // dp
    public int edgeMargin = 10;    // dp
    public int contentPadding = 16; // dp
    /** circle | rounded | square */
    public String buttonShape = "circle";
    public int progressThickness = 4; // dp

    /** none | frosted | liquid | aero */
    public String glassStyle = "frosted";
    public int glassIntensity = 62; // 0..100

    /** floating | capsule | classic | hidden */
    public String navStyle = "floating";
    public int navHeight = 66;     // dp
    public int navOpacity = 84;    // %
    public boolean navLabels = true;
    public int navSide = 14;       // dp
    public int navGap = 12;        // dp
    /** Comma separated keys: home,queue,search,volume,settings */
    public String navOrder = "home,queue,search,volume,settings";
    /** Comma separated keys hidden from the bar. */
    public String navHidden = "";

    public boolean animations = true;
    public boolean haptics = true;
    public int pressScale = 90;     // % of size while pressed
    public int transitionMs = 420;  // ms

    public boolean blurEnabled = true;
    public int blurStrength = 62;  // 0..100

    public boolean particlesEnabled = true;
    public int particleDensity = 42; // 0..100
    public int particleSpeed = 100;  // 0..200

    /** Compatibility with 1.x. */
    public String lyricEffect = "karaoke";
    /** word | karaoke | glow | fade | none */
    public String lyricAnimation = "word";
    public boolean nativeLyrics = true;
    public boolean wordSync = true;
    public boolean extractEmbedded = true;
    public int lyricSize = 20;       // sp
    public int lyricLineSpacing = 14; // dp
    public int lyricPauseMargin = 18; // % of line duration

    /** system | inter | manrope | outfit | playfair | spacegrotesk | jetbrains */
    public String fontFamily = "inter";
    public int fontScale = 100; // % 80..130
    public int fontWeight = 500; // 400..700

    public boolean showToolbar = true;
    public boolean showAlbumArt = true;
    public boolean showFrequency = true;
    public boolean showProgress = true;
    public boolean showTransport = true;

    public boolean rulesEnabled = true;
    public String rulesFile = "rules.json";

    public UiSettings normalized() {
        if (!isOneOf(colorSource, "auto", "wallpaper", "album", "custom")) colorSource = "auto";
        if (!isOneOf(themeMode, "auto", "light", "dark")) themeMode = "auto";
        if (!isOneOf(navStyle, "floating", "capsule", "classic", "hidden")) navStyle = "floating";
        if (!isOneOf(buttonShape, "circle", "rounded", "square")) buttonShape = "circle";
        if (!isOneOf(glassStyle, "none", "frosted", "liquid", "aero")) glassStyle = "frosted";
        if (!isOneOf(lyricEffect, "off", "glow", "karaoke")) lyricEffect = "karaoke";
        if (!isOneOf(lyricAnimation, "word", "karaoke", "glow", "fade", "none")) lyricAnimation = "word";
        if (!isOneOf(fontFamily, "system", "inter", "manrope", "outfit", "playfair", "spacegrotesk", "jetbrains")) fontFamily = "inter";
        cornerCards = ColorUtils.clamp(cornerCards, 0, 48);
        cornerAlbum = ColorUtils.clamp(cornerAlbum, 0, 48);
        cornerNav = ColorUtils.clamp(cornerNav, 0, 48);
        cornerButtons = ColorUtils.clamp(cornerButtons, 0, 48);
        cornerLyrics = ColorUtils.clamp(cornerLyrics, 0, 48);
        cornerMini = ColorUtils.clamp(cornerMini, 0, 48);
        edgeMargin = ColorUtils.clamp(edgeMargin, 0, 28);
        contentPadding = ColorUtils.clamp(contentPadding, 6, 32);
        progressThickness = ColorUtils.clamp(progressThickness, 2, 14);
        navHeight = ColorUtils.clamp(navHeight, 44, 96);
        navOpacity = ColorUtils.clamp(navOpacity, 15, 100);
        navSide = ColorUtils.clamp(navSide, 0, 40);
        navGap = ColorUtils.clamp(navGap, 0, 40);
        glassIntensity = ColorUtils.clamp(glassIntensity, 0, 100);
        blurStrength = ColorUtils.clamp(blurStrength, 0, 100);
        particleDensity = ColorUtils.clamp(particleDensity, 0, 100);
        particleSpeed = ColorUtils.clamp(particleSpeed, 0, 200);
        pressScale = ColorUtils.clamp(pressScale, 60, 100);
        transitionMs = ColorUtils.clamp(transitionMs, 80, 1200);
        fontScale = ColorUtils.clamp(fontScale, 75, 140);
        fontWeight = ColorUtils.clamp(fontWeight, 300, 800);
        lyricSize = ColorUtils.clamp(lyricSize, 10, 40);
        lyricLineSpacing = ColorUtils.clamp(lyricLineSpacing, 0, 40);
        lyricPauseMargin = ColorUtils.clamp(lyricPauseMargin, 0, 45);
        customSeed |= 0xFF000000;
        if (navOrder == null || navOrder.trim().isEmpty()) navOrder = "home,queue,search,volume,settings";
        if (navHidden == null) navHidden = "";
        if (rulesFile == null || rulesFile.trim().isEmpty()) rulesFile = "rules.json";
        return this;
    }

    public static boolean isOneOf(String value, String... allowed) {
        if (value == null) return false;
        for (String a : allowed) if (a.equals(value)) return true;
        return false;
    }

    public UiSettings copy() {
        return fromJson(toJson().toString());
    }

    public String sourceKey() {
        return colorSource + "|" + themeMode + "|" + customSeed + "|" + lyricEffect + "|" + blurEnabled + "|" + blurStrength
                + "|" + glassStyle + "|" + glassIntensity + "|" + colorAccent + "|" + colorText + "|" + colorSubtitle
                + "|" + colorBackground + "|" + colorCard + "|" + colorNav + "|" + colorButton + "|" + colorLyrics
                + "|" + colorLyricsActive + "|" + colorProgress;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("enabled", enabled);
            o.put("colorSource", colorSource);
            o.put("themeMode", themeMode);
            o.put("customSeed", customSeed);
            o.put("colorAccent", colorAccent);
            o.put("colorText", colorText);
            o.put("colorSubtitle", colorSubtitle);
            o.put("colorBackground", colorBackground);
            o.put("colorCard", colorCard);
            o.put("colorNav", colorNav);
            o.put("colorButton", colorButton);
            o.put("colorLyrics", colorLyrics);
            o.put("colorLyricsActive", colorLyricsActive);
            o.put("colorProgress", colorProgress);
            o.put("cornerCards", cornerCards);
            o.put("cornerAlbum", cornerAlbum);
            o.put("cornerNav", cornerNav);
            o.put("cornerButtons", cornerButtons);
            o.put("cornerLyrics", cornerLyrics);
            o.put("cornerMini", cornerMini);
            o.put("edgeMargin", edgeMargin);
            o.put("contentPadding", contentPadding);
            o.put("buttonShape", buttonShape);
            o.put("progressThickness", progressThickness);
            o.put("glassStyle", glassStyle);
            o.put("glassIntensity", glassIntensity);
            o.put("navStyle", navStyle);
            o.put("navHeight", navHeight);
            o.put("navOpacity", navOpacity);
            o.put("navLabels", navLabels);
            o.put("navSide", navSide);
            o.put("navGap", navGap);
            o.put("navOrder", navOrder);
            o.put("navHidden", navHidden);
            o.put("animations", animations);
            o.put("haptics", haptics);
            o.put("pressScale", pressScale);
            o.put("transitionMs", transitionMs);
            o.put("blurEnabled", blurEnabled);
            o.put("blurStrength", blurStrength);
            o.put("particlesEnabled", particlesEnabled);
            o.put("particleDensity", particleDensity);
            o.put("particleSpeed", particleSpeed);
            o.put("lyricEffect", lyricEffect);
            o.put("lyricAnimation", lyricAnimation);
            o.put("nativeLyrics", nativeLyrics);
            o.put("wordSync", wordSync);
            o.put("extractEmbedded", extractEmbedded);
            o.put("lyricSize", lyricSize);
            o.put("lyricLineSpacing", lyricLineSpacing);
            o.put("lyricPauseMargin", lyricPauseMargin);
            o.put("fontFamily", fontFamily);
            o.put("fontScale", fontScale);
            o.put("fontWeight", fontWeight);
            o.put("showToolbar", showToolbar);
            o.put("showAlbumArt", showAlbumArt);
            o.put("showFrequency", showFrequency);
            o.put("showProgress", showProgress);
            o.put("showTransport", showTransport);
            o.put("rulesEnabled", rulesEnabled);
            o.put("rulesFile", rulesFile);
        } catch (Exception ignored) {}
        return o;
    }

    public static UiSettings fromJson(String json) {
        UiSettings s = new UiSettings();
        if (json == null || json.length() == 0) return s.normalized();
        try {
            JSONObject o = new JSONObject(json);
            s.enabled = o.optBoolean("enabled", s.enabled);
            s.colorSource = o.optString("colorSource", s.colorSource);
            s.themeMode = o.optString("themeMode", s.themeMode);
            s.customSeed = o.optInt("customSeed", s.customSeed);
            s.colorAccent = o.optInt("colorAccent", s.colorAccent);
            s.colorText = o.optInt("colorText", s.colorText);
            s.colorSubtitle = o.optInt("colorSubtitle", s.colorSubtitle);
            s.colorBackground = o.optInt("colorBackground", s.colorBackground);
            s.colorCard = o.optInt("colorCard", s.colorCard);
            s.colorNav = o.optInt("colorNav", s.colorNav);
            s.colorButton = o.optInt("colorButton", s.colorButton);
            s.colorLyrics = o.optInt("colorLyrics", s.colorLyrics);
            s.colorLyricsActive = o.optInt("colorLyricsActive", s.colorLyricsActive);
            s.colorProgress = o.optInt("colorProgress", s.colorProgress);
            s.cornerCards = o.optInt("cornerCards", s.cornerCards);
            s.cornerAlbum = o.optInt("cornerAlbum", s.cornerAlbum);
            s.cornerNav = o.optInt("cornerNav", s.cornerNav);
            s.cornerButtons = o.optInt("cornerButtons", s.cornerButtons);
            s.cornerLyrics = o.optInt("cornerLyrics", s.cornerLyrics);
            s.cornerMini = o.optInt("cornerMini", s.cornerMini);
            s.edgeMargin = o.optInt("edgeMargin", s.edgeMargin);
            s.contentPadding = o.optInt("contentPadding", s.contentPadding);
            s.buttonShape = o.optString("buttonShape", s.buttonShape);
            s.progressThickness = o.optInt("progressThickness", s.progressThickness);
            s.glassStyle = o.optString("glassStyle", s.glassStyle);
            s.glassIntensity = o.optInt("glassIntensity", s.glassIntensity);
            s.navStyle = o.optString("navStyle", s.navStyle);
            s.navHeight = o.optInt("navHeight", s.navHeight);
            s.navOpacity = o.optInt("navOpacity", s.navOpacity);
            s.navLabels = o.optBoolean("navLabels", s.navLabels);
            s.navSide = o.optInt("navSide", s.navSide);
            s.navGap = o.optInt("navGap", s.navGap);
            s.navOrder = o.optString("navOrder", s.navOrder);
            s.navHidden = o.optString("navHidden", s.navHidden);
            s.animations = o.optBoolean("animations", s.animations);
            s.haptics = o.optBoolean("haptics", s.haptics);
            s.pressScale = o.optInt("pressScale", s.pressScale);
            s.transitionMs = o.optInt("transitionMs", s.transitionMs);
            s.blurEnabled = o.optBoolean("blurEnabled", s.blurEnabled);
            s.blurStrength = o.optInt("blurStrength", s.blurStrength);
            s.particlesEnabled = o.optBoolean("particlesEnabled", s.particlesEnabled);
            s.particleDensity = o.optInt("particleDensity", s.particleDensity);
            s.particleSpeed = o.optInt("particleSpeed", s.particleSpeed);
            s.lyricEffect = o.optString("lyricEffect", s.lyricEffect);
            s.lyricAnimation = o.optString("lyricAnimation", s.lyricAnimation);
            s.nativeLyrics = o.optBoolean("nativeLyrics", s.nativeLyrics);
            s.wordSync = o.optBoolean("wordSync", s.wordSync);
            s.extractEmbedded = o.optBoolean("extractEmbedded", s.extractEmbedded);
            s.lyricSize = o.optInt("lyricSize", s.lyricSize);
            s.lyricLineSpacing = o.optInt("lyricLineSpacing", s.lyricLineSpacing);
            s.lyricPauseMargin = o.optInt("lyricPauseMargin", s.lyricPauseMargin);
            s.fontFamily = o.optString("fontFamily", s.fontFamily);
            s.fontScale = o.optInt("fontScale", s.fontScale);
            s.fontWeight = o.optInt("fontWeight", s.fontWeight);
            s.showToolbar = o.optBoolean("showToolbar", s.showToolbar);
            s.showAlbumArt = o.optBoolean("showAlbumArt", s.showAlbumArt);
            s.showFrequency = o.optBoolean("showFrequency", s.showFrequency);
            s.showProgress = o.optBoolean("showProgress", s.showProgress);
            s.showTransport = o.optBoolean("showTransport", s.showTransport);
            s.rulesEnabled = o.optBoolean("rulesEnabled", s.rulesEnabled);
            s.rulesFile = o.optString("rulesFile", s.rulesFile);
        } catch (Exception ignored) {}
        return s.normalized();
    }

    public boolean sameAs(UiSettings o) {
        if (o == null) return false;
        return toJson().toString().equals(o.toJson().toString());
    }
}
