package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * {@code name}: 書体の名前。表示の名前は英語を先に選ぶ（Windows の英語 → 最初の Windows → Mac の英語 → Mac の Roman →
 * Unicode）。照合に使うファミリ名は、全ての言語の名前 1（ファミリ）と 16（組版上のファミリ）を集める。
 */
public final class NameTable {

    public static final int FAMILY = 1;
    public static final int SUBFAMILY = 2;
    public static final int TYPOGRAPHIC_FAMILY = 16;
    public static final int TYPOGRAPHIC_SUBFAMILY = 17;
    /** 名前の数の上限（壊れた表で回り続けない）。 */
    private static final int MAX_RECORDS = 4096;

    private final FontData name;

    public NameTable(FontData name) {
        this.name = name;
    }

    /** 表示に使う名前（{@code id} が無ければ {@code fallbackId}）。どちらも無ければ空文字列。 */
    public String preferred(int id, int fallbackId) {
        String s = preferred(id);
        return s.isEmpty() ? preferred(fallbackId) : s;
    }

    /** {@code id} の名前を 1 つ選ぶ。無ければ空文字列。 */
    public String preferred(int id) {
        if (name == null) return "";
        try {
            int count = Math.min(name.u16(2), MAX_RECORDS);
            int strings = name.u16(4);
            int win = -1, apple = -1, appleRoman = -1, appleEnglish = -1, unicode = -1;
            boolean winEnglish = false;
            for (int i = 0; i < count; i++) {
                int rec = 6 + i * 12;
                if (!name.inRange(rec, 12)) break;
                if (name.u16(rec + 6) != id || name.u16(rec + 8) == 0) continue;
                int pid = name.u16(rec), eid = name.u16(rec + 2), lang = name.u16(rec + 4);
                if (pid == 0) {
                    unicode = rec;
                } else if (pid == 1) {
                    apple = rec;
                    if (eid == 0) appleRoman = rec;
                    if (lang == 0) appleEnglish = rec;
                } else if (pid == 3 && (eid == 0 || eid == 1 || eid == 10)) {
                    if (win < 0 || (lang & 0x3FF) == 0x009) {
                        win = rec;
                        winEnglish = (lang & 0x3FF) == 0x009;
                    }
                }
            }
            int pick;
            if (win >= 0 && !(apple >= 0 && !winEnglish)) pick = win;
            else if (appleEnglish >= 0) pick = appleEnglish;
            else if (appleRoman >= 0) pick = appleRoman;
            else if (win >= 0) pick = win;
            else pick = unicode;
            if (pick < 0) return "";
            String s = decode(pick, strings);
            return s == null ? "" : s.trim();
        } catch (MalformedFontException e) {
            return "";
        }
    }

    /** 照合に使うファミリ名（小文字）。{@code first} を先頭に、名前 1 と 16 の全ての言語。 */
    public Set<String> familyNames(String first) {
        Set<String> out = new LinkedHashSet<>();
        if (first != null && !first.isBlank()) out.add(first.trim().toLowerCase(Locale.ROOT));
        if (name == null) return out;
        try {
            int count = Math.min(name.u16(2), MAX_RECORDS);
            int strings = name.u16(4);
            for (int i = 0; i < count; i++) {
                int rec = 6 + i * 12;
                if (!name.inRange(rec, 12)) break;
                int id = name.u16(rec + 6);
                if (id != FAMILY && id != TYPOGRAPHIC_FAMILY) continue;
                int pid = name.u16(rec), eid = name.u16(rec + 2);
                boolean utf16 = pid == 0 || (pid == 3 && (eid == 1 || eid == 10));
                boolean latin = pid == 1 && eid == 0;
                if (!utf16 && !latin) continue;
                String s = decode(rec, strings);
                if (s != null && !s.isBlank()) out.add(s.trim().toLowerCase(Locale.ROOT));
            }
        } catch (MalformedFontException e) {
            // 読めた分だけ使う
        }
        return out;
    }

    private String decode(int rec, int strings) {
        int pid = name.u16(rec);
        int len = name.u16(rec + 8);
        int off = strings + name.u16(rec + 10);
        if (!name.inRange(off, len)) return null;
        byte[] b = name.copy(off, len);
        return pid == 1 ? new String(b, StandardCharsets.ISO_8859_1) : new String(b, StandardCharsets.UTF_16BE);
    }
}
