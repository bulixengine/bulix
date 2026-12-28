package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChunk;
import io.github.bulixengine.core.css.Style;

/**
 * ブロックの流れの塊に入るときの状態のうち、塊の結果を決めるもの（{@link FlowChunk#input}。塊の鍵の、箱と制約の外の分。M8-24）。前の塊までの流れは
 * ここを通してだけ効くので、前の行を編集しても、出る状態（{@link FlowExit}）が同じなら後ろの塊は同じ参照のまま使える。
 *
 * <ul>
 *   <li>{@code started}・{@code cleared}・{@code collapseTop}・{@code pos}・{@code neg}: 流れの箱が始まっているか・{@link ChunkBuilder#cleared}・親が先頭の余白を子と相殺するか（始まっていれば
 *       false）・続く余白。</li>
 *   <li>{@code reach}・{@code floats}: 塊が float を見た最も上の位置（塊の原点から。見なければ +∞）と、そこから下に残る前の float。上で終わった
 *       float は結果に効かないので鍵に入れない。</li>
 *   <li>{@code container}: 行の書式（容器のスタイル）。行の無い塊は null。{@code first} は容器の最初の行を含み得る塊か（字下げ・
 *       {@code firstLine} = {@code ::first-line}）で、行の無い塊は false。</li>
 *   <li>{@code behind}: 塊の前の中身（行に入るかを決める流れの外の箱が無い塊は読まないので null）。</li>
 *   <li>{@code passed}: 塊の前に終わった float と、親の中の塊の深さ（{@link Passed}。{@code clear} を持つ高さの無い箱が無い塊は null）。</li>
 *   <li>{@code marker}: まだ揃える行の無い外側のマーカー（{@code central} はベースラインの種類）。</li>
 *   <li>{@code breaks}: float を送る器の切れ目（塊の原点から。float を置かない塊は null）。</li>
 *   <li>{@code span}: 塊にまとめた子の範囲（箱の塊 1 つの全部なら null）。</li>
 * </ul>
 */
record FlowEntry(boolean started, boolean cleared, boolean collapseTop, float pos, float neg, float reach, Floats.Space floats, Style container, boolean first,
                 Style firstLine, Behind behind, Passed passed, LayoutFragment marker, boolean central, Floats.Breaks breaks, FlowSpans.Span span) implements ChunkInput {
    /**
     * 塊の前の最後の中身: 無い・無いが float はあった・行の中身・流れの中のブロック。流れの外の箱と float が、行と同じ匿名の箱に入るかを決める（Chrome と同じ）:
     * 行の中身の後ろのものは入り、最初の中身より前のものは、行の中身が続けば入り、ブロックの後ろで行の中身より前のものは、行の中身のすぐ前の流れの外の箱
     * 1 つだけが入る。
     */
    enum Behind { START, FLOAT, INLINE, BLOCK }

    /**
     * 親の border の上端から測った、塊の前の左・右の float の下端と、塊の原点の深さ。{@code clear} を持つ高さの無い箱は、float を越えて止まったかを、
     * 前の兄弟の高さを数えずに、親の上端に続く余白を足した位置で比べる（{@link ChunkBuilder#add}）。比べた値 {@code limit} より大きい値は、どれだけ大きくても答えが
     * 同じなので、そこで切る: 深い所の塊は、上の行の高さが変わっても同じ。
     */
    record Passed(float limit, float left, float right, float depth) {
        static Passed of(float limit, Floats.Space before, float insetT, float depth) {
            return new Passed(limit, Math.min(before.leftEnd() + insetT, limit), Math.min(before.rightEnd() + insetT, limit), Math.min(depth, limit));
        }

        boolean same(Floats.Space before, float insetT, float d) {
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
