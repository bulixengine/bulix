package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import java.util.Arrays;

/**
 * WOFF2（W3C WOFF2 §3〜§5）を sfnt のバイト列に戻す。表の目録（既知の表の番号・UIntBase128 の長さ・変換の版）を読み、表の塊を Brotli
 * （{@link BrotliDecoder}）で戻して、変換した {@code glyf}/{@code loca}/{@code hmtx} を {@link Woff2Glyf} で組み直す。表は札の順に並べ、
 * 4 バイトに揃えて書く。集合（{@code ttcf}）は持たない。戻した大きさは {@link Woff#MAX_SFNT_BYTES} まで。
 */
public final class Woff2 {

    static final int WOF2 = FontData.tag("wOF2");
    private static final int GLYF = FontData.tag("glyf"), LOCA = FontData.tag("loca"), HMTX = FontData.tag("hmtx"),
            HEAD = FontData.tag("head"), HHEA = FontData.tag("hhea"), MAXP = FontData.tag("maxp");
    /** 目録の既知の表（§4.2 の表。番号 63 は札が後に続く）。 */
    private static final String[] KNOWN = {"cmap", "head", "hhea", "hmtx", "maxp", "name", "OS/2", "post", "cvt ", "fpgm", "glyf", "loca",
            "prep", "CFF ", "VORG", "EBDT", "EBLC", "gasp", "hdmx", "kern", "LTSH", "PCLT", "VDMX", "vhea", "vmtx", "BASE", "GDEF", "GPOS",
            "GSUB", "EBSC", "JSTF", "MATH", "CBDT", "CBLC", "COLR", "CPAL", "SVG ", "sbix", "acnt", "avar", "bdat", "bloc", "bsln", "cvar",
            "fdsc", "feat", "fmtx", "fvar", "gvar", "hsty", "just", "lcar", "mort", "morx", "opbd", "prop", "trak", "Zapf", "Silf", "Glat",
            "Gloc", "Feat", "Sill"};

    private Woff2() {}

    public static boolean isWoff2(FontData data) {
        return data.length() >= 48 && data.tagAt(0) == WOF2;
    }

    /** 目録の 1 行。{@code offset} は戻した塊の中の位置。 */
    private record Entry(int tag, boolean transformed, int origLength, int length, int offset) {}

    /** sfnt に戻す。壊れていれば {@link MalformedFontException}。 */
    public static byte[] decode(FontData data) {
        if (!isWoff2(data)) throw new MalformedFontException("not WOFF2");
        int flavor = data.tagAt(4);
        if (flavor == FontData.tag("ttcf")) throw new MalformedFontException("WOFF2 collections are not supported");
        long declared = data.u32(8) & 0xFFFFFFFFL;
        int numTables = data.u16(12);
        long compressedSize = data.u32(20) & 0xFFFFFFFFL;
        if (declared != data.length() || numTables == 0 || data.u16(14) != 0) throw new MalformedFontException("bad WOFF2 header");
        int[] cursor = {48};
        Entry[] entries = new Entry[numTables];
        long total = 0;
        for (int i = 0; i < numTables; i++) {
            int flags = byteAt(data, cursor);
            int tag;
            if ((flags & 63) == 63) {
                if (!data.inRange(cursor[0], 4)) throw new MalformedFontException("bad WOFF2 directory");
                tag = data.tagAt(cursor[0]);
                cursor[0] += 4;
            } else {
                tag = FontData.tag(KNOWN[flags & 63]);
            }
            int version = flags >>> 6;
            long orig = base128(data, cursor);
            boolean transformed = tag == GLYF || tag == LOCA ? version == 0 : version != 0;
            if (tag != GLYF && tag != LOCA && version != 0 && !(tag == HMTX && version == 1)) {
                throw new MalformedFontException("bad WOFF2 transform");
            }
            if ((tag == GLYF || tag == LOCA) && version != 0 && version != 3) throw new MalformedFontException("bad WOFF2 transform");
            long length = transformed ? base128(data, cursor) : orig;
            if (tag == LOCA && transformed && length != 0) throw new MalformedFontException("bad WOFF2 loca");
            if (orig > Woff.MAX_SFNT_BYTES || length > Woff.MAX_SFNT_BYTES) throw new MalformedFontException("WOFF2 table too large");
            for (int k = 0; k < i; k++) if (entries[k].tag == tag) throw new MalformedFontException("duplicate WOFF2 table");
            entries[i] = new Entry(tag, transformed, (int) orig, (int) length, (int) total);
            total += length;
            if (total > Woff.MAX_SFNT_BYTES) throw new MalformedFontException("WOFF2 too large");
        }
        Entry glyf = find(entries, GLYF), loca = find(entries, LOCA);
        if ((glyf != null && loca != null && glyf.transformed != loca.transformed) || (glyf == null) != (loca == null)) {
            throw new MalformedFontException("bad WOFF2 glyf/loca");
        }
        int start = cursor[0];
        if (!data.inRange(start, (int) Math.min(compressedSize, Integer.MAX_VALUE)) || compressedSize > data.length()) {
            throw new MalformedFontException("bad WOFF2 compressed size");
        }
        byte[] packed = BrotliDecoder.decode(data.copy(start, (int) compressedSize), 0, (int) compressedSize, (int) total);

        Woff2Glyf.Result rebuilt = null;
        if (glyf != null && glyf.transformed) {
            rebuilt = Woff2Glyf.reconstruct(packed, glyf.offset, glyf.length, loca.origLength);
        }
        byte[][] tables = new byte[numTables][];
        for (int i = 0; i < numTables; i++) {
            Entry e = entries[i];
            if (rebuilt != null && e.tag == GLYF) tables[i] = rebuilt.glyf();
            else if (rebuilt != null && e.tag == LOCA) tables[i] = rebuilt.loca();
            else if (e.tag == HMTX && e.transformed) {
                Entry maxp = find(entries, MAXP), hhea = find(entries, HHEA);
                if (rebuilt == null || maxp == null || hhea == null || maxp.length < 6 || hhea.length < 36) {
                    throw new MalformedFontException("bad WOFF2 hmtx");
                }
                int numGlyphs = u16(packed, maxp.offset + 4), numHMetrics = u16(packed, hhea.offset + 34);
                tables[i] = Woff2Glyf.reconstructHmtx(packed, e.offset, e.length, numGlyphs, numHMetrics, rebuilt.xMins());
            } else {
                tables[i] = Arrays.copyOfRange(packed, e.offset, e.offset + e.length);
            }
            if (e.tag == HEAD) {
                if (tables[i].length < 54) throw new MalformedFontException("bad WOFF2 head");
                if (rebuilt != null) {
                    tables[i][50] = 0;
                    tables[i][51] = (byte) rebuilt.indexFormat();
                }
            }
        }
        return assemble(flavor, entries, tables);
    }

    private static Entry find(Entry[] entries, int tag) {
        for (Entry e : entries) if (e.tag == tag) return e;
        return null;
    }

    private static int byteAt(FontData data, int[] cursor) {
        if (!data.inRange(cursor[0], 1)) throw new MalformedFontException("bad WOFF2 directory");
        return data.u8(cursor[0]++);
    }

    /** UIntBase128（§4.1）。 */
    private static long base128(FontData data, int[] cursor) {
        long v = 0;
        for (int i = 0; i < 5; i++) {
            int b = byteAt(data, cursor);
            if (i == 0 && b == 0x80) throw new MalformedFontException("bad UIntBase128");
            if ((v & 0xFE000000L) != 0) throw new MalformedFontException("UIntBase128 overflow");
            v = (v << 7) | (b & 0x7F);
            if ((b & 0x80) == 0) return v;
        }
        throw new MalformedFontException("UIntBase128 too long");
    }

    private static int u16(byte[] b, int at) {
        return (b[at] & 0xFF) << 8 | (b[at + 1] & 0xFF);
    }

    /** 札の順に並べた目録と、4 バイトに揃えた表の sfnt。 */
    private static byte[] assemble(int flavor, Entry[] entries, byte[][] tables) {
        int n = entries.length;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Integer.compareUnsigned(entries[a].tag, entries[b].tag));
        long size = 12 + 16L * n;
        for (byte[] t : tables) size += (t.length + 3) & ~3;
        if (size > Woff.MAX_SFNT_BYTES) throw new MalformedFontException("WOFF2 too large");
        byte[] out = new byte[(int) size];
        put32(out, 0, flavor);
        put16(out, 4, n);
        int entrySelector = 31 - Integer.numberOfLeadingZeros(n);
        int searchRange = (1 << entrySelector) * 16;
        put16(out, 6, searchRange);
        put16(out, 8, entrySelector);
        put16(out, 10, n * 16 - searchRange);
        int at = 12 + 16 * n;
        for (int k = 0; k < n; k++) {
            int i = order[k];
            byte[] t = tables[i];
            int dir = 12 + 16 * k;
            put32(out, dir, entries[i].tag);
            put32(out, dir + 4, checksum(t));
            put32(out, dir + 8, at);
            put32(out, dir + 12, t.length);
            System.arraycopy(t, 0, out, at, t.length);
            at += (t.length + 3) & ~3;
        }
        return out;
    }

    private static int checksum(byte[] t) {
        int sum = 0;
        for (int i = 0; i < t.length; i += 4) {
            int v = 0;
            for (int k = 0; k < 4; k++) v = (v << 8) | (i + k < t.length ? t[i + k] & 0xFF : 0);
            sum += v;
        }
        return sum;
    }

    private static void put16(byte[] b, int at, int v) {
        b[at] = (byte) (v >>> 8);
        b[at + 1] = (byte) v;
    }

    private static void put32(byte[] b, int at, int v) {
        b[at] = (byte) (v >>> 24);
        b[at + 1] = (byte) (v >>> 16);
        b[at + 2] = (byte) (v >>> 8);
        b[at + 3] = (byte) v;
    }
}
