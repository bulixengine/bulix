package io.github.bulixengine.core.l4_paint.software_renderer;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.RasterProbe;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.RetainedLayers;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.LayerCost;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.List;

/**
 * 準備したフレームを {@link Pixmap} に描く、依存ゼロの CPU の描画器。OpenGL のコンテキストも Minecraft も要らず、JUnit やサーバー、
 * CI の画素の比較、Swing / PNG の出力にそのまま使える。
 *
 * <p>描画の本体は {@link SceneRasterizer}（走査器を回し、項目を図形にして CPU の画素へ描く）。この描画器は GPU を知らない
 * （GPU の描画器は自分の {@link SceneRasterizer} を回す。BX-207）。描かないもの: {@code <canvas>}・動画。
 *
 * <p>同じインスタンスで {@link #render} を繰り返すと、補間の状態を保ったまま次のフレームを描く（トランジションが進む）。
 * 前のフレームとのシーンの違いと走査器が決めた範囲だけを 64×64 タイルで塗り直す（{@link #partialRepaint}）。スレッドセーフではない。
 *
 * <p>画面の画素と保つ層の画素を面の予算の勘定（{@link #account}。BX-313J）へ知らせ、保つ層は予算の空きまでにする。予算が返すよう求めれば
 * 描く前（描かないフレームは {@link #reclaim}）に保つ層を捨てる（画面の絵はそのままで、次に保つフレームは全面。見せていないビューは画面の画素も）。
 */
public final class SoftwareRenderBackend implements RenderBackend {
    SceneRasterizer raster;

    public SceneRasterizer raster() { return raster; }
    SceneWalker walker;
    private ResourceAccount account;
    private long seenCreated;
    private java.util.function.BooleanSupplier giveUp;

    /** CSS px の大きさ {@code cssW × cssH}・等倍の描画先を作る。 */
    public SoftwareRenderBackend(int cssW, int cssH) { this(cssW, cssH, 1f); }

    /** CSS px の大きさ {@code cssW × cssH}、1 CSS px が {@code devicePixelRatio} 画素の描画先を作る。補間の状態はフレームのシーンが持つビューの表。 */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio) {
        this(cssW, cssH, devicePixelRatio, SceneRasterizer.Switches.DEFAULT);
    }

    /**
     * 切り分け・比較の基準用の切り替え（{@link SceneRasterizer.Switches}。絵は既定と同じでなければならない）を指定して作る。
     * 切り替えは描画器ごとの設定で、プロセス共有の表は持たない（BX-241）。
     */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, SceneRasterizer.Switches switches) {
        this(cssW, cssH, devicePixelRatio, new PaintResources(), switches);
    }

    /** 文字・画像の供給元を共有して作る。 */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, PaintResources resources) {
        this(cssW, cssH, devicePixelRatio, resources, SceneRasterizer.Switches.DEFAULT);
    }

    private SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, PaintResources resources, SceneRasterizer.Switches switches) {
        this.raster = new SceneRasterizer(cssW, cssH, devicePixelRatio, resources, java.util.Objects.requireNonNull(switches, "switches"));
        this.walker = raster.walker;
        this.account = raster.retained.cpu().account();
    }

    @Override public ResourceAccount account() { return account; }

    /** 勘定を替える（前の勘定は閉じる。BX-313J）。 */
    @Override
    public void account(ResourceAccount next) {
        if (next == account) return;
        account.close();
        account = next;
        raster.retained.cpu().account(next);
        report();
    }

    /** 予算の求めがあれば、描かずに保つ層を捨てる（BX-313J）。見せていないビューは画面の画素も捨てる（BX-403）。 */
    @Override
    public void reclaim(boolean shown) {
        if (account.takeReclaim() == ResourceAccount.NONE) return;
        long before = raster.retained.heldBytes() + screenBytes();
        if (shown) raster.dropRetained();
        else replace(raster.emptied());
        measure();
        account.count(0, Math.max(0L, before - raster.retained.heldBytes() - screenBytes()));
    }

    @Override public boolean holdsPicture() { return raster.isRootAllocated(); }

    private long screenBytes() { return raster.isRootAllocated() ? 4L * raster.screen.width() * raster.screen.height() : 0L; }

    private void replace(SceneRasterizer next) {
        raster = next;
        walker = next.walker;
        next.retained.cpu().account(account);
        next.giveUpWhen(giveUp);
        seenCreated = 0;
    }

    /** 描いた後: 今のバイトを書き、このフレームに予算に削られた印を予算へ出す。 */
    private void report() {
        measure();
        account.publish();
    }

    /** 今のバイトと新しく確保した回数を勘定へ書く（返した後にも。削られた印はフレームの終わりにだけ出す）。 */
    private void measure() {
        long fixed = raster.retained.cpu().fixedBytes(); // 合成の作業用のタイルは捨てても残る
        account.hold(ResourceAccount.CPU_SCREEN, screenBytes() + fixed + raster.worlds.heldBytes());
        account.hold(ResourceAccount.CPU_RETAINED, raster.retained.heldBytes() - fixed);
        long created = raster.retained.cpu().created();
        account.count(created - seenCreated, 0);
        seenCreated = created;
    }

    /** 勘定を閉じる（画素はヒープなので捨てるだけ）。 */
    @Override
    public void close() {
        account.close();
    }

    /**
     * 描いている途中で {@code stop} が真になったら、そのフレームをやめて {@link java.util.concurrent.CancellationException} を投げる（BX-407C。もっと速い
     * 描画器が用意できたとき）。null なら最後まで描く。やめた後の画素は不定で、次のフレームは全面を描く。{@code stop} は描くのを手伝うスレッドからも
     * 聞かれ、一度真になったら真のままであること。
     */
    public void giveUpWhen(java.util.function.BooleanSupplier stop) {
        giveUp = stop;
        raster.giveUpWhen(stop);
    }

    /** 根の画素を確保済みか（診断・テスト用）。 */
    public boolean isRootAllocated() { return raster.isRootAllocated(); }
    public SoftwareRenderBackend fonts(FontResolver resolver) { raster.resources.fonts(resolver); return this; }
    public SoftwareRenderBackend images(ImageProvider provider) { raster.resources.images(provider); return this; }
    /** 差分描画を切り替える（既定は入。切ると毎フレーム全面で描く。比較の基準・切り分け用で、絵は同じでなければならない）。 */
    public SoftwareRenderBackend partialRepaint(boolean on) { raster.partialRepaint(on); return this; }
    /**
     * 層を保つ合成を切り替える（BX-300。既定は入）。切ると層割りを使わずに毎フレーム描く。比較の基準用: 補間の値・走査器の範囲・GPU との画素の
     * 一致を、層の画素を写す合成（双一次・段の重ね）と切り分けて見る。
     */
    public SoftwareRenderBackend retainLayers(boolean on) { raster.retained.enabled(on); return this; }

    /** 比較の基準を作る切り替え（BX-301 ②）: 偽なら保つ層を画面に見える窓に絞らず、包含矩形の全部を画素にする。絵は同じでなければならない。 */
    public SoftwareRenderBackend layerWindows(boolean on) { raster.retained.windows(on); return this; }

    /**
     * 比較の基準を作る切り替え（BX-301 ④）: 偽なら費用に依らず層割りの全ての層を保つ（安価な層も保つ。保つ層の仕組みを小さな単色の箱で確かめる
     * 試験が使う）。
     */
    public SoftwareRenderBackend promoteByCost(boolean on) { raster.retained.byCost(on); return this; }

    /**
     * 比較の基準を作る切り替え（BX-313G）: 保つ層を別の描画器の重み {@code w} で選ぶ（GPU と同じ層を保って画素を比べる。保つ層は小数の位置へ写す
     * ので、保つ層が違うと字の縁が違う）。
     */
    public SoftwareRenderBackend costWeights(LayerCost.Weights w) { raster.retained.weights(w); return this; }

    /** 比較の基準を作る切り替え（BX-301 ②）: 偽なら段のタイルを下の段へ併合しない。絵は丸めの差を除いて同じでなければならない。 */
    public SoftwareRenderBackend squashSegments(boolean on) { raster.retained.cpu().squash(on); return this; }
    /** フレームの最初に塗る色（非乗算の ARGB。既定は透明）。 */
    public SoftwareRenderBackend clearColor(int argb) { raster.clearColor(Pixmap.premultiply(argb)); return this; }
    @Override public Pixmap pixmap() { return raster.pixmap(); }
    /** 診断の口（状態は OFF と ON。{@link RasterProbe}）。 */
    public RasterProbe probe() { return raster.raster().probe; }

    @Override public float devicePixelRatio() { return raster.dpr; }

    @Override
    public void resize(int cssW, int cssH, float devicePixelRatio) {
        replace(raster.resized(cssW, cssH, devicePixelRatio));
        report();
    }

    /** 描く前の準備（シーンの違いと走査器のシーンの外の変化）。 */
    @Override public PreparedFrame prepare(RenderFrame f) { return raster.prepare(f); }

    @Override public void invalidate() { raster.invalidate(); }

    /** 描画先を塗り直し、準備したフレームを描く（{@link SceneRasterizer#paint}）。 */
    @Override
    public void render(PreparedFrame p) {
        reclaim(true);
        raster.paint(p);
        report();
    }

    /** 診断用: 差分描画したフレーム数。 */
    public long partialFrames() { return raster.partialFrames(); }

    /** 診断用: 全面を描き直したフレーム数（計画書 BX-331 の監査の負荷が差分描画の取りこぼしを数える）。 */
    public long fullFrames() { return raster.fullFrames(); }

    /** 保つ層の部品（試験の読み口）。 */
    public RetainedLayers retainer() { return raster.retained; }

    long untouchedPixels() { return raster.untouchedPixels(); }

    long culledItems() { return raster.culledItems(); }

    /** 診断用: 同じフレームの別の項目が組んだクリップを使い回した回数。 */
    long sharedClips() { return raster.sharedClips(); }
}
