package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * WOFF 1.0（zlib で表を縮めた sfnt）を sfnt のバイト列に戻す。WOFF2（Brotli と字形の変換）は {@link Woff2}。
 * 戻した大きさは {@link #MAX_SFNT_BYTES} までで、宣言と実際の長さが合わない表は壊れた書体として断る。
 */
public final class Woff {

    static final int WOFF = FontData.tag("wOFF");
    /** 戻した sfnt の上限。 */
    public static final int MAX_SFNT_BYTES = 64 << 20;

    private Woff() {}

    public static boolean isWoff(FontData data) {
        return data.length() >= 44 && data.tagAt(0) == WOFF;
    }

    /** WOFF・WOFF2 なら sfnt に戻した列、それ以外はそのまま。壊れていれば {@link MalformedFontException}。 */
    public static FontData toSfnt(FontData data) {
        if (isWoff(data)) return FontData.wrap(decode(data));
        if (Woff2.isWoff2(data)) return FontData.wrap(Woff2.decode(data));
        return data;
    }

    /** sfnt に戻す。壊れていれば {@link MalformedFontException}。 */
    public static byte[] decode(FontData data) {
        if (!isWoff(data)) throw new MalformedFontException("not WOFF");
        int flavor = data.tagAt(4);
        int numTables = data.u16(12);
        long total = data.s32(16) & 0xFFFFFFFFL;
        if (numTables == 0 || numTables > 512 || total > MAX_SFNT_BYTES || total < 12 + 16L * numTables) {
            throw new MalformedFontException("bad WOFF header");
        }
        byte[] out = new byte[(int) total];
        put32(out, 0, flavor);
        put16(out, 4, numTables);
        int entrySelector = 31 - Integer.numberOfLeadingZeros(numTables);
        int searchRange = (1 << entrySelector) * 16;
        put16(out, 6, searchRange);
        put16(out, 8, entrySelector);
        put16(out, 10, numTables * 16 - searchRange);
        int dataPos = 12 + 16 * numTables;
        Inflater inflater = new Inflater();
        try {
            for (int i = 0; i < numTables; i++) {
                int rec = 44 + i * 20;
                int tag = data.tagAt(rec);
                int offset = data.u32(rec + 4);
                int compLength = data.u32(rec + 8);
                int origLength = data.u32(rec + 12);
                int checksum = data.s32(rec + 16);
                if (compLength > origLength || dataPos + (long) origLength > total || !data.inRange(offset, compLength)) {
                    throw new MalformedFontException("bad WOFF table");
                }
                int dir = 12 + i * 16;
                put32(out, dir, tag);
                put32(out, dir + 4, checksum);
                put32(out, dir + 8, dataPos);
                put32(out, dir + 12, origLength);
                byte[] src = data.copy(offset, compLength);
                if (compLength == origLength) {
                    System.arraycopy(src, 0, out, dataPos, origLength);
                } else {
                    inflater.reset();
                    inflater.setInput(src);
                    int n = inflater.inflate(out, dataPos, origLength);
                    if (n != origLength || !inflater.finished()) throw new MalformedFontException("WOFF table length mismatch");
                }
                dataPos = (dataPos + origLength + 3) & ~3;
                if (dataPos > total) dataPos = (int) total;
            }
        } catch (DataFormatException e) {
            throw new MalformedFontException("bad zlib data in WOFF");
        } finally {
            inflater.end();
        }
        return out;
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
