package io.github.bulixengine.core.l1_base.text.text_types;


import java.util.Arrays;

/**
 * ビットマップフォント用の {@link FontFace} の骨組み。
 */
public abstract class BitmapFontFace implements FontFace {

    /** 1em に相当する素のサイズ（px）。 */
    public static final float DEFAULT_UNITS_PER_EM = 9.0f;
    /** 素のサイズでのベースライン上の高さ（px）。 */
    public static final float DEFAULT_ASCENT = 7.0f;
    /** 素のサイズでのベースライン下の高さ（px）。 */
    public static final float DEFAULT_DESCENT = 2.0f;
    /** 行間（em 比）。 */
    public static final float DEFAULT_LINE_GAP_RATIO = 0.15f;

    private static final int ADVANCE_MAX_CACHE_LEN = 512;

    private final float unitsPerEm;
    private final float naturalAscent;
    private final float naturalDescent;
    private final float lineGapRatio;
    private final float[] asciiCharCache;
    /** 語・文字列の素の送り幅の記憶（計画書 §2.3 の L1。4,096 組 × 2 = 8,192 欄。書体の実例が 1 つ持ち、スレッドで共有する）。 */
    private final TextMemo<Boolean, Float> advanceMemo = new TextMemo<>(4096);

    protected BitmapFontFace() {
        this(DEFAULT_UNITS_PER_EM, DEFAULT_ASCENT, DEFAULT_DESCENT, DEFAULT_LINE_GAP_RATIO);
    }

    protected BitmapFontFace(float unitsPerEm, float naturalAscent, float naturalDescent, float lineGapRatio) {
        this.unitsPerEm = unitsPerEm;
        this.naturalAscent = naturalAscent;
        this.naturalDescent = naturalDescent;
        this.lineGapRatio = lineGapRatio;
        float[] ascii = new float[256];
        Arrays.fill(ascii, Float.NaN);
        this.asciiCharCache = ascii;
    }

    /**
     * 素のサイズでの送り幅。太字の表現方法は実装の内側に閉じる。
     */
    protected abstract float naturalAdvance(String text, boolean bold);

    /** {@code font-size} に対応する素のサイズからの倍率。描画側も同じ値を使う。 */
    public float scaleFor(FontStyle style) {
        return style.fontSizePx() / unitsPerEm;
    }

    /** ASCII の 1 字の素の送り幅（字ごとの表。初めての字だけ文字列を作って測る）。 */
    private float asciiNatural(char c, boolean bold) {
        float[] ascii = asciiCharCache;
        int slot = bold ? (128 + c) : c;
        float cached = ascii[slot];
        if (!Float.isNaN(cached)) return cached;
        float w = naturalAdvance(String.valueOf(c), bold);
        ascii[slot] = w;
        return w;
    }

    /** {@code naturalAdvance(text, bold)} の語・文字列単位キャッシュ。 */
    public final float cachedNaturalAdvance(String text, boolean bold) {
        if (text == null || text.isEmpty()) return 0;
        int len = text.length();
        if (len == 1 && text.charAt(0) < 128) return asciiNatural(text.charAt(0), bold);
        if (len > ADVANCE_MAX_CACHE_LEN) {
            return naturalAdvance(text, bold);
        }
        Boolean b = bold; // Boolean.valueOf の共有の実例（確保しない）
        Float hit = advanceMemo.get(text, b);
        if (hit != null) return hit;
        float w = naturalAdvance(text, bold);
        advanceMemo.put(text, b, w);
        return w;
    }

    @Override
    public float advance(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0;
        // 双方向の書式文字は描かず幅も持たない（BX-308。OutlineFontFace と同じ）
        if (BidiFormat.has(text)) {
            text = BidiFormat.strip(text);
            if (text.isEmpty()) return 0;
        }
        float advance = cachedNaturalAdvance(text, style.bold()) * scaleFor(style);
        if (style.letterSpacingPx() != 0) advance += style.letterSpacingPx() * glyphCount(text);
        return advance;
    }

    /**
     * {@code text} の {@code [start, end)} の送り幅（BX-336）。覚えた語の幅と ASCII の 1 字は部分文字列を作らずに引き、外れたときと
     * 珍しい形（双方向の書式文字を含む・長い）だけ文字列を作る。値は {@link #advance(String, FontStyle)} と同じ。
     */
    @Override
    public float advance(String text, int start, int end, FontStyle style) {
        if (text == null || end <= start) return 0;
        int len = end - start;
        boolean bold = style.bold();
        float natural;
        if (len == 1 && text.charAt(start) < 128) {
            natural = asciiNatural(text.charAt(start), bold);
        } else if (len == text.length() || len > ADVANCE_MAX_CACHE_LEN || hasBidiFormat(text, start, end)) {
            return advance(len == text.length() ? text : text.substring(start, end), style); // 全体・長い・双方向の書式文字は文字列で
        } else if (advanceMemo.get(text, start, end, Boolean.valueOf(bold)) instanceof Float hit) {
            natural = hit;
        } else {
            String sub = text.substring(start, end);
            natural = naturalAdvance(sub, bold);
            advanceMemo.put(sub, bold, natural);
        }
        float advance = natural * scaleFor(style);
        if (style.letterSpacingPx() != 0) advance += style.letterSpacingPx() * text.codePointCount(start, end);
        return advance;
    }

    private static boolean hasBidiFormat(String text, int start, int end) {
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c >= 0x061C && BidiFormat.is(c)) return true;
        }
        return false;
    }

    @Override
    public float ascent(FontStyle style) {
        return io.github.bulixengine.core.l1_base.primitives.LayoutUnit.snap(naturalAscent * scaleFor(style));
    }

    @Override
    public float descent(FontStyle style) {
        return io.github.bulixengine.core.l1_base.primitives.LayoutUnit.snap(naturalDescent * scaleFor(style));
    }

    @Override
    public float lineGap(FontStyle style) {
        return lineGapRatio * style.fontSizePx();
    }
}
