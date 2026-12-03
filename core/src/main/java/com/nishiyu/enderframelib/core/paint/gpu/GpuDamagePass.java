package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.port.GpuLayerSink;
import com.nishiyu.enderframelib.core.paint.software.SceneRasterizer;

import java.util.List;

/**
 * GPU の描画器の描き直す範囲（M3e-7。計画書 §1.14 決定 BQ）: 走査が描き直す範囲を決めた時点で主の描画先を開き（{@link #open}）、範囲で描くフレームは
 * 主の描画先と層へのパスの全てに範囲の鋏を掛ける（{@link #limit}）。範囲の外の画素は前のフレームのまま残し、範囲の中は塗りの色で消してから描く
 * （以前は毎フレーム全面を消して描いた。動く部品が小さくても面の全体の画素を描いていた）。
 *
 * <p>層（グループ・マスク）の鋏は親の鋏を 2 px 広げたもの（重ねるときに読む所より外まで塗る。{@code GpuLayerBoundsTest} の規則）。画素を外へ広げる
 * 効果（フィルター・背景のフィルター）の層と保持するスクロール層は全面に描く（範囲の外の画素も読む・後のフレームで使う）。鋏は {@code {x, y, 幅, 高さ}}
 * （null = 全面）。1 フレームの間だけ使い、スレッドセーフではない。</p>
 */
final class GpuDamagePass implements SceneRasterizer.OverTarget {
    private static final int LAYER_MARGIN = 2;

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
    public void open(int[] region) {
        main = region == null ? null : new int[]{region[0], region[1], region[2] - region[0], region[3] - region[1]};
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
        int m = LAYER_MARGIN;
        return limit(new int[]{parent[0] - m, parent[1] - m, parent[2] + 2 * m, parent[3] + 2 * m}, new int[]{0, 0, gpu.width, gpu.height});
    }

    /** 鋏 {@code s} が空か（このパスでは何も描かない。null は全面で空ではない）。 */
    static boolean isEmpty(int[] s) { return s != null && (s[2] <= 0 || s[3] <= 0); }

    /** 描画先 {@code target} へのパスが望む鋏 {@code wanted}（null = 全面）を、描画先の鋏に収める（描くものが無ければ空の鋏。{@link #isEmpty}）。 */
    int[] limit(GpuTexture target, int[] wanted) {
        if (target == gpu.colorTarget()) return limit(wanted, main);
        for (int i = gpu.layerStack.size() - 1; i >= 0; i--) {
            GpuRenderBackend.Entry e = gpu.layerStack.get(i);
            if (e.layer == target) return limit(wanted, e.scissor);
        }
        return wanted;
    }

    /** パスが望む鋏 {@code wanted}（null = 全面）を、描画先の鋏 {@code bound}（null = 全面）に収める（交わらなければ空の鋏）。 */
    static int[] limit(int[] wanted, int[] bound) {
        if (bound == null) return wanted;
        if (wanted == null) return bound;
        int x0 = Math.max(wanted[0], bound[0]), y0 = Math.max(wanted[1], bound[1]);
        int x1 = Math.min(wanted[0] + wanted[2], bound[0] + bound[2]), y1 = Math.min(wanted[1] + wanted[3], bound[1] + bound[3]);
        return new int[]{x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0)};
    }
}
