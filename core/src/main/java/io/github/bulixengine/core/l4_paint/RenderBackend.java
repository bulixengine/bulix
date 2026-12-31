package io.github.bulixengine.core.l4_paint;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import java.io.IOException;
import java.nio.file.Path;

/**
 * 1 つのフレームの値（{@link RenderFrame}）を画素にする描画バックエンドの共通口（BX-205。計画書 §1.6 決定 V）。
 * Minecraft に依存しない実装として、CPU の {@code SoftwareRenderBackend} と
 * GPU の {@code GpuRenderBackend}（装置の実装の面の上。OpenGL・Vulkan）がある。呼び出し側は実装を差し替えるだけでよい。
 *
 * <p>同じインスタンスで {@link #render} を繰り返すと、補間（{@code transition} / {@code @keyframes}）の状態を保ったまま
 * 次のフレームを描く。スレッドセーフではない（GPU 版は作ったスレッドからだけ呼ぶ）。
 */
public interface RenderBackend extends AutoCloseable {

    /**
     * 描く前に、前に描いたフレームから描き直す範囲を求める（範囲を求めない描画器は全面）。描き直しが要るなら（{@link PreparedFrame#needsRepaint}）
     * 返した値をそのまま {@link #render(PreparedFrame)} に渡す。要らなければ描かずに前の画素を使ってよい（前の画素を持ち続ける描画先のホスト）。
     * 比べる相手はここで 1 度だけ進める。範囲はシーンの違い・塗りの色・利用者の平行移動と、シーンの外で変わるもの（補間・外の事情・重ね描き）から。
     */
    default PreparedFrame prepare(RenderFrame frame) {
        return PreparedFrame.full(frame);
    }

    /** 準備したフレームを描く（描画先を塗り直し、時刻 {@code frame.nowMs()} の見た目で描く。最後に準備した値でなければ全面）。 */
    void render(PreparedFrame frame);

    /** 準備して描く（範囲を求めて描く。描き直しが要らなくても描く）。 */
    default void render(RenderFrame frame) {
        render(prepare(frame));
    }

    /**
     * 直近のフレームの画素（事前乗算の ARGB、左上原点）。GPU 版は呼んだ時点で読み戻す。
     * 返した {@link Pixmap} は次の {@link #render} まで有効。
     */
    Pixmap pixmap();

    /** 1 CSS px が何画素か。 */
    float devicePixelRatio();

    /**
     * 描画先を {@code cssW × cssH} CSS px・倍率 {@code devicePixelRatio} にする（描画器はそのまま使い続け、次の描画は全面。大きさの変更の経路はこれ
     * だけ。BX-403）。設定・字形の記憶・資源の勘定は引き継ぐ。描くスレッドで、フレームの外で呼ぶ。失敗すれば、今の大きさのまま投げる。
     */
    default void resize(int cssW, int cssH, float devicePixelRatio) {
        throw new UnsupportedOperationException("大きさを変えられない描画器: " + getClass().getName());
    }

    /** PNG として書き出す（親のフォルダは作る。AWT を使わない {@link PngEncoder}）。 */
    default void writePng(Path file) throws IOException {
        PngEncoder.write(file, pixmap());
    }

    /** GPU の実行時間（タイマーの問い合わせ）を記録する計測器（ビューのもの。既定は何もしない。BX-362C）。 */
    default void profiler(io.github.bulixengine.core.l1_base.stage_timing.StageProfiler profiler) {
    }

    /**
     * この描画器の資源の勘定（BX-313J。{@code ResourcePool} に開いたもの。作ったときは上限の無い自分だけの予算）。数えない描画器は null。
     */
    default io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount account() {
        return null;
    }

    /** 勘定を替える（ホストの予算に入れる。前の勘定は閉じる。数えない描画器は何もしない）。描くスレッドで、フレームの外で呼ぶ。 */
    default void account(io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount account) {
    }

    /**
     * 予算が返すよう求めていれば（{@code account().pending()}）、描かずに空きの作業用の層・保つ層を返す。描くスレッドで、フレームの外で呼ぶ
     * （描くフレームは {@link #render} の初めにも行う）。求めが無ければ何もしない。{@code shown} が偽（今は見せていないビュー）なら、描画先の画素と
     * ほかの描くための物も返す（{@link #holdsPicture} は偽になり、次に描くフレームは全面。BX-403）。
     */
    default void reclaim(boolean shown) {
    }

    /** 最後に描いた絵が描画先に残っているか（まだ描いていない・大きさを変えた・{@link #reclaim} で返したなら偽。同じフレームでも描き直す）。 */
    default boolean holdsPicture() {
        return true;
    }

    /** 次の準備で全面を描き直す（ホストが書体の中身を差し替えたなど、描画器の外の事情で絵が変わったとき。BX-365B）。既定は何もしない。 */
    default void invalidate() {
    }

    /** 保持している資源を解放する。既定は何もしない。 */
    @Override
    default void close() {
    }
}
