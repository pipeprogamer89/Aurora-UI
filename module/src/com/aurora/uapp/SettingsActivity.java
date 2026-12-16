package com.aurora.uapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Aurora UI settings: clean Material-You/AOSP-style control center using native Android widgets.
 * Author: pipecitooficial. UI/UX only for USB Audio Player Pro.
 */
public class SettingsActivity extends Activity {
    private static final int ROLE_ON_SURFACE = 0;
    private static final int ROLE_ON_SURFACE_VARIANT = 1;
    private static final int ROLE_PRIMARY = 2;
    private static final int ROLE_ON_PRIMARY = 3;
    private static final int ROLE_ON_PRIMARY_CONTAINER = 4;
    private static final int ROLE_ERROR = 5;

    private static final int[] SWATCH_COLORS = {
            0xFF7C6CF6, 0xFFE85D75, 0xFFFF8A4C, 0xFFF2B544,
            0xFF54C08A, 0xFF23B5A8, 0xFF3D9BEF, 0xFFB57CF2,
            0xFFE91E63, 0xFF4CAF50, 0xFFFFC107, 0xFF00BCD4
    };
    private static final String[] SWATCH_NAMES = {
            "Violeta", "Rosa", "Coral", "Ámbar", "Verde", "Turquesa", "Cielo", "Lavanda",
            "Magenta", "Esmeralda", "Mostaza", "Cian"
    };
    private static final String[] NAV_KEYS = {"home", "queue", "search", "volume", "settings"};
    private static final String[] NAV_NAMES = {"Inicio", "Cola", "Buscar", "Volumen", "Ajustes"};

    private interface IntGetter { int get(); }
    private interface IntSetter { void set(int value); }
    private interface BoolGetter { boolean get(); }
    private interface BoolSetter { void set(boolean value); }

    private static final class ThemedText {
        TextView tv; int role; float sizeSp; boolean bold;
        ThemedText(TextView tv, int role, float sizeSp, boolean bold) {
            this.tv = tv; this.role = role; this.sizeSp = sizeSp; this.bold = bold;
        }
    }
    private static final class StyledButton {
        Button button; boolean primary;
        StyledButton(Button button, boolean primary) { this.button = button; this.primary = primary; }
    }
    private static final class SwatchRef {
        View swatch; TextView label; IntGetter getter;
        SwatchRef(View swatch, TextView label, IntGetter getter) { this.swatch = swatch; this.label = label; this.getter = getter; }
    }
    private static final class SpinnerSync {
        Spinner spinner; IntGetter getter;
        SpinnerSync(Spinner spinner, IntGetter getter) { this.spinner = spinner; this.getter = getter; }
    }

    private UiSettings s = new UiSettings();
    private ThemePalette palette;
    private boolean dark;
    private boolean syncing;
    private boolean pendingNotify;
    private boolean rulesDialogOpen;
    private boolean resumed;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> themeAppliers = new ArrayList<>();
    private final List<Runnable> syncers = new ArrayList<>();
    private final List<ThemedText> themedTexts = new ArrayList<>();
    private final List<StyledButton> styledButtons = new ArrayList<>();
    private final List<Switch> themedSwitches = new ArrayList<>();
    private final List<SeekBar> themedSeekBars = new ArrayList<>();
    private final List<LinearLayout> themedGroups = new ArrayList<>();
    private final List<View> themedDividers = new ArrayList<>();
    private final List<SwatchRef> swatchRefs = new ArrayList<>();
    private final List<SpinnerSync> spinnerSyncs = new ArrayList<>();
    private final List<ArrayAdapter<String>> adapters = new ArrayList<>();
    private final List<TextView> spinnerTexts = new ArrayList<>();

    private ScrollView scroll;
    private LinearLayout content;
    private TextView rulesStatus;
    private EditText rulesEditor;
    private String lastRulesContent = "";
    private int lastRulesCount = 0;
    private String lastRulesError = "";
    private int insetTop, insetBottom;

    private final Runnable notifyRunnable = () -> {
        pendingNotify = false;
        SettingsStore.notifyChanged(this);
    };

    private final Runnable rulesWatch = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            try {
                RulesStore.Snapshot snap = RulesStore.readBest(SettingsActivity.this);
                if (snap != null && !snap.content.equals(lastRulesContent)) {
                    lastRulesContent = snap.content;
                    SettingsStore.saveRulesBridge(SettingsActivity.this, snap.content);
                    updateRulesStatus();
                    if (rulesDialogOpen && rulesEditor != null) {
                        rulesEditor.setText(snap.content);
                    }
                }
            } catch (Throwable ignored) {}
            main.postDelayed(this, 1000);
        }
    };

    // ---------------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------------

    private UiSettings quickLoad() {
        try {
            android.content.SharedPreferences p = getSharedPreferences(SettingsStore.PREFS, MODE_PRIVATE);
            String json = p.getString("json", null);
            if (json != null && json.length() > 2) return UiSettings.fromJson(json);
            UiSettings q = new UiSettings();
            q.themeMode = p.getString("themeMode", q.themeMode);
            q.colorSource = p.getString("colorSource", q.colorSource);
            return q.normalized();
        } catch (Throwable t) {
            return new UiSettings();
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        UiSettings quick = quickLoad();
        dark = PaletteExtractor.isDarkMode(this, quick.themeMode);
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        s = SettingsStore.load(this);
        s.normalized();
        dark = PaletteExtractor.isDarkMode(this, s.themeMode);
        palette = buildPalette();
        RulesStore.ensureDefault(this);
        setupWindow();
        buildUi();
        loadRulesFromStore();
        applyThemeUi();
        main.postDelayed(rulesWatch, 1200);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        UiSettings latest = SettingsStore.load(this);
        if (!latest.sameAs(s)) {
            boolean newDark = PaletteExtractor.isDarkMode(this, latest.themeMode);
            if (newDark != dark) { s = latest; recreate(); return; }
            s = latest;
            syncAll();
            palette = buildPalette();
            applyThemeUi();
        }
        main.removeCallbacks(rulesWatch);
        main.postDelayed(rulesWatch, 200);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        main.removeCallbacks(rulesWatch);
        if (pendingNotify) {
            main.removeCallbacks(notifyRunnable);
            pendingNotify = false;
            SettingsStore.notifyChanged(this);
        }
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(notifyRunnable);
        main.removeCallbacks(rulesWatch);
        super.onDestroy();
    }

    private void setupWindow() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setStatusBarContrastEnforced(false);
            w.setNavigationBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
    }

    private void applySystemBars() {
        try {
            Window w = getWindow();
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                View decor = w.getDecorView();
                int flags = decor.getSystemUiVisibility();
                int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                flags = dark ? (flags & ~light) : (flags | light);
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------------
    // UI construction
    // ---------------------------------------------------------------------------------------------

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(palette.background);
        themeAppliers.add(() -> root.setBackgroundColor(palette.background));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                insetTop = bars.top;
                insetBottom = bars.bottom;
            } else {
                insetTop = insets.getSystemWindowInsetTop();
                insetBottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, insetTop + dp(12), 0, insetBottom + dp(28));
            return insets;
        });

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), 0);
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header.
        TextView title = makeText("Aurora UI", 28f, ROLE_ON_SURFACE, true);
        title.setLetterSpacing(-0.01f);
        content.addView(title);
        TextView subtitle = makeText("por pipecitooficial · Interfaz para USB Audio Player Pro", 13f, ROLE_ON_SURFACE_VARIANT, false);
        subtitle.setPadding(0, dp(2), 0, dp(4));
        content.addView(subtitle);
        TextView badge = makeText("SOLO UI · no modifica audio, DSP ni bit-perfect", 11f, ROLE_PRIMARY, false);
        badge.setPadding(0, dp(2), 0, dp(8));
        content.addView(badge);

        buildAppearance();
        buildElementColors();
        buildGlass();
        buildGeometry();
        buildTypographyAndLyrics();
        buildNavigation();
        buildMotion();
        buildVisibility();
        buildRules();
        buildAbout();

        setContentView(root);
        scroll.requestApplyInsets();
    }

    private void buildAppearance() {
        addSection("Apariencia");
        LinearLayout g = newGroup();

        addSpinnerRow(g, "Modo de tema", "Automático sigue el sistema", new String[]{"Automático", "Claro", "Oscuro"},
                () -> "light".equals(s.themeMode) ? 1 : ("dark".equals(s.themeMode) ? 2 : 0),
                idx -> {
                    s.themeMode = new String[]{"auto", "light", "dark"}[idx];
                    onSettingChanged(true);
                });
        addDivider(g);
        addSpinnerRow(g, "Origen del color", "Material You desde el fondo, la carátula o un color propio",
                new String[]{"Automático", "Fondo de pantalla", "Carátula", "Color propio"},
                () -> {
                    switch (s.colorSource) {
                        case "wallpaper": return 1;
                        case "album": return 2;
                        case "custom": return 3;
                        default: return 0;
                    }
                },
                idx -> {
                    s.colorSource = new String[]{"auto", "wallpaper", "album", "custom"}[idx];
                    onSettingChanged(false);
                });
        addDivider(g);
        addColorRow(g, "Semilla de color propio", "Color base cuando el origen es Propio",
                () -> s.customSeed, color -> {
                    s.customSeed = color | 0xFF000000;
                    if (s.colorSource == null || !"custom".equals(s.colorSource)) {
                        s.colorSource = "custom";
                        syncAll();
                    }
                    onSettingChanged(false);
                });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildElementColors() {
        addSection("Colores por elemento");
        LinearLayout g = newGroup();
        TextView note = makeText("Cada elemento puede usar la paleta automática o un color fijo.", 12f, ROLE_ON_SURFACE_VARIANT, false);
        note.setPadding(0, 0, 0, dp(6));
        g.addView(note);

        addColorRow(g, "Acento", "Botones principales y selección", () -> s.colorAccent, v -> { s.colorAccent = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Texto principal", "Títulos, listas y controles", () -> s.colorText, v -> { s.colorText = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Texto secundario", "Subtítulos, artista y metadatos", () -> s.colorSubtitle, v -> { s.colorSubtitle = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Fondo", "Fondo ambiental y superficies", () -> s.colorBackground, v -> { s.colorBackground = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Tarjetas y paneles", "Mini reproductor, letras y listas", () -> s.colorCard, v -> { s.colorCard = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Barra de navegación", "Fondo de la barra inferior", () -> s.colorNav, v -> { s.colorNav = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Botones", "Botones de acción y controles", () -> s.colorButton, v -> { s.colorButton = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Letras (normal)", "Líneas no activas", () -> s.colorLyrics, v -> { s.colorLyrics = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Letra activa", "Palabra/línea resaltada", () -> s.colorLyricsActive, v -> { s.colorLyricsActive = v; onSettingChanged(false); });
        addDivider(g);
        addColorRow(g, "Progreso", "Barra de reproducción y acentos", () -> s.colorProgress, v -> { s.colorProgress = v; onSettingChanged(false); });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildGlass() {
        addSection("Vidrio y translucidez");
        LinearLayout g = newGroup();
        addSpinnerRow(g, "Estilo de vidrio", "Aplica a tarjetas, paneles, barras y controles",
                new String[]{"Ninguno (sólido)", "Frosted glass", "Liquid glass", "Aero"},
                () -> {
                    switch (s.glassStyle) {
                        case "none": return 0;
                        case "liquid": return 2;
                        case "aero": return 3;
                        default: return 1;
                    }
                },
                idx -> {
                    s.glassStyle = new String[]{"none", "frosted", "liquid", "aero"}[idx];
                    onSettingChanged(false);
                });
        addDivider(g);
        addSliderRow(g, "Intensidad del vidrio", "Brillo, borde y capa translúcida", 0, 100, " %",
                () -> s.glassIntensity, v -> { s.glassIntensity = v; onSettingChanged(false); });
        addDivider(g);
        addSwitchRow(g, "Desenfoque ambiental", "Fondo desenfocado con la carátula en reproducción",
                () -> s.blurEnabled, v -> { s.blurEnabled = v; onSettingChanged(false); });
        addSliderRow(g, "Intensidad del desenfoque", null, 0, 100, " %",
                () -> s.blurStrength, v -> { s.blurStrength = v; onSettingChanged(false); });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildGeometry() {
        addSection("Geometría y diseño");
        LinearLayout g = newGroup();
        addSliderRow(g, "Radio de tarjetas", null, 0, 48, " dp", () -> s.cornerCards, v -> { s.cornerCards = v; onSettingChanged(false); });
        addSliderRow(g, "Radio de carátula", null, 0, 48, " dp", () -> s.cornerAlbum, v -> { s.cornerAlbum = v; onSettingChanged(false); });
        addSliderRow(g, "Radio de botones", null, 0, 48, " dp", () -> s.cornerButtons, v -> { s.cornerButtons = v; onSettingChanged(false); });
        addSliderRow(g, "Radio de letras", null, 0, 48, " dp", () -> s.cornerLyrics, v -> { s.cornerLyrics = v; onSettingChanged(false); });
        addSliderRow(g, "Radio del mini reproductor", null, 0, 48, " dp", () -> s.cornerMini, v -> { s.cornerMini = v; onSettingChanged(false); });
        addSliderRow(g, "Radio de barra de navegación", null, 0, 48, " dp", () -> s.cornerNav, v -> { s.cornerNav = v; onSettingChanged(false); });
        addDivider(g);
        addSliderRow(g, "Márgenes laterales", "Separación del mini reproductor", 0, 28, " dp", () -> s.edgeMargin, v -> { s.edgeMargin = v; onSettingChanged(false); });
        addSliderRow(g, "Relleno interior", "Margen del panel de reproducción", 6, 32, " dp", () -> s.contentPadding, v -> { s.contentPadding = v; onSettingChanged(false); });
        addSliderRow(g, "Grosor barra de progreso", null, 2, 14, " dp", () -> s.progressThickness, v -> { s.progressThickness = v; onSettingChanged(false); });
        addDivider(g);
        addSpinnerRow(g, "Forma de botones", "Controles de transporte y acciones",
                new String[]{"Círculo", "Redondeado", "Cuadrado"},
                () -> "rounded".equals(s.buttonShape) ? 1 : ("square".equals(s.buttonShape) ? 2 : 0),
                idx -> {
                    s.buttonShape = new String[]{"circle", "rounded", "square"}[idx];
                    onSettingChanged(false);
                });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildTypographyAndLyrics() {
        addSection("Tipografía y letras");
        LinearLayout g = newGroup();
        String[] fontNames = FontManager.DISPLAY;
        addSpinnerRow(g, "Fuente de la interfaz", "Se aplica a textos, controles y letras",
                fontNames,
                () -> Math.max(0, Arrays.asList(FontManager.FAMILIES).indexOf(s.fontFamily)),
                idx -> { s.fontFamily = FontManager.FAMILIES[idx]; onSettingChanged(false); });
        addSliderRow(g, "Escala de texto", "Tamaño general de textos e iconos de texto", 75, 140, " %",
                () -> s.fontScale, v -> { s.fontScale = v; onSettingChanged(false); });
        addSpinnerRow(g, "Peso del texto", "Grosor tipográfico base",
                new String[]{"Normal (400)", "Medio (500)", "Seminegrita (600)", "Negrita (700)"},
                () -> {
                    int w = s.fontWeight;
                    if (w <= 425) return 0;
                    if (w <= 550) return 1;
                    if (w <= 650) return 2;
                    return 3;
                },
                idx -> { s.fontWeight = new int[]{400, 500, 600, 700}[idx]; onSettingChanged(false); });
        addDivider(g);
        addSliderRow(g, "Tamaño de letras", null, 10, 40, " sp", () -> s.lyricSize, v -> { s.lyricSize = v; onSettingChanged(false); });
        addSliderRow(g, "Interlineado de letras", null, 0, 40, " dp", () -> s.lyricLineSpacing, v -> { s.lyricLineSpacing = v; onSettingChanged(false); });
        addDivider(g);
        addSpinnerRow(g, "Animación de letras", "Resaltado por palabra o barrido karaoke",
                new String[]{"Palabra (Apple/Spotify)", "Karaoke", "Resplandor", "Fundido", "Ninguna"},
                () -> {
                    switch (s.lyricAnimation) {
                        case "karaoke": return 1;
                        case "glow": return 2;
                        case "fade": return 3;
                        case "none": return 4;
                        default: return 0;
                    }
                },
                idx -> {
                    s.lyricAnimation = new String[]{"word", "karaoke", "glow", "fade", "none"}[idx];
                    onSettingChanged(false);
                });
        addSwitchRow(g, "Sincronización por palabra", "Enhanced LRC o interpolación por sílabas/caracteres",
                () -> s.wordSync, v -> { s.wordSync = v; onSettingChanged(false); });
        addSwitchRow(g, "Letras nativas sincronizadas", "Dibuja las letras a 30 fps con el reloj de UAPP",
                () -> s.nativeLyrics, v -> { s.nativeLyrics = v; onSettingChanged(false); });
        addSwitchRow(g, "Extraer LRC incrustado", "Lee etiquetas LYRICS/UNSYNCEDLYRICS en FLAC, MP3, OGG y M4A",
                () -> s.extractEmbedded, v -> { s.extractEmbedded = v; onSettingChanged(false); });
        addSliderRow(g, "Margen de pausa por línea", "Tiempo reservado al final de cada línea", 0, 45, " %",
                () -> s.lyricPauseMargin, v -> { s.lyricPauseMargin = v; onSettingChanged(false); });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildNavigation() {
        addSection("Navegación");
        LinearLayout g = newGroup();
        addSpinnerRow(g, "Estilo de barra inferior", null,
                new String[]{"Flotante", "Cápsula", "Clásica", "Oculta"},
                () -> {
                    switch (s.navStyle) {
                        case "capsule": return 1;
                        case "classic": return 2;
                        case "hidden": return 3;
                        default: return 0;
                    }
                },
                idx -> {
                    s.navStyle = new String[]{"floating", "capsule", "classic", "hidden"}[idx];
                    onSettingChanged(false);
                });
        addSliderRow(g, "Altura de la barra", null, 44, 96, " dp", () -> s.navHeight, v -> { s.navHeight = v; onSettingChanged(false); });
        addSliderRow(g, "Opacidad de la barra", null, 15, 100, " %", () -> s.navOpacity, v -> { s.navOpacity = v; onSettingChanged(false); });
        addSliderRow(g, "Márgenes laterales", null, 0, 40, " dp", () -> s.navSide, v -> { s.navSide = v; onSettingChanged(false); });
        addSliderRow(g, "Separación inferior", null, 0, 40, " dp", () -> s.navGap, v -> { s.navGap = v; onSettingChanged(false); });
        addSwitchRow(g, "Etiquetas bajo los iconos", null,
                () -> s.navLabels, v -> { s.navLabels = v; onSettingChanged(false); });
        addDivider(g);
        addActionRow(g, "Elementos visibles", "Elige qué botones aparecen en la barra", v -> showNavItemsDialog());
        addDivider(g);
        addSpinnerRow(g, "Orden de elementos", "Posición de los botones en la barra",
                new String[]{"Inicio · Cola · Buscar · Volumen · Ajustes", "Ajustes al inicio", "Volumen y Ajustes primero", "Orden invertido"},
                () -> navOrderIndex(s.navOrder),
                idx -> {
                    s.navOrder = new String[]{
                            "home,queue,search,volume,settings",
                            "settings,home,queue,search,volume",
                            "volume,settings,home,queue,search",
                            "settings,volume,search,queue,home"}[idx];
                    onSettingChanged(false);
                });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildMotion() {
        addSection("Movimiento y efectos");
        LinearLayout g = newGroup();
        addSwitchRow(g, "Animaciones y micro-interacciones", "Transiciones fluidas al pulsar y cambiar pista",
                () -> s.animations, v -> { s.animations = v; onSettingChanged(false); });
        addSwitchRow(g, "Respuesta háptica", "Vibración breve al pulsar controles",
                () -> s.haptics, v -> { s.haptics = v; onSettingChanged(false); });
        addSliderRow(g, "Escala al pulsar", "Tamaño del botón mientras se mantiene pulsado", 60, 100, " %",
                () -> s.pressScale, v -> { s.pressScale = v; onSettingChanged(false); });
        addSliderRow(g, "Duración de transición", null, 80, 1200, " ms",
                () -> s.transitionMs, v -> { s.transitionMs = v; onSettingChanged(false); });
        addDivider(g);
        addSwitchRow(g, "Partículas flotantes", "Luz ambiental sobre el fondo",
                () -> s.particlesEnabled, v -> { s.particlesEnabled = v; onSettingChanged(false); });
        addSliderRow(g, "Densidad de partículas", null, 0, 100, " %",
                () -> s.particleDensity, v -> { s.particleDensity = v; onSettingChanged(false); });
        addSliderRow(g, "Velocidad de partículas", null, 0, 200, " %",
                () -> s.particleSpeed, v -> { s.particleSpeed = v; onSettingChanged(false); });
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildVisibility() {
        addSection("Visibilidad de elementos");
        LinearLayout g = newGroup();
        addSwitchRow(g, "Barra superior", "Toolbar y menú de UAPP",
                () -> s.showToolbar, v -> { s.showToolbar = v; onSettingChanged(false); });
        addSwitchRow(g, "Carátula del álbum", "Arte grande en el reproductor",
                () -> s.showAlbumArt, v -> { s.showAlbumArt = v; onSettingChanged(false); });
        addSwitchRow(g, "Línea de formato y frecuencia", "Sample rate, bit-depth, MQA/bit-perfect",
                () -> s.showFrequency, v -> { s.showFrequency = v; onSettingChanged(false); });
        addSwitchRow(g, "Barra de progreso y tiempos", "SeekBar, tiempo actual y duración",
                () -> s.showProgress, v -> { s.showProgress = v; onSettingChanged(false); });
        addSwitchRow(g, "Controles de reproducción", "Tema, aleatorio, anterior, play/pausa, siguiente",
                () -> s.showTransport, v -> { s.showTransport = v; onSettingChanged(false); });
        addInfoRow(g, "Cualquier otro elemento", "Usa el archivo de reglas con su id (#seekBar, #ratingButton, etc.)");
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildRules() {
        addSection("Archivo de reglas editable");
        LinearLayout g = newGroup();
        addSwitchRow(g, "Reglas activas", "Se aplican al instante, sin reinstalar ni reiniciar UAPP",
                () -> s.rulesEnabled, v -> { s.rulesEnabled = v; onSettingChanged(false); });
        addDivider(g);
        addInfoRow(g, "Archivo vivo (editable)", "/sdcard/Android/data/com.extreamsd.usbaudioplayerpro/files/UAPP/aurora_rules.json\nCopia: /sdcard/Download/AuroraUI/rules.json");
        addInfoRow(g, "Sintaxis", "JSON o CSS. Selectores: *, toolbar, bottom_nav, mini_player, lyrics, lyrics_active, #play_pause, cualquier id. Propiedades: color, background, glass, radius, opacity, visibility, size, weight, font, animation, text, padding, margin, alpha, scale, elevation…");
        rulesStatus = makeText("", 12.5f, ROLE_ON_SURFACE_VARIANT, false);
        rulesStatus.setPadding(0, dp(6), 0, dp(8));
        g.addView(rulesStatus);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(2), 0, dp(2));
        Button edit = makeButton("Editar reglas", true);
        edit.setOnClickListener(v -> openRulesDialog());
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elp.rightMargin = dp(8);
        buttons.addView(edit, elp);
        Button reload = makeButton("Recargar", false);
        reload.setOnClickListener(v -> {
            loadRulesFromStore();
            // If the bridge file was edited externally while we were closed, push it to the live bridge.
            try {
                RulesStore.Snapshot snap = RulesStore.readBest(this);
                if (snap != null) {
                    SettingsStore.saveRulesBridge(this, snap.content);
                    lastRulesContent = snap.content;
                }
            } catch (Throwable ignored) {}
            updateRulesStatus();
            Toast.makeText(this, "Reglas recargadas", Toast.LENGTH_SHORT).show();
        });
        buttons.addView(reload, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        g.addView(buttons);
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));
    }

    private void buildAbout() {
        addSection("Acerca de");
        LinearLayout g = newGroup();
        addInfoRow(g, "Aurora UI · pipecitooficial", "Módulo LSPosed de interfaz (UI/UX) para USB Audio Player Pro. No modifica motor de audio, DSP, decodificación, bit-perfect ni lógica de reproducción.");
        addInfoRow(g, "Versión 2.0.0", "LSPosed · UAPP 7.1.2.9 · LG V50 ThinQ");
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(10), 0, dp(2));
        Button reset = makeButton("Restablecer ajustes", false);
        reset.setOnClickListener(v -> resetSettings());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.rightMargin = dp(8);
        buttons.addView(reset, rlp);
        Button open = makeButton("Abrir UAPP", true);
        open.setOnClickListener(v -> openUapp());
        buttons.addView(open, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        g.addView(buttons);
        content.addView(g, marginLp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0));

        TextView footer = makeText("Hecho por pipecitooficial · Solo interfaz", 11.5f, ROLE_ON_SURFACE_VARIANT, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(20), 0, dp(8));
        content.addView(footer);
    }

    // ---------------------------------------------------------------------------------------------
    // UI helpers
    // ---------------------------------------------------------------------------------------------

    private TextView makeText(CharSequence text, float sizeSp, int role, boolean medium) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setIncludeFontPadding(false);
        tv.setLineSpacing(dp(2), 1.05f);
        tv.setTypeface(Typeface.create("sans-serif", medium ? Typeface.BOLD : Typeface.NORMAL));
        ThemedText ref = new ThemedText(tv, role, sizeSp, medium);
        themedTexts.add(ref);
        tv.setTextColor(roleColor(role));
        return tv;
    }

    private int roleColor(int role) {
        ThemePalette p = palette;
        if (p == null) return 0xFFFFFFFF;
        switch (role) {
            case ROLE_ON_SURFACE_VARIANT: return p.onSurfaceVariant;
            case ROLE_PRIMARY: return p.primary;
            case ROLE_ON_PRIMARY: return p.onPrimary;
            case ROLE_ON_PRIMARY_CONTAINER: return p.onPrimaryContainer;
            case ROLE_ERROR: return ColorUtils.contrast(p.error, p.surface) > 2.5f ? p.error : 0xFFD32F2F;
            case ROLE_ON_SURFACE:
            default: return p.onSurface;
        }
    }

    private LinearLayout newGroup() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setPadding(dp(16), dp(6), dp(16), dp(6));
        themedGroups.add(g);
        applyGroupBackground(g);
        return g;
    }

    private void applyGroupBackground(LinearLayout g) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(16));
        d.setColor(palette.surfaceContainer);
        d.setStroke(Math.max(1, dp(1)), ColorUtils.alpha(palette.outline, 0.18f));
        g.setBackground(d);
        g.setElevation(0f);
    }

    private void addSection(String title) {
        TextView tv = makeText(title, 12.5f, ROLE_PRIMARY, true);
        tv.setLetterSpacing(0.04f);
        tv.setAllCaps(false);
        tv.setPadding(dp(4), dp(22), 0, dp(8));
        content.addView(tv);
    }

    private void addDivider(LinearLayout group) {
        View line = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        line.setLayoutParams(lp);
        line.setBackgroundColor(ColorUtils.alpha(palette.outline, 0.16f));
        themedDividers.add(line);
        group.addView(line);
    }

    private void addSwitchRow(LinearLayout group, String title, String subtitle, BoolGetter getter, BoolSetter setter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(makeText(title, 15.5f, ROLE_ON_SURFACE, false));
        if (subtitle != null) {
            TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
            sub.setPadding(0, dp(2), dp(8), 0);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setChecked(getter.get());
        sw.setPadding(0, 0, 0, 0);
        themedSwitches.add(sw);
        styleSwitch(sw, palette);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncing) return;
            setter.set(isChecked);
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        group.addView(row);
        syncers.add(() -> sw.setChecked(getter.get()));
    }

    private void styleSwitch(Switch sw, ThemePalette p) {
        try {
            ColorStateList thumb = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{p.primary, p.outline});
            ColorStateList track = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{ColorUtils.alpha(p.primary, 0.55f), p.surfaceVariant});
            sw.setThumbTintList(thumb);
            sw.setTrackTintList(track);
        } catch (Throwable ignored) {}
    }

    private void addSliderRow(LinearLayout group, String title, String subtitle, int min, int max, String unit,
                              IntGetter getter, IntSetter setter) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(7), 0, dp(3));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(makeText(title, 15.5f, ROLE_ON_SURFACE, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = makeText(getter.get() + unit, 14f, ROLE_PRIMARY, true);
        value.setGravity(Gravity.END);
        head.addView(value);
        box.addView(head);
        if (subtitle != null) {
            TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
            sub.setPadding(0, dp(2), 0, 0);
            box.addView(sub);
        }
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(ColorUtils.clamp(getter.get() - min, 0, max - min));
        bar.setPadding(0, dp(6), 0, dp(6));
        bar.setMinimumHeight(dp(32));
        themedSeekBars.add(bar);
        styleSeekBar(bar, palette);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                value.setText(v + unit);
                if (fromUser && !syncing) {
                    setter.set(v);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        box.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        group.addView(box);
        syncers.add(() -> {
            int v = getter.get();
            int prog = ColorUtils.clamp(v - min, 0, max - min);
            if (bar.getProgress() != prog) bar.setProgress(prog);
            value.setText(v + unit);
        });
    }

    private void styleSeekBar(SeekBar bar, ThemePalette p) {
        try {
            bar.setProgressTintList(ColorStateList.valueOf(p.primary));
            bar.setThumbTintList(ColorStateList.valueOf(p.primary));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(p.trackInactive));
        } catch (Throwable ignored) {}
    }

    private void addSpinnerRow(LinearLayout group, String title, String subtitle, String[] entries,
                               IntGetter getter, IntSetter setter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(6), 0, dp(4));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(makeText(title, 15.5f, ROLE_ON_SURFACE, false));
        if (subtitle != null) {
            TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
            sub.setPadding(0, dp(2), dp(8), 0);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Spinner spinner = new Spinner(this);
        spinner.setPadding(0, 0, 0, 0);
        spinner.setMinimumWidth(dp(128));
        final ArrayAdapter<String>[] adapterRef = new ArrayAdapter[1];
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, entries) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                styleSpinnerText(tv);
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                styleSpinnerText(tv);
                tv.setPadding(dp(16), dp(12), dp(16), dp(12));
                return tv;
            }
        };
        adapterRef[0] = adapter;
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        adapters.add(adapter);
        spinner.setAdapter(adapter);
        spinner.setSelection(getter.get(), false);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (syncing) return;
                if (position != getter.get()) setter.set(position);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        spinnerSyncs.add(new SpinnerSync(spinner, getter));
        themeAppliers.add(() -> {
            try {
                adapter.notifyDataSetChanged();
                spinner.setBackgroundTintList(ColorStateList.valueOf(palette.primary));
            } catch (Throwable ignored) {}
        });
        row.addView(spinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        group.addView(row);
    }

    private void styleSpinnerText(TextView tv) {
        if (tv == null) return;
        tv.setTextColor(palette.onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        tv.setMaxLines(1);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    private void addActionRow(LinearLayout group, String title, String subtitle, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(8), 0, dp(8));
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.addView(makeText(title, 15.5f, ROLE_ON_SURFACE, false));
        TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
        sub.setPadding(0, dp(2), 0, 0);
        row.addView(sub);
        row.setOnClickListener(click);
        group.addView(row);
    }

    private void addColorRow(LinearLayout group, String title, String subtitle, IntGetter getter, IntSetter setter) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(makeText(title, 15.5f, ROLE_ON_SURFACE, false));
        if (subtitle != null) {
            TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
            sub.setPadding(0, dp(2), dp(8), 0);
            texts.addView(sub);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView label = makeText("", 12.5f, ROLE_ON_SURFACE_VARIANT, false);
        label.setPadding(0, 0, dp(8), 0);
        row.addView(label);
        View swatch = new View(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(24), dp(24));
        row.addView(swatch, slp);
        SwatchRef ref = new SwatchRef(swatch, label, getter);
        swatchRefs.add(ref);
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.setOnClickListener(v -> pickColor(title, getter.get(), color -> {
            setter.set(color);
        }));
        group.addView(row);
        themeAppliers.add(() -> updateSwatch(ref));
    }

    private void updateSwatch(SwatchRef ref) {
        int c = ref.getter.get();
        boolean auto = c == 0;
        int shown = auto ? palette.primary : (c | 0xFF000000);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(shown);
        g.setStroke(Math.max(1, dp(1.5f)), auto ? ColorUtils.alpha(palette.outline, 0.7f) : ColorUtils.alpha(palette.onSurface, 0.25f));
        ref.swatch.setBackground(g);
        ref.label.setText(auto ? "Automático" : String.format("#%06X", 0xFFFFFF & shown));
        ref.label.setTextColor(palette.onSurfaceVariant);
    }

    private void addInfoRow(LinearLayout group, String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, dp(10));
        box.addView(makeText(title, 15f, ROLE_ON_SURFACE, false));
        TextView sub = makeText(subtitle, 12.5f, ROLE_ON_SURFACE_VARIANT, false);
        sub.setPadding(0, dp(3), 0, 0);
        sub.setLineSpacing(dp(2), 1.05f);
        box.addView(sub);
        group.addView(box);
    }

    private Button makeButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setMinHeight(dp(44));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setBackgroundTintList(ColorStateList.valueOf(primary ? palette.primary : palette.primaryContainer));
        b.setTextColor(primary ? palette.onPrimary : palette.onPrimaryContainer);
        styledButtons.add(new StyledButton(b, primary));
        return b;
    }

    private LinearLayout.LayoutParams marginLp(int width, int height, int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        return lp;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---------------------------------------------------------------------------------------------
    // Theme
    // ---------------------------------------------------------------------------------------------

    private ThemePalette buildPalette() {
        boolean isDark = PaletteExtractor.isDarkMode(this, s.themeMode);
        int[] seeds;
        switch (s.colorSource) {
            case "wallpaper":
                seeds = PaletteExtractor.wallpaperSeeds(this);
                break;
            case "custom": {
                float[] hsl = ColorUtils.toHsl(s.customSeed);
                seeds = new int[]{s.customSeed,
                        ColorUtils.hsl(hsl[0] + 40f, 0.62f, 0.56f),
                        ColorUtils.hsl(hsl[0] - 58f, 0.66f, 0.55f)};
                break;
            }
            case "album":
            case "auto":
            default:
                return applyOverrides(ThemePalette.fromSeeds(isDark,
                        PaletteExtractor.PREVIEW_ALBUM_SEEDS[0], PaletteExtractor.PREVIEW_ALBUM_SEEDS[1], PaletteExtractor.PREVIEW_ALBUM_SEEDS[2]));
        }
        if (seeds == null) seeds = PaletteExtractor.PREVIEW_ALBUM_SEEDS;
        return applyOverrides(ThemePalette.fromSeeds(isDark, seeds[0], seeds[1], seeds[2]));
    }

    private ThemePalette applyOverrides(ThemePalette p) {
        if (s.colorAccent != 0) {
            p.primary = s.colorAccent;
            p.seedPrimary = s.colorAccent;
            p.aurora1 = s.colorAccent;
            p.onPrimary = ColorUtils.contrast(0xFFFFFFFF, p.primary) >= 3.0f ? 0xFFFFFFFF : 0xFF111111;
        }
        if (s.colorText != 0) p.onSurface = s.colorText;
        if (s.colorSubtitle != 0) p.onSurfaceVariant = s.colorSubtitle;
        if (s.colorBackground != 0) {
            p.background = s.colorBackground;
            p.bgTop = ColorUtils.mix(s.colorBackground, 0xFFFFFFFF, p.dark ? 0.06f : 0.04f);
            p.bgMid = s.colorBackground;
            p.bgBottom = ColorUtils.mix(s.colorBackground, 0xFF000000, p.dark ? 0.18f : 0.06f);
        }
        if (s.colorCard != 0) {
            p.surfaceContainer = s.colorCard;
            p.surfaceContainerHigh = ColorUtils.mix(s.colorCard, p.dark ? 0xFFFFFFFF : 0xFF000000, 0.08f);
            p.surface = s.colorCard;
        }
        if (s.colorNav != 0) {
            p.glassNav = ColorUtils.setAlpha(s.colorNav, Color.alpha(p.glassNav));
            p.surfaceContainerHigh = s.colorNav;
        }
        if (s.colorButton != 0) p.secondaryContainer = s.colorButton;
        if (s.colorLyrics != 0) p.onSurfaceVariant = ColorUtils.mix(p.onSurfaceVariant, s.colorLyrics, 0.35f);
        if (s.colorLyricsActive != 0) p.primary = ColorUtils.mix(p.primary, s.colorLyricsActive, 0.25f);
        if (s.colorProgress != 0) p.primary = ColorUtils.mix(p.primary, s.colorProgress, 0.25f);
        return p;
    }

    private void applyThemeUi() {
        s.normalized();
        palette = buildPalette();
        applySystemBars();
        for (ThemedText t : themedTexts) {
            t.tv.setTextColor(roleColor(t.role));
        }
        for (LinearLayout g : themedGroups) applyGroupBackground(g);
        for (View d : themedDividers) d.setBackgroundColor(ColorUtils.alpha(palette.outline, 0.16f));
        for (Switch sw : themedSwitches) styleSwitch(sw, palette);
        for (SeekBar bar : themedSeekBars) styleSeekBar(bar, palette);
        for (StyledButton b : styledButtons) {
            b.button.setBackgroundTintList(ColorStateList.valueOf(b.primary ? palette.primary : palette.primaryContainer));
            b.button.setTextColor(b.primary ? palette.onPrimary : palette.onPrimaryContainer);
        }
        for (Runnable r : themeAppliers) {
            try { r.run(); } catch (Throwable ignored) {}
        }
        updateRulesStatus();
    }

    private void syncAll() {
        syncing = true;
        for (Runnable r : syncers) {
            try { r.run(); } catch (Throwable ignored) {}
        }
        for (SpinnerSync ss : spinnerSyncs) {
            try {
                int want = ss.getter.get();
                if (ss.spinner.getSelectedItemPosition() != want) ss.spinner.setSelection(want, false);
            } catch (Throwable ignored) {}
        }
        syncing = false;
    }

    private void onSettingChanged(boolean themeMaybeChanged) {
        s.normalized();
        boolean newDark = PaletteExtractor.isDarkMode(this, s.themeMode);
        SettingsStore.save(this, s);
        scheduleNotify();
        if (newDark != dark) {
            recreate();
            return;
        }
        if (themeMaybeChanged || true) {
            palette = buildPalette();
            applyThemeUi();
        }
        if (s.colorSource != null && !"auto".equals(s.colorSource)) {
            // keep spinner sync when colorSource changes from seed picker
            syncing = true;
            for (SpinnerSync ss : spinnerSyncs) {
                try {
                    int want = ss.getter.get();
                    if (ss.spinner.getSelectedItemPosition() != want) ss.spinner.setSelection(want, false);
                } catch (Throwable ignored) {}
            }
            syncing = false;
        }
    }

    private void scheduleNotify() {
        pendingNotify = true;
        main.removeCallbacks(notifyRunnable);
        main.postDelayed(notifyRunnable, 50);
    }

    private void resetSettings() {
        s = new UiSettings();
        SettingsStore.save(this, s);
        scheduleNotify();
        Toast.makeText(this, "Ajustes restablecidos", Toast.LENGTH_SHORT).show();
        recreate();
    }

    private void openUapp() {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(UappIds.PKG);
            if (intent == null) {
                Toast.makeText(this, "USB Audio Player Pro no está instalado", Toast.LENGTH_SHORT).show();
                return;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "No se pudo abrir UAPP", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Colour picker
    // ---------------------------------------------------------------------------------------------

    private interface ColorCallback { void onColor(int color); }

    private void pickColor(String title, int current, ColorCallback cb) {
        String[] entries = new String[SWATCH_NAMES.length + 2];
        entries[0] = "Automático (paleta Material You)";
        for (int i = 0; i < SWATCH_NAMES.length; i++) entries[i + 1] = SWATCH_NAMES[i];
        entries[entries.length - 1] = "Personalizado (hex)…";
        int checked = 0;
        if (current != 0) {
            checked = entries.length - 1;
            for (int i = 0; i < SWATCH_COLORS.length; i++) {
                if ((current | 0xFF000000) == SWATCH_COLORS[i]) { checked = i + 1; break; }
            }
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(title);
        final AlertDialog[] dialogRef = new AlertDialog[1];
        b.setSingleChoiceItems(entries, checked, (d, which) -> {
            d.dismiss();
            if (which == 0) {
                cb.onColor(0);
            } else if (which == entries.length - 1) {
                showHexDialog(title, current, cb);
            } else {
                cb.onColor(SWATCH_COLORS[which - 1]);
            }
        });
        b.setNegativeButton("Cancelar", null);
        dialogRef[0] = b.create();
        dialogRef[0].show();
    }

    private void showHexDialog(String title, int current, ColorCallback cb) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setTypeface(Typeface.MONOSPACE);
        input.setHint("#RRGGBB o #AARRGGBB");
        input.setText(current == 0 ? "" : String.format("#%08X", current));
        input.setTextColor(palette.onSurface);
        input.setHintTextColor(palette.onSurfaceVariant);
        int pad = dp(16);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle(title + " · color personalizado")
                .setView(wrap)
                .setPositiveButton("Aplicar", (d, w) -> {
                    String raw = input.getText().toString().trim();
                    if (!raw.startsWith("#")) raw = "#" + raw;
                    try {
                        int c;
                        if (raw.length() == 7) c = Color.parseColor(raw) | 0xFF000000;
                        else if (raw.length() == 9) c = Color.parseColor(raw);
                        else throw new IllegalArgumentException();
                        cb.onColor(c);
                    } catch (Throwable t) {
                        Toast.makeText(this, "Color no válido. Usa #RRGGBB o #AARRGGBB", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------------------------------------------------------------------------------------------
    // Navigation items dialog
    // ---------------------------------------------------------------------------------------------

    private void showNavItemsDialog() {
        HashSet<String> hidden = new HashSet<>();
        if (s.navHidden != null) {
            for (String k : s.navHidden.split(",")) if (!k.trim().isEmpty()) hidden.add(k.trim());
        }
        boolean[] checked = new boolean[NAV_KEYS.length];
        for (int i = 0; i < NAV_KEYS.length; i++) checked[i] = !hidden.contains(NAV_KEYS[i]);
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Elementos visibles de la barra");
        b.setMultiChoiceItems(NAV_NAMES, checked, (d, which, isChecked) -> checked[which] = isChecked);
        b.setPositiveButton("Aplicar", (d, w) -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < NAV_KEYS.length; i++) {
                if (!checked[i]) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(NAV_KEYS[i]);
                }
            }
            s.navHidden = sb.toString();
            onSettingChanged(false);
        });
        b.setNegativeButton("Cancelar", null);
        b.show();
    }

    // ---------------------------------------------------------------------------------------------
    // Rules editor
    // ---------------------------------------------------------------------------------------------

    private void loadRulesFromStore() {
        try {
            RulesStore.Snapshot snap = RulesStore.readBest(this);
            if (snap != null) {
                lastRulesContent = snap.content;
                SettingsStore.saveRulesBridge(this, snap.content);
            } else {
                lastRulesContent = RulesStore.EMPTY_RULES;
            }
        } catch (Throwable t) {
            lastRulesContent = RulesStore.EMPTY_RULES;
        }
        updateRulesStatus();
    }

    private void updateRulesStatus() {
        RuleEngine.Result res = RuleEngine.parse(lastRulesContent);
        if (res.ok()) {
            lastRulesCount = res.count;
            lastRulesError = "";
            if (rulesStatus != null) {
                rulesStatus.setText("Reglas válidas · " + res.count + " selector" + (res.count == 1 ? "" : "es") + " · se recargan en vivo");
                rulesStatus.setTextColor(palette.onSurfaceVariant);
            }
        } else {
            lastRulesError = res.error == null ? "Error de sintaxis" : res.error;
            if (rulesStatus != null) {
                rulesStatus.setText("Error en el archivo: " + lastRulesError + "\nUAPP mantiene las últimas reglas válidas.");
                rulesStatus.setTextColor(roleColor(ROLE_ERROR));
            }
        }
    }

    private void openRulesDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        rulesEditor = new EditText(this);
        rulesEditor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        rulesEditor.setTypeface(Typeface.MONOSPACE);
        rulesEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        rulesEditor.setTextColor(palette.onSurface);
        rulesEditor.setHintTextColor(palette.onSurfaceVariant);
        rulesEditor.setHorizontallyScrolling(true);
        rulesEditor.setGravity(Gravity.TOP | Gravity.START);
        rulesEditor.setText(lastRulesContent);
        rulesEditor.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(palette.surfaceContainerHigh);
        bg.setStroke(Math.max(1, dp(1)), ColorUtils.alpha(palette.outline, 0.35f));
        rulesEditor.setBackground(bg);
        ScrollView sv = new ScrollView(this);
        sv.addView(rulesEditor, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)));
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)));

        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("Reglas de interfaz (JSON o CSS)");
        b.setView(box);
        b.setPositiveButton("Guardar y aplicar", null);
        b.setNeutralButton("Ejemplo", null);
        b.setNegativeButton("Cancelar", null);
        final AlertDialog dialog = b.create();
        dialog.setOnShowListener(d -> {
            rulesDialogOpen = true;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String text = rulesEditor.getText().toString();
                RuleEngine.Result res = RuleEngine.parse(text);
                if (!res.ok()) {
                    Toast.makeText(this, "Error: " + res.error, Toast.LENGTH_LONG).show();
                    return;
                }
                lastRulesContent = text;
                String path = RulesStore.write(this, text);
                updateRulesStatus();
                scheduleNotify();
                Toast.makeText(this, "Reglas guardadas (" + res.count + " selectores) · " + path, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                rulesEditor.setText(RulesStore.SAMPLE_RULES);
                rulesEditor.setSelection(0);
            });
        });
        dialog.setOnDismissListener(d -> {
            rulesDialogOpen = false;
            rulesEditor = null;
        });
        dialog.show();
    }

    private static int navOrderIndex(String order) {
        if (order == null) return 0;
        switch (order) {
            case "settings,home,queue,search,volume": return 1;
            case "volume,settings,home,queue,search": return 2;
            case "settings,volume,search,queue,home": return 3;
            default: return 0;
        }
    }
}
