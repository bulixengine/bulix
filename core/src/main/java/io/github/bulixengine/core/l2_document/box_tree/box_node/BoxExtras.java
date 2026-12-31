package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterReads;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.box_tree.box_types.PopoverLink;
import io.github.bulixengine.core.l2_document.box_tree.box_types.RememberedScroll;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.svg.SvgReference;

/**
 * 箱の希少な入力（BX-312C）。置換要素・リスト項目・表のセルと列・ポップオーバー・{@code ::first-line}・{@code ::backdrop}・覚えたスクロール量・背景の画像の大きさの
 * ように、一部の箱だけが持つ欄を 1 つの不変の値に集めたもの。どれも持たない箱（大半の箱）は共有の {@link #NONE} を指すので、箱ごとの欄は
 * この参照 1 つで済む。
 *
 * <p>比べるときは参照（{@code ==}）で比べる。{@code BoxTreeCompiler} は欄が全て前回と同じ参照なら前回の値をそのまま使う（{@link #of}）ので、
 * 箱の使い回しの判定は {@code extras == prev.extras} の 1 つで済む。{@code equals} は記録の既定（欄ごとの {@code equals}）のままで、
 * 照合には使わない。</p>
 *
 * @param replaced     置換要素・部品なら大きさを決める入力の写し（{@link ReplacedInput}。それ以外は null）
 * @param marker       リスト項目の {@code ::marker} の箱（{@code MarkerBoxes}。無ければ null）
 * @param ordinal      マーカーの箱なら組んだ番号（番号に依らなければ {@link MarkerRules#NO_ORDINAL}）
 * @param span         表のセルの {@code colspan} / {@code rowspan}・列の {@code span} の属性の写し（{@link TableBoxes#spanOf}。それ以外は 0）
 * @param popover      ポップオーバーの呼び出し元・ポップオーバー自身なら属性の写し（{@link PopoverLink}。それ以外は null）
 * @param firstLine    ブロックコンテナの {@code ::first-line} のスタイル（無ければ null）
 * @param firstLetter  ブロックコンテナの {@code ::first-letter} のスタイル（最初の文字を持つ箱から継承。無ければ null。{@link FirstLetterBoxes}。BX-345）
 * @param backdrop     Top Layer に入れる要素の {@code ::backdrop} のスタイル（描画だけが読む。無ければ null）
 * @param topLayer     Top Layer の表示順の番号（対話状態が振る。入っていなければ 0。大きいほど前面。描画と当たり判定だけが読む。BX-313A）
 * @param anchorScroll 流れの外の箱のアンカーの覚えたスクロール量（{@link RememberedScroll}。無ければ null）
 * @param images       背景・マスクの層が引く画像の固有の画素数の写し（{@link LayerImages}。描画だけが読む。無ければ null。BX-323B）
 * @param clip         {@code clip-path: url(#id)} が指す文書の中の {@code <clipPath>} の写し（{@link SvgReference}。シーンだけが読む。参照でない・
 *                     {@code <clipPath>} でなければ null。BX-323B ②）
 * @param lineBasis    書字方向の根（{@link BoxNode#orthogonal}）の行の軸の、初期包含ブロックの寸法。親のブロックの寸法が決まらないとき、レイアウトが
 *                     行の長さに使う（CSS Writing Modes 4 §7.3）。親の制約に現れない値なので、箱の入力として持つ（BX-399B。根でなければ 0）
 * @param reads        生成内容の箱なら、読んだ番号と引用符の深さ（{@link CounterReads}。箱の木の組み立てだけが読む。無ければ null。BX-412）
 */
public record BoxExtras(ReplacedInput replaced, BoxNode marker, int ordinal, int span, PopoverLink popover, Style firstLine,
                        Style firstLetter, Style backdrop, int topLayer, RememberedScroll anchorScroll, LayerImages images, SvgReference clip,
                        float lineBasis, CounterReads reads) {
    /** どの希少な入力も持たない箱（全ての箱が共有する）。 */
    public static final BoxExtras NONE = new BoxExtras(null, null, MarkerRules.NO_ORDINAL, 0, null, null, null, null, 0, null, null, null, 0, null);

    /**
     * マーカーの箱の番号と、{@code content} が読んだ値を持つ値（{@code MarkerBoxes}）。どちらも前回の値 {@code prev} と同じなら {@code prev}、どちらも
     * 無ければ {@link #NONE}。
     */
    public static BoxExtras marker(int ordinal, CounterReads reads, BoxExtras prev) {
        if (prev != null && prev.ordinal == ordinal && prev.reads == reads) return prev;
        return ordinal == MarkerRules.NO_ORDINAL && reads == null ? NONE
                : new BoxExtras(null, null, ordinal, 0, null, null, null, null, 0, null, null, null, 0, reads);
    }

    /** 置換要素の入力だけを持つ値（画像のマーカーの使い捨ての {@code img}。{@code MarkerBoxes}）。 */
    public static BoxExtras replaced(ReplacedInput replaced) {
        return replaced == null ? NONE : new BoxExtras(replaced, null, MarkerRules.NO_ORDINAL, 0, null, null, null, null, 0, null, null, null, 0, null);
    }

    /** 背景の層の画像の写しだけを持つ値（{@code ::first-letter} の箱と、描く側が足す {@code ::first-line} の背景の箱。無ければ {@link #NONE}）。 */
    static BoxExtras images(LayerImages images) {
        return images == null ? NONE : new BoxExtras(null, null, MarkerRules.NO_ORDINAL, 0, null, null, null, null, 0, null, images, null, 0, null);
    }

    /**
     * 欄から値を作る。全ての欄が {@code prev} と同じ参照（数は同じ値）なら {@code prev}、どれも持たないなら {@link #NONE}（確保しない）。
     */
    public static BoxExtras of(ReplacedInput replaced, BoxNode marker, int ordinal, int span, PopoverLink popover, Style firstLine, Style firstLetter,
                        Style backdrop,
                        int topLayer, RememberedScroll anchorScroll, LayerImages images, SvgReference clip, float lineBasis, CounterReads reads,
                        BoxExtras prev) {
        if (prev != null && prev.replaced == replaced && prev.marker == marker && prev.ordinal == ordinal && prev.span == span
                && prev.popover == popover && prev.firstLine == firstLine && prev.firstLetter == firstLetter && prev.backdrop == backdrop && prev.topLayer == topLayer
                && prev.anchorScroll == anchorScroll && prev.images == images && prev.clip == clip
                && Float.compare(prev.lineBasis, lineBasis) == 0 && prev.reads == reads) {
            return prev;
        }
        if (replaced == null && marker == null && ordinal == MarkerRules.NO_ORDINAL && span == 0 && popover == null && firstLine == null && firstLetter == null
                && backdrop == null && topLayer == 0 && anchorScroll == null && images == null && clip == null
                && lineBasis == 0 && reads == null) {
            return NONE;
        }
        return new BoxExtras(replaced, marker, ordinal, span, popover, firstLine, firstLetter, backdrop, topLayer, anchorScroll, images, clip, lineBasis, reads);
    }

    /** マーカーの箱だけを替えた値（同じなら自分。レイアウトの入力の箱・番号の数え直しが使う）。 */
    BoxExtras withMarker(BoxNode m) {
        return m == marker ? this : of(replaced, m, ordinal, span, popover, firstLine, firstLetter, backdrop, topLayer, anchorScroll, images, clip,
                lineBasis, reads, null);
    }

    /** 読んだ番号だけを替えた値（{@code CounterPass}）。 */
    public BoxExtras withReads(CounterReads r) {
        return of(replaced, marker, ordinal, span, popover, firstLine, firstLetter, backdrop, topLayer, anchorScroll, images, clip, lineBasis, r, null);
    }
}
