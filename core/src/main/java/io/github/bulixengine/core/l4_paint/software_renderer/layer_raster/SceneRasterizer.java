package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DamageRegion;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.OpPool;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PixelOps;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Ring;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Shader;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.ItemClips;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.StripQueue;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileSurface;
import io.github.bulixengine.core.l4_paint.scene_traversal.FrameDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.LayerDamage;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_traversal.Painter;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuAttempt;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuLayerAttempt;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuRoute;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l4_paint.renderer_ports.LayerStore;
import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.List;

/**
 * 準備したフレームの走査器を回し、項目を図形にして画素へ描く部品（BX-207 で {@code SoftwareRenderBackend} から切り出した）。
 * CPU の描画器（{@code SoftwareRenderBackend}）と GPU の描画器（{@code GpuRenderBackend}）がそれぞれ 1 つ持ち、自分で回す。
 *
 * <p>向きは一方向: 持ち主の描画器 → この部品 → 図形の受け口。{@link #paint} は全部を CPU の画素（{@link CpuRaster}）へ描く。
 * {@link #paintOver} は図形・層をまず GPU の画布（{@link GpuSink}）へ渡し、<b>画布が受け取らなかった図形だけ</b>を CPU の画素へ描く
 * （GPU の描画器は描いた範囲 {@link #dirtyBounds} の画素を読んで重ねる）。この部品も CPU の画素も GPU の描画器を知らない。
 * 図形ごとの受け渡しは {@link GpuAttempt}・{@link GpuLayerAttempt}、向き先は {@link GpuRoute}（CPU の層の中は CPU）。
 *
 * <p>描くもの: 背景・角丸・グラデーション・ぼかした影・角丸と円の枠線（破線・点線）・文字（{@link TextRaster}）・画像・操作部品
 * （{@link ItemRaster}）、親子で引き継ぐ変形と不透明度、祖先のクリップの連鎖（{@link ItemClips}）、グループの層（不透明度・フィルター・
 * マスク・{@code clip-path}・{@code backdrop-filter}・混合。CPU の層は {@link CpuRaster}・{@code LayerFx}）。スレッドセーフではない。
 */
public final class SceneRasterizer {
    /**
     * 切り分け・比較の基準用の切り替え（描画器を作るときに決める。絵は同じでなければならない。BX-241 でプロセス共有の切り替えの表から
     * 描画器ごとの設定へ移した）: クリップの外の項目を塗りの経路へ渡さない・同じフレームで組んだクリップを分け合う・行ごとの近道の塗り・
     * 溜めて横幅いっぱいの帯ごとに実行する。
     */
    public record Switches(boolean cullOffscreen, boolean shareClips, boolean fastSolid, boolean strips) {
        public static final Switches DEFAULT = new Switches(true, true, true, true);

        public Switches withCullOffscreen(boolean on) { return new Switches(on, shareClips, fastSolid, strips); }
        public Switches withShareClips(boolean on) { return new Switches(cullOffscreen, on, fastSolid, strips); }
        public Switches withFastSolid(boolean on) { return new Switches(cullOffscreen, shareClips, on, strips); }
        public Switches withStrips(boolean on) { return new Switches(cullOffscreen, shareClips, fastSolid, on); }
    }

    private final TextRaster textRaster = new TextRaster(this);
    private final ItemRaster itemRaster = new ItemRaster(this);

    /** 画素の置き場（根・描画先・層のスタック・汚れ範囲・層の合成）。根は CPU が実際に塗るまで確保しない。保つ層の段・層へ描く間はそれを指す（BX-300）。 */
    CpuRaster raster;

    public CpuRaster raster() { return raster; }
    /** 画面の画素（{@link #raster} の初めの値。保つ層のあるフレームは段と層を重ねる先。{@link RetainedLayers}）。 */
    public final CpuRaster screen;
    public final RetainedLayers retained;
    final GpuRoute route = new GpuRoute();
    public final float dpr;
    private final Matrix2D frame;
    public final PaintResources resources;
    /** 描いているフレームの 3D の窓の写しと、板の絵（{@code <viewport-3d>} の項目はこれから描く）。 */
    public final SceneWorlds worlds;
    final GlyphCache glyphCache;
    final ItemClips clips;
    public final SceneWalker walker;
    private final Switches switches;
    private final int cssW, cssH;
    final boolean fastSolid;
    private int clearColor;

    /** {@link #paintRange} の作業用（描画は 1 スレッドで、使い終えてから次を呼ぶ）。 */
    final double[] boundsScratch = new double[4];

    /** このフレームで塗り直す範囲（タイル境界まで広げた外接矩形。保つ層のあるフレームは描く先の段・層の範囲）。 */
    DamageRegion damage = new DamageRegion();
    /** 描き直す範囲のうちシーンから決まる分（前のフレームのシーン・スクロール量・塗りの色・利用者の平行移動を比べる相手として持つ）。 */
    private final FrameDamage frameDamage = new FrameDamage();
    /** このフレームの差分描画が有効（塗りを {@link #damage} に収める）。 */
    boolean partialActive;
    /** GPU の画布へ重ねるフレームの描き直す範囲の塊（{@link #beginOver}。BX-276。走査もこれと交わる所だけ）。 */
    private final ScissorSet overRegion = new ScissorSet();
    /** GPU の画布へ重ねている（{@link #paintOver}）ときの描画先（範囲で描き直すかを決める。重ねていなければ null）。 */
    private OverTarget over;

    /**
     * GPU の描画器の描画先（{@link #paintOver}。BX-275）: 描き直す範囲が決まった時点で、範囲（か全面）で描画先を開く。範囲で描くときは範囲の外の
     * 画素を前のフレームのまま残し、範囲の中を塗りの色で消してから描く。
     */
    public interface OverTarget {
        /** 前に描き終えた画素を今のフレームでも残せるか（偽なら全面で描く）。 */
        boolean keepsPixels();

        /**
         * 描き直す範囲 {@code scissor}（デバイス画素の互いに重ならない矩形 {@code {x, y, 幅, 高さ}} を 1 つ以上。{@link ScissorSet}。null なら全面）で
         * 描画先を開く。フレームに 1 度だけ呼ぶ。
         */
        void open(int[] scissor);
    }

    /** 診断用: 差分描画したフレーム・全面描画したフレームの累計と、差分描画で塗り直さなかった画素・クリップの外で省いた項目の累計。 */
    long partialFrames, fullFrames, untouchedPixels, culledItems;

    public long culledItems() { return culledItems; }

    public long untouchedPixels() { return untouchedPixels; }

    public long partialFrames() { return partialFrames; }

    /** CSS px の大きさ {@code cssW × cssH}・1 CSS px が {@code dpr} 画素の描画先。補間の状態はフレームのシーンが持つビューの表（BX-245A）。 */
    public SceneRasterizer(int cssW, int cssH, float dpr, PaintResources resources, Switches switches) {
        this(cssW, cssH, dpr, resources, switches, null);
    }

    /**
     * 同上。保つ層の画素の置き場を {@code layers}（BX-296。GPU の描画器はテクスチャ。null なら CPU の疎なタイル）にする。層割り・範囲・並び・重ね直す
     * 範囲の簿記は置き場に依らず同じ（{@link RetainedLayers}）。
     */
    public SceneRasterizer(int cssW, int cssH, float dpr, PaintResources resources, Switches switches, LayerStore layers) {
        this(cssW, cssH, dpr, resources, switches, layers, new GlyphCache());
    }

    /**
     * 大きさだけを変えた部品（{@code RenderBackend#resize}）: 描き方の設定と塗りの色、字形の記憶を引き継ぐ（字形を作り直さず、字形の画像の同一性で引く
     * GPU の字形のアトラスに同じ字形を積み増さない。BX-313J の長時間試験で見つけた。{@code GpuAtlasResizeTest}）。CPU の保つ層の置き場は新しくする。
     */
    public SceneRasterizer resized(int cssW, int cssH, float dpr) {
        SceneRasterizer next = new SceneRasterizer(cssW, cssH, dpr, resources, switches, retained.store instanceof CpuLayerStore ? null : retained.store, glyphCache);
        next.clearColor = clearColor;
        next.frameDamage.partialRepaint(frameDamage.partialRepaint());
        next.retained.settings(retained);
        return next;
    }

    /** 同じ大きさで、画素を何も持たない部品（見せていないビューが返す）。 */
    public SceneRasterizer emptied() { return resized(cssW, cssH, dpr); }

    private SceneRasterizer(int cssW, int cssH, float dpr, PaintResources resources, Switches switches, LayerStore layers, GlyphCache glyphs) {
        if (!(dpr > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        this.glyphCache = glyphs;
        this.switches = switches;
        this.cssW = cssW;
        this.cssH = cssH;
        this.resources = java.util.Objects.requireNonNull(resources, "resources");
        this.worlds = new SceneWorlds(resources);
        this.walker = new SceneWalker();
        this.dpr = dpr;
        this.frame = Matrix2D.scale(dpr, dpr);
        this.screen = this.raster = new CpuRaster(Math.max(1, Math.round(cssW * dpr)), Math.max(1, Math.round(cssH * dpr)));
        this.fastSolid = switches.fastSolid();
        this.clips = new ItemClips(raster, frame, switches.shareClips());
        this.queue = new StripQueue(pool::release, switches.strips(), raster.probe);
        this.retained = new RetainedLayers(this, layers);
    }

    /** フレームの最初に塗る色（事前乗算の ARGB。{@link #paint} だけが塗る）。 */
    public void clearColor(int premul) { this.clearColor = premul; }

    /** 差分描画を切り替える（既定は入。切ると毎フレーム全面で描く）。 */
    public void partialRepaint(boolean on) { frameDamage.partialRepaint(on); }

    /** 比べる相手を捨てる（次の準備は全面。{@link io.github.bulixengine.core.l4_paint.RenderBackend#invalidate}）。 */
    public void invalidate() {
        frameDamage.reset();
        worlds.invalidate();
    }

    /** 描く前の準備（シーンの違いと走査器のシーンの外の変化。{@link FrameDamage#prepare}）。描くなら返した値を {@link #paint} / {@link #paintOver} へ。 */
    public PreparedFrame prepare(RenderFrame f) { return frameDamage.prepare(f, clearColor, walker::changesOutsideScene); }

    /**
     * 準備したフレームを CPU の画素だけで描く。シーンがあれば、前のフレームとの違いと走査器が決めた範囲だけを 64×64 タイルで塗り直し、
     * 塗りをその外接矩形に収める。初回・塗りの色が変わったフレーム・シーンの無いフレームは全面。
     */
    public void paint(PreparedFrame p) {
        PreparedFrame q = frameDamage.take(p, clearColor); // 最後に準備した値でなければ組み直して全面
        if (q.frame().isEmpty()) { // 描くものが無い: 塗りの色だけ
            raster.clearAll(clearColor);
            frameDamage.reset();
            return;
        }
        run(q, q.damage(), null);
    }

    /**
     * 準備したフレームを、描画先 {@code target} に重ねて描く。図形・層はまず {@code gpu} へ渡し、受け取られなかった図形だけを CPU の画素へ描く。
     * 描き直す範囲が決まったら {@code target} を範囲（前の画素を残せないときと全面の範囲では全面）で開き（BX-275。以前は GPU がいつも全面を描いた）、
     * 走査も CPU の塗りも範囲に収める。範囲が空なら何も開かず描かない。描くものが無いフレームは全面で開く（塗りの色だけ）。
     */
    public void paintOver(PreparedFrame p, GpuSink gpu, OverTarget target) {
        PreparedFrame q = frameDamage.take(p, clearColor);
        if (q.frame().isEmpty()) {
            frameDamage.reset();
            target.open(null);
            return;
        }
        over = target;
        try {
            run(q, q.damage(), gpu);
        } finally {
            over = null;
        }
    }

    private void run(PreparedFrame q, SceneDamage.Rects rects, GpuSink gpu) {
        worlds.begin(q.frame());
        route.begin(gpu);
        walker.setScrollSnapDpr(dpr); // スクロールの中身はデバイス画素の整数倍だけ動かす（中身の層を整数のずれで重ねる。BX-313F で CPU も）
        raster.beginFrame(clearColor, q.frame().isolatesRoot());
        partialActive = false;
        clips.beginFrame();
        boolean done = false;
        try {
            // 走査（アニメーション補間・親子の変形・グループの鎖）は走査器が受け持ち、ここは図形にして塗るだけ
            walker.run(q, frame, painter, rects);
            queue.flush(); // 開いたままの層の中身も、層を捨てる前に書き切る
            // 保つ層の並びが前のフレームと違う（段の区切りが変わった）: 前と今の動く範囲を描き直す。置き場が層を保てなかった: 全面で（層を保たずに）
            for (int k = 0; !retained.finish() && k < 2; k++) {
                walker.run(q, frame, painter, retained.rewalk(rects));
                queue.flush();
            }
            done = true;
        } finally {
            queue.discard(); // 例外のときは捨てる（描画先は不定。次は全面）
            retained.end(done);
            if (!done) frameDamage.reset();
            raster.endFrame();
            route.end();
            partialActive = false;
        }
    }

    /** 走査器が描き直す範囲を決めた（描く前）: 全面なら全面を、そうでなければ範囲のタイルを塗り直す。範囲が空なら何も描かない。 */
    private boolean beginWalk(SceneDamage.Rects rects, LayerDamage layers) {
        if (retained.begin(rects, layers)) return true; // 保つ層のあるフレーム（BX-300。GPU は BX-296）
        if (over != null) return beginOver(rects);
        if (rects == null || rects.full()) {
            raster.openCanvas(); // 根が閉じた群なら透明の上に描き、塗りの色はフレームの終わりに下へ敷く（BX-322 ②）
            partialActive = false;
            fullFrames++;
            return true;
        }
        damage.reset(raster.targetWidth(), raster.targetHeight());
        addDamage(rects);
        damage.sealBlocks(); // 散った範囲は重ならない塊に分け、項目を塊ごとに描く（BX-313K）
        partialFrames++;
        untouchedPixels += (long) raster.targetWidth() * raster.targetHeight() - damage.paintedArea();
        partialActive = true;
        if (damage.isEmpty()) return false;
        raster.openCanvasTiles(damage);
        return true;
    }

    /**
     * GPU の画布へ重ねるフレームの範囲（BX-275）: 描画先が前の画素を残せて範囲が全面でなければ、範囲を互いに重ならない塊（デバイス画素。縁の
     * アンチエイリアスに 1 画素。タイルへは広げない。BX-276: 以前は外接矩形 1 つ）で描画先を開く。CPU の塗りは塊の外接矩形へ収める（GPU へ重ねるとき
     * 塊の鋏が切る）。そうでなければ全面で開く。範囲が空なら開かずに描かない。
     */
    private boolean beginOver(SceneDamage.Rects rects) {
        if (rects == null || rects.full() || !over.keepsPixels()) {
            partialActive = false;
            fullFrames++;
            over.open(null);
            return true;
        }
        damage.reset(raster.targetWidth(), raster.targetHeight());
        overRegion.reset(raster.targetWidth(), raster.targetHeight());
        for (int k = 0, n = rects.size(); k < n; k++) {
            int x0 = (int) Math.floor(rects.x0(k) * dpr) - 1, y0 = (int) Math.floor(rects.y0(k) * dpr) - 1;
            int x1 = (int) Math.ceil(rects.x1(k) * dpr) + 1, y1 = (int) Math.ceil(rects.y1(k) * dpr) + 1;
            damage.add(x0, y0, x1, y1);
            overRegion.add(x0, y0, x1, y1);
        }
        partialFrames++;
        untouchedPixels += (long) raster.targetWidth() * raster.targetHeight() - overRegion.area();
        if (overRegion.isEmpty()) return false;
        partialActive = true;
        over.open(overRegion.toScissor());
        return true;
    }

    /** CSS px の範囲を、デバイス画素へ写して描き直す範囲に足す（縁のアンチエイリアスに 1 画素）。 */
    private void addDamage(SceneDamage.Rects rects) {
        for (int k = 0, n = rects.size(); k < n; k++) {
            damage.add((int) Math.floor(rects.x0(k) * dpr) - 1, (int) Math.floor(rects.y0(k) * dpr) - 1,
                    (int) Math.ceil(rects.x1(k) * dpr) + 1, (int) Math.ceil(rects.y1(k) * dpr) + 1);
        }
    }

    /**
     * 描き直す範囲（CSS px の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。{@link Painter#repaintBounds}）: GPU へ重ねる差分描画のフレームなら塊ごと、
     * CPU の差分描画のフレームなら塗りを収める外接矩形、そうでなければ null（全部）。
     */
    private float[] repaintBounds() {
        if (!partialActive || damage.isEmpty()) return null;
        if (over == null && damage.blockCount() > 1) return blockRects(damage, dpr);
        if (over == null) return new float[]{damage.x0() / dpr, damage.y0() / dpr, damage.x1() / dpr, damage.y1() / dpr};
        float[] out = new float[4 * overRegion.size()];
        for (int k = 0, o = 0; k < overRegion.size(); k++) {
            out[o++] = overRegion.x0(k) / dpr;
            out[o++] = overRegion.y0(k) / dpr;
            out[o++] = overRegion.x1(k) / dpr;
            out[o++] = overRegion.y1(k) / dpr;
        }
        return out;
    }

    /** {@code d} が分けた塊の列（CSS px の矩形を 4 語ずつ。{@link DamageRegion#sealBlocks}。走査器はどれかと交わる所だけをたどる）。 */
    static float[] blockRects(DamageRegion d, float dpr) {
        float[] out = new float[4 * d.blockCount()];
        for (int k = 0, o = 0; k < d.blockCount(); k++) {
            out[o++] = d.blockX0(k) / dpr;
            out[o++] = d.blockY0(k) / dpr;
            out[o++] = d.blockX1(k) / dpr;
            out[o++] = d.blockY1(k) / dpr;
        }
        return out;
    }

    /** CPU だけで描くフレームか（GPU の画布へ重ねない。差分を塊に分けて描くのはこのときだけ。BX-313K）。 */
    boolean cpuOnly() { return over == null; }

    // ------------------------------------------------------------------ CPU の画素（GPU の描画器が重ねる）

    /** 根の画素（初めて読むときに確保する）。 */
    public Pixmap pixmap() { return screen.root(); }

    /**
     * 今の描く先の画素（{@link #dirtyBounds} の範囲を GPU の描画器が読んで重ねる）: ふつうは画面の根の画素、保つ層の中身を描く間は層の大きさの
     * 画素（BX-296。GPU の描く先の大きさと同じ）。
     */
    public Pixmap overlayPixmap() { return raster.root(); }

    /** 描きかけのフレームをやめる合図（{@link StripQueue#giveUpWhen}）。 */
    public void giveUpWhen(java.util.function.BooleanSupplier stop) { queue.giveUpWhen(stop); }

    /** 根の画素を確保済みか（図形が全部 GPU の画布に受け取られている間は false）。 */
    public boolean isRootAllocated() { return screen.isRootAllocated(); }

    /**
     * 保つ層の画素と作業用の画素を全て捨てる（予算の求め。BX-313J。フレームの外で呼ぶ）。画面の絵は前のフレームのまま正しく、次に保つフレームは全面で
     * 描き直す。
     */
    public void dropRetained() { if (!retained.active()) retained.drop(); }

    /** 全面を描き直したフレームの数（診断と試験。GPU の描画器の読み口）。 */
    public long fullFrames() { return fullFrames; }

    /** 保つ層を描くためにフレームをまたいで持つ CPU の作業用の画素のバイト（資源の勘定。BX-313J）。 */
    public long retainedScratchBytes() { return retained.scratchBytes(); }

    /** CPU が描いた範囲 {@code {x0, y0, x1, y1}}（x1・y1 は含まない）。何も描いていなければ {@code null}。 */
    public int[] dirtyBounds() {
        // 範囲を聞く側（GPU の描画器）はこの後に画素を読む。フレームの途中でも、溜めた命令を先に書き切る
        queue.flush();
        return raster.dirtyBounds();
    }

    /** 描いた範囲を透明に戻し、{@link #dirtyBounds} を空にする。 */
    public void clearDirty() { raster.clearDirty(); }

    public long sharedClips() { return clips.sharedClips(); }

    // ------------------------------------------------------------------ 走査器から受けるもの

    private final Painter painter = new Painter() {
        @Override public boolean beginWalk(SceneDamage.Rects damage, LayerDamage layers) { return SceneRasterizer.this.beginWalk(damage, layers); }
        @Override public float[] repaintBounds() { return retained.active() ? retained.repaintBounds() : SceneRasterizer.this.repaintBounds(); }
        @Override public Layerization retain(DisplayScene s, PropertyTrees p, double now, SceneDamage.Rects d) { return retained.afford(retained.wanted(s, p, now), d); }
        @Override public int[] compositeSize() { return retained.compositeSize(); }
        @Override public boolean retained(int i, PaintItem a, LayerContext.Item d, Matrix2D local, int w, int h, int[] env) { return retained.layer(i, a, d, local, w, h, env); }
        @Override public int[] layerRedraw(int layer) { return retained.redrawOf(layer); }
        @Override public void target(int layer) { retained.target(layer); }
        @Override public void paste(int layer) { retained.paste(layer); }
        @Override public float[] movingBounds() { return retained.movingBounds(); }
        @Override public float damageTile() { return over == null ? TileSurface.SIZE / dpr : 0f; }
        @Override public void syncLayers(List<Group> want, LayerContext at) { SceneRasterizer.this.syncLayers(want, at); }
        @Override public void drawItem(PaintItem el, LayerContext.Item item, float flat) {
            queue.checkGivenUp();
            SceneRasterizer.this.drawItem(el, item, flat);
        }
    };

    // ------------------------------------------------------------------ グループの層

    /** 開いている層を、項目の祖先のグループ {@code want} に合わせる（共通の手前までを残し、残りを閉じて重ね、足りない分を開く）。 */
    private void syncLayers(List<Group> want, LayerContext at) {
        int common = 0;
        while (common < raster.depth() && common < want.size() && raster.layerAt(common).group.sameLayer(want.get(common))) common++;
        while (raster.depth() > common) closeLayer();
        for (int i = common; i < want.size(); i++) openLayer(want.get(i), at);
        clips.skip(raster.skipChain());
    }

    /**
     * グループ {@code g} の層を開く（{@code at} は層を開く項目の文脈）。錨の祖先の切り抜き（{@link ItemClips#group}。外側の効果の層が掛ける分を
     * 除く）を重ねるときに掛ける層なら、中の項目はその連鎖を掛けない（BX-322 ①）。
     */
    private void openLayer(Group g, LayerContext at) {
        clips.skip(raster.skipChain());
        Clip ancestors = clips.group(g.clip(), at);
        java.util.List<io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipChainPart> skip = ancestors != null ? g.clip().chain() : raster.skipChain();
        queue.flush(); // 描画先が変わる前に、溜めた分を今の描画先へ
        CpuRaster.Layer top = raster.top();
        if (g.mask()) {
            // マスクの層。親（中身の層）が GPU の層なら GPU で、そうでなければ CPU で描く
            if (top != null && top.pixmap == null && GpuLayerAttempt.beginMask(route.current())) {
                raster.pushGpuLayer(g, skip);
                return;
            }
        } else if (GpuLayerAttempt.beginGroup(route.current(), g, ancestors)) {
            raster.pushGpuLayer(g, skip); // GPU の層（画素は持たない）
            return;
        }
        raster.pushCpuLayer(g, ancestors, skip);
        route.enterCpuLayer(); // CPU の層の中は CPU が描く
    }

    /** 一番内側の層を閉じる。GPU の層は {@link GpuLayerAttempt} 経由で閉じさせ、CPU の層の合成は {@link CpuRaster#closeCpuLayer}。 */
    private void closeLayer() {
        queue.flush(); // 層を読んで合成する前に、層へ溜めた分を書き切る
        CpuRaster.Layer l = raster.popLayer();
        if (l.pixmap == null) {
            GpuLayerAttempt.end(route.current(), l.isMask());
            return;
        }
        boolean cpuLayer = raster.hasCpuLayer();
        route.leaveCpuLayer(cpuLayer);
        // フィルターの層の中は描き直す範囲をフィルターの届く幅だけ広げて描いたので、親へ重ねるのは親の描く範囲の中だけ（BX-303）
        // 範囲を塊に分けたフレームで親へ直に重ねるなら、塊ごとに切る（塊の間の画素は前のフレームの絵。BX-313K）
        int e = partialActive ? filterReach() : 0;
        int[] clamp = null;
        if (partialActive && e == 0 && over == null && damage.blockCount() > 1) {
            clamp = new int[4 * damage.blockCount()];
            for (int k = 0, o = 0; k < damage.blockCount(); k++) {
                clamp[o++] = damage.blockX0(k);
                clamp[o++] = damage.blockY0(k);
                clamp[o++] = damage.blockX1(k);
                clamp[o++] = damage.blockY1(k);
            }
        } else if (partialActive) {
            clamp = new int[]{damage.x0() - e, damage.y0() - e, damage.x1() + e, damage.y1() + e};
        }
        raster.closeCpuLayer(l, route.root(), cpuLayer, clamp);
    }

    /**
     * 開いている CPU の層のフィルターが画素を外へ広げる幅の和（デバイス画素。BX-303）: 差分描画のフレームは、フィルターの層の中の塗りを描き直す
     * 範囲をこの幅だけ広げた所まで描く（範囲の縁の画素も、範囲の外の中身を読んでぼかす。その外の中身は範囲の中へ届かない）。層を親へ重ねる
     * ときは親の描く範囲で切る。
     */
    int filterReach() {
        double r = 0.0;
        for (int i = 0, n = raster.depth(); i < n; i++) {
            CpuRaster.Layer l = raster.layerAt(i);
            var spec = l.group.spec();
            if (l.pixmap == null || spec == null || spec.filters().isEmpty()) continue;
            double[] m = l.group.map();
            double k = m != null ? Math.max(Math.hypot(m[0], m[1]), Math.hypot(m[2], m[3])) : 1.0;
            r += io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects.reachOf(spec.filters()) * k;
        }
        return r > 0.0 ? (int) Math.ceil(r) + 1 : 0;
    }

    // ------------------------------------------------------------------ 項目

    /** 文字・影の広がり（箱の外へはみ出す分）の余白（デバイス画素）。 */
    private static final float CULL_PAD = 128f;

    /**
     * 項目の箱を姿勢で写した範囲が、クリップの外接に全く掛からないか。掛からない項目は何も塗らない。
     * 文字はあふれて箱の外へ出うるので、横方向は見ず、縦方向だけを余白つきで見る（箱の縦のはみ出しは行の高さ程度）。
     * 影の部品の矩形は、ぼかしが消える所までの広さを既に含む。シーン（3D）は箱の外へ描きうるので省かない。
     */
    private boolean outsideClip(PaintItem el, Matrix2D pose, Clip clip) {
        return outsideBox(el, pose, clip.x0(), clip.y0(), clip.x1(), clip.y1());
    }

    static boolean outsideBoxFor(double top, double bottom, double left, double right, double pad, boolean sideways,
                                 double x0, double y0, double x1, double y1) {
        if (bottom + pad < y0 || top - pad > y1) return true;
        if (sideways) return false;
        return right + CULL_PAD < x0 || left - CULL_PAD > x1;
    }

    private boolean outsideBox(PaintItem el, Matrix2D pose, double cx0, double cy0, double cx1, double cy1) {
        ElementType type = el.type();
        if (type == ElementType.SCENE || type == ElementType.NODE) return false;
        if (!pose.isFinite()) return false;
        double[] b = ItemClips.deviceBounds(pose, el.x(), el.y(), el.x() + el.width(), el.y() + el.height(), boundsScratch);
        double pad = CULL_PAD + el.height();
        boolean overflowsSideways = el.text() != null && !el.text().isEmpty();
        return outsideBoxFor(b[1], b[3], b[0], b[2], pad, overflowsSideways, cx0, cy0, cx1, cy1);
    }

    private void drawItem(PaintItem el, LayerContext.Item item, float flat) {
        if (partialActive && damage.isEmpty()) return; // 描き直す範囲の無い段・層（保つ層だけが動くフレーム。BX-296）
        clips.context(item); // 項目を描く間、クリップの持ち主（項目自身・祖先の箱）はこの文脈から引く（TextRaster の箱の切り取りも）
        try {
            drawItemIn(el, item, flat);
        } finally {
            clips.context(null);
        }
    }

    private void drawItemIn(PaintItem el, LayerContext.Item item, float flat) {
        Resolved res = item.resolved();
        if (res.opacity() <= 0.005f) return;
        float opacity = res.residual() * flat;
        if (opacity <= 0.005f) return;
        AnimatedValues anim = item.anim();
        Clip clip = clips.build(el, anim);
        if (clip.empty()) return;
        if (switches.cullOffscreen() && outsideClip(el, res.pose(), clip)) {
            culledItems++;
            return;
        }
        if (!partialActive || over != null || damage.blockCount() < 2 || filterReach() > 0) {
            drawItemBody(el, anim, res, clip, opacity);
            return;
        }
        // 範囲を塊に分けたフレーム（BX-313K）: 掛かる塊ごとに、塗りをその塊へ収めて描く（塊は重ならないので 2 度は塗らない。フィルターの層の中は
        // 塊を届く幅だけ広げると重なるので、外接矩形で描いて層を重ねるときに塊で切る）。掛かるかは描き直す範囲と同じ規則の余白（影・文字のはみ出し。
        // DrawOps#inkPad）で見る（描く支度は塊ごとに繰り返すので、クリップの足切りの広い余白では掛からない塊でも支度をした）
        double[] ink = inkBounds(el, res.pose());
        for (int k = 0, n = damage.blockCount(); k < n; k++) {
            if (ink != null && (ink[2] <= damage.blockX0(k) || ink[0] >= damage.blockX1(k) || ink[3] <= damage.blockY0(k) || ink[1] >= damage.blockY1(k))) {
                continue;
            }
            damage.bound(k);
            try {
                drawItemBody(el, anim, res, clip, opacity);
            } finally {
                damage.unbound();
            }
        }
    }

    private final float[] scratchRx = new float[4], scratchRy = new float[4];
    private final double[] inkScratch = new double[4];

    /** 項目の描く範囲（デバイス画素。描き直す範囲と同じ余白と縁の 2 画素つき）。範囲の決まらない項目（3D・節・有限でない姿勢）は null。 */
    private double[] inkBounds(PaintItem el, Matrix2D pose) {
        ElementType type = el.type();
        if (type == ElementType.SCENE || type == ElementType.NODE || !pose.isFinite()) return null;
        String text = el.text();
        float pad = io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps.inkPad(el.fontHeight(), el.shadowBlur(), text != null && !text.isEmpty(), el.height());
        double[] b = ItemClips.deviceBounds(pose, el.x() - pad, el.y() - pad, el.x() + el.width() + pad, el.y() + el.height() + pad, inkScratch);
        b[0] -= 2;
        b[1] -= 2;
        b[2] += 2;
        b[3] += 2;
        return b;
    }

    private void drawItemBody(PaintItem el, AnimatedValues anim, Resolved res, Clip clip, float opacity) {
        radii(el, anim, scratchRx, scratchRy);
        float[] rx = scratchRx, ry = scratchRy;
        ElementType type = el.type();

        if (type == ElementType.CIRCLE_BORDER && itemRaster.drawCircleBorder(el, anim, res, clip, opacity)) return;
        if (type == ElementType.ROUNDED_BORDER) {
            RoundedBorderSpec spec = el.roundedBorder();
            if (spec != null) itemRaster.drawRoundedBorder(el, spec, rx, ry, res, clip, opacity);
            return;
        }
        itemRaster.drawBackground(el, anim, rx, ry, res, clip, opacity);
        if (itemRaster.drawHostText(el, rx, ry, res, clip, opacity)) return; // 字形をホストが描く書体の文字（HostTextFace。BX-365F）
        // 部品の図形（項目の箱に相対の矩形・線分。描画器は部品の種類を知らない。BX-323C ②）
        if (el.figure() != null) itemRaster.drawFigure(el, anim, rx, ry, res, clip, opacity);

        // 網羅形の switch（default なし）。経路を足したらここがコンパイルで直し漏れを知らせる
        switch (type.rasterRoute()) {
            case SCENE -> itemRaster.drawScene3d(el, rx, ry, res, clip, opacity);
            case IMAGE -> itemRaster.drawImage(el, rx, ry, res, clip, opacity);
            case TEXT_IF_ANY -> {
                if (el.text() != null && !el.text().isEmpty()) textRaster.drawText(el, anim, res, clip, opacity);
            }
            case BORDER_ONLY -> { }
        }
    }

    /** 角ごとの横・縦の半径（左上・右上・右下・左下の順）。要素の箱に収まるよう切り詰める。 */
    private static void radii(PaintItem el, AnimatedValues anim, float[] rx, float[] ry) {
        float w = el.width(), h = el.height();
        Corners c = el.borderRadii();
        if (c != null && c.isElliptical()) {
            float hw = w / 2f, hh = h / 2f;
            setEllipticalRadius(rx, ry, 0, c.topLeft(), c.topLeftV(), hw, hh);
            setEllipticalRadius(rx, ry, 1, c.topRight(), c.topRightV(), hw, hh);
            setEllipticalRadius(rx, ry, 2, c.bottomRight(), c.bottomRightV(), hw, hh);
            setEllipticalRadius(rx, ry, 3, c.bottomLeft(), c.bottomLeftV(), hw, hh);
            return;
        }
        if (c != null) {
            float limit = Math.min(w, h) / 2f;
            rx[0] = ry[0] = Math.max(0f, Math.min(c.topLeft(), limit));
            rx[1] = ry[1] = Math.max(0f, Math.min(c.topRight(), limit));
            rx[2] = ry[2] = Math.max(0f, Math.min(c.bottomRight(), limit));
            rx[3] = ry[3] = Math.max(0f, Math.min(c.bottomLeft(), limit));
            return;
        }
        if (anim.radiusData != null && anim.radiusData.length >= 4) {
            float limit = Math.min(w, h) / 2f;
            for (int i = 0; i < 4; i++) rx[i] = ry[i] = Math.max(0f, Math.min(anim.radiusData[i], limit));
            return;
        }
        rx[0] = rx[1] = rx[2] = rx[3] = 0f;
        ry[0] = ry[1] = ry[2] = ry[3] = 0f;
    }

    private static void setEllipticalRadius(float[] rx, float[] ry, int i, float hx, float vy, float hw, float hh) {
        float x = Math.min(hx, hw), y = Math.min(vy, hh);
        if (x <= 0f || y <= 0f) { rx[i] = 0f; ry[i] = 0f; }
        else { rx[i] = x; ry[i] = y; }
    }

    // ------------------------------------------------------------------ 画素を書く命令と帯の実行

    final OpPool pool = new OpPool();
    final StripQueue queue;

    /**
     * 局所の矩形 {@code (bx0,by0)-(bx1,by1)} を姿勢 {@code pose} で写した範囲の画素ごとに {@code shader} を呼び、
     * クリップと不透明度を掛けて重ねる。画素の中心を逆変換した点で評価する。描く範囲は、画素の正方形が写した四角形に触れる画素
     * （軸平行の姿勢では外接矩形。斜めの姿勢では外接矩形の隅を除く。BX-270）で、範囲の外ではシェーダーを呼ばない。
     */
    void paint(Matrix2D pose, float bx0, float by0, float bx1, float by1, Clip clip, float opacity, Shader shader) {
        paint(pose, bx0, by0, bx1, by1, clip, opacity, shader, null);
    }

    /**
     * 同上。形の値 {@code ring}（{@link Ring}）から導く区間は、距離の計算なしに行ごとの塗り（または省略）で済ませる（結果は画素ごとの評価と
     * 同じ）。縁・角・継ぎ目・クリップの被覆率が 1 と言えない画素だけをシェーダーで評価する。
     * {@code ring} がある（呼び出し側がシェーダーを純粋と保証する）塗りは、溜めて帯ごとに実行する。
     */
    void paint(Matrix2D pose, float bx0, float by0, float bx1, float by1, Clip clip, float opacity, Shader shader, Ring ring) {
        if (opacity <= 0f || !(bx1 > bx0) || !(by1 > by0)) return;
        Matrix2D inv = pose.invert();
        if (inv == null || !inv.isFinite()) return;
        int[] r = paintRange(pose, bx0, by0, bx1, by1, clip);
        if (r == null) return;
        PixelOps.PaintOp op = pool.acquirePaint();
        op.rowRing(false); op.nq(0);
        op.px(raster.target().pixels());
        op.w(raster.targetWidth());
        op.x0(r[0]); op.y0(r[1]); op.x1(r[2]); op.y1(r[3]);
        op.pose(pose); op.inv(inv); op.clip(clip); op.opacity(opacity); op.shader(shader); op.ring(ring);
        op.clipped(!clip.parts().isEmpty());
        boolean axis = pose.b() == 0.0 && pose.c() == 0.0;
        op.bounded(!axis); // 描く範囲は命令の意味（軸平行では外接矩形と同じ）。近道の切り替えによらない
        if (op.bounded()) PixelOps.boundQuad(pose, bx0, by0, bx1, by1, op.bound);
        if (fastSolid && ring != null) op.regions(ring, opacity, axis);
        queue.submit(op, ring != null);
    }

    /**
     * 局所の矩形を姿勢で写してクリップと交わらせた画素の範囲 {@code {x0, y0, x1, y1}}（空なら null）。汚れた範囲も広げる。
     * 差分描画のフレームでは、実際に塗る範囲をダメージの外接矩形に収める（外の画素は前のフレームのまま残す）。
     */
    int[] paintRange(Matrix2D pose, float bx0, float by0, float bx1, float by1, Clip clip) {
        double[] b = ItemClips.deviceBounds(pose, bx0, by0, bx1, by1, boundsScratch);
        int x0 = Math.max(clip.x0(), (int) Math.floor(b[0])), y0 = Math.max(clip.y0(), (int) Math.floor(b[1]));
        int x1 = Math.min(clip.x1(), (int) Math.ceil(b[2])), y1 = Math.min(clip.y1(), (int) Math.ceil(b[3]));
        if (x1 <= x0 || y1 <= y0) return null;
        if (partialActive) { // フィルターの層の中はフィルターの届く幅だけ広げる（BX-303）
            int e = filterReach();
            x0 = Math.max(x0, damage.x0() - e);
            y0 = Math.max(y0, damage.y0() - e);
            x1 = Math.min(x1, damage.x1() + e);
            y1 = Math.min(y1, damage.y1() + e);
            if (x1 <= x0 || y1 <= y0) return null;
        }
        raster.dirty().add(x0, y0, x1, y1);
        return new int[]{x0, y0, x1, y1};
    }

    /** 角丸矩形を単色で塗る（GPU の画布が受け取ればそちら、受け取らなければ CPU の命令を記録する）。 */
    void fillRoundRect(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry, int argb, Clip clip, float opacity) {
        if ((argb >>> 24) == 0) return;
        if (GpuAttempt.fillRoundRect(route.current(), pose, x0, y0, x1, y1, rx, ry, argb, clip, opacity)) return;
        final float[] crx = freezeRadii(rx), cry = freezeRadii(ry);
        int pm = Pixmap.premultiply(argb);
        float scale = (float) pose.meanScale();
        float m = 1f / Math.max(scale, 0.01f);
        paint(pose, x0 - m, y0 - m, x1 + m, y1 + m, clip, opacity, (lx, ly) -> {
            float cov = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, crx, cry), scale);
            return cov <= 0f ? 0 : SoftShapes.scalePremul(pm, cov);
        }, Ring.fill(x0, y0, x1, y1, crx, cry, scale, pm));
    }

    static float[] freezeRadii(float[] a) {
        if (a == PixelOps.ZERO4 || (a[0] == 0f && a[1] == 0f && a[2] == 0f && a[3] == 0f)) return PixelOps.ZERO4;
        return a.clone();
    }

    void fillRect(Matrix2D pose, float x0, float y0, float x1, float y1, int argb, Clip clip, float opacity) {
        fillRoundRect(pose, x0, y0, x1, y1, PixelOps.ZERO4, PixelOps.ZERO4, argb, clip, opacity);
    }

    /** グラデーション {@code g}（座標を {@code (gdx, gdy)} ずらして読む。描く項目の基準のずれ）で角丸矩形を塗る。 */
    void drawGradient(ShaderGradient g, float gdx, float gdy, float x0, float y0, float x1, float y1, float[] rx, float[] ry, Resolved res,
                      Clip clip, float opacity) {
        if (GpuAttempt.gradient(route.current(), res.pose(), x0, y0, x1, y1, rx, ry, g, gdx, gdy, clip, opacity)) return;
        itemRaster.recordGradient(g, gdx, gdy, x0, y0, x1, y1, rx, ry, res, clip, opacity);
    }

    // ------------------------------------------------------------------ 部品の図形の作業表

    final float[] scratchRadA = new float[4], scratchRadB = new float[4];

    static float[] fill4(float[] dst, float v) {
        dst[0] = dst[1] = dst[2] = dst[3] = v;
        return dst;
    }
}
