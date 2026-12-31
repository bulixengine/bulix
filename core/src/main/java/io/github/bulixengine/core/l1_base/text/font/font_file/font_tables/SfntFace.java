package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * sfnt（TrueType・OpenType）の 1 面の表の目録。TTC / OTC（{@code ttcf}）は面の番号で選ぶ。
 * 表は {@link FontData} の slice で返す（写さない）。表の目録の外を指す表は無いものとして扱う。
 */
public final class SfntFace {

    static final int TTCF = FontData.tag("ttcf");
    static final int OTTO = FontData.tag("OTTO");
    static final int TRUE = FontData.tag("true");
    static final int V1 = 0x00010000;
    /** 表の目録の表の数の上限（実在の書体は 50 前後）。 */
    private static final int MAX_TABLES = 512;
    /** TTC の面の数の上限。 */
    private static final int MAX_FACES = 4096;

    private final FontData data;
    private final int[] tags;
    private final int[] offsets;
    private final int[] lengths;

    private SfntFace(FontData data, int[] tags, int[] offsets, int[] lengths) {
        this.data = data;
        this.tags = tags;
        this.offsets = offsets;
        this.lengths = lengths;
    }

    /** 中の面の数。sfnt でも TTC でもなければ 0。 */
    public static int faceCount(FontData data) {
        if (data.length() < 12) return 0;
        int head = data.tagAt(0);
        if (head == TTCF) {
            int n = data.u32(8);
            if (n <= 0 || n > MAX_FACES || !data.inRange(12, n * 4)) return 0;
            return n;
        }
        return isSfntVersion(head) ? 1 : 0;
    }

    private static boolean isSfntVersion(int v) {
        return v == V1 || v == OTTO || v == TRUE;
    }

    /** {@code index} 番目の面を開く。sfnt でない・番号が範囲の外なら null。表の目録が壊れていれば {@link MalformedFontException}。 */
    public static SfntFace open(FontData data, int index) {
        int count = faceCount(data);
        if (index < 0 || index >= count) return null;
        int base = data.tagAt(0) == TTCF ? data.u32(12 + index * 4) : 0;
        if (!isSfntVersion(data.tagAt(base))) return null;
        int n = data.u16(base + 4);
        if (n > MAX_TABLES) throw new MalformedFontException("too many tables: " + n);
        int[] tags = new int[n], offsets = new int[n], lengths = new int[n];
        int kept = 0;
        for (int i = 0; i < n; i++) {
            int rec = base + 12 + i * 16;
            int tag = data.tagAt(rec);
            long off = data.s32(rec + 8) & 0xFFFFFFFFL;
            long len = data.s32(rec + 12) & 0xFFFFFFFFL;
            if (off + len > data.length()) continue; // 目録の外を指す表は無いもの
            tags[kept] = tag;
            offsets[kept] = (int) off;
            lengths[kept] = (int) len;
            kept++;
        }
        if (kept < n) {
            tags = java.util.Arrays.copyOf(tags, kept);
            offsets = java.util.Arrays.copyOf(offsets, kept);
            lengths = java.util.Arrays.copyOf(lengths, kept);
        }
        return new SfntFace(data, tags, offsets, lengths);
    }

    /** 表の中身。無ければ null。 */
    public FontData table(int tag) {
        for (int i = 0; i < tags.length; i++) {
            if (tags[i] == tag) return data.slice(offsets[i], lengths[i]);
        }
        return null;
    }

    public FontData table(String tag) {
        return table(FontData.tag(tag));
    }

    public boolean has(int tag) {
        for (int t : tags) if (t == tag) return true;
        return false;
    }

    public boolean has(String tag) {
        return has(FontData.tag(tag));
    }

    /** 表の札の一覧（目録の順）。 */
    public int[] tags() {
        return tags.clone();
    }
}
