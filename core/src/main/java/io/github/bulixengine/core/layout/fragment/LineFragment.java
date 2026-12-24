package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.text.BidiText;

import java.util.Arrays;

/**
 * インライン整形の 1 行（Engine v3 M2a・M2b-1）。座標は持ち主の内容ボックス基準。不変。
 *
 * @param baseline 行の上端からベースラインまで（文字片・原子はここへ揃える）
 * @param pieces   行に載った文字の断片（左から順）
 * @param atoms    行に置いたインライン水準の原子（{@code inline-block} など。{@code x} は行の左端、{@code y} は行の上端基準の
 *                 border-box の左上。無ければ空）
 * @param spans    行に載ったインライン要素の箱の、この行の分（背景・枠線を描く断片。入れ子は外側が先。無ければ空）
 * @param marks    右から左の片・ハイフン・物の無い行を終えた改行の印（{@link Marks}）。どれも無い行は null で、片も行も欄を増やさない（M8-6 ①②）
 */
public record LineFragment(float x, float y, float width, float height, float baseline, LinePiece[] pieces, PlacedFragment[] atoms,
                           Span[] spans, Marks marks) {

    /**
     * 行の印。{@code rtl} は片ごと、続けて原子ごとの、右から左の段（奇数の段）に置いたかの印（{@code pieces} の添字の後ろに {@code atoms} の添字が
     * 続く。どれも左から右なら null。行の中の並べ替えはレイアウトが済ませてある。{@link BidiLine}。M8-6 ①）。{@code hyphen} は {@code &shy;} の後ろで割った行の末に描く
     * ハイフン（{@code hyphenate-character}）で、片 {@code hyphenAt} の論理の順の末に描く（幅は片の幅に含む。無ければ null。M8-6 ②）。
     * {@code end} は文字の片も原子も無い行を終えた改行で、{@code <br>} の箱か、改行を保った文字の箱（改行は {@code endAt} 番目の文字）。載った物の
     * 無い行も、文書のどこの行かを自分で答える（編集のキャレットが空の行を数え直さない。載った物のある行と、改行で終わらない行は null。M6a-9）。
     */
    public record Marks(boolean[] rtl, String hyphen, int hyphenAt, BoxNode end, int endAt) {
        static Marks of(boolean[] rtl, String hyphen, int hyphenAt, BoxNode end, int endAt) {
            return rtl == null && hyphen == null && end == null ? null : new Marks(rtl, hyphen, hyphen == null ? -1 : hyphenAt, end, end == null ? -1 : endAt);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Marks m && Arrays.equals(m.rtl, rtl) && java.util.Objects.equals(m.hyphen, hyphen) && m.hyphenAt == hyphenAt
                    && m.end == end && m.endAt == endAt;
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(rtl) * 31 + hyphenAt;
        }
    }

    static final PlacedFragment[] NO_ATOMS = new PlacedFragment[0];
    static final Span[] NO_SPANS = new Span[0];

    /**
     * インライン要素 {@code box} の、この行の分の border-box（CSS 2.2 §10.6.1: 縦は行の高さでなく自分の書体の内容領域に上下の
     * padding と border を足した範囲）。{@code x} は行の左端・{@code y} は行の上端基準。{@code startEdge} / {@code endEdge} は
     * 箱の開始端（左の border・padding）・終了端（右）を持つか（行をまたぐ箱は最初の行だけが開始端、最後の行だけが終了端。
     * {@code box-decoration-break: slice}）。{@code baseline} は上端から自分のベースラインまで。
     */
    public record Span(BoxNode box, float x, float y, float width, float height, float baseline, boolean startEdge, boolean endEdge) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Span p && p.box == box && Float.compare(p.x, x) == 0 && Float.compare(p.y, y) == 0
                    && Float.compare(p.width, width) == 0 && Float.compare(p.height, height) == 0
                    && Float.compare(p.baseline, baseline) == 0 && p.startEdge == startEdge && p.endEdge == endEdge;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(box) * 31 + Float.floatToIntBits(x);
        }
    }

    /** 片 {@code i}（片の数を足した番号なら原子）を右から左の段（奇数の段）に置いたか（描画は文字を逆順・対の括弧を反転して描く）。 */
    public boolean rtl(int i) {
        return marks != null && marks.rtl != null && marks.rtl[i];
    }

    /** 片 {@code i} の末に描くハイフン（無ければ null）。 */
    public String hyphen(int i) {
        return marks != null && marks.hyphenAt == i ? marks.hyphen : null;
    }

    /**
     * 片 {@code i} の描く順の文字列（右から左の片は逆順・対の括弧を反転。書式文字を除く。ハイフンは論理の順の末で、右から左の片は左の端）。
     * {@code logical} は片の論理の順の文字列。
     */
    public String visual(int i, String logical) {
        String h = hyphen(i);
        String v = BidiText.visualRun(logical, rtl(i));
        return h == null ? v : rtl(i) ? BidiText.visualRun(h, true) + v : v + h;
    }

    /** 位置だけを変えた行（段組の列へ移す）。 */
    LineFragment at(float x, float y) {
        return new LineFragment(x, y, width, height, baseline, pieces, atoms, spans, marks);
    }

    /** 位置・寸法・断片が同じか（全再計算との一致の比較用。原子は位置と大きさだけ比べ、中身は呼び出し側が辿る）。 */
    public boolean sameAs(LineFragment o) {
        if (Float.compare(x, o.x) != 0 || Float.compare(y, o.y) != 0 || Float.compare(width, o.width) != 0
                || Float.compare(height, o.height) != 0 || Float.compare(baseline, o.baseline) != 0
                || !Arrays.equals(pieces, o.pieces) || !Arrays.equals(spans, o.spans) || !java.util.Objects.equals(marks, o.marks)
                || atoms.length != o.atoms.length) return false;
        for (int i = 0; i < atoms.length; i++) {
            PlacedFragment a = atoms[i], b = o.atoms[i];
            if (Float.compare(a.x(), b.x()) != 0 || Float.compare(a.y(), b.y()) != 0
                    || Float.compare(a.frag().width, b.frag().width) != 0 || Float.compare(a.frag().height, b.frag().height) != 0) return false;
        }
        return true;
    }
}
