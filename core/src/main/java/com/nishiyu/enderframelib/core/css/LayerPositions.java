package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code background-position}・{@code mask-position} の算出値（{@code <bg-position>#}。CSS Backgrounds 3 §3.6・CSS Values 4 §8.3）を、層ごとの
 * 横・縦の位置に 1 回だけ読んだ値（M9-3B）。1 つの軸は「始点か終点からのずれ」で、キーワードは割合に直す（{@code left}・{@code top} は始点から
 * 0%、{@code center} は 50%、{@code right}・{@code bottom} は終点から 0%）。ずれの長さは式のまま持ち（{@code %} は「配置領域 − 画像」に対して）、
 * 描くときに配置領域の寸法で解く。
 *
 * <p>何が壊れていたか: 以前は算出値を文字列のまま持ち、描画が層を組むたびに空白で区切り直し（プロセスに 1 つの表 {@code POSITION_CACHE} に
 * 覚えた）、ずれを {@code parseDim} で読み直していた。区切りが括弧を見ないので {@code calc(50% - 10px)} が 3 語に割れて 0 になり、
 * キーワードの大文字は位置にならなかった。</p>
 */
public final class LayerPositions {

    /** 1 つの軸の位置: 始点（{@code fromEnd} なら終点）から {@code offset} だけずらす。 */
    public record Axis(LengthResolver.CompiledLength offset, boolean fromEnd) {
        /** 余白 {@code free}（配置領域 − 画像。負もある）の中の、始点からのずれ（px）。 */
        public float resolve(float free, float vw, float vh, float fontPx, float rootFontPx) {
            float off = offset.paintPx(free, vw, vh, fontPx, rootFontPx);
            return fromEnd ? free - off : off;
        }
    }

    /** 1 層の位置。 */
    public record Position(Axis x, Axis y) {}

    private static final Axis START = new Axis(percent(0), false), CENTER = new Axis(percent(50), false), END = new Axis(percent(0), true);

    /** 初期値 {@code 0% 0%}（宣言の無い箱が読む）。 */
    public static final Position ORIGIN = new Position(START, START);

    /** 中央 {@code center}（グラデーションの {@code at} の既定。M9-3B ②）。 */
    public static final Position CENTERED = new Position(CENTER, CENTER);

    private static LengthResolver.CompiledLength percent(float p) {
        return new LengthResolver.CompiledLength(LengthResolver.Unit.PERCENT, p, p + "%");
    }

    private final String text;
    private final Position[] layers;

    private LayerPositions(String text, Position[] layers) {
        this.text = text;
        this.layers = layers;
    }

    /** 値を読む。null は null。読めない層は {@code 0% 0%}。 */
    public static LayerPositions parse(String value) {
        if (value == null) return null;
        List<Position> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (!words.isEmpty()) out.add(position(words));
        }
        if (out.isEmpty()) out.add(ORIGIN);
        return new LayerPositions(value, out.toArray(Position[]::new));
    }

    /** 1 層（1〜4 語）。 */
    static Position position(List<List<ComponentValue>> words) {
        int n = words.size();
        if (n == 1) {
            String k = keyword(words.getFirst());
            if ("top".equals(k) || "bottom".equals(k)) return new Position(CENTER, axis(words.getFirst()));
            return new Position(axis(words.getFirst()), CENTER);
        }
        if (n == 2) {
            List<ComponentValue> a = words.get(0), b = words.get(1);
            String ka = keyword(a), kb = keyword(b);
            // 縦のキーワードが先、または横のキーワードが後（top left・center left）なら入れ替える
            if ("top".equals(ka) || "bottom".equals(ka) || "left".equals(kb) || "right".equals(kb)) return new Position(axis(b), axis(a));
            return new Position(axis(a), axis(b));
        }
        if (n > 4) return ORIGIN;
        // 3〜4 語: 辺のキーワードとその後の長さ（left 10px top・right 5% bottom 3px）。center は残る軸へ
        Axis x = null, y = null;
        int centers = 0;
        for (int i = 0; i < n; i++) {
            String k = keyword(words.get(i));
            if (k == null) return ORIGIN;
            LengthResolver.CompiledLength off = null;
            if (i + 1 < n && keyword(words.get(i + 1)) == null) off = length(words.get(++i));
            switch (k) {
                case "left", "right" -> x = edge("right".equals(k), off);
                case "top", "bottom" -> y = edge("bottom".equals(k), off);
                case "center" -> centers++;
                default -> {
                    return ORIGIN;
                }
            }
        }
        if (centers > 0 && x == null) x = CENTER;
        if (centers > 0 && y == null) y = CENTER;
        return new Position(x == null ? CENTER : x, y == null ? CENTER : y);
    }

    private static Axis edge(boolean fromEnd, LengthResolver.CompiledLength off) {
        if (off == null) return fromEnd ? END : START;
        return new Axis(off, fromEnd);
    }

    /** 1 語の軸: キーワードか、始点からの長さ。 */
    private static Axis axis(List<ComponentValue> word) {
        String k = keyword(word);
        if (k == null) return new Axis(length(word), false);
        return switch (k) {
            case "right", "bottom" -> END;
            case "center" -> CENTER;
            default -> START;
        };
    }

    private static LengthResolver.CompiledLength length(List<ComponentValue> word) {
        return LengthResolver.compile(CssSyntax.serialize(word), word);
    }

    private static String keyword(List<ComponentValue> word) {
        CssSyntax.Token t = word.size() == 1 ? CssSyntax.tokenOf(word.getFirst()) : null;
        return t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    /** 層 {@code i} の位置（短いリストは繰り返す。CSS Backgrounds 3 §2.3）。値が null なら {@code 0% 0%}。 */
    public static Position at(LayerPositions l, int i) {
        return l == null ? ORIGIN : l.layers[i % l.layers.length];
    }

    /** 層の数。 */
    public int size() {
        return layers.length;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい（読んだ式は比べない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof LayerPositions l && text.equals(l.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
