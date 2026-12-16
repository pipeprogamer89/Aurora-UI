package com.aurora.uapp;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight embedded-lyrics extractor. Supports FLAC/Ogg Vorbis comments (LYRICS,
 * UNSYNCEDLYRICS, SYNCEDLYRICS), ID3v2 (USLT, TXXX, COMM, SYLT), MP4/M4A (©lyr) and .lrc sidecars.
 * Runs on a background thread and never touches playback/audio logic.
 */
public final class LyricExtractor {
    private LyricExtractor() {}

    public static final class Result {
        public String raw;
        public String source;
        public String error;
        public boolean found() { return raw != null && !raw.trim().isEmpty(); }
    }

    private interface Source {
        int read(long offset, byte[] buf, int len);
        long length();
        void close();
    }

    private static final class FileSource implements Source {
        final RandomAccessFile raf;
        FileSource(File f) throws Exception { raf = new RandomAccessFile(f, "r"); }
        public int read(long offset, byte[] buf, int len) {
            try {
                if (offset < 0 || offset >= raf.length()) return -1;
                raf.seek(offset);
                int n = raf.read(buf, 0, (int) Math.min(len, raf.length() - offset));
                return n <= 0 ? -1 : n;
            } catch (Throwable t) { return -1; }
        }
        public long length() { try { return raf.length(); } catch (Throwable t) { return 0; } }
        public void close() { try { raf.close(); } catch (Throwable ignored) {} }
    }

    private static final class ChannelSource implements Source {
        final FileInputStream fis;
        final ParcelFileDescriptor pfd;
        final long len;
        ChannelSource(FileInputStream fis, ParcelFileDescriptor pfd) throws Exception {
            this.fis = fis;
            this.pfd = pfd;
            this.len = fis.getChannel().size();
        }
        public int read(long offset, byte[] buf, int len) {
            try {
                if (offset < 0 || offset >= this.len) return -1;
                fis.getChannel().position(offset);
                return fis.read(buf, 0, (int) Math.min(len, this.len - offset));
            } catch (Throwable t) { return -1; }
        }
        public long length() { return len; }
        public void close() {
            try { fis.close(); } catch (Throwable ignored) {}
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private static final class MemorySource implements Source {
        final byte[] data;
        MemorySource(byte[] d) { data = d; }
        public int read(long offset, byte[] buf, int len) {
            if (offset < 0 || offset >= data.length) return -1;
            int n = (int) Math.min(len, data.length - offset);
            System.arraycopy(data, (int) offset, buf, 0, n);
            return n;
        }
        public long length() { return data.length; }
        public void close() {}
    }

    public static Result extract(Context ctx, String fileRef, String fallbackRaw) {
        Result res = new Result();
        String extracted = null;
        String source = null;
        Source src = null;
        try {
            if (!isBlank(fileRef)) {
                src = openSource(ctx, fileRef);
                if (src != null) {
                    byte[] head = new byte[16];
                    int n = src.read(0, head, 16);
                    if (n >= 12 && head[0] == 'f' && head[1] == 'L' && head[2] == 'a' && head[3] == 'C') {
                        extracted = extractFlac(src);
                        if (!isBlank(extracted)) source = "FLAC/VorbisComment";
                    } else if (n >= 3 && head[0] == 'I' && head[1] == 'D' && head[2] == '3') {
                        extracted = extractId3v2(src);
                        if (!isBlank(extracted)) source = "ID3v2";
                    } else if (n >= 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S') {
                        extracted = extractOgg(src);
                        if (!isBlank(extracted)) source = "Ogg/VorbisComment";
                    } else if (n >= 12 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p') {
                        extracted = extractMp4(src);
                        if (!isBlank(extracted)) source = "MP4/©lyr";
                    }
                    if (isBlank(extracted)) {
                        // Try ID3 even without a leading ID3 marker (some MP3s are mislabelled).
                        extracted = extractId3v2(src);
                        if (!isBlank(extracted)) source = "ID3v2";
                    }
                }
            }
            if (isBlank(extracted)) {
                extracted = extractSidecar(fileRef);
                if (!isBlank(extracted)) source = "LRC sidecar";
            }
        } catch (Throwable t) {
            res.error = String.valueOf(t);
        } finally {
            if (src != null) src.close();
        }
        if (isBlank(extracted) && !isBlank(fallbackRaw)) {
            extracted = fallbackRaw;
            source = "UAPP metadata";
        }
        res.raw = extracted;
        res.source = source == null ? "none" : source;
        return res;
    }

    private static Source openSource(Context ctx, String ref) {
        try {
            if (ref.startsWith("content://") || ref.startsWith("file://")) {
                Uri uri = Uri.parse(ref);
                if ("file".equals(uri.getScheme())) {
                    String p = uri.getPath();
                    if (p != null) return openLocal(new File(p));
                }
                if (ctx != null) {
                    try {
                        ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(uri, "r");
                        if (pfd != null) {
                            FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
                            return new ChannelSource(fis, pfd);
                        }
                    } catch (Throwable ignored) {}
                    try {
                        InputStream in = ctx.getContentResolver().openInputStream(uri);
                        if (in != null) {
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            byte[] buf = new byte[16384];
                            int total = 0, n;
                            while (total < 2 * 1024 * 1024 && (n = in.read(buf)) > 0) {
                                bos.write(buf, 0, n);
                                total += n;
                            }
                            in.close();
                            return new MemorySource(bos.toByteArray());
                        }
                    } catch (Throwable ignored) {}
                }
                return null;
            }
            return openLocal(new File(ref));
        } catch (Throwable t) {
            return null;
        }
    }

    private static Source openLocal(File f) {
        try {
            if (f != null && f.exists() && f.isFile()) return new FileSource(f);
        } catch (Throwable ignored) {}
        return null;
    }

    private static String extractSidecar(String fileRef) {
        try {
            if (isBlank(fileRef) || fileRef.startsWith("content://") || fileRef.startsWith("file://")) return null;
            File f = new File(fileRef);
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            File dir = f.getParentFile();
            if (dir == null) return null;
            File[] candidates = {new File(dir, base + ".lrc"), new File(dir, name + ".lrc")};
            for (File c : candidates) {
                if (c.exists() && c.isFile() && c.length() > 0 && c.length() < 1024 * 1024) {
                    byte[] b = readAll(new FileInputStream(c), 1024 * 1024);
                    String s = new String(b, StandardCharsets.UTF_8);
                    if (!isBlank(s)) return s;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    // ---------------------------------------------------------------------------------------------
    // FLAC
    // ---------------------------------------------------------------------------------------------

    private static String extractFlac(Source src) {
        try {
            long pos = 4;
            for (int guard = 0; guard < 64; guard++) {
                byte[] h = new byte[4];
                if (src.read(pos, h, 4) < 4) break;
                boolean last = (h[0] & 0x80) != 0;
                int type = h[0] & 0x7f;
                int size = ((h[1] & 0xff) << 16) | ((h[2] & 0xff) << 8) | (h[3] & 0xff);
                int bodyPos = (int) pos + 4;
                if (type == 4 && size > 8 && size < 4 * 1024 * 1024) {
                    byte[] block = new byte[size];
                    if (src.read(bodyPos, block, size) == size) {
                        String v = parseVorbisComment(block, 0, size);
                        if (!isBlank(v)) return v;
                    }
                }
                pos = bodyPos + size;
                if (last) break;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    // ---------------------------------------------------------------------------------------------
    // Ogg Vorbis / Opus
    // ---------------------------------------------------------------------------------------------

    private static String extractOgg(Source src) {
        try {
            int cap = (int) Math.min(2 * 1024 * 1024, src.length());
            byte[] data = new byte[cap];
            int n = src.read(0, data, cap);
            if (n <= 0) return null;
            // Primary header packet markers.
            byte[] opus = "OpusTags".getBytes(StandardCharsets.US_ASCII);
            int idx = indexOf(data, n, opus, 0);
            if (idx >= 0) {
                String v = parseVorbisComment(data, idx + opus.length, n - idx - opus.length);
                if (!isBlank(v)) return v;
            }
            byte[] vorbis = new byte[]{0x03, 'v', 'o', 'r', 'b', 'i', 's'};
            idx = indexOf(data, n, vorbis, 0);
            if (idx >= 0) {
                String v = parseVorbisComment(data, idx + vorbis.length, n - idx - vorbis.length);
                if (!isBlank(v)) return v;
            }
            // Some Ogg pages split the header; scan for LYRICS= in the header area as last resort.
            String text = new String(data, 0, n, StandardCharsets.ISO_8859_1);
            String v = scanKeyValue(text, "LYRICS=");
            if (v == null) v = scanKeyValue(text, "UNSYNCEDLYRICS=");
            return v;
        } catch (Throwable ignored) {}
        return null;
    }

    private static String scanKeyValue(String text, String key) {
        int idx = text.toUpperCase(Locale.US).indexOf(key);
        if (idx < 0) return null;
        int start = idx + key.length();
        int end = text.length();
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\0' || c == '\u0004' || c == '\u0001' || c < 0x09) { end = i; break; }
        }
        if (end - start > 20 * 1024) end = start + 20 * 1024;
        String raw = text.substring(start, end);
        if (raw.contains("\u0000")) raw = raw.substring(0, raw.indexOf('\u0000'));
        return raw.trim();
    }

    // ---------------------------------------------------------------------------------------------
    // Vorbis comment (LE lengths)
    // ---------------------------------------------------------------------------------------------

    private static String parseVorbisComment(byte[] data, int offset, int limit) {
        try {
            int pos = offset;
            int vendorLen = le32(data, pos);
            if (vendorLen < 0 || vendorLen > limit) return null;
            pos += 4 + vendorLen;
            if (pos + 4 > data.length) return null;
            int count = le32(data, pos);
            pos += 4;
            if (count < 0 || count > 10000) return null;
            Map<String, String> found = new LinkedHashMap<>();
            for (int i = 0; i < count && pos + 4 <= data.length; i++) {
                int len = le32(data, pos);
                pos += 4;
                if (len < 0 || len > 1024 * 1024 || pos + len > data.length) break;
                String entry = new String(data, pos, len, StandardCharsets.UTF_8);
                pos += len;
                int eq = entry.indexOf('=');
                if (eq <= 0) continue;
                String key = entry.substring(0, eq).trim().toUpperCase(Locale.US);
                String val = entry.substring(eq + 1);
                if (key.equals("LYRICS") || key.equals("UNSYNCEDLYRICS") || key.equals("SYNCEDLYRICS")
                        || key.equals("LYRIC") || key.contains("LYRIC")) {
                    found.put(key, val);
                }
            }
            String best = pickBestLyrics(found);
            return best;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String pickBestLyrics(Map<String, String> map) {
        if (map.isEmpty()) return null;
        String[] priority = {"SYNCEDLYRICS", "LYRICS", "UNSYNCEDLYRICS", "LYRIC"};
        for (String k : priority) {
            String v = map.get(k);
            if (!isBlank(v)) return v;
        }
        String best = null;
        for (String v : map.values()) {
            if (isBlank(v)) continue;
            if (best == null || scoreLyrics(v) > scoreLyrics(best)) best = v;
        }
        return best;
    }

    private static int scoreLyrics(String v) {
        int score = v.length();
        if (v.contains("[") && v.contains(":")) score += 100000;
        if (v.contains("<") && v.contains(">")) score += 50000;
        return score;
    }

    private static int le32(byte[] d, int p) {
        if (p + 4 > d.length) return -1;
        return (d[p] & 0xff) | ((d[p + 1] & 0xff) << 8) | ((d[p + 2] & 0xff) << 16) | ((d[p + 3] & 0xff) << 24);
    }

    private static long be32(byte[] d, int p) {
        return ((long) (d[p] & 0xff) << 24) | ((long) (d[p + 1] & 0xff) << 16) | ((long) (d[p + 2] & 0xff) << 8) | (d[p + 3] & 0xff);
    }

    // ---------------------------------------------------------------------------------------------
    // ID3v2
    // ---------------------------------------------------------------------------------------------

    private static String extractId3v2(Source src) {
        try {
            byte[] header = new byte[10];
            if (src.read(0, header, 10) < 10) return null;
            if (!(header[0] == 'I' && header[1] == 'D' && header[2] == '3')) return null;
            int major = header[3] & 0xff;
            if (major < 2 || major > 4) return null;
            int flags = header[5] & 0xff;
            int tagSize = synchsafe(header, 6);
            if (tagSize <= 0) return null;
            if (tagSize > 6 * 1024 * 1024) tagSize = 6 * 1024 * 1024;
            byte[] tag = new byte[tagSize];
            int n = src.read(10, tag, tagSize);
            if (n <= 0) return null;
            // De-unsynchronise if the tag flag is present.
            if ((flags & 0x80) != 0) tag = deUnsync(tag, n);
            else if (n < tag.length) {
                byte[] copy = new byte[n];
                System.arraycopy(tag, 0, copy, 0, n);
                tag = copy;
            }
            int pos = 0;
            if ((flags & 0x40) != 0 && major >= 3) {
                if (tag.length >= 4) {
                    long ext = major == 4 ? synchsafe(tag, 0) : be32(tag, 0);
                    pos = major == 4 ? (int) ext : (int) ext + 4;
                    if (pos < 0 || pos >= tag.length) pos = 0;
                }
            }
            String uslt = null, sylt = null, txxx = null, comm = null;
            int headerSize = major == 2 ? 6 : 10;
            while (pos + headerSize <= tag.length) {
                if (tag[pos] == 0) break;
                String id;
                int size;
                int dataStart;
                if (major == 2) {
                    id = new String(tag, pos, 3, StandardCharsets.ISO_8859_1);
                    size = ((tag[pos + 3] & 0xff) << 16) | ((tag[pos + 4] & 0xff) << 8) | (tag[pos + 5] & 0xff);
                    dataStart = pos + 6;
                } else {
                    id = new String(tag, pos, 4, StandardCharsets.ISO_8859_1);
                    if (!validFrameId(id)) break;
                    size = major == 4 ? synchsafe(tag, pos + 4) : (int) be32(tag, pos + 4);
                    dataStart = pos + 10;
                }
                if (size <= 0 || dataStart + size > tag.length) {
                    if (size <= 0) { pos += headerSize; continue; }
                    size = tag.length - dataStart;
                }
                byte[] frame = new byte[size];
                System.arraycopy(tag, dataStart, frame, 0, size);
                switch (id) {
                    case "USLT": case "ULT": {
                        String s = parseUslt(frame);
                        if (!isBlank(s)) uslt = s;
                        break;
                    }
                    case "SYLT": case "SLT": {
                        String s = parseSylt(frame);
                        if (!isBlank(s)) sylt = s;
                        break;
                    }
                    case "TXXX": case "TXX": {
                        String[] kv = parseTxxx(frame);
                        if (kv != null) {
                            String desc = kv[0] == null ? "" : kv[0].toUpperCase(Locale.US);
                            String val = kv[1];
                            if (!isBlank(val) && (desc.contains("LYRIC") || desc.contains("UNSYNC") || desc.contains("SYNC")
                                    || (val.contains("[") && val.contains(":")))) {
                                if (txxx == null || scoreLyrics(val) > scoreLyrics(txxx)) txxx = val;
                            }
                        }
                        break;
                    }
                    case "COMM": {
                        String[] kv = parseComm(frame);
                        if (kv != null && kv[0] != null) {
                            String desc = kv[0].toUpperCase(Locale.US);
                            if (desc.contains("LYRIC")) {
                                if (!isBlank(kv[1])) comm = kv[1];
                            }
                        }
                        break;
                    }
                    default:
                        break;
                }
                pos = dataStart + size;
            }
            if (!isBlank(sylt)) return sylt;
            if (!isBlank(uslt)) return uslt;
            if (!isBlank(txxx)) return txxx;
            if (!isBlank(comm)) return comm;
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean validFrameId(String id) {
        if (id == null || id.length() != 4) return false;
        for (int i = 0; i < 4; i++) {
            char c = id.charAt(i);
            if (!((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9'))) return false;
        }
        return true;
    }

    private static int synchsafe(byte[] d, int p) {
        if (p + 4 > d.length) return 0;
        return ((d[p] & 0x7f) << 21) | ((d[p + 1] & 0x7f) << 14) | ((d[p + 2] & 0x7f) << 7) | (d[p + 3] & 0x7f);
    }

    private static byte[] deUnsync(byte[] data, int len) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(len);
        for (int i = 0; i < len; i++) {
            byte b = data[i];
            bos.write(b);
            if ((b & 0xff) == 0xff && i + 1 < len && data[i + 1] == 0) i++;
        }
        return bos.toByteArray();
    }

    private static String parseUslt(byte[] frame) {
        try {
            if (frame.length < 5) return null;
            int enc = frame[0] & 0xff;
            int pos = 4; // encoding + 3-byte language
            int descEnd = findTerminator(frame, pos, frame.length, enc);
            int textStart = descEnd + (enc == 1 || enc == 2 ? 2 : 1);
            if (textStart >= frame.length) return null;
            return decode(frame, textStart, frame.length - textStart, enc).trim();
        } catch (Throwable t) { return null; }
    }

    private static String[] parseTxxx(byte[] frame) {
        try {
            if (frame.length < 2) return null;
            int enc = frame[0] & 0xff;
            int pos = 1;
            int descEnd = findTerminator(frame, pos, frame.length, enc);
            String desc = decode(frame, pos, descEnd - pos, enc);
            int valStart = descEnd + (enc == 1 || enc == 2 ? 2 : 1);
            if (valStart >= frame.length) return new String[]{desc, ""};
            String val = decode(frame, valStart, frame.length - valStart, enc).trim();
            return new String[]{desc.trim(), val};
        } catch (Throwable t) { return null; }
    }

    private static String[] parseComm(byte[] frame) {
        try {
            if (frame.length < 5) return null;
            int enc = frame[0] & 0xff;
            int pos = 4;
            int descEnd = findTerminator(frame, pos, frame.length, enc);
            String desc = decode(frame, pos, descEnd - pos, enc);
            int valStart = descEnd + (enc == 1 || enc == 2 ? 2 : 1);
            if (valStart >= frame.length) return new String[]{desc, ""};
            String val = decode(frame, valStart, frame.length - valStart, enc).trim();
            return new String[]{desc.trim(), val};
        } catch (Throwable t) { return null; }
    }

    private static String parseSylt(byte[] frame) {
        try {
            if (frame.length < 7) return null;
            int enc = frame[0] & 0xff;
            int pos = 1;
            pos += 3; // language
            int timeFormat = frame[pos++] & 0xff;
            pos++; // content type
            int descEnd = findTerminator(frame, pos, frame.length, enc);
            int textStart = descEnd + (enc == 1 || enc == 2 ? 2 : 1);
            if (textStart >= frame.length) return null;
            StringBuilder out = new StringBuilder();
            int p = textStart;
            while (p < frame.length) {
                int end = findTerminator(frame, p, frame.length, enc);
                if (end <= p) break;
                String text = decode(frame, p, end - p, enc).trim();
                p = end + (enc == 1 || enc == 2 ? 2 : 1);
                if (p + 4 > frame.length) break;
                long t = be32(frame, p);
                p += 4;
                long ms = timeFormat == 2 ? t : (timeFormat == 1 ? t * 40L : t * 1000L);
                long mm = ms / 60000L, ss = (ms / 1000L) % 60L, cs = (ms % 1000L) / 10L;
                out.append(String.format(Locale.US, "[%02d:%02d.%02d]%s\n", mm, ss, cs, text));
            }
            return out.length() > 0 ? out.toString() : null;
        } catch (Throwable t) { return null; }
    }

    private static int findTerminator(byte[] d, int start, int limit, int enc) {
        if (enc == 1 || enc == 2) {
            for (int i = start; i + 1 < limit; i += 2) {
                if (d[i] == 0 && d[i + 1] == 0) return i;
            }
            return limit;
        }
        for (int i = start; i < limit; i++) {
            if (d[i] == 0) return i;
        }
        return limit;
    }

    private static String decode(byte[] d, int off, int len, int enc) {
        if (len <= 0) return "";
        try {
            if (enc == 0) {
                // Windows-1252-ish superset fallback to ISO-8859-1.
                return new String(d, off, len, StandardCharsets.ISO_8859_1);
            }
            if (enc == 1) {
                if (len >= 2 && (d[off] & 0xff) == 0xFF && (d[off + 1] & 0xff) == 0xFE) {
                    return new String(d, off + 2, len - 2, StandardCharsets.UTF_16LE);
                }
                if (len >= 2 && (d[off] & 0xff) == 0xFE && (d[off + 1] & 0xff) == 0xFF) {
                    return new String(d, off + 2, len - 2, StandardCharsets.UTF_16BE);
                }
                return new String(d, off, len, StandardCharsets.UTF_16LE);
            }
            if (enc == 2) return new String(d, off, len, StandardCharsets.UTF_16BE);
            return new String(d, off, len, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return new String(d, off, len, StandardCharsets.ISO_8859_1);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // MP4 / M4A
    // ---------------------------------------------------------------------------------------------

    private static String extractMp4(Source src) {
        try {
            String[] out = new String[1];
            walkAtoms(src, 0, src.length(), 0, out);
            return out[0];
        } catch (Throwable t) {
            return null;
        }
    }

    private static void walkAtoms(Source src, long start, long end, int depth, String[] out) {
        if (depth > 7 || out[0] != null || start < 0 || end <= start) return;
        long pos = start;
        byte[] h = new byte[16];
        int guard = 0;
        while (pos + 8 <= end && guard++ < 4096 && out[0] == null) {
            if (src.read(pos, h, 8) < 8) break;
            long size = be32(h, 0);
            String type = new String(h, 4, 4, StandardCharsets.ISO_8859_1);
            int headerLen = 8;
            if (size == 1) {
                if (src.read(pos + 8, h, 8) < 8) break;
                size = be32(h, 0) << 32 | be32(h, 4);
                headerLen = 16;
            } else if (size == 0) {
                size = end - pos;
            }
            if (size < headerLen || pos + size > end + 8) break;
            long bodyStart = pos + headerLen;
            long bodyEnd = Math.min(end, pos + size);
            if ("moov".equals(type) || "udta".equals(type) || "ilst".equals(type)) {
                walkAtoms(src, bodyStart, bodyEnd, depth + 1, out);
            } else if ("meta".equals(type)) {
                walkAtoms(src, bodyStart + 4, bodyEnd, depth + 1, out);
            } else if ("\u00A9lyr".equals(type) || "lyr ".equals(type)) {
                // children: data atom
                walkAtoms(src, bodyStart, bodyEnd, depth + 1, out);
            } else if ("data".equals(type) && depth > 0) {
                // If this data atom belongs to ©lyr we cannot know directly; only read reasonable text.
                long len = bodyEnd - bodyStart;
                if (len > 8 && len < 512 * 1024) {
                    byte[] d = new byte[(int) len];
                    if (src.read(bodyStart, d, (int) len) == len) {
                        String text = new String(d, 8, (int) len - 8, StandardCharsets.UTF_8).trim();
                        if (text.contains("[") && text.contains(":") || text.length() > 20) {
                            if (looksLikeLyrics(text)) out[0] = text;
                        }
                    }
                }
            }
            pos += size;
        }
    }

    private static boolean looksLikeLyrics(String s) {
        if (s == null) return false;
        if (s.contains("[") && s.contains(":")) return true;
        int letters = 0, spaces = 0;
        for (int i = 0; i < Math.min(s.length(), 400); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) letters++;
            if (Character.isWhitespace(c)) spaces++;
            if (c < 0x09 || (c > 0x0d && c < 0x20)) return false;
        }
        return letters > 12 && spaces >= 0;
    }

    // ---------------------------------------------------------------------------------------------
    // Utils
    // ---------------------------------------------------------------------------------------------

    private static int indexOf(byte[] data, int len, byte[] pat, int from) {
        outer:
        for (int i = Math.max(0, from); i <= len - pat.length; i++) {
            for (int j = 0; j < pat.length; j++) {
                if (data[i + j] != pat[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0, n;
        while (total < max && (n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
            total += n;
        }
        in.close();
        return bos.toByteArray();
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
