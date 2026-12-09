package com.nishiyu.enderframelib.core.text.font;

import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import com.nishiyu.enderframelib.core.text.model.TextMemo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * システムのアウトライン書体（TrueType / OpenType）による {@link FontFace}。
 *
 * {@code font-family} の並びと代替書体から、字ごとに字形を持つ最初の書体を選ぶ（CSS Fonts 4 §5.4 の字単位の代替）。
 * 縦の寸法は並びの最初の書体（第 1 書体）から取る。送り幅はヒンティングの無い設計上の値で、
 * 部分文字列の幅の合計が全体の幅と一致する（折り返し位置が描画とずれない）。
 *
 * カーニングと合字は適用しない（Chrome は既定で適用するので、字の組み合わせによって幅がわずかに違う）。
 */
public final class OutlineFontFace implements FontFace {

    /** 字ごとに選んだ書体の面と、合成の要否。 */
    public record GlyphFace(LoadedFace face, boolean syntheticBold, boolean syntheticItalic) {}

    private final SystemFonts catalog;
    private final List<String> families;
    private final List<String> fallbacks;
    private final String key;
    private record ChainHit(int key, StyleChain chain) {}

    private volatile ChainHit lastChain;
    private final Map<Integer, StyleChain> chains = new ConcurrentHashMap<>();

    /**
     * @param families  {@code font-family} を展開した具体的な書体名（総称ファミリは展開済み）。並びの順に優先する
     * @param fallbacks 並びのどれにも字形が無いときに試す書体
     */
    public OutlineFontFace(SystemFonts catalog, List<String> families, List<String> fallbacks) {
        this.catalog = catalog;
        this.families = List.copyOf(families);
        this.fallbacks = List.copyOf(fallbacks);
        this.key = String.join(",", this.families);
    }

    /** 同じ並びの書体を見分けるための名前（描画側の字形の置き場の名前に使う）。 */
    public String key() {
        return key;
    }

    public List<String> families() {
        return families;
    }

    @Override
    public float advance(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0;
        StyleChain chain = chainFor(style);
        float em = 0;
        int count = 0;
        LoadedFace prevFace = null;
        int prevGlyph = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (isZeroWidth(cp)) continue;
            count++;
            LoadedFace face = chain.pick(cp).face();
            int glyph = face.glyphId(cp);
            // 詰めは同じ書体の字どうしだけ（代替書体との境目には掛からない）
            if (style.kerning() && face == prevFace) em += face.kerningEm(prevGlyph, glyph);
            em += face.advanceEm(cp);
            prevFace = face;
            prevGlyph = glyph;
        }
        float px = em * style.fontSizePx();
        if (style.letterSpacingPx() != 0) px += style.letterSpacingPx() * count;
        return px;
    }

    @Override
    public float[] usedFontExtents(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return null;
        StyleChain chain = chainFor(style);
        float up = Float.NaN, down = Float.NaN;
        LoadedFace last = chain.primary.face();
        float size = style.fontSizePx();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (isZeroWidth(cp)) continue;
            LoadedFace f = chain.pick(cp).face();
            if (f == last || f == chain.primary.face()) continue;
            last = f;
            float asc = f.ascent(size), desc = f.descent(size), gap = f.lineGap(size);
            float half = (float) Math.floor(gap / 2f);
            up = Float.isNaN(up) ? asc + half : Math.max(up, asc + half);
            down = Float.isNaN(down) ? desc + gap - half : Math.max(down, desc + gap - half);
        }
        return Float.isNaN(up) ? null : new float[]{up, down};
    }

    @Override
    public boolean primaryHasGlyph(int cp, FontStyle style) {
        return chainFor(style).primary.face().hasGlyph(cp);
    }

    /** 縦書きで正立させる字の縦の送り（px。字ごとの書体の {@code vmtx}、無ければ ascent + descent。M8-2）。 */
    @Override
    public float verticalAdvance(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0;
        StyleChain chain = chainFor(style);
        float em = 0;
        int count = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (isZeroWidth(cp)) continue;
            count++;
            em += chain.pick(cp).face().verticalAdvanceEm(cp);
        }
        return em * style.fontSizePx() + style.letterSpacingPx() * count;
    }

    /** 正立させた先頭の字の縦の原点（px。字の書体の {@code VORG}・{@code vmtx}。無ければ NaN。M8-2）。 */
    @Override
    public float verticalOrigin(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return Float.NaN;
        int cp = text.codePointAt(0);
        return chainFor(style).pick(cp).face().verticalOriginEm(cp) * style.fontSizePx();
    }

    /**
     * 字ごとの送り位置（px）。{@code out[i]} は i 番目の char の字の原点の x（代用対の後半は前半と同じ値）、
     * {@code out[text.length()]} は全体の幅。{@link #advance(String, FontStyle)} と同じ値になる
     * （描画とキャレットの位置が測定と一致する）。
     */
    public float[] positions(String text, FontStyle style) {
        // 同じ（文字列・スタイル）の送り位置は、この書体面では常に同じ（面は登録が変われば別のインスタンスになる）。
        // 描画は変わっていない文字も毎フレーム使うので覚える（計画書 §2.3 の L1。照会は確保しない）。返す配列は読むだけ
        float[] hit = positionMemo.get(text, style);
        if (hit != null) return hit;
        return positionMemo.put(text, style, computePositions(text, style));
    }

    /** 送り位置の記憶（2,048 組 × 2 = 4,096 欄。以前の上限 4,096 件と同じ）。 */
    private final TextMemo<FontStyle, float[]> positionMemo = new TextMemo<>(2048);

    private float[] computePositions(String text, FontStyle style) {
        float[] out = new float[text.length() + 1];
        StyleChain chain = chainFor(style);
        float size = style.fontSizePx();
        float x = 0;
        LoadedFace prevFace = null;
        int prevGlyph = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int n = Character.charCount(cp);
            if (isZeroWidth(cp)) {
                for (int k = 0; k < n; k++) out[i + k] = x;
                i += n;
                continue;
            }
            LoadedFace face = chain.pick(cp).face();
            int glyph = face.glyphId(cp);
            if (style.kerning() && face == prevFace) x += face.kerningEm(prevGlyph, glyph) * size;
            for (int k = 0; k < n; k++) out[i + k] = x;
            x += face.advanceEm(cp) * size + style.letterSpacingPx();
            prevFace = face;
            prevGlyph = glyph;
            i += n;
        }
        out[text.length()] = x;
        return out;
    }

    /**
     * {@code x}（文字列の左端からの px）に最も近い字の境目（char の位置、代用対の途中には置かない）。
     * {@code positions} は {@link #positions} の結果。
     */
    public static int nearestBoundary(String text, float[] positions, double x) {
        if (text == null || text.isEmpty() || x <= 0) return 0;
        int prev = 0;
        for (int i = 0; i < text.length(); ) {
            int next = text.offsetByCodePoints(i, 1);
            if (x < (positions[prev] + positions[next]) / 2.0) return prev;
            prev = next;
            i = next;
        }
        return text.length();
    }

    /** 先頭から {@code maxWidth} に収まる最長の部分（char 数）。詰めを含めて測る。 */
    @Override
    public int fitChars(String text, FontStyle style, float maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) return 0;
        float[] pos = positions(text, style);
        int fit = 0;
        for (int i = 0; i < text.length(); ) {
            int next = text.offsetByCodePoints(i, 1);
            float end = next < text.length() ? pos[next] : pos[text.length()];
            if (end > maxWidth) return fit;
            fit = next;
            i = next;
        }
        return text.length();
    }

    /** 1 字を描く書体。どの書体にも字形が無ければ第 1 書体（.notdef を描く）。 */
    public GlyphFace glyphFace(int codePoint, FontStyle style) {
        return chainFor(style).pick(codePoint);
    }

    @Override
    public float ascent(FontStyle style) {
        return chainFor(style).primary.face().ascent(style.fontSizePx());
    }

    @Override
    public float descent(FontStyle style) {
        return chainFor(style).primary.face().descent(style.fontSizePx());
    }

    @Override
    public float lineGap(FontStyle style) {
        return chainFor(style).primary.face().lineGap(style.fontSizePx());
    }

    @Override
    public float xHeight(FontStyle style) {
        return chainFor(style).primary.face().xHeight(style.fontSizePx());
    }

    /** 第 1 書体の面（測定・描画のテストで、どの書体が選ばれたかを確かめるため）。 */
    public LoadedFace primaryFace(FontStyle style) {
        return chainFor(style).primary.face();
    }

    private StyleChain chainFor(FontStyle style) {
        int weight = style.weight();
        float stretch = style.stretch();
        // 幅は width-class（1〜9）に丸めて鍵へ（照合が見る粒度と同じ）
        int styleKey = (SystemFonts.widthClassOf(stretch) << 12 | weight) << 1 | (style.italic() ? 1 : 0);
        ChainHit hit = lastChain; // 直前と同じ書体なら、Map を引かない（Integer のボクシングも避ける）
        if (hit != null && hit.key == styleKey) return hit.chain;
        StyleChain chain = chains.get(styleKey);
        if (chain == null) {
            chain = chains.computeIfAbsent(styleKey, k -> buildChain(weight, style.italic(), stretch));
        }
        lastChain = new ChainHit(styleKey, chain);
        return chain;
    }

    private StyleChain buildChain(int weight, boolean italic, float stretch) {
        List<GlyphFace> faces = new ArrayList<>();
        List<UnicodeRange> ranges = new ArrayList<>();
        Set<SystemFonts.Face> seen = new LinkedHashSet<>();
        Set<String> tried = new LinkedHashSet<>();
        for (List<String> list : List.of(families, fallbacks)) {
            for (String family : list) {
                if (!tried.add(family.toLowerCase(java.util.Locale.ROOT))) continue;
                List<SystemFonts.Face> members = catalog.family(family);
                SystemFonts.Match m = SystemFonts.match(members, weight, italic, stretch);
                if (m == null) continue;
                // @font-face の面は、記述子が同じで unicode-range だけが違う面を後の規則から順に試す（CSS Fonts 4 §4.5）
                List<SystemFonts.Face> group = WebFonts.has(family) ? SystemFonts.siblings(members, m.face()) : List.of(m.face());
                for (SystemFonts.Face f : group) {
                    if (!seen.add(f)) continue;
                    LoadedFace loaded = LoadedFace.open(f);
                    if (loaded == null) continue;
                    faces.add(new GlyphFace(loaded, m.syntheticBold(), m.syntheticItalic()));
                    ranges.add(f.unicodeRange());
                }
            }
        }
        if (faces.isEmpty()) throw new IllegalStateException("No usable font for " + families);
        return new StyleChain(faces, ranges);
    }

    /** ある太さ・斜体・幅での、字ごとの書体の選び方。 */
    private static final class StyleChain {
        final GlyphFace[] faces;
        /** 面ごとの {@code unicode-range}（無ければ null）。 */
        final UnicodeRange[] ranges;
        /** 最初に使える書体（CSS Fonts 4 §5.2: 並びの中で U+0020 を範囲から外さない最初の面。縦の寸法・ex を取る）。 */
        final GlyphFace primary;
        /** 字ごとに選んだ書体の番号 + 1（0 は未確認）。BMP は 256 字ずつのページ。 */
        final byte[][] choicePages = new byte[256][];
        final Map<Integer, Integer> choiceOther = new ConcurrentHashMap<>();

        StyleChain(List<GlyphFace> faces, List<UnicodeRange> ranges) {
            this.faces = faces.toArray(GlyphFace[]::new);
            this.ranges = ranges.toArray(UnicodeRange[]::new);
            int first = 0;
            while (first < this.ranges.length && this.ranges[first] != null && !this.ranges[first].contains(' ')) first++;
            this.primary = this.faces[first < this.faces.length ? first : 0];
        }

        float advanceEm(int cp) {
            if (isZeroWidth(cp)) return 0;
            GlyphFace f = pick(cp);
            return f.face().advanceEm(cp);
        }

        GlyphFace pick(int cp) {
            if (cp < 0x10000) {
                byte[] page = choicePages[cp >>> 8];
                if (page == null) {
                    page = new byte[256];
                    choicePages[cp >>> 8] = page;
                }
                int c = page[cp & 0xFF] & 0xFF;
                if (c == 0) {
                    c = Math.min(255, choose(cp) + 1);
                    page[cp & 0xFF] = (byte) c;
                }
                return faces[c - 1];
            }
            return faces[choiceOther.computeIfAbsent(cp, this::choose)];
        }

        private int choose(int cp) {
            for (int i = 0; i < faces.length && i < 254; i++) {
                if ((ranges[i] == null || ranges[i].contains(cp)) && faces[i].face().hasGlyph(cp)) return i;
            }
            // どの面にも無い字は、範囲に入る最初の面の .notdef（範囲の外の面では描かない）
            for (int i = 0; i < faces.length && i < 254; i++) if (ranges[i] == null || ranges[i].contains(cp)) return i;
            return 0;
        }
    }

    /** 送り幅を持たない文字（制御文字・ゼロ幅の書式文字）。Chrome も幅 0 で扱う。 */
    public static boolean isZeroWidth(int cp) {
        return com.nishiyu.enderframelib.core.text.model.ZeroWidth.is(cp);
    }
}
