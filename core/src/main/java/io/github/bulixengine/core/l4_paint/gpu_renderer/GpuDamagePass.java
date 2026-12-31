package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuLayerSink;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;

import java.util.List;

/**
 * GPU の描画器の描き直す範囲（BX-275。計画書 §1.14 決定 BQ）: 走査が描き直す範囲を決めた時点で主の描画先を開き（{@link #open}）、範囲で描くフレームは
 * 主の描画先と層へのパスの全てに範囲の鋏を掛ける（{@link #limit}）。範囲の外の画素は前のフレームのまま残し、範囲の中は塗りの色で消してから描く
 * （以前は毎フレーム全面を消して描いた。動く部品が小さくても面の全体の画素を描いていた）。
 *
 * <p>鋏は互いに重ならない矩形の列（{@code {x, y, 幅, 高さ}} を 1 つ以上。{@link ScissorSet}。BX-276: 範囲を動く部品ごとの塊に分け、1 つの外接矩形の
 * 間の止まった画素を描かない。装置は描く命令を矩形ごとに繰り返す）。null は全面、長さ 0 は空（このパスでは何も描かない）。</p>
 *
 * <p>層（グループ・マスク）の鋏は親の鋏の矩形を 2 px 広げたもの（重ねるときに読む所より外まで塗る。{@code GpuLayerBoundsTest} の規則。広げて重なった
 * 矩形は合わせる。層は自分の鋏で消すので、合わせて広がっても前の画素の上へは描かない）。画素を外へ広げる効果（フィルター・背景のフィルター）の層と
 * 保持するスクロール層は全面に描く（範囲の外の画素も読む・後のフレームで使う）。1 フレームの間だけ使い、スレッドセーフではない。</p>
 */
final class GpuDamagePass implements SceneRasterizer.OverTarget {
    private static final int LAYER_MARGIN = 2;
    private static final int[] EMPTY = new int[0];

    private final GpuRenderBackend gpu;
    private boolean keeps;
    private int[] main;

    GpuDamagePass(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    /** フレームを始める（{@code keepsPixels}: 前に描き終えた画素がこのフレームの入力でも使える）。主の描画先はまだ開かない。 */
    void beginFrame(boolean keepsPixels) {
        keeps = keepsPixels;
        main = null;
    }

    @Override
    public boolean keepsPixels() { return keeps; }

    @Override
    public void open(int[] scissor) {
        main = scissor == null ? null : scissor.clone();
        gpu.openMain();
    }

    /** 主の描画先の鋏（null = 全面）。 */
    int[] main() { return main; }

    /** 今の描画先の鋏（主は描き直す範囲、層は層の鋏。null = 全面）。 */
    int[] current() {
        return gpu.layerStack.isEmpty() ? main : gpu.layerStack.get(gpu.layerStack.size() - 1).scissor;
    }

    /** 今の描画先の中で開くグループの層の鋏（フィルター {@code filters}・背景のフィルター {@code extras} の層は全面）。 */
    int[] layer(List<FilterOp> filters, GpuLayerSink.GroupExtras extras) {
        int[] parent = current();
        boolean spreads = (filters != null && !filters.isEmpty()) || (extras != null && extras.backdrop() != null && !extras.backdrop().isEmpty());
        if (parent == null || spreads) return null;
        return ScissorSet.grow(parent, LAYER_MARGIN, gpu.viewW, gpu.viewH);
    }

    /** 鋏 {@code s} が空か（このパスでは何も描かない。null は全面で空ではない）。 */
    static boolean isEmpty(int[] s) { return s != null && s.length == 0; }

    /** 描画先 {@code target} へのパスが望む鋏 {@code wanted}（矩形 1 つか null = 全面）を、描画先の鋏に収める（描くものが無ければ空。{@link #isEmpty}）。 */
    int[] limit(GpuTexture target, int[] wanted) {
        if (target == gpu.colorTarget()) return limit(wanted, main);
        for (int i = gpu.layerStack.size() - 1; i >= 0; i--) {
            GpuRenderBackend.Entry e = gpu.layerStack.get(i);
            if (e.layer == target) return limit(wanted, e.scissor);
        }
        return wanted;
    }

    /** パスが望む鋏 {@code wanted}（矩形 1 つか null = 全面）を、描画先の鋏 {@code bound}（矩形の列か null = 全面）に収める（交わらなければ空）。 */
    static int[] limit(int[] wanted, int[] bound) {
        if (bound == null) return wanted;
        if (wanted == null) return bound;
        int[] s = ScissorSet.intersect(bound, wanted);
        return s.length == 0 ? EMPTY : s;
    }
}
