package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.ChunkInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.FlowSpan;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatBreaks;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;

/**
 * ブロックの流れの塊に入るときの状態のうち、塊の結果を決めるもの（{@link FlowChunk#input}。塊の鍵の、箱と制約の外の分。BX-369）。前の塊までの流れは
 * ここを通してだけ効くので、前の行を編集しても、出る状態（{@link FlowExit}）が同じなら後ろの塊は同じ参照のまま使える。
 *
 * <ul>
 *   <li>{@code state}: 6 つの入力を詰めた印（{@link #STARTED} から {@link #BEHIND} まで。{@link #read} が読んだ印だけを残す）。1 つの整数で比べるが、入力の数が
 *       減ったわけではない（番人の表 {@code key-inputs.txt} も 1 つずつ数える。BX-399E）。</li>
 *   <li>{@code pos}・{@code neg}: 続く余白。</li>
 *   <li>{@code reach}・{@code floats}: 塊が float を見た最も上の位置（塊の原点から。見なければ +∞）と、そこから下に残る前の float。上で終わった
 *       float は結果に効かないので鍵に入れない。</li>
 *   <li>{@code container}: 行の書式（容器のスタイル）。行の無い塊は null。{@code firstLine} は容器の最初の行を含み得る塊の
 *       {@code ::first-line}（ほかは null）。</li>
 *   <li>{@code passed}: 塊の前に終わった float と、親の中の塊の深さ（{@link Passed}。{@code clear} を持つ高さの無い箱が無い塊は null）。</li>
 *   <li>{@code marker}: まだ揃える行の無い外側のマーカー。</li>
 *   <li>{@code breaks}: float を送る器の切れ目（塊の原点から。float を置かない塊は null）。</li>
 *   <li>{@code span}: 塊にまとめた子の範囲（箱の塊 1 つの全部なら null）。</li>
 * </ul>
 *
 * <p>将来の鍵（BX-343 の ruby の注記）: 塊の最初の行の上に出る注記は、前の兄弟の下の余りに入れてから行を押し下げる。その余りは前の塊が決めるので、塊に入る
 * 状態と出る状態（{@link FlowExit}）に足す（LayoutNG の {@code BlockStartAnnotationSpace} と同じ入力。箱の境では {@code ConstraintSpace} にも要る）。</p>
 */
public record FlowEntry(int state, float pos, float neg, float reach, FloatSpace floats, Style container, Style firstLine, Passed passed, LayoutFragment marker,
                 FloatBreaks breaks, FlowSpan span) implements ChunkInput {
    /** 流れの箱が始まっている。 */
    public static final int STARTED = 1;
    /** 続く余白が、float を越えて止まった箱のもの（{@code ChunkBuilder#cleared}）。 */
    public static final int CLEARED = 1 << 1;
    /** 親が先頭の余白を子と相殺する（流れの箱が始まっていれば付けない）。 */
    public static final int COLLAPSE_TOP = 1 << 2;
    /** 容器の最初の行を含み得る塊（字下げ・{@code ::first-line}）。行の無い塊は読まない。 */
    public static final int FIRST = 1 << 3;
    /** {@code marker} と揃える行の主なベースラインが中央。マーカーの無い塊は読まない。 */
    public static final int CENTRAL = 1 << 4;
    /** 塊の前の中身（{@link Behind} の番号 + 1。3 ビット）。行に入るかを決める流れの外の箱が無い塊は読まない（0）。 */
    static final int BEHIND = 7 << 5;

    /** 塊が読む印: {@code lines} は行があるか、{@code marked} はマーカーがあるか、{@code asked} は塊の前の中身を見たか。 */
    public static int read(boolean lines, boolean marked, boolean asked) {
        return STARTED | CLEARED | COLLAPSE_TOP | (lines ? FIRST : 0) | (marked ? CENTRAL : 0) | (asked ? BEHIND : 0);
    }

    /** 塊の前の中身を見た塊か。 */
    public boolean asked() {
        return (state & BEHIND) != 0;
    }

    /**
     * 塊の前の最後の中身: 無い・無いが float はあった・行の中身・流れの中のブロック。流れの外の箱と float が、行と同じ匿名の箱に入るかを決める（Chrome と同じ）:
     * 行の中身の後ろのものは入り、最初の中身より前のものは、行の中身が続けば入り、ブロックの後ろで行の中身より前のものは、行の中身のすぐ前の流れの外の箱
     * 1 つだけが入る。
     */
    public enum Behind {
        START, FLOAT, INLINE, BLOCK;

        /** {@link FlowEntry#BEHIND} の所に詰めた値。 */
        public int bits() {
            return ordinal() + 1 << 5;
        }
    }

    /**
     * 親の border の上端から測った、塊の前の左・右の float の下端と、塊の原点の深さ。{@code clear} を持つ高さの無い箱は、float を越えて止まったかを、
     * 前の兄弟の高さを数えずに、親の上端に続く余白を足した位置で比べる（{@code ChunkBuilder#add}）。比べた値 {@code limit} より大きい値は、どれだけ大きくても答えが
     * 同じなので、そこで切る: 深い所の塊は、上の行の高さが変わっても同じ。
     */
    public record Passed(float limit, float left, float right, float depth) {
        public static Passed of(float limit, FloatSpace before, float insetT, float depth) {
            return new Passed(limit, Math.min(before.leftEnd() + insetT, limit), Math.min(before.rightEnd() + insetT, limit), Math.min(depth, limit));
        }

        public boolean same(FloatSpace before, float insetT, float d) {
            return Float.compare(left, Math.min(before.leftEnd() + insetT, limit)) == 0 && Float.compare(right, Math.min(before.rightEnd() + insetT, limit)) == 0
                    && Float.compare(depth, Math.min(d, limit)) == 0;
        }
    }

    @Override
    public int runCount() {
        return span == null ? 1 : span.sources();
    }

    @Override
    public BoxChunk source(int i) {
        return span.source(i);
    }

    @Override
    public int outerCount() {
        return span == null ? 0 : span.outer().length;
    }

    @Override
    public BoxChunk outer(int i) {
        return span.outer()[i];
    }
}
