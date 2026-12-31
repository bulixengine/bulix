package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l1_base.text.text_types.TextMemo;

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
 * 書体が GSUB・GPOS を持てば {@link OtShaper} で成形し（合字・文脈の置き換え・詰め・マーク。BX-308 ③）、測る・字の位置・描くが同じ
 * {@link ShapedText} を読む。持たなければ字ごとの送り幅と詰めで測る。
 */
public final class OutlineFontFace implements FontFace {

    /** 字ごとに選んだ書体の面と、合成の要否。 */
    public record GlyphFace(LoadedFace face, boolean syntheticBold, boolean syntheticItalic) {}

    private final SystemFonts catalog;
    private final List<String> families;
    private final List<String> fallbacks;
    private final String otLanguage;
    private final String key;
    private record ChainHit(int key, StyleChain chain) {}

    private volatile ChainHit lastChain;
    private final Map<Integer, StyleChain> chains = new ConcurrentHashMap<>();

    /**
     * @param families  {@code font-family} を展開した具体的な書体名（総称ファミリは展開済み）。並びの順に優先する
     * @param fallbacks 並びのどれにも字形が無いときに試す書体
     */
    public OutlineFontFace(SystemFonts catalog, List<String> families, List<String> fallbacks) {
        this(catalog, families, fallbacks, catalog.otLanguage());
    }

    /**
     * @param otLanguage 成形の既定の OpenType 言語の札（4 字。{@link io.github.bulixengine.core.l1_base.text.text_types.FontFeatures#languageTagOf}。無ければ null）
     */
    public OutlineFontFace(SystemFonts catalog, List<String> families, List<String> fallbacks, String otLanguage) {
        this.catalog = catalog;
        this.families = List.copyOf(families);
        this.fallbacks = List.copyOf(fallbacks);
        this.otLanguage = otLanguage;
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
        return advanceOf(measured(text, style));
    }

    /** {@code text} の {@code [start, end)} の送り幅。覚えた値は部分文字列を作らずに引き、外れたときだけ文字列を作る（BX-336）。 */
    @Override
    public float advance(String text, int start, int end, FontStyle style) {
        if (text == null || end <= start) return 0;
        Object hit = positionMemo.get(text, start, end, style);
        if (hit == null) {
            String sub = start == 0 && end == text.length() ? text : text.substring(start, end);
            hit = positionMemo.put(sub, style, shape(sub, style));
        }
        return advanceOf(hit);
    }

    private static float advanceOf(Object measured) {
        return measured instanceof ShapedText s ? s.advance() : ((Plain) measured).advance;
    }

    /** 覚えた測定（成形した並び {@link ShapedText} か成形しない並び {@link Plain}）。無ければ測って覚える。 */
    private Object measured(String text, FontStyle style) {
        Object hit = positionMemo.get(text, style);
        return hit != null ? hit : positionMemo.put(text, style, shape(text, style));
    }

    /** 成形しない並びの送り幅（字ごとの送り幅と、同じ書体の字どうしの詰め）。 */
    private float plainAdvance(String text, FontStyle style) {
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

    /** 縦書きで正立させる字の縦の送り（px。字ごとの書体の {@code vmtx}、無ければ ascent + descent。BX-307）。 */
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

    /** 正立させた先頭の字の縦の原点（px。字の書体の {@code VORG}・{@code vmtx}。無ければ字の箱を送りの中央に寄せる。BX-307・BX-330 ⑤）。 */
    @Override
    public float verticalOrigin(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return 0f;
        int cp = text.codePointAt(0);
        float em = chainFor(style).pick(cp).face().verticalOriginEm(cp);
        return Float.isNaN(em) ? centeredVerticalOrigin(text, style) : em * style.fontSizePx();
    }

    /**
     * 字ごとの送り位置（px）。{@code out[i]} は i 番目の char の字の原点の x（代用対の後半は前半と同じ値）、
     * {@code out[text.length()]} は全体の幅。{@link #advance(String, FontStyle)} と同じ値になる
     * （描画とキャレットの位置が測定と一致する）。
     */
    public float[] positions(String text, FontStyle style) {
        // 同じ（文字列・スタイル）の送り位置は、この書体面では常に同じ（面は登録が変われば別のインスタンスになる）。
        // 描画は変わっていない文字も毎フレーム使うので覚える（計画書 §2.3 の L1。照会は確保しない）。返す配列は読むだけ
        Object hit = measured(text, style);
        if (hit instanceof ShapedText s) return s.charPositions(text);
        Plain p = (Plain) hit;
        if (p.positions != null) return p.positions;
        // 成形しない並び: 送り位置を足した値で置き換える（幅は同じ値のまま。欄は全て final の不変の値）
        return ((Plain) positionMemo.put(text, style, new Plain(p.advance, computePositions(text, style)))).positions;
    }

    /**
     * 送り位置と成形の記憶（2,048 組 × 2 = 4,096 欄。以前の上限 4,096 件と同じ）。値は成形した並び（{@link ShapedText}）か成形しない
     * 並び（{@link Plain}。送り幅と、描く側が求めたときは送り位置）。
     */
    private final TextMemo<FontStyle, Object> positionMemo = new TextMemo<>(2048);

    /**
     * 成形しない並びの測定（BX-336）: 字ごとの経路の送り幅（{@link #plainAdvance}。以前は覚えず、測るたびに字ごとに書体を選び直していた）と、
     * 描く側が求めたときの字ごとの送り位置（{@link #computePositions}。無ければ null）。不変。
     */
    private static final class Plain {
        final float advance;
        final float[] positions;

        Plain(float advance, float[] positions) {
            this.advance = advance;
            this.positions = positions;
        }
    }

    /** 成形しない並びの字ごとの送り位置（字ごとの送り幅と詰め）。 */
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
     * 成形した並び（BX-308 ③）。並びの書体のどれも掛ける GSUB・GPOS の lookup を持たなければ null（字ごとの送り幅で測り、字の番号は cmap）。
     * 返す値は読むだけ。
     */
    public ShapedText shaped(String text, FontStyle style) {
        if (text == null || text.isEmpty()) return null;
        return measured(text, style) instanceof ShapedText s ? s : null;
    }

    /**
     * 書体の切り替わりで並びを分け、それぞれを成形して（lookup が無い区間は cmap と字ごとの送り幅で）つなぐ。どの区間も成形が字ごとの
     * 経路と同じなら成形しない並び（{@link Plain}）。
     */
    private Object shape(String text, FontStyle style) {
        StyleChain chain = chainFor(style);
        float size = style.fontSizePx(), spacing = style.letterSpacingPx();
        int n = text.length();
        // 言語の札: font-language-override が無ければ要素の言語（無ければ言語環境の言語。BX-361H）
        String features = style.features();
        String lang = this.otLanguage;
        if (lang != null && (features == null || !features.contains(io.github.bulixengine.core.l1_base.text.text_types.FontFeatures.LANGUAGE + "="))) {
            String item = io.github.bulixengine.core.l1_base.text.text_types.FontFeatures.LANGUAGE + "=" + lang;
            features = features == null ? item : features + "," + item;
        }
        List<OtShaper.Shaped> parts = new ArrayList<>(2);
        List<GlyphFace> partFaces = new ArrayList<>(2);
        List<int[]> partRanges = new ArrayList<>(2);
        boolean any = false;
        for (int start = 0; start < n; ) {
            GlyphFace gf = null;
            int end = start;
            while (end < n) {
                int cp = text.codePointAt(end);
                if (!isZeroWidth(cp)) {
                    GlyphFace f = chain.pick(cp);
                    if (gf == null) gf = f;
                    else if (!gf.equals(f)) break;
                }
                end += Character.charCount(cp);
            }
            if (gf == null) gf = chain.primary;
            OtShaper.Shaped sh = OtShaper.shape(gf.face(), text, start, end, size, features, style.kerning(), spacing != 0, false);
            if (sh != null && !sameAsCmap(gf.face(), text, start, end, sh, size, style.kerning())) any = true;
            parts.add(sh); // null は成形しない区間（字ごとの並びは成形した区間があるときだけ作る）
            partFaces.add(gf);
            partRanges.add(new int[]{start, end});
            start = end;
        }
        if (!any) return new Plain(plainAdvance(text, style), null);
        int total = 0;
        for (int p = 0; p < parts.size(); p++) {
            if (parts.get(p) == null) {
                int[] r = partRanges.get(p);
                parts.set(p, unshaped(partFaces.get(p).face(), text, r[0], r[1], size, style.kerning()));
            }
            total += parts.get(p).length();
        }
        GlyphFace[] faces = new GlyphFace[total];
        int[] glyphs = new int[total], clusters = new int[total];
        float[] x = new float[total], dx = new float[total], dy = new float[total];
        boolean[] hidden = new boolean[total];
        float pen = 0;
        int k = 0;
        for (int p = 0; p < parts.size(); p++) {
            OtShaper.Shaped sh = parts.get(p);
            GlyphFace gf = partFaces.get(p);
            for (int i = 0; i < sh.length(); i++, k++) {
                int g = sh.glyphs()[i], c = sh.clusters()[i];
                int cp = text.codePointAt(c);
                boolean unchanged = g == gf.face().glyphId(cp);
                boolean zero = unchanged && isZeroWidth(cp);
                if (!zero) pen += sh.kerns()[i];
                faces[k] = gf;
                glyphs[k] = g;
                clusters[k] = c;
                x[k] = pen;
                if (sh.dx() != null) {
                    dx[k] = sh.dx()[i];
                    dy[k] = sh.dy()[i];
                }
                hidden[k] = zero || (unchanged && (cp <= 0x20 || cp == 0xA0 || Character.isWhitespace(cp)));
                if (!zero) pen += sh.advances()[i] + spacing;
            }
        }
        return new ShapedText(faces, glyphs, clusters, x, dx, dy, hidden, pen);
    }

    /**
     * 成形が字ごとの経路と同じ結果か（字形が cmap のまま・増減なし・マークのずれなし・送り幅と詰めが同じ）。同じなら成形した並びを持たず
     * （{@link Plain}）、測る・描くは字ごとの経路のまま（記憶の量と確保を増やさない）。
     */
    public static boolean sameAsCmap(LoadedFace face, String text, int start, int end, OtShaper.Shaped sh, float size, boolean kerning) {
        int k = 0, prevGlyph = -1;
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            int at = i;
            i += Character.charCount(cp);
            boolean zero = isZeroWidth(cp);
            if (zero && cp != 0x200C && cp != 0x200D) continue; // 成形は字形を置かない
            if (k >= sh.length() || sh.clusters()[k] != at) return false;
            int g = face.glyphId(cp);
            if (sh.glyphs()[k] != g || (sh.dx() != null && (sh.dx()[k] != 0f || sh.dy()[k] != 0f))) return false;
            if (!zero) {
                if (sh.advances()[k] != face.advanceEm(cp) * size) return false;
                float kern = kerning && prevGlyph >= 0 ? face.kerningEm(prevGlyph, g) * size : 0f;
                if (sh.kerns()[k] != kern) return false;
                prevGlyph = g;
            }
            k++;
        }
        return k == sh.length();
    }

    /** lookup の無い区間: cmap の字形と字ごとの送り幅・詰め（成形しない並びと同じ値）。 */
    private static OtShaper.Shaped unshaped(LoadedFace face, String text, int start, int end, float size, boolean kerning) {
        int cap = end - start;
        int[] g = new int[cap], c = new int[cap];
        float[] adv = new float[cap], kern = new float[cap];
        int m = 0, prev = -1;
        for (int i = start; i < end; ) {
            int cp = text.codePointAt(i);
            g[m] = face.glyphId(cp);
            c[m] = i;
            adv[m] = isZeroWidth(cp) ? 0 : face.advanceEm(cp) * size;
            if (!isZeroWidth(cp)) {
                if (kerning && prev >= 0) kern[m] = face.kerningEm(g[prev], g[m]) * size; // 幅 0 の字をまたいで詰める
                prev = m;
            }
            m++;
            i += Character.charCount(cp);
        }
        return new OtShaper.Shaped(java.util.Arrays.copyOf(g, m), java.util.Arrays.copyOf(c, m), java.util.Arrays.copyOf(adv, m),
                java.util.Arrays.copyOf(kern, m), null, null, m);
    }

    /**
     * {@code x}（文字列の左端からの px）に最も近い字の境目（char の位置、代用対の途中には置かない。字のちょうど真ん中は左の境目。Chrome と同じ）。
     * {@code positions} は {@link #positions} の結果。
     */
    public static int nearestBoundary(String text, float[] positions, double x) {
        if (text == null || text.isEmpty() || x <= 0) return 0;
        int prev = 0;
        for (int i = 0; i < text.length(); ) {
            int next = text.offsetByCodePoints(i, 1);
            if (x <= (positions[prev] + positions[next]) / 2.0) return prev;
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
                List<SystemFonts.Face> group = catalog.webFonts().has(family) ? SystemFonts.siblings(members, m.face()) : List.of(m.face());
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
        return io.github.bulixengine.core.l1_base.text.text_types.ZeroWidth.is(cp);
    }
}
