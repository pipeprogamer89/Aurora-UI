# Aurora UI — Módulo LSPosed para USB Audio Player Pro

**Autor:** `pipecitooficial`

Módulo LSPosed/Vector enfocado **exclusivamente en la personalización visual** de **USB Audio Player Pro (UAPP)**: tema, colores, tipografía, geometría, navegación, efectos y letras sincronizadas.

> **Aviso importante**
> - **Debes comprar UAPP** (USB Audio Player Pro) y tenerlo instalado y con licencia.
> - **Requiere un teléfono con root** y **LSPosed** (o **Vector Framework**) activo.
> - El módulo **solo modifica la interfaz**. **No** toca el audio, DSP, EQ, bit-perfect, decodificación, rutas USB ni la lógica de reproducción.

---

## Capturas

| Reproductor | Biblioteca | Favoritos | Recientes |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/player.jpg" width="210"> | <img src="docs/screenshots/library-drawer.jpg" width="210"> | <img src="docs/screenshots/favourites.jpg" width="210"> | <img src="docs/screenshots/recent.jpg" width="210"> |

---

## Requisitos

- **UAPP comprado** e instalado (`com.extreamsd.usbaudioplayerpro`).
- **Root** en el dispositivo.
- **LSPosed** o **Vector Framework** (con soporte para `xposedsharedprefs`).
- Android 10 o superior (`minSdk 29`, `targetSdk 34`).
- Probado en LG V50 ThinQ, Android 15, Vector Framework 2.2 (LSPosed API 102), UAPP `7.1.2.9` (versionCode 7129).

---

## Funciones de personalización

### Tema y color
- **Material You** desde el fondo de pantalla y extracción de paleta de la carátula del álbum.
- Origen de color: automático, fondo, carátula o color propio.
- **Modo claro / oscuro** automático, claro u oscuro.
- Color individual por elemento: acento, textos, fondo, tarjetas, navegación, botones, letras y progreso.

### Vidrio y translucidez
- Estilos **Ninguno**, **Frosted glass**, **Liquid glass** y **Aero**, con intensidad ajustable.
- Desenfoque ambiental de la carátula de fondo.

### Geometría y navegación
- Radios independientes para tarjetas, carátula, botones, letras, mini reproductor y navegación.
- Forma de botones: círculo, redondeado o cuadrado.
- Barra de navegación **flotante, cápsula, clásica u oculta**, con altura, márgenes, opacidad, etiquetas, elementos visibles y orden configurables.

### Tipografía
- Fuentes incluidas: **Inter**, **Manrope**, **Outfit**, **Playfair Display**, **Space Grotesk**, **JetBrains Mono** y fuente del sistema.
- Escala de texto, peso base, tamaño de letras, interlineado y espaciado configurables.

### Letras sincronizadas
- Lectura de letras incrustadas en **FLAC/OGG/Opus** (Vorbis Comment), **MP3** (ID3v2), **M4A/MP4** y archivos **`.lrc`** locales.
- **Enhanced LRC** con tiempo por palabra y **LRC estándar** interpolado por sílabas/caracteres.
- Resaltado por palabra, modos **Palabra / Karaoke / Resplandor / Fundido / Ninguno** y soporte de letras sin sincronizar.

### Reglas editables en vivo
- Archivo JSON o CSS recargado en caliente sin reiniciar UAPP:
  `/sdcard/Android/data/com.extreamsd.usbaudioplayerpro/files/UAPP/aurora_rules.json`
- Copia de conveniencia: `/sdcard/Download/AuroraUI/rules.json`
- Editor integrado en **Ajustes → Archivo de reglas editable**.
- Si hay un error de sintaxis, se conservan las últimas reglas válidas.

### Movimiento y efectos
- Micro-interacciones, háptica opcional, escala al pulsar y duración de transición.
- Partículas flotantes con densidad y velocidad ajustables.

### Centro de control “Aurora UI”
- Interfaz Material You nativa con ajustes de apariencia, navegación, tipografía, letras, efectos y reglas.
- Restablecer ajustes y acceso rápido para abrir UAPP.

---

## Instalación

### Desde el APK publicado
1. Descarga `AuroraUI.apk` desde la sección **[Releases](https://github.com/pipeprogamer89/Aurora-UI/releases)**.
2. Instálalo en el teléfono.
3. Abre **LSPosed/Vector**, activa el módulo **Aurora UI** y selecciona como alcance **USB Audio Player Pro**.
4. Fuerza la detención de UAPP y vuelve a abrirla.
5. Abre la app **Aurora UI** para configurar la apariencia.

### Por ADB (con root)
```bash
adb install -r AuroraUI.apk
adb shell "su -c '/data/adb/lspd/cli modules enable com.aurora.uapp'"
adb shell "su -c '/data/adb/lspd/cli scope add com.aurora.uapp com.extreamsd.usbaudioplayerpro/0'"
adb shell "am force-stop com.extreamsd.usbaudioplayerpro"
```

---

## Compilación

Requisitos:
- JDK 21
- Android SDK con `build-tools 34.0.0` y plataforma `android-34`
- Variables opcionales: `ANDROID_SDK_ROOT` o `ANDROID_HOME` (por defecto `~/Proyectos/android-sdk`)

```bash
./build.sh
# Salida: dist/AuroraUI.apk
```

El script ejecuta `aapt2`, `javac`, D8 (R8 incluido en `tools/`), `zipalign` y `apksigner`. Si no existe `keystore.jks`, genera una clave local automáticamente.

---

## Estructura del proyecto

```
module/
  AndroidManifest.xml
  assets/                   Fuentes y entrada Xposed
  res/                      Recursos Android
  src/com/aurora/uapp/      Código fuente Java del módulo
build.sh                    Compilación y firma del APK
install.sh                  Instalación y activación por ADB
libs/xposed-api-82.jar      API de Xposed
tools/r8-9.6.3.jar          D8 para compilar el DEX
docs/screenshots/           Capturas de la interfaz
```

Componentes principales del código:

- `AuroraHook` — entrada Xposed; hooks únicamente de UI y observación de metadatos.
- `EngineManager` / `ThemeEngine` — aplicación de tema, geometría, navegación, efectos y reglas.
- `SettingsActivity` / `SettingsStore` / `SettingsProvider` — centro de control y persistencia.
- `RuleEngine` / `RulesStore` — parser JSON/CSS y archivo de reglas en vivo.
- `ThemePalette` / `PaletteExtractor` / `ColorUtils` — paleta Material You y extracción de color.
- `LyricExtractor` / `LrcParser` / `LyricsController` / `SyncedLyricsRenderer` — letras sincronizadas.
- `BackdropView` / `AuroraSeekBarDrawable` / `FontManager` — fondo, barra de progreso y fuentes.

---

## Alcance y limitaciones

- **Solo interfaz:** no se hookea ninguna clase de audio, DSP, decodificación, reproducción ni biblioteca nativa.
- Los ids de UAPP se resuelven por nombre; probado con UAPP `7.1.2.9`. Otras versiones con ids renombrados podrían requerir ajustes.
- Requiere un framework con soporte de `xposedsharedprefs` (probado con Vector 2.2 / API 102).
- Tras actualizar el módulo, reinicia UAPP una vez para cargar la nueva versión.
- Los menús contextuales `PopupWindow` de UAPP conservan su estilo nativo.

---

## Créditos

Desarrollado por **`pipecitooficial`**.
