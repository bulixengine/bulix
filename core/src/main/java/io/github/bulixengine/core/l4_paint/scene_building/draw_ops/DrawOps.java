package io.github.bulixengine.core.l4_paint.scene_building.draw_ops;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent;
import java.util.Objects;

/**
 * {@code SceneLayer} 自身の描画の中身（行に置かれた断片と描画命令）を詰めた不変の列（BX-203。計画書 §1.5 決定 O・§3.4）。
 *
 * <p>先頭に行に置かれた断片（文字の語・インライン要素の行ごとの箱。以前の {@code SceneRun[]}）を 1 つ {@value #RUN_WORDS} 語で並べ、
 * 続けて描画命令を並べる。断片は層を作るときに（{@link #ofRuns}）、命令は {@code SceneEmitter} が層の命令を作るときに足す
 * （断片を写し、断片と同じ位置・中身の文字の命令は断片の番号だけを持つ）。</p>
 *
 * <p>命令 1 つを 1 オブジェクトにせず、層ごとに 1 つの {@code int[]}（命令ごとに頭の語・欄の有無の語・座標 4 語・有る欄だけの語。
 * float は生のビット）と、参照の表 {@code Object[]}（文字の中身・属性の表・メタ・アニメーションなど。同じ参照〔文字列は同じ値〕は
 * 1 つの欄を共有する）に詰める。読む側は使い回す {@link Cursor} で 1 つずつ読み、読むたびにオブジェクトを作らない。</p>
 *
 * <p>座標は層自身か、{@link #BASE_ORIGIN_PARENT} なら層の原点の節からの float（丸める前）。命令はフレームの文脈（祖先のクリップ・
 * 親の錨の ID・スクロール量）を持たない。描画 ID の綴りも持たない（BX-209E）: 命令の同一性は鍵だけで、ID は読む側が渡す持ち主の節の鍵と
 * 鍵の部品の番号から組む（{@link io.github.bulixengine.core.l4_paint.paint_item.PaintParts}。文書の外の木の節は ID 全体の文字列の鍵）。
 * 文字の命令のメタは箱ごとに 1 つを共有し、行ごとに違うベースライン・行の高さだけを命令の語に持つ（{@link Cursor#hasLine()}）。</p>
 *
 * <p><b>節の錨は描く命令に数えない</b>（BX-209A）: 箱の錨・文字の影の層の錨・スクロールの中身とつまみの節（{@link ElementType#NODE} で足したもの）は
 * 命令の間に描く順のまま置く錨の記録で、{@link #count()} に数えず、{@link Cursor#next()} は飛ばす。走査（{@code ItemComposer}）は
 * {@link Cursor#nextEntry()} で錨も読み、使い回す錨（{@code WalkAnchor}）へ直接写す（描く項目にしない）。塗る範囲と補間の長さは錨も含めて読む。</p>
 *
 * <p>メタ（付帯情報を含む）は列の末尾の表に、層の中で語の違うものを 1 つずつ語で持つ（BX-204。{@link MetaWords}。BX-209D から付帯情報も
 * オブジェクトでなく語）。表は 個数・各メタの位置・各メタの語の順。
 * 命令はメタの番号を持つ。層の持ち主の節の番号（最初に節の番号の鍵を持った命令の節の番号）は列に 1 つだけ持ち、鍵が持ち主の節の番号と
 * 部品の番号から組める命令は部品の番号の 1 語だけを持つ（{@link #KEY_SHORT}）。</p>
 */
public final class DrawOps {
    public static final DrawOps EMPTY = new DrawOps(new int[0], new Object[0], 0, 0, 0, 0, 0);

    /** 原点: 絶対座標（ビューポートの左上）。 */
    public static final byte ORIGIN_ABSOLUTE = 0;
    /** 原点: 祖先の節（変形・不透明度を引き継ぐ錨）の整数の原点。 */
    public static final byte ORIGIN_NODE = 1;
    /** 原点: 層自身の整数の原点。 */
    public static final byte ORIGIN_SELF = 2;
    /** {@link Cursor#flags()} の原点の種類の部分。 */
    public static final int ORIGIN_MASK = 0x3;
    /** 座標の基準が層の座標の原点（文字・インラインの断片。{@code ScrollTree#childOriginX}）。無ければ層自身。 */
    public static final int BASE_ORIGIN_PARENT = 0x4;
    /** 箱の錨（組み立てで親の錨の ID を入れる）。 */
    public static final int ANCHOR = 0x8;
    /** 文字色のアニメーションを祖先から継ぐ（組み立てで祖先から解く）。 */
    public static final int INHERIT_TEXT_COLOR_ANIM = 0x10;
    /**
     * {@code background-clip: text} の項目（BX-323B ②）: マスクでない項目は文字の形で切る背景（色・層のタイル）、マスクの項目はその形を作る子孫の
     * 文字。走査器は続けて並ぶ背景の項目を 1 つの層にまとめ、組み立てが並びの直後に差し込んだ文字をその層のマスクにする（箱は重ねの文脈を作らず、
     * 子孫の背景・枠や位置指定の子は切らない）。
     */
    public static final int CLIP_TEXT = 0x20;

    // ---- 欄の有無の語のビット（語の並びもこの順。無い欄は既定値） ----
    static final int HAS_KEY = 1;              // 2 語（上位・下位）
    static final int HAS_TEXT = 1 << 1;        // 参照。無ければ ""
    static final int HAS_COLOR = 1 << 2;
    static final int HAS_BG = 1 << 3;
    static final int HAS_CONTENT = 1 << 4;     // 置換の中身の指定 ItemContent の参照。無ければ null（BX-323B ②）
    static final int HAS_RADIUS = 1 << 5;
    static final int HAS_OPACITY = 1 << 6;     // 無ければ 1
    static final int HAS_TX = 1 << 7;
    static final int HAS_TY = 1 << 8;
    static final int HAS_SX = 1 << 9;          // 無ければ 1
    static final int HAS_SY = 1 << 10;         // 無ければ 1
    static final int HAS_ROT = 1 << 11;
    static final int HAS_TRANS = 1 << 12;
    static final int HAS_ANIM = 1 << 13;       // 参照。無ければ AnimationSpec.NONE
    static final int HAS_META = 1 << 14;       // メタの表の番号。無ければ null
    static final int HAS_LINE = 1 << 15;       // 1 語（文字のベースライン）。メタの値を上書きする
    static final int HAS_RUN = 1 << 16;        // 座標 4 語・中身・行の値の代わりに断片の番号 1 語（断片と同じ文字の命令）
    static final int KEY_SHORT = 1 << 17;      // HAS_KEY の鍵を部品の番号の 1 語で持つ（鍵 = 持ち主の節の番号 << 16 | 部品）

    /** 断片 1 つの語の数: x・y・w・h・ベースライン（float のビット）・印と {@code ::first-line} の参照・文字の参照。 */
    static final int RUN_WORDS = 7;
    static final int RUN_START = 1, RUN_END = 2;

    static final int ONE = Float.floatToRawIntBits(1f);

    /** 命令の矩形の外へ塗る最小の余白（CSS px。丸め・縁のにじみ）。 */
    public static final float INK_PAD = 2f;
    /** 影のぼかしが届く幅のぼかしの半径に対する倍率（{@code BoxDecorationPainter} の影と同じ）。 */
    public static final float SHADOW_REACH = 1.5f;
    private static final ElementType[] TYPES = ElementType.values();
    private static final int NODE_ORDINAL = ElementType.NODE.ordinal();
    private static final ImageFitMode[] FITS = ImageFitMode.values();

    final int[] data;
    final Object[] refs;
    final int count;
    /** 命令と錨の記録の数（{@link #count} に錨を足したもの）。 */
    final int entries;
    final int runs;
    /** メタの表の位置（メタが無ければ語の数と同じ）。 */
    final int metaStart;
    /** 層の持ち主の節の番号（鍵を部品の番号で持つ命令の上位。無ければ 0）。 */
    final int ownerHandle;

    DrawOps(int[] data, Object[] refs, int count, int entries, int runs, int metaStart, int ownerHandle) {
        this.data = data;
        this.refs = refs;
        this.count = count;
        this.entries = entries;
        this.runs = runs;
        this.metaStart = metaStart;
        this.ownerHandle = ownerHandle;
    }

    /** 断片だけの列（層を作るとき。命令は後で {@link DrawOpsBuilder#beginRuns} から足す）。 */
    public static DrawOps ofRuns(SceneRun[] runs) {
        if (runs == null || runs.length == 0) return EMPTY;
        int n = runs.length;
        int[] d = new int[n * RUN_WORDS];
        List<Object> refs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            SceneRun r = runs[i];
            int fl = -1, tx = -1;
            if (r.firstLineStyle() != null) { fl = refs.size(); refs.add(r.firstLineStyle()); }
            if (r.text() != null) { tx = refs.size(); refs.add(r.text()); }
            writeRun(d, i * RUN_WORDS, r.x(), r.y(), r.w(), r.h(), r.baseline(), r.startEdge(), r.endEdge(), r.writingMode(), fl, tx);
        }
        return new DrawOps(d, refs.toArray(), 0, 0, n, d.length, 0);
    }

    /** 断片を書く。語 5 は 0〜1 ビットが辺の有無、2〜4 ビットが書字方向（BX-307）、5 ビットから上が {@code ::first-line} の参照 + 1。 */
    static void writeRun(int[] d, int p, float x, float y, float w, float h, float baseline, boolean start, boolean end,
                                 int writingMode, int firstLineRef, int textRef) {
        d[p] = Float.floatToRawIntBits(x);
        d[p + 1] = Float.floatToRawIntBits(y);
        d[p + 2] = Float.floatToRawIntBits(w);
        d[p + 3] = Float.floatToRawIntBits(h);
        d[p + 4] = Float.floatToRawIntBits(baseline);
        d[p + 5] = (start ? RUN_START : 0) | (end ? RUN_END : 0) | ((writingMode & 0x7) << 2) | ((firstLineRef + 1) << 5);
        d[p + 6] = textRef;
    }

    /** 描く命令の数（断片と錨の記録は数えない）。 */
    public int count() {
        return count;
    }

    /** 錨の記録の数（調べ用）。 */
    public int anchorCount() {
        return entries - count;
    }

    /** 命令も錨の記録も無いか（断片はあってもよい）。 */
    public boolean isEmpty() {
        return entries == 0;
    }

    // ---- 行に置かれた断片（座標は {@link SceneRun} と同じ） ----

    /** 断片の数。 */
    public int runCount() {
        return runs;
    }

    public float runX(int i) { return Float.intBitsToFloat(data[i * RUN_WORDS]); }
    public float runY(int i) { return Float.intBitsToFloat(data[i * RUN_WORDS + 1]); }
    public float runW(int i) { return Float.intBitsToFloat(data[i * RUN_WORDS + 2]); }
    public float runH(int i) { return Float.intBitsToFloat(data[i * RUN_WORDS + 3]); }
    public float runBaseline(int i) { return Float.intBitsToFloat(data[i * RUN_WORDS + 4]); }
    /** 断片が分割したインラインの箱の始まりの辺を持つか。 */
    public boolean runStartEdge(int i) { return (data[i * RUN_WORDS + 5] & RUN_START) != 0; }
    public boolean runEndEdge(int i) { return (data[i * RUN_WORDS + 5] & RUN_END) != 0; }
    /** 断片を置いた行の書字方向（{@code WritingModes} の定数。BX-307）。 */
    public int runWritingMode(int i) { return (data[i * RUN_WORDS + 5] >>> 2) & 0x7; }

    /** 文字の語の断片か（インライン要素の行ごとの箱は偽）。 */
    public boolean runIsText(int i) { return data[i * RUN_WORDS + 6] >= 0; }

    /** 文字の語（インライン要素の箱は null）。 */
    public String runText(int i) {
        int t = data[i * RUN_WORDS + 6];
        return t >= 0 ? (String) refs[t] : null;
    }

    /** 断片に掛かる {@code ::first-line} のスタイル（無ければ null）。 */
    public ComputedStyle runFirstLine(int i) {
        int f = (data[i * RUN_WORDS + 5] >>> 5) - 1;
        return f >= 0 ? (ComputedStyle) refs[f] : null;
    }

    /** 断片を値にしたもの（問い合わせの結果・テスト用。呼ぶたびに作る）。 */
    public SceneRun run(int i) {
        return new SceneRun(runX(i), runY(i), runW(i), runH(i), runText(i), runBaseline(i), runStartEdge(i), runEndEdge(i),
                runFirstLine(i), runWritingMode(i));
    }

    /** 全ての断片を値にした列（テスト用。呼ぶたびに作る）。 */
    public List<SceneRun> runList() {
        List<SceneRun> out = new ArrayList<>(runs);
        for (int i = 0; i < runs; i++) out.add(run(i));
        return out;
    }

    /**
     * 命令 1 つが矩形の外へ塗る余白（CSS px。BX-227。描き直す範囲〔{@code SceneDamage}〕と層の包含矩形が同じ規則で広げる）:
     * 影のぼかし、文字は字形が行の箱からはみ出す分として書体の高さ（無ければ矩形の高さ）。
     */
    public static float inkPad(float fontHeight, float shadowBlur, boolean hasText, float h) {
        float pad = INK_PAD;
        if (shadowBlur > 0f) pad = Math.max(pad, SHADOW_REACH * shadowBlur + 1f);
        if (hasText) pad = Math.max(pad, (fontHeight > 0f ? fontHeight : h) + 1f);
        return pad;
    }

    /** 行の断片が矩形の外へ塗る余白（字形のはみ出し。断片の高さ）。 */
    public static float runPad(float h) {
        return Math.max(INK_PAD, h + 1f);
    }

    /**
     * 断片と命令が塗る範囲（余白込み）の外接矩形を {@code b}（minX・minY・maxX・maxY）に足す（BX-227。層の包含矩形を塗る範囲にする）。
     * 層自身からの命令はそのまま、原点の節からの断片・命令（{@link #BASE_ORIGIN_PARENT}）は {@code (dx, dy)} だけずらす。
     * メタのオブジェクトを戻さず語から読む。{@code cursor} は使い回す読み手（null なら作る。層を作るエミッタが 1 つ持つ）。
     */
    public void inkInto(Cursor cursor, float[] b, float dx, float dy) {
        inkInto(cursor, b, dx, dy, INK_PAD);
    }

    /**
     * {@link #inkInto} のうち、文字も影のぼかしも持たない命令の余白を {@code plainPad} にしたもの（0 なら矩形そのもの。項目は整数の位置に
     * 置くので、文字・影の無い命令は矩形の外へ塗らない。重なりを比べる問い。{@code ScrollLayering}）。文字と影の余白はそのまま。
     */
    public void inkInto(Cursor cursor, float[] b, float dx, float dy, float plainPad) {
        for (int i = 0; i < runs; i++) {
            float pad = runPad(runH(i));
            grow(b, runX(i) + dx - pad, runY(i) + dy - pad, runX(i) + runW(i) + dx + pad, runY(i) + runH(i) + dy + pad);
        }
        if (entries == 0) return;
        Cursor c = (cursor != null ? cursor : new Cursor()).reset(this);
        while (c.nextEntry()) { // 錨の記録も箱の矩形として塗る範囲に入れる
            boolean fromOrigin = (c.flags() & BASE_ORIGIN_PARENT) != 0;
            float ox = fromOrigin ? dx : 0f, oy = fromOrigin ? dy : 0f;
            float pad = c.inkPad();
            if (pad == INK_PAD) pad = plainPad;
            grow(b, c.x() + ox - pad, c.y() + oy - pad, c.x() + c.w() + ox + pad, c.y() + c.h() + oy + pad);
        }
    }

    private static void grow(float[] b, float x0, float y0, float x1, float y1) {
        if (x0 < b[0]) b[0] = x0;
        if (y0 < b[1]) b[1] = y0;
        if (x1 > b[2]) b[2] = x1;
        if (y1 > b[3]) b[3] = y1;
    }

    /** 詰めた語の数（調べ用）。 */
    public int words() {
        return data.length;
    }

    /** 層の中で別のメタの数（調べ用）。 */
    public int metaCount() {
        return metaStart < data.length ? data[metaStart] : 0;
    }

    /** 参照の表の大きさ（調べ用）。 */
    public int refCount() {
        return refs.length;
    }

    /** 参照の表の {@code i} 番目（調べ用）。 */
    public Object ref(int i) {
        return refs[i];
    }

    /**
     * 同じ命令の列か（語の列が同じで、参照の表が値で等しい）。参照の共有の形が違う等しい列は違うと答えることがある
     * （描き直す範囲が広がるだけで、狭まらない）。
     */
    public boolean sameAs(DrawOps o) {
        if (o == this) return true;
        if (o == null || o.count != count || o.entries != entries || o.runs != runs || o.metaStart != metaStart
                || o.ownerHandle != ownerHandle || !Arrays.equals(data, o.data) || refs.length != o.refs.length) {
            return false;
        }
        for (int i = 0; i < refs.length; i++) {
            if (!Objects.equals(refs[i], o.refs[i])) return false;
        }
        return true;
    }

    /**
     * 箱の錨（{@link #ANCHOR}）の姿勢（不透明度・平行移動・拡大・回転）の値を除いて {@link #sameAs} か（BX-297。保つ層の中身の画素が同じかを
     * {@code LayerDamage} が見る。層の姿勢は重ねるときに掛けるので中身に入らない）。語の並びが同じ（姿勢の欄の有無も同じ）列だけを比べ、姿勢が
     * 単位から変わって欄が増えた列は違うと答える（メタの表が語の位置を持つので。初めて動いたときに 1 度描き直すだけ）。費用は自分の命令の語の数。
     */
    public boolean samePaintIgnoringPose(DrawOps o) {
        if (sameAs(o)) return true;
        if (o == null || o.count != count || o.entries != entries || o.runs != runs || o.metaStart != metaStart
                || o.ownerHandle != ownerHandle || o.data.length != data.length || refs.length != o.refs.length) {
            return false;
        }
        for (int i = 0; i < refs.length; i++) if (!Objects.equals(refs[i], o.refs[i])) return false;
        int p = runs * RUN_WORDS, from = 0;
        for (int e = 0; e < entries; e++) {
            int h = data[p], m = data[p + 1];
            if (h != o.data[p] || m != o.data[p + 1]) return false;
            boolean anchor = (h & 0xFF) == NODE_ORDINAL && ((h >>> 8) & ANCHOR) != 0;
            p += 2 + ((m & HAS_RUN) != 0 ? 1 : 4); // 断片の番号 1 語か座標の 4 語（Cursor#nextEntry と同じ並び）
            for (int bit = 0; bit <= 15; bit++) { // HAS_KEY から HAS_LINE までの欄（ビットの順に並ぶ）
                int words = fieldWords(m, bit);
                if (anchor && words > 0 && (POSE & (1 << bit)) != 0) { // 姿勢の語は飛ばす
                    if (!Arrays.equals(data, from, p, o.data, from, p)) return false;
                    from = p + words;
                }
                p += words;
            }
        }
        return Arrays.equals(data, from, data.length, o.data, from, data.length);
    }

    /**
     * 命令 {@code [from, to)} を {@code (dx, dy)} だけ動かした列（座標を自分で持つ重ね描きの列だけに使う。BX-371 ①）。矩形 {@code port}
     * {@code {x, y, w, h}}（null なら見ない）と交わらなくなった命令は {@link #NOWHERE} へ置く（描かない。語の数を変えないので、ほかの命令の位置は動かない）。
     */
    public DrawOps moved(int from, int to, float dx, float dy, float[] port) {
        int[] d = data.clone();
        int p = runs * RUN_WORDS;
        for (int e = 0; e < to; e++) {
            int m = d[p + 1];
            if (e >= from) {
                float x = Float.intBitsToFloat(d[p + 2]) + dx, y = Float.intBitsToFloat(d[p + 3]) + dy;
                float w = Float.intBitsToFloat(d[p + 4]), h = Float.intBitsToFloat(d[p + 5]);
                boolean out = port != null && (x + w <= port[0] || y + h <= port[1] || x >= port[0] + port[2] || y >= port[1] + port[3]);
                d[p + 2] = Float.floatToRawIntBits(x);
                d[p + 3] = Float.floatToRawIntBits(out ? NOWHERE : y);
            }
            p += 6;
            for (int bit = 0; bit <= 15; bit++) p += fieldWords(m, bit); // HAS_KEY から HAS_LINE までの欄
        }
        return new DrawOps(d, refs, count, entries, runs, metaStart, ownerHandle);
    }

    /** どの面にも入らない縦の位置（{@link #moved}）。 */
    private static final float NOWHERE = -1e6f;

    /** 欄のビット {@code bit}（{@link #HAS_KEY} から {@link #HAS_LINE}）が記録の中で持つ語の数。 */
    private static int fieldWords(int mask, int bit) {
        int has = 1 << bit;
        if ((mask & has) == 0) return 0;
        if (has == HAS_KEY) return (mask & KEY_SHORT) != 0 ? 1 : 2;
        return has == HAS_LINE ? 2 : 1;
    }

    /** 箱の錨の姿勢の欄のビット。 */
    private static final int POSE = HAS_OPACITY | HAS_TX | HAS_TY | HAS_SX | HAS_SY | HAS_ROT;

    /** 命令を 1 つずつ読む使い回しの読み手。{@link #reset} してから {@link #next} が真の間、今の命令の欄を返す。 */
    public static final class Cursor {
        private int[] d;
        private Object[] r;
        private int left, pos;
        private int head, mask;
        private float x, y, w, h;
        private long key;
        private String text;
        private int color, bgColor, radius, trans;
        private ItemContent content;
        private float opacity, tx, ty, sx, sy, rot, baseline;
        private AnimationSpec anim;
        /** メタの語の列（不変の列は命令と同じ列、組み立て中の列は組み立て器のメタの語）と、組み立て中の列のメタの位置の表（不変の列は null）。 */
        private int[] md;
        private int[] metaAt;
        /** 今の命令のメタの語の位置（{@link #md} の中。無ければ -1）。 */
        int metaWord = -1;
        private int metaStart;
        private long ownerKey;

        /**
         * 不変の列を読む。メタはオブジェクトに戻さず語の位置だけを持つ（BX-208。描く項目へは {@link #load} で語から写し、余白は
         * {@link #inkPad}。BX-209D からメタを値に戻す口は無い）。
         */
        public Cursor reset(DrawOps ops) {
            reset(ops.data, ops.refs, ops.entries, ops.runs);
            metaStart = ops.metaStart;
            md = ops.data;
            metaAt = null;
            ownerKey = (long) ops.ownerHandle << 16;
            return this;
        }

        /** 組み立て中の列（{@link DrawOpsBuilder}。メタは組み立て器のメタの語）を読む。 */
        public Cursor reset(DrawOpsBuilder b) {
            reset(b.data, b.refs, b.entries, b.runs);
            ownerKey = (long) b.ownerHandle << 16;
            md = b.metaData;
            metaAt = b.metaAt;
            return this;
        }

        private void reset(int[] d, Object[] r, int entries, int runs) {
            this.d = d;
            this.r = r;
            this.left = entries;
            this.pos = runs * RUN_WORDS;
        }

        /** 次の描く命令へ進む（錨の記録は飛ばす。無ければ偽。読み終えたら持っている参照を放す）。 */
        public boolean next() {
            while (nextEntry()) {
                if (!isAnchor()) return true;
            }
            return false;
        }

        /** 今の記録が節の錨か（{@link #nextEntry} で読んだとき。描く命令ではない）。 */
        public boolean isAnchor() {
            return (head & 0xFF) == NODE_ORDINAL;
        }

        /** 次の記録（描く命令か錨の記録。描く順）へ進む（無ければ偽。読み終えたら持っている参照を放す）。 */
        @SuppressWarnings("unchecked")
        public boolean nextEntry() {
            if (left <= 0) {
                d = null;
                r = null;
                text = null;
                content = null;
                anim = null;
                md = null;
                metaAt = null;
                metaWord = -1;
                return false;
            }
            left--;
            int[] a = d;
            int p = pos;
            head = a[p++];
            int m = a[p++];
            mask = m;
            int run = -1;
            if ((m & HAS_RUN) != 0) {
                run = a[p++] * RUN_WORDS;
                x = Float.intBitsToFloat(a[run]);
                y = Float.intBitsToFloat(a[run + 1]);
                w = Float.intBitsToFloat(a[run + 2]);
                h = Float.intBitsToFloat(a[run + 3]);
            } else {
                x = Float.intBitsToFloat(a[p++]);
                y = Float.intBitsToFloat(a[p++]);
                w = Float.intBitsToFloat(a[p++]);
                h = Float.intBitsToFloat(a[p++]);
            }
            if ((m & HAS_KEY) == 0) key = 0L;
            else if ((m & KEY_SHORT) != 0) key = ownerKey | a[p++];
            else { key = ((long) a[p] << 32) | (a[p + 1] & 0xFFFFFFFFL); p += 2; }
            text = (m & HAS_TEXT) != 0 ? (String) r[a[p++]] : "";
            color = (m & HAS_COLOR) != 0 ? a[p++] : 0;
            bgColor = (m & HAS_BG) != 0 ? a[p++] : 0;
            content = (m & HAS_CONTENT) != 0 ? (ItemContent) r[a[p++]] : null;
            radius = (m & HAS_RADIUS) != 0 ? a[p++] : 0;
            opacity = (m & HAS_OPACITY) != 0 ? Float.intBitsToFloat(a[p++]) : 1f;
            tx = (m & HAS_TX) != 0 ? Float.intBitsToFloat(a[p++]) : 0f;
            ty = (m & HAS_TY) != 0 ? Float.intBitsToFloat(a[p++]) : 0f;
            sx = (m & HAS_SX) != 0 ? Float.intBitsToFloat(a[p++]) : 1f;
            sy = (m & HAS_SY) != 0 ? Float.intBitsToFloat(a[p++]) : 1f;
            rot = (m & HAS_ROT) != 0 ? Float.intBitsToFloat(a[p++]) : 0f;
            trans = (m & HAS_TRANS) != 0 ? a[p++] : 0;
            anim = (m & HAS_ANIM) != 0 ? (AnimationSpec) r[a[p++]] : AnimationSpec.NONE;
            if ((m & HAS_META) == 0) {
                metaWord = -1;
            } else {
                int idx = a[p++];
                metaWord = metaAt != null ? metaAt[idx] : a[metaStart + 1 + idx];
            }
            if ((m & HAS_LINE) != 0) baseline = Float.intBitsToFloat(a[p++]);
            if (run >= 0) {
                text = (String) r[a[run + 6]];
                baseline = Float.intBitsToFloat(a[run + 4]);
            }
            pos = p;
            return true;
        }

        public ElementType type() { return TYPES[head & 0xFF]; }
        /** 原点の種類と座標の基準・錨・祖先の文字色の印（{@link #ORIGIN_MASK} ほか）。 */
        public int flags() { return (head >>> 8) & 0xFF; }
        public byte origin() { return (byte) ((head >>> 8) & ORIGIN_MASK); }
        public ImageFitMode fitMode() { return FITS[(head >>> 16) & 0xF]; }
        public float x() { return x; }
        public float y() { return y; }
        public float w() { return w; }
        public float h() { return h; }
        public long key() { return key; }
        public String text() { return text; }
        public int color() { return color; }
        public int bgColor() { return bgColor; }
        /** 置換の中身の指定（無ければ null。BX-323B ②）。 */
        public ItemContent content() { return content; }
        public int radius() { return radius; }
        public float opacity() { return opacity; }
        public float tx() { return tx; }
        public float ty() { return ty; }
        public float sx() { return sx; }
        public float sy() { return sy; }
        public float rot() { return rot; }
        public int transitionDuration() { return trans; }
        public AnimationSpec animDef() { return anim; }
        /** 命令がメタを持つか（無ければ描く項目のメタの欄は既定値。欄は {@link #load} で写して読む）。 */
        public boolean hasMeta() { return metaWord >= 0; }
        /** メタのベースラインを命令ごとの値で上書きするか。 */
        public boolean hasLine() { return (mask & (HAS_LINE | HAS_RUN)) != 0; }
        public float baseline() { return baseline; }

        /** 箱の影か（影の形を持つ命令）。 */
        public boolean isShadow() { return metaWord >= 0 && MetaWords.hasShadow(md, metaWord); }
        /** グラデーション（無ければ null）。 */
        public ShaderGradient gradient() { return metaWord >= 0 ? MetaWords.gradient(md, metaWord, r) : null; }

        /** 余白（{@link DrawOps#inkPad}。影のぼかし・文字の大きさ）を、メタをオブジェクトに戻さずに語から求める。 */
        public float inkPad() {
            boolean hasText = !text.isEmpty();
            if (metaWord >= 0) return DrawOps.inkPad(MetaWords.fontHeight(md, metaWord), MetaWords.shadowBlur(md, metaWord), hasText, h);
            return DrawOps.inkPad(0f, 0f, hasText, h);
        }

        /**
         * 今の命令の欄とメタを描く項目 {@code o} へ写す（BX-208。メタ・ID のオブジェクトを作らない）。矩形・クリップ・持ち主の節の鍵などの毎フレームの
         * 文脈は組み立てが {@link OpItem#place} で書く。行の値を持つ命令はメタのベースラインを上書きする。
         */
        public void load(OpItem o) {
            o.type = TYPES[head & 0xFF];
            o.fitMode = FITS[(head >>> 16) & 0xF];
            o.flags = (head >>> 8) & 0xFF;
            o.text = text;
            o.color = color;
            o.bgColor = bgColor;
            o.content = content;
            o.radius = radius;
            o.opacity = opacity;
            o.tx = tx;
            o.ty = ty;
            o.sx = sx;
            o.sy = sy;
            o.rot = rot;
            o.transitionDuration = trans;
            o.anim = anim;
            o.key = key;
            if (metaWord >= 0) MetaWords.load(md, metaWord, r, o);
            else o.clearMeta();
            if (hasLine() && o.hasMeta) o.baseline = baseline;
        }

    }
}
