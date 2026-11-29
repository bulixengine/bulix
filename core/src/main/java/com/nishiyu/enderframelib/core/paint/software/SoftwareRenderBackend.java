package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.kernel.Shortcut;
import com.nishiyu.enderframelib.core.paint.CssAnimator;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.SceneWalker;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.paint.resource.PaintResources;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongFunction;

/**
 * 準備したフレームを {@link Pixmap} に描く、依存ゼロの CPU の描画器。OpenGL のコンテキストも Minecraft も要らず、JUnit やサーバー、
 * CI の画素の比較、Swing / PNG の出力にそのまま使える。
 *
 * <p>描画の本体は {@link SceneRasterizer}（走査器を回し、項目を図形にして CPU の画素へ描く）。この描画器は GPU を知らない
 * （GPU の描画器は自分の {@link SceneRasterizer} を回す。M3b-4.28）。描かないもの: {@code <canvas>}・動画。
 *
 * <p>同じインスタンスで {@link #render} を繰り返すと、補間の状態を保ったまま次のフレームを描く（トランジションが進む）。
 * 前のフレームとのシーンの違いと走査器が決めた範囲だけを 64×64 タイルで塗り直す（{@link #partialRepaint}）。スレッドセーフではない。
 */
public final class SoftwareRenderBackend implements RenderBackend {
    private static final AtomicInteger SESSIONS = new AtomicInteger();

    private final SceneRasterizer raster;
    private final String sessionId;
    private final boolean ownsSession; // 名前を自分で発行した（借りた名前の補間状態は持ち主が捨てる）
    final SceneWalker walker;

    /** CSS px の大きさ {@code cssW × cssH}・等倍の描画先を作る。 */
    public SoftwareRenderBackend(int cssW, int cssH) { this(cssW, cssH, 1f); }

    /** CSS px の大きさ {@code cssW × cssH}、1 CSS px が {@code devicePixelRatio} 画素の描画先を作る。名前は自分で発行し、閉じるときに捨てる。 */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio) {
        this(cssW, cssH, devicePixelRatio, "software-" + SESSIONS.incrementAndGet(), new PaintResources(), true);
    }

    /**
     * セッション名を指定して作る（補間の状態は {@link CssAnimator} がセッションごとに持つので、描く側と問う側で名前を揃えるときに使う）。
     * 借りた名前の補間状態は持ち主が捨てる。
     */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, String sessionId) {
        this(cssW, cssH, devicePixelRatio, sessionId, new PaintResources(), false);
    }

    /** 文字・画像の供給元を共有して作る。 */
    public SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, String sessionId, PaintResources resources) {
        this(cssW, cssH, devicePixelRatio, sessionId, resources, false);
    }

    private SoftwareRenderBackend(int cssW, int cssH, float devicePixelRatio, String sessionId, PaintResources resources, boolean owns) {
        this.sessionId = java.util.Objects.requireNonNull(sessionId, "sessionId");
        this.raster = new SceneRasterizer(cssW, cssH, devicePixelRatio, sessionId, resources, switches());
        this.walker = raster.walker;
        this.ownsSession = owns;
    }

    /** 切り分け・比較の基準用の切り替えの今の値（描画器を作るときに読む）。 */
    static SceneRasterizer.Switches switches() {
        return new SceneRasterizer.Switches(Shortcut.SOFT_CULL_OFFSCREEN.on(), Shortcut.CLIP_SHARE.on(), Shortcut.SOFT_FAST_SOLID.on());
    }

    /** 根の画素を確保済みか（診断・テスト用）。 */
    public boolean isRootAllocated() { return raster.isRootAllocated(); }
    public SoftwareRenderBackend fonts(FontResolver resolver) { raster.resources.fonts(resolver); return this; }
    public SoftwareRenderBackend images(ImageProvider provider) { raster.resources.images(provider); return this; }
    /** 差分描画を切り替える（既定は入。切ると毎フレーム全面で描く。比較の基準・切り分け用で、絵は同じでなければならない）。 */
    public SoftwareRenderBackend partialRepaint(boolean on) { raster.partialRepaint(on); return this; }
    public SoftwareRenderBackend scene3dWorlds(LongFunction<Scene3DWorld> provider) { raster.resources.scene3dWorlds(provider); return this; }
    public Scene3DWorld scene3dWorld(long worldId) { return raster.resources.scene3dWorld(worldId); }
    /** フレームの最初に塗る色（非乗算の ARGB。既定は透明）。 */
    public SoftwareRenderBackend clearColor(int argb) { raster.clearColor(Pixmap.premultiply(argb)); return this; }
    @Override public Pixmap pixmap() { return raster.pixmap(); }
    @Override public float devicePixelRatio() { return raster.dpr; }
    @Override public String sessionId() { return sessionId; }
    /** 自分のセッションの補間状態（表示項目を握る）を捨てる。捨てないと描画器を作るたびに溜まる（CI の単一 JVM が OOM）。 */
    @Override public void close() { if (ownsSession) CssAnimator.clearSession(sessionId); }

    /** 描く前の準備（シーンの違いと走査器のシーンの外の変化）。 */
    @Override public PreparedFrame prepare(RenderFrame f) { return raster.prepare(f); }

    /** 描画先を塗り直し、準備したフレームを描く（{@link SceneRasterizer#paint}）。 */
    @Override public void render(PreparedFrame p) { raster.paint(p); }

    /** 直近に描いた {@code items} に、時刻 {@code nowMs} でまだ動いているアニメーションがあるか。 */
    public boolean hasActiveAnimation(List<DisplayItem> items, long nowMs) { return SceneWalker.anyActiveAt(sessionId, items, nowMs); }

    /** 診断用: 差分描画したフレーム数。 */
    public long partialFrames() { return raster.partialFrames; }

    long fullFrames() { return raster.fullFrames; }

    long untouchedPixels() { return raster.untouchedPixels; }

    long culledItems() { return raster.culledItems; }

    /** 診断用: 同じフレームの別の項目が組んだクリップを使い回した回数。 */
    long sharedClips() { return raster.sharedClips(); }
}
