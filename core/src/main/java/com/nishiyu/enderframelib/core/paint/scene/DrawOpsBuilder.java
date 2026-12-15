package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;

import java.util.Arrays;
import java.util.Map;

/**
 * {@link DrawOps} を詰める組み立て器（M3b-4c-1b。生成器は {@code OpList} を通して書く）。使い回し、{@link #clear} で空にする。{@link #freeze} が不変の列を作る。
 *
 * <p>メタと付帯情報は命令を足すときに語へ書き（{@link MetaWords}。M3b-4.30d）、層の中で語の等しいメタは 1 つの欄を共有する。付帯情報は
 * オブジェクトを作らず、生成器が使い回す {@link Hints} に書いてから {@link #add} へ渡す。</p>
 */
public final class DrawOpsBuilder {
    int[] data = new int[256];
    int len;
    Object[] refs = new Object[32];
    int nrefs;
    int count;
    /** 命令と錨の記録の数（{@link DrawOps#entries}。{@link #addFlags} ほかの番号はこれで数える）。 */
    int entries;
    int runs;
    /** 層の中で別のメタの語（{@link MetaWords}。命令は番号を持ち、{@link #freeze} で列の末尾の表にする）と、各メタの位置・語の散らし。 */
    int[] metaData = new int[64];
    int metaLen;
    int[] metaAt = new int[8];
    private int[] metaHash = new int[8];
    int nmetas;
    /** 層の持ち主の節の番号: 最初に節の番号の鍵を持った命令の節の番号（無ければ 0）。 */
    int ownerHandle;
    private int[] starts = new int[32];
    // 参照の表の重複を除く開番地の表（文字列は値、ほかは同一性）。使った番地だけを消す
    private Object[] slotKey = new Object[64];
    private int[] slotVal = new int[64];
    private int[] used = new int[32];
    private int nused;
    private int nullRef = -1;
    /**
     * 直前に足したメタ（生成器の入力の同一性と付帯情報の値）とその番号。箱の部品は同じメタと付帯情報で続けて足すので、同じなら語を書かずに
     * 同じ番号にする（層を組む間だけ。{@link #clear} で消す）。
     */
    private RenderMeta lastMeta;
    private final Hints lastHints = new Hints();
    private int lastMetaIdx = -1;

    public void clear() {
        for (int i = 0; i < nused; i++) {
            slotKey[used[i]] = null;
            slotVal[used[i]] = 0;
        }
        nused = 0;
        for (int i = 0; i < nrefs; i++) refs[i] = null;
        nrefs = 0;
        nmetas = 0;
        metaLen = 0;
        lastMeta = null;
        lastHints.clear();
        lastMetaIdx = -1;
        ownerHandle = 0;
        nullRef = -1;
        len = 0;
        count = 0;
        entries = 0;
        runs = 0;
    }

    /** 空にして、層の断片 {@code src} を写す（層の命令を作るとき。文字の命令は断片を番号で指せる）。 */
    public void beginRuns(DrawOps src) {
        clear();
        int n = src.runs;
        if (n == 0) return;
        ensure(n * DrawOps.RUN_WORDS);
        for (int i = 0; i < n; i++) {
            ComputedStyle fl = src.runFirstLine(i);
            String t = src.runText(i);
            int flRef = fl != null ? ref(fl) : -1;
            int tRef = t != null ? ref(t) : -1;
            DrawOps.writeRun(data, i * DrawOps.RUN_WORDS, src.runX(i), src.runY(i), src.runW(i), src.runH(i), src.runBaseline(i),
                    src.runStartEdge(i), src.runEndEdge(i), src.runWritingMode(i), flRef, tRef);
        }
        len = n * DrawOps.RUN_WORDS;
        runs = n;
    }

    /** 描く命令の数（錨の記録は数えない）。 */
    public int size() {
        return count;
    }

    /** 命令と錨の記録の数（最後に足した記録の番号は {@code entries() - 1}）。 */
    public int entries() {
        return entries;
    }

    public boolean isEmpty() {
        return entries == 0;
    }

    /**
     * 命令を末尾に足す。{@code line} なら {@code meta} のベースライン・行の高さを {@code baseline}・{@code lineHeight} で上書きする。
     * {@code run} は命令を作った断片の番号（無ければ -1）で、座標・中身・行の値が断片と同じなら番号だけを持つ。
     * {@link ElementType#NODE} は節の錨の記録で、描く命令に数えない（M3b-4.30a。{@link DrawOps.Cursor#next} が飛ばす）。
     * 命令は {@code meta} が有るか付帯情報 {@code hints}（null 可。読むだけで変えない）が空でなければメタを持ち、無いメタの欄は
     * {@link RenderMeta#EMPTY} の値になる。命令は描画 ID の綴りを持たず、同一性は鍵 {@code key} だけ（M3b-4.30e。ID は読む側が持ち主の節の鍵と
     * 鍵の部品の番号から組む。{@link com.nishiyu.enderframelib.core.paint.model.PaintParts}）。
     */
    public void add(ElementType type, int flags, ImageFitMode fit, long key,
                    float x, float y, float w, float h, String text, int color, int bgColor, Map<String, String> events,
                    int radius, float opacity, float tx, float ty, float sx, float sy, float rot, int trans,
                    AnimationSpec animDef, RenderMeta meta, Hints hints, boolean line, float baseline, float lineHeight, int run) {
        ensure(40);
        if (entries == starts.length) starts = Arrays.copyOf(starts, entries * 2);
        starts[entries++] = len;
        if (type != ElementType.NODE) count++;
        int[] a = data;
        int start = len;
        int p = start + 2;
        int m = 0;
        a[start] = type.ordinal() | ((flags & 0xFF) << 8) | ((fit != null ? fit.ordinal() : 0) << 16);
        boolean hasMeta = meta != null || (hints != null && !hints.isEmpty());
        boolean fromRun = line && hasMeta && sameAsRun(run, x, y, w, h, text, baseline, lineHeight);
        if (fromRun) {
            m |= DrawOps.HAS_RUN;
            a[p++] = run;
        } else {
            a[p++] = Float.floatToRawIntBits(x);
            a[p++] = Float.floatToRawIntBits(y);
            a[p++] = Float.floatToRawIntBits(w);
            a[p++] = Float.floatToRawIntBits(h);
        }
        if (key != 0L) {
            m |= DrawOps.HAS_KEY;
            long handle = key >>> 16;
            // 節の番号の鍵（文字列の鍵の印が無く、番号が int に収まる）で、番号が層の持ち主と同じなら部品の番号だけを持つ
            if (ownerHandle == 0 && (key & PaintKeys.STRING_KEY_BIT) == 0 && handle > 0 && handle <= Integer.MAX_VALUE) {
                ownerHandle = (int) handle;
            }
            if (ownerHandle != 0 && handle == ownerHandle) {
                m |= DrawOps.KEY_SHORT;
                a[p++] = (int) (key & 0xFFFFL);
            } else {
                a[p++] = (int) (key >>> 32);
                a[p++] = (int) key;
            }
        }
        if (!fromRun && !"".equals(text)) { m |= DrawOps.HAS_TEXT; a[p++] = ref(text); }
        if (color != 0) { m |= DrawOps.HAS_COLOR; a[p++] = color; }
        if (bgColor != 0) { m |= DrawOps.HAS_BG; a[p++] = bgColor; }
        if (events == null || !events.isEmpty()) { m |= DrawOps.HAS_EVENTS; a[p++] = ref(events); }
        if (radius != 0) { m |= DrawOps.HAS_RADIUS; a[p++] = radius; }
        int bits;
        if ((bits = Float.floatToRawIntBits(opacity)) != DrawOps.ONE) { m |= DrawOps.HAS_OPACITY; a[p++] = bits; }
        if ((bits = Float.floatToRawIntBits(tx)) != 0) { m |= DrawOps.HAS_TX; a[p++] = bits; }
        if ((bits = Float.floatToRawIntBits(ty)) != 0) { m |= DrawOps.HAS_TY; a[p++] = bits; }
        if ((bits = Float.floatToRawIntBits(sx)) != DrawOps.ONE) { m |= DrawOps.HAS_SX; a[p++] = bits; }
        if ((bits = Float.floatToRawIntBits(sy)) != DrawOps.ONE) { m |= DrawOps.HAS_SY; a[p++] = bits; }
        if ((bits = Float.floatToRawIntBits(rot)) != 0) { m |= DrawOps.HAS_ROT; a[p++] = bits; }
        if (trans != 0) { m |= DrawOps.HAS_TRANS; a[p++] = trans; }
        if (animDef != AnimationSpec.NONE) { m |= DrawOps.HAS_ANIM; a[p++] = ref(animDef); }
        if (hasMeta) {
            m |= DrawOps.HAS_META;
            int idx;
            if (lastMetaIdx >= 0 && meta == lastMeta && lastHints.sameAs(hints)) {
                idx = lastMetaIdx;
            } else {
                ensureMeta();
                idx = commitMeta(MetaWords.write(meta, hints, this, metaData, metaLen));
                lastMeta = meta;
                lastHints.copyFrom(hints);
                lastMetaIdx = idx;
            }
            a[p++] = idx;
        }
        if (line && hasMeta && !fromRun) {
            m |= DrawOps.HAS_LINE;
            a[p++] = Float.floatToRawIntBits(baseline);
            a[p++] = Float.floatToRawIntBits(lineHeight);
        }
        a[start + 1] = m;
        len = p;
    }

    /** 断片 {@code run} と同じ座標・文字・行の値か（行の高さは断片の高さ）。 */
    private boolean sameAsRun(int run, float x, float y, float w, float h, String text, float baseline, float lineHeight) {
        if (run < 0 || run >= runs || text == null) return false;
        int q = run * DrawOps.RUN_WORDS;
        int[] d = data;
        if (d[q] != Float.floatToRawIntBits(x) || d[q + 1] != Float.floatToRawIntBits(y)
                || d[q + 2] != Float.floatToRawIntBits(w) || d[q + 3] != Float.floatToRawIntBits(h)
                || d[q + 4] != Float.floatToRawIntBits(baseline) || d[q + 3] != Float.floatToRawIntBits(lineHeight)) {
            return false;
        }
        int t = d[q + 6];
        return t >= 0 && (refs[t] == text || refs[t].equals(text));
    }

    /** 記録 {@code i}（命令か錨。足した順の番号）に印を足す。 */
    public void addFlags(int i, int add) {
        data[starts[i]] |= (add & 0xFF) << 8;
    }

    /**
     * 記録 {@code i}（命令か錨）のメタに層の指定 {@code spec} を載せる（錨の箱を層に描いて合成するとき）。ほかのメタ・付帯情報の欄はそのまま。
     * メタが無かったら {@link RenderMeta#EMPTY} のメタに載せて語を差し込む。
     */
    public void setLayer(int i, LayerSpec spec) {
        int p = metaWord(i);
        ensureMeta();
        int layerRef = ref(spec);
        int n;
        if (p >= 0) {
            n = MetaWords.withLayer(metaData, metaAt[data[p]], layerRef, metaData, metaLen);
        } else {
            MetaWords.write(RenderMeta.EMPTY, null, this, metaData, metaLen);
            n = MetaWords.withLayer(metaData, metaLen, layerRef, metaData, metaLen);
        }
        int idx = commitMeta(n);
        if (p >= 0) {
            data[p] = idx;
            return;
        }
        // メタの語を差し込む（錨に層の指定を載せるときだけの稀な道）
        int s = starts[i];
        int m = data[s + 1];
        int at = s + 2 + coordWords(m) + wordsBefore(m, DrawOps.HAS_META);
        ensure(1);
        System.arraycopy(data, at, data, at + 1, len - at);
        len++;
        data[at] = idx;
        data[s + 1] = m | DrawOps.HAS_META;
        for (int k = i + 1; k < entries; k++) starts[k]++;
    }

    /** 不変の列にする（空なら {@link DrawOps#EMPTY}）。 */
    public DrawOps freeze() {
        if (entries == 0 && runs == 0) return DrawOps.EMPTY;
        int metaStart = len;
        if (nmetas > 0) {
            // メタの表: 個数・各メタの位置・各メタの語（MetaWords。足すときに書いた語を写す）
            int base = metaStart + 1 + nmetas;
            int[] out = Arrays.copyOf(data, base + metaLen);
            out[metaStart] = nmetas;
            for (int i = 0; i < nmetas; i++) out[metaStart + 1 + i] = base + metaAt[i];
            System.arraycopy(metaData, 0, out, base, metaLen);
            return new DrawOps(out, Arrays.copyOf(refs, nrefs), count, entries, runs, metaStart, ownerHandle);
        }
        return new DrawOps(Arrays.copyOf(data, len), Arrays.copyOf(refs, nrefs), count, entries, runs, len, ownerHandle);
    }

    /**
     * {@code metaData[metaLen..]} に書いた {@code n} 語のメタの番号（語の等しいメタが既にあればその番号で、書いた語は捨てる。箱の命令は続けて
     * 同じメタを使うので後ろから探す）。
     */
    private int commitMeta(int n) {
        int[] md = metaData;
        int at = metaLen;
        int h = 1;
        for (int k = 0; k < n; k++) h = 31 * h + md[at + k];
        for (int i = nmetas - 1; i >= 0; i--) {
            if (metaHash[i] != h) continue;
            int q = metaAt[i];
            int qn = (i + 1 < nmetas ? metaAt[i + 1] : metaLen) - q;
            if (qn == n && Arrays.equals(md, q, q + n, md, at, at + n)) return i;
        }
        if (nmetas == metaAt.length) {
            metaAt = Arrays.copyOf(metaAt, nmetas * 2);
            metaHash = Arrays.copyOf(metaHash, nmetas * 2);
        }
        metaAt[nmetas] = at;
        metaHash[nmetas] = h;
        metaLen = at + n;
        return nmetas++;
    }

    /** メタ 1 つ（層の指定を足す分を含む）を書ける広さにする。 */
    private void ensureMeta() {
        int need = metaLen + 2 * MetaWords.MAX_WORDS;
        if (need > metaData.length) metaData = Arrays.copyOf(metaData, Math.max(metaData.length * 2, need));
    }

    private int metaWord(int i) {
        int s = starts[i];
        int m = data[s + 1];
        return (m & DrawOps.HAS_META) != 0 ? s + 2 + coordWords(m) + wordsBefore(m, DrawOps.HAS_META) : -1;
    }

    /** 座標の語の数（断片を指す命令は番号の 1 語）。 */
    private static int coordWords(int m) {
        return (m & DrawOps.HAS_RUN) != 0 ? 1 : 4;
    }

    /** 欄 {@code bit} より前にある欄の語の数。 */
    private static int wordsBefore(int m, int bit) {
        int below = m & (bit - 1);
        int n = Integer.bitCount(below);
        if ((below & DrawOps.HAS_KEY) != 0 && (m & DrawOps.KEY_SHORT) == 0) n++;   // 鍵は 2 語（部品の番号だけなら 1 語）
        if ((below & DrawOps.HAS_LINE) != 0) n++;  // 行の値は 2 語
        return n;
    }

    private void ensure(int words) {
        if (len + words > data.length) data = Arrays.copyOf(data, Math.max(data.length * 2, len + words));
    }

    /** 参照の表の番号（同じ参照〔文字列は同じ値〕は同じ番号）。 */
    int ref(Object o) {
        if (o == null) {
            if (nullRef < 0) nullRef = push(null);
            return nullRef;
        }
        if (nused * 2 >= slotKey.length) rehash();
        boolean str = o instanceof String;
        int mask = slotKey.length - 1;
        int i = mix(str ? o.hashCode() : System.identityHashCode(o)) & mask;
        while (true) {
            Object k = slotKey[i];
            if (k == null) break;
            if (k == o || (str && k instanceof String && k.equals(o))) return slotVal[i];
            i = (i + 1) & mask;
        }
        int idx = push(o);
        slotKey[i] = o;
        slotVal[i] = idx;
        if (nused == used.length) used = Arrays.copyOf(used, nused * 2);
        used[nused++] = i;
        return idx;
    }

    private int push(Object o) {
        if (nrefs == refs.length) refs = Arrays.copyOf(refs, nrefs * 2);
        refs[nrefs] = o;
        return nrefs++;
    }

    private void rehash() {
        Object[] ok = slotKey;
        int[] ov = slotVal;
        int cap = ok.length * 2;
        slotKey = new Object[cap];
        slotVal = new int[cap];
        int[] nu = new int[Math.max(used.length, cap / 2)];
        int n = 0;
        for (int j = 0; j < nused; j++) {
            int s = used[j];
            Object k = ok[s];
            int i = mix(k instanceof String ? k.hashCode() : System.identityHashCode(k)) & (cap - 1);
            while (slotKey[i] != null) i = (i + 1) & (cap - 1);
            slotKey[i] = k;
            slotVal[i] = ov[s];
            nu[n++] = i;
        }
        used = nu;
        nused = n;
    }

    private static int mix(int h) {
        return h ^ (h >>> 16);
    }

    /**
     * 命令 1 つの付帯情報（M3b-4.30d。以前の {@code RenderHints} の欄）。生成器が使い回し、命令を足す前に書く（{@link #add} は読むだけ）。
     * {@link MetaWords} がメタの語として直接書き、描く項目は語から欄へ写す。層の指定は錨に後から載せる（{@link #setLayer}）。
     * 欄は型の中に閉じ、書くのは下の書き口だけ（読むのは同じパッケージの {@link MetaWords} とテスト）。
     */
    public static final class Hints {
        private String parentId;
        private long parentKey;
        private String title;
        private float shadowBlur;
        private ShadowShape shadowShape;
        private ShaderGradient shaderGradient;
        private boolean pointerEventsNone;
        private int transitionDelayMs;
        private String transitionEasing;
        private String transitionProperty;
        private float skew;
        private boolean relativeOrigin;
        private String fontFamily;
        private com.nishiyu.enderframelib.core.paint.model.TextProps text;
        private com.nishiyu.enderframelib.core.paint.model.ItemFigure figure;
        private com.nishiyu.enderframelib.core.paint.model.ImageRepeat imageRepeat;
        private com.nishiyu.enderframelib.core.paint.model.ObjectPosition objectPosition;

        /** 全ての欄を既定値にする。 */
        public Hints clear() {
            parentId = null;
            parentKey = 0L;
            title = null;
            shadowBlur = 0f;
            shadowShape = null;
            shaderGradient = null;
            pointerEventsNone = false;
            transitionDelayMs = 0;
            transitionEasing = null;
            transitionProperty = null;
            skew = 0f;
            relativeOrigin = false;
            fontFamily = null;
            text = null;
            figure = null;
            imageRepeat = null;
            objectPosition = null;
            return this;
        }

        /** 変形・不透明度を引き継ぐ親の錨の ID と鍵（無ければ null と 0。鍵は ID から求め直さないので、求めた値を渡す）。 */
        public Hints parent(String id, long key) { parentId = id; parentKey = key; return this; }
        /** ツールチップの文（{@code title} / {@code data-tooltip}。無ければ null）。 */
        public Hints title(String v) { title = v; return this; }
        /** ぼかした外側の影の部品のぼかし半径（0 なら影の部品ではない）と影の形（無ければ null）。 */
        public Hints shadow(float blur, ShadowShape shape) { shadowBlur = blur; shadowShape = shape; return this; }
        /** シェーダーで描くグラデーションの 1 区間（無ければ null）。 */
        public Hints shaderGradient(ShaderGradient v) { shaderGradient = v; return this; }
        /** 算出値の {@code pointer-events: none}。 */
        public Hints pointerEventsNone(boolean v) { pointerEventsNone = v; return this; }
        /** {@code transition-delay}・{@code transition-timing-function}（既定なら null）・{@code transition-property}（{@code all} なら null）。 */
        public Hints transition(int delayMs, String easing, String property) {
            transitionDelayMs = delayMs;
            transitionEasing = easing;
            transitionProperty = property;
            return this;
        }
        /** 錨の静的な skewX（度）。 */
        public Hints skew(float degrees) { skew = degrees; return this; }
        /** 節の錨が自分の位置に原点を移す座標空間を作るか（親相対）。 */
        public Hints relativeOrigin(boolean v) { relativeOrigin = v; return this; }
        /** {@code font-family} の解決用文字列（無ければ null）。 */
        public Hints fontFamily(String v) { fontFamily = v; return this; }
        /** 文字の型付きの指定（太さ・斜体・字間・飾り・影・縁取り。既定値なら null にする）。 */
        public Hints text(com.nishiyu.enderframelib.core.paint.model.TextProps v) { text = v == null || v.isDefault() ? null : v; return this; }
        /** 項目の箱に相対の部品の図形（無ければ null。M9-3C ②）。 */
        public Hints figure(com.nishiyu.enderframelib.core.paint.model.ItemFigure v) { figure = v; return this; }
        /** 画像を格子に並べた 1 枚として描く（無ければ null。M9-3B）。 */
        public Hints imageRepeat(com.nishiyu.enderframelib.core.paint.model.ImageRepeat v) { imageRepeat = v; return this; }
        /** 画像・キャンバス・動画の中身の置き場所（初期値なら null。M9-3B ②）。 */
        public Hints objectPosition(com.nishiyu.enderframelib.core.paint.model.ObjectPosition v) { objectPosition = v; return this; }

        /** 影の形と（{@code gradientToo} なら）グラデーションを {@code (dx, dy)} だけずらす（命令の座標を原点からにするとき）。 */
        public Hints shift(float dx, float dy, boolean gradientToo) {
            if (shadowShape != null) shadowShape = shadowShape.offset(dx, dy);
            if (gradientToo && shaderGradient != null) shaderGradient = shaderGradient.offset(dx, dy);
            return this;
        }

        String parentId() { return parentId; }
        long parentKey() { return parentKey; }
        String title() { return title; }
        float shadowBlur() { return shadowBlur; }
        ShadowShape shadowShape() { return shadowShape; }
        ShaderGradient shaderGradient() { return shaderGradient; }
        boolean pointerEventsNone() { return pointerEventsNone; }
        int transitionDelayMs() { return transitionDelayMs; }
        String transitionEasing() { return transitionEasing; }
        String transitionProperty() { return transitionProperty; }
        float skew() { return skew; }
        boolean relativeOrigin() { return relativeOrigin; }
        String fontFamily() { return fontFamily; }
        com.nishiyu.enderframelib.core.paint.model.TextProps text() { return text; }
        com.nishiyu.enderframelib.core.paint.model.ItemFigure figure() { return figure; }
        com.nishiyu.enderframelib.core.paint.model.ImageRepeat imageRepeat() { return imageRepeat; }
        com.nishiyu.enderframelib.core.paint.model.ObjectPosition objectPosition() { return objectPosition; }

        /** {@code o}（null なら空）の欄を写す。 */
        void copyFrom(Hints o) {
            if (o == null) {
                clear();
                return;
            }
            parentId = o.parentId;
            parentKey = o.parentKey;
            title = o.title;
            shadowBlur = o.shadowBlur;
            shadowShape = o.shadowShape;
            shaderGradient = o.shaderGradient;
            pointerEventsNone = o.pointerEventsNone;
            transitionDelayMs = o.transitionDelayMs;
            transitionEasing = o.transitionEasing;
            transitionProperty = o.transitionProperty;
            skew = o.skew;
            relativeOrigin = o.relativeOrigin;
            fontFamily = o.fontFamily;
            text = o.text;
            figure = o.figure;
            imageRepeat = o.imageRepeat;
            objectPosition = o.objectPosition;
        }

        /**
         * {@code o}（null なら空）と同じ語になるか（文字列は値、影の形・グラデーションは参照の表と同じく同一性、float はビットで比べる。
         * 空どうしは同じ）。
         */
        boolean sameAs(Hints o) {
            boolean e = isEmpty();
            if (o == null || o.isEmpty() || e) return e && (o == null || o.isEmpty());
            return parentKey == o.parentKey && java.util.Objects.equals(parentId, o.parentId) && java.util.Objects.equals(title, o.title)
                    && Float.floatToRawIntBits(shadowBlur) == Float.floatToRawIntBits(o.shadowBlur) && shadowShape == o.shadowShape
                    && shaderGradient == o.shaderGradient && pointerEventsNone == o.pointerEventsNone
                    && transitionDelayMs == o.transitionDelayMs && java.util.Objects.equals(transitionEasing, o.transitionEasing)
                    && java.util.Objects.equals(transitionProperty, o.transitionProperty)
                    && Float.floatToRawIntBits(skew) == Float.floatToRawIntBits(o.skew) && relativeOrigin == o.relativeOrigin
                    && java.util.Objects.equals(fontFamily, o.fontFamily) && java.util.Objects.equals(text, o.text) && figure == o.figure
                    && java.util.Objects.equals(imageRepeat, o.imageRepeat) && java.util.Objects.equals(objectPosition, o.objectPosition);
        }

        /** 全ての欄が既定値か（float は値で比べ、-0 も既定値とみなす。空の付帯情報は語を持たない）。 */
        public boolean isEmpty() {
            return parentId == null && parentKey == 0L && title == null && shadowBlur == 0f && shadowShape == null && shaderGradient == null
                    && !pointerEventsNone && transitionDelayMs == 0 && transitionEasing == null && transitionProperty == null && skew == 0f
                    && !relativeOrigin && fontFamily == null && text == null && figure == null && imageRepeat == null
                    && objectPosition == null;
        }
    }
}
