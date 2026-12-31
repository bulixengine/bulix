package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.renderer_ports.LayerStore;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.LayerCost;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DamageRegion;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.LayerFx;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.RetainedSegments;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileCompositor;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileSurface;
import java.util.Arrays;

/**
 * CPU の描画器の保つ層の置き場（BX-301・BX-303〜BX-306。BX-296 で簿記 {@link RetainedLayers} から分けた）: 層の画素と段の画素を疎なタイルの面
 * {@link TileSurface} に持つ。層は描き直すフレームだけ層の大きさの作業用の画素を借りて描き（簿記の {@link RetainedLayers#scratch}）、走査の後に
 * 層自身のフィルターをかけてからタイルへ詰める。段は画面の描き直すタイルへ直に描いて詰め、下の保つ層の動く範囲が掛からないタイルを下の段へ併合する
 * （{@link RetainedSegments}）。重ねは画面の 64×64 のタイルごとに L1 に収まる作業用の画素の上で段と層を全部重ねてから画面へ写し、並列のバリアは
 * 1 フレームに 1 つ（{@link TileCompositor}。BX-304）。根へ直に重ねる {@code backdrop-filter} は、描く順で前の段と層を重ねた絵を読む（{@link #below}。
 * BX-305）。背景が不透明でなければ層を保たずに描き直させ、読んだ範囲と塗りの色を答える（簿記の {@link RetainRefusal} が覚え、シーンがその範囲で
 * 変わるか塗りの色が変われば試し直す。BX-313E）。
 * スレッドセーフではない。
 */
public final class CpuLayerStore implements LayerStore {
    /**
     * 保つ層と段の画素のバイトの上限（決定 CK ④。BX-296 で見積もりを今の持ち方に合わせ、64 → 128 MB）: 描く前に値で決める上からの見積もりで、
     * 初めの段は画面、層の上の段は層の画面の大きさ（画面で抑える）、層は窓で切った包含矩形 × 倍率 × 画素の比（ぼかしの縮めた倍率を含む）、
     * 層を描く作業用の画素は層の間で使い回す 1 枚。タイルは透明なら持たないので、実際に持つのは見積もりより小さい（`backdrop-filter` 抜きの
     * showcase の 26 層で見積もり 87 MB・実際 11.7 MB。900×600）。
     */
    public static final long MAX_BYTES = 128L << 20;
    /** 層の画素の 1 辺の上限（走査器の {@code WalkPoses.MAX_PX} と同じ）。 */
    static final int WALK_MAX_PX = 8192;
    /** 層の窓の格子と余白（層の画素。走査器の {@code WalkPoses.WINDOW_GRID}・{@code WINDOW_MARGIN} と同じ）。 */
    static final int WINDOW_GRID = 256, WINDOW_MARGIN = 64;

    private final RetainedLayers book;
    /** 面の予算の勘定（BX-313J。描画器が替える。保つ層の上限を予算の空きまでにする）と、タイルの面を作った回数。 */
    ResourceAccount account = ResourceAccount.detached();

    public ResourceAccount account() { return account; }

    public void account(ResourceAccount v) { account = v; }
    long created;

    public long created() { return created; }
    private final SceneRasterizer r;
    private final int w, h;
    /** このフレームの層の動く範囲が掛かるタイル（{@link #composite}。印だけを使い、外接矩形は使わない）。 */
    private final DamageRegion envTiles = new DamageRegion();
    /** このフレームに重ねる範囲が掛かるタイル（{@link #composite}。印だけを使う）。 */
    private final DamageRegion regionTiles = new DamageRegion();
    private final TileCompositor compositor;
    /** 段と層のタイルの空き（全ての面で分け合う）。 */
    private final TileSurface.Pool tilePool;
    private final RetainedSegments segments;
    private TileSurface[] tiles = new TileSurface[0];
    /** 背景の口（走査の間だけ画面の描画先に付ける）と、読む範囲が根の段の描き直す範囲に収まらなかったフレームの印（BX-305）。 */
    private final CpuRaster.BackdropSource backdrops = this::below;
    private boolean missed;
    /** このフレームの背景のフィルターが不透明でない背景を読んだ（層を保たずに描き直させる。BX-305）と、読んだ範囲の和（デバイス画素）。 */
    private boolean translucent;
    private final int[] translucentArea = new int[4];
    private final int[] belowIn = new int[4], belowOut = new int[4];

    CpuLayerStore(RetainedLayers book) {
        this.book = book;
        this.r = book.r;
        this.w = book.w;
        this.h = book.h;
        this.tilePool = TileSurface.Pool.forScreen(w, h);
        this.segments = new RetainedSegments(r.screen, tilePool); // 段は画面の描き直すタイルへ描いてから詰める
        this.compositor = new TileCompositor(w, h);
    }

    /** どの層割りも保てる（背景を読むシーンも。不透明でない背景を読んだフレームは {@link #pack} が答える）。 */
    @Override
    public boolean accepts(Layerization wanted) {
        return true;
    }

    /**
     * 採る順に、層の上の段と層の画素のバイトの見積もり（{@link #MAX_BYTES}）を足して上限と面の予算の空きに収まる所まで。値と予算で決まる（同じ
     * 層割り・画面・画素の比・予算の空きなら同じ数）。予算にだけ削られたら勘定へ知らせる（BX-313J）。
     */
    @Override
    public int affordable(Layerization wanted) {
        long screen = 4L * w * h, used = screen, work = 0L; // 初めの段と、層を描く作業用の画素（層の間で 1 枚を使い回す）
        long room = account.headroom(ResourceAccount.CPU_RETAINED); // 予算の空き（画面は勘定の cpu.screen に数えてあるので、見積もりの初めの段を除いて比べる）
        float dpr = r.dpr;
        double diag = Math.hypot(w, h);
        int n = 0;
        for (; n < wanted.size(); n++) {
            int i = wanted.byPriority(n);
            var l = wanted.layer(i);
            float[] bb = wanted.bounds(i);
            double bw = bb[2] - bb[0], bh = bb[3] - bb[1];
            double kd = wanted.scale(i) * dpr, k = kd / Layerization.blurDivisor(l, kd);
            // 層の画素は窓（画面を層の画素へ逆に写した外接矩形 + 余白・格子）で切る
            long side = (long) Math.ceil(diag * k / dpr) + 2L * (WINDOW_MARGIN + WINDOW_GRID);
            long lw = Math.min(Math.min(WALK_MAX_PX, (long) Math.ceil(bw * k) + 4), side);
            long lh = Math.min(Math.min(WALK_MAX_PX, (long) Math.ceil(bh * k) + 4), side);
            // 層の上の段は、層の動く範囲に掛かるタイルだけを持つ（ほかは下の段へ併合する。BX-301）: 画面で抑えた層の画面の大きさ
            long seg = Math.min(screen, 4L * (long) Math.ceil(bw * kd + 2 * TileSurface.SIZE) * (long) Math.ceil(bh * kd + 2 * TileSurface.SIZE));
            long px = 4L * lw * lh, cost = seg + px + Math.max(0L, px - work);
            if (used + cost > MAX_BYTES) break;
            if (used - screen + cost > room) {
                account.starve(ResourceAccount.CPU_RETAINED);
                break;
            }
            used += cost;
            work = Math.max(work, px);
        }
        return n;
    }

    @Override public boolean keepsPixels() { return true; }

    @Override public boolean drawsCpuPixels() { return true; }

    @Override
    public void remap(int[] from) {
        TileSurface[] out = new TileSurface[from.length];
        boolean[] kept = new boolean[tiles.length];
        for (int j = 0; j < from.length; j++) {
            if (from[j] < 0 || from[j] >= tiles.length) continue;
            out[j] = tiles[from[j]];
            kept[from[j]] = true;
        }
        for (int i = 0; i < tiles.length; i++) if (!kept[i] && tiles[i] != null) tiles[i].clearAll();
        tiles = out;
    }

    /** 全面なら段のタイルを全部消す。差分なら根の段の範囲（簿記の {@link RetainedLayers#rootDamage}）のタイルを消す。 */
    @Override
    public void begin(boolean full, int[] rootScissor) {
        segments.begin(full, book.rootDamage);
        missed = false;
        translucent = false;
        Arrays.fill(translucentArea, 0);
        r.screen.backdropSource(backdrops);
    }

    @Override
    public boolean prepare(int i, int lw, int lh) {
        if (tiles.length <= i) tiles = Arrays.copyOf(tiles, i + 1);
        TileSurface t = tiles[i];
        if (t != null && t.width == Math.max(1, lw) && t.height == Math.max(1, lh)) return false;
        if (t != null) t.clearAll();
        tiles[i] = new TileSurface(lw, lh, tilePool);
        created++;
        return true;
    }

    /** タイルの格子の上のずれだけ、参照を動かしてずらす（画素を写さない。BX-313F）。 */
    @Override
    public boolean shift(int i, int dx, int dy) {
        TileSurface t = i < tiles.length ? tiles[i] : null;
        if (t == null || (dx & (TileSurface.SIZE - 1)) != 0 || (dy & (TileSurface.SIZE - 1)) != 0) return false;
        return t.shift(dx >> TileSurface.SHIFT, dy >> TileSurface.SHIFT);
    }

    /** 全部なら層のタイルを全部消す。範囲なら層の描き直す範囲（簿記の {@code Surface#damage}）のタイルを消す。 */
    @Override
    public void redraw(int i, int[] scissor, LayerSpec spec, Matrix2D local) {
        if (scissor == null) tiles[i].clearAll();
        else if (scissor.length > 0) tiles[i].clearTiles(book.layers[i].damage);
    }

    @Override
    public boolean pastes() { return false; }

    @Override
    public LayerCost.Weights costWeights() { return LayerCost.Weights.CPU; }

    @Override
    public boolean place(int i, Matrix2D toScreen, float opacity, LayerSpec spec, GpuClip[] clips, int[] bounds, boolean nested) { return true; }

    @Override public void envelope(int m, int[] env) { segments.envelope(m, env); }

    @Override public void openSegment(int seg) { segments.open(seg); }

    @Override public void openLayer(int i) { }

    /** 層の画素を詰め、今の描く先（根の段の一番内側のグループの層）へ写す（1 本で）。 */
    @Override
    public void paste(int i, int x0, int y0, int x1, int y1) {
        RetainedLayers.Surface l = book.layers[i];
        pack(i);
        if (tiles[i] == null) return;
        CpuRaster dst = r.raster;
        compositor.paste(tiles[i], l.toScreen, l.opacity, l.spec != null ? l.spec.blend() : null, l.clip, l.bounds, dst.target(), x0, y0, x1, y1);
        dst.touched(x0, y0, x1, y1);
    }

    /**
     * 走査の後: この走査で描いた層の画素にフィルターをかけてタイルへ詰める。このフレームの背景のフィルターが不透明でない背景を読んだら
     * {@link #GIVE_UP}（この形と塗りの色の組は以後保たない）、読む範囲が根の段の描き直す範囲に収まらなかったら {@link #REDRAW}。
     */
    @Override
    public int pack() {
        for (int i = 0; i < book.layers.length; i++) pack(i);
        if (translucent) return GIVE_UP;
        return missed ? REDRAW : PACKED;
    }

    /** 不透明でない背景を読んだ（{@link #BACKDROP}）: 範囲は読んだ範囲の和。 */
    @Override
    public int refusal(int[] area) {
        if (!translucent) return 0;
        System.arraycopy(translucentArea, 0, area, 0, 4);
        return BACKDROP;
    }

    /** 背景は塗りの色の上で読む（{@link #below}）: 塗りの色と、根が閉じた群のときに下へ敷く色。 */
    @Override
    public long inputs(int reason) {
        return reason == BACKDROP ? ((long) r.screen.clearColor() << 32) | (r.screen.canvasUnder() & 0xFFFFFFFFL) : 0L;
    }

    /**
     * 層 {@code i} を、この走査で描いていれば仕上げる: 層自身のフィルターを局所の座標で 1 度だけかけ（倍率は局所の姿勢から。描き直したのは層の
     * 全部）、全面ならタイルを全部、差分なら振り分けた範囲のタイルを詰め、作業用の画素を透明へ戻して返す。
     */
    private void pack(int i) {
        RetainedLayers.Surface l = book.layers[i];
        if (l == null || l.draw == null || !l.draw.isRootAllocated() || i >= tiles.length || tiles[i] == null) return;
        l.draw.endFrame(); // 開いたままのグループの層を返す
        boolean filtered = l.dirty && l.spec != null && !l.spec.filters().isEmpty();
        Pixmap pm = l.draw.root();
        int[] drawn = l.draw.dirtyBounds();
        if (filtered) {
            LayerFx.filter(pm, new int[]{0, 0, l.w, l.h}, l.spec.filters(), new double[]{l.local.a(), l.local.b(), l.local.c(), l.local.d()},
                    l.draw.filterScratch());
            drawn = new int[]{0, 0, l.w, l.h};
        }
        if (l.dirty && drawn != null) {
            int[] src = pm.pixels();
            int x0 = Math.max(0, drawn[0]), y0 = Math.max(0, drawn[1]), x1 = Math.min(l.w, drawn[2]), y1 = Math.min(l.h, drawn[3]);
            for (int ty = y0 >> TileSurface.SHIFT, tye = (y1 - 1) >> TileSurface.SHIFT; y1 > y0 && ty <= tye; ty++) {
                for (int tx = x0 >> TileSurface.SHIFT, txe = (x1 - 1) >> TileSurface.SHIFT; x1 > x0 && tx <= txe; tx++) {
                    if (l.partial && !l.damage.isTileDirty(tx, ty)) continue; // 範囲の外は前のまま
                    tiles[i].put(tx, ty, src, l.w);
                }
            }
        }
        book.giveBack(l, filtered || drawn == null ? null : drawn);
    }

    /**
     * 段と層を描く順に合成の器 {@link TileCompositor} へ登録し、重ねる範囲が掛かる画面のタイルを 1 度に重ねる（BX-304。バリア 1 つ）。差分の
     * フレームは、どの層の動く範囲にも掛からず描き直してもいないタイル（画面の絵が前のフレームから変わらない）を飛ばす。重ねた後、動く範囲に
     * 掛からないタイルを段から放す（画面がそのタイルの絵を持ち、描き直すまで重ね直さない。Chrome の根の層の画素を画面が兼ねる形）。
     */
    @Override
    public long composite(int[] region, int[] order, int orderN) {
        segments.close();
        int[] envs = book.envs;
        envTiles.reset(w, h);
        for (int m = 0; m < orderN; m++) envTiles.add(envs[4 * m], envs[4 * m + 1], envs[4 * m + 2], envs[4 * m + 3]);
        compositor.begin();
        for (int e = 0; e <= orderN; e++) {
            TileSurface sg = segments.surface(e);
            if (sg != null) compositor.segment(sg);
            if (e == orderN) break;
            addLayer(order[e]);
        }
        if (region == null) {
            compositor.allTiles();
        } else {
            regionTiles.reset(w, h);
            for (int o = 0; o + 3 < region.length; o += 4) regionTiles.add(region[o], region[o + 1], region[o] + region[o + 2], region[o + 1] + region[o + 3]);
            if (!regionTiles.isEmpty()) {
                for (int ty = regionTiles.y0() >> TileSurface.SHIFT, tye = (regionTiles.y1() - 1) >> TileSurface.SHIFT; ty <= tye; ty++) {
                    for (int tx = regionTiles.x0() >> TileSurface.SHIFT, txe = (regionTiles.x1() - 1) >> TileSurface.SHIFT; tx <= txe; tx++) {
                        if (regionTiles.isTileDirty(tx, ty) && !held(tx, ty)) compositor.tile(tx, ty);
                    }
                }
            }
        }
        long before = compositor.composited();
        compositor.run(r.screen.root(), r.screen.canvasFill(), r.screen.canvasUnder());
        long composed = compositor.composited() - before;
        segments.dropStill(envTiles, region == null ? null : book.rootDamage);
        segments.finish(orderN + 1); // 使わなくなった段のタイルを空きへ返す
        return composed;
    }

    /** 層 {@code i} を合成の器へ登録する（重ねる範囲が無い・タイルが無いなら何もしない）。 */
    private void addLayer(int i) {
        RetainedLayers.Surface l = book.layers[i];
        if (l == null || !l.present || i >= tiles.length || tiles[i] == null) return;
        compositor.layer(tiles[i], l.toScreen, l.opacity, l.spec != null ? l.spec.blend() : null, l.clip, l.bounds);
    }

    /** 差分のフレームで、タイル {@code (tx, ty)} の画面の絵が前のフレームのままか（どの層の動く範囲にも掛からず、描き直していない）。 */
    private boolean held(int tx, int ty) {
        return !envTiles.isTileDirty(tx, ty) && !book.rootDamage.isTileDirty(tx, ty);
    }

    /**
     * 根へ直に重ねる {@code backdrop-filter} の背景（{@link CpuRaster.BackdropSource}。BX-305）: 描く順で前の段と層（この走査で描いた層は詰める）を
     * 塗りの色の上に重ね、画面にある今の段の中身を上に重ねた絵を、読む範囲 {@code in} の掛かるタイルだけ {@code into} へ描く。Chrome が背景の
     * フィルターの下の絵を合成の途中の絵から読むのと同じ。読む範囲が根の段の描き直す範囲のタイルに収まらなければ（前の段と今の段のタイルが前の
     * フレームの絵のまま）、背景に不透明でない画素があれば（段へ貼った絵を下の上へ重ねても同じ絵にならない）、このフレームを描き直させる
     * （後者は層を保たずに）。
     */
    private int[] below(Pixmap into, int[] areas) {
        int[] in = belowIn;
        System.arraycopy(areas, 4, in, 0, 4);
        r.queue.flush();
        int[] order = book.order;
        int orderN = book.orderN, seg = book.seg;
        for (int m = 0; m < orderN; m++) pack(order[m]);
        int tx0 = Math.max(0, in[0]) >> TileSurface.SHIFT, ty0 = Math.max(0, in[1]) >> TileSurface.SHIFT;
        int tx1 = (Math.min(w, in[2]) - 1) >> TileSurface.SHIFT, ty1 = (Math.min(h, in[3]) - 1) >> TileSurface.SHIFT;
        int[] out = belowOut;
        out[0] = tx0 << TileSurface.SHIFT;
        out[1] = ty0 << TileSurface.SHIFT;
        out[2] = Math.min(w, (tx1 + 1) << TileSurface.SHIFT);
        out[3] = Math.min(h, (ty1 + 1) << TileSurface.SHIFT);
        if (tx1 < tx0 || ty1 < ty0) return out;
        if (!book.full && !covered(tx0, ty0, tx1, ty1)) {
            missed = true; // 前の段と今の段の、範囲の外のタイルは前のフレームの絵（このフレームの中身ではない）
        }
        compositor.begin();
        for (int e = 0; e < seg; e++) {
            TileSurface sg = segments.surface(e);
            if (sg != null) compositor.segment(sg);
            if (e < orderN) addLayer(order[e]);
        }
        for (int ty = ty0; ty <= ty1; ty++) for (int tx = tx0; tx <= tx1; tx++) compositor.tile(tx, ty);
        compositor.run(into, r.screen.canvasFill(), r.screen.canvasUnder()); // 背景のフィルターの背景は塗りの色の上（BX-322 ②）
        int[] bp = into.pixels(), sp = r.screen.root().pixels();
        boolean opaque = true;
        for (int y = Math.max(0, in[1]), ye = Math.min(h, in[3]); y < ye; y++) {
            for (int x = Math.max(0, in[0]), xe = Math.min(w, in[2]), i = y * w + x; x < xe; x++, i++) {
                int c = sp[i];
                int b = c == 0 ? bp[i] : SoftShapes.over(c, bp[i]);
                bp[i] = b;
                if ((b >>> 24) != 0xFF) opaque = false;
            }
        }
        if (!opaque) {
            int[] a = translucentArea;
            boolean first = !translucent;
            a[0] = first ? in[0] : Math.min(a[0], in[0]);
            a[1] = first ? in[1] : Math.min(a[1], in[1]);
            a[2] = first ? in[2] : Math.max(a[2], in[2]);
            a[3] = first ? in[3] : Math.max(a[3], in[3]);
            translucent = true;
        }
        return out;
    }

    /** タイル {@code [tx0, tx1] × [ty0, ty1]} が全て根の段の描き直す範囲に入っているか。 */
    private boolean covered(int tx0, int ty0, int tx1, int ty1) {
        for (int ty = ty0; ty <= ty1; ty++) for (int tx = tx0; tx <= tx1; tx++) if (!book.rootDamage.isTileDirty(tx, ty)) return false;
        return true;
    }

    @Override
    public void end(boolean done) {
        if (!done) segments.abandon();
        tilePool.endFrame();
        r.screen.backdropSource(null);
    }

    @Override
    public void drop() {
        segments.drop();
        for (TileSurface t : tiles) if (t != null) t.clearAll();
        tiles = new TileSurface[0];
        tilePool.endFrame();
    }

    /** 持っている画素のバイト（段のタイル・層のタイル・空きのタイル・合成の並列の数ごとの 16 KB のタイル。段は画面へ描くので数えない）。 */
    @Override
    public long heldBytes() {
        long n = segments.bytes() + tilePool.bytes() + compositor.bytes();
        for (TileSurface t : tiles) if (t != null) n += t.bytes();
        return n;
    }

    /** {@link #heldBytes} のうち捨てても残る合成の作業用のタイルのバイト（資源の勘定では再生成できる分に数えない。BX-313J）。 */
    public long fixedBytes() { return compositor.bytes(); }

    /** 段のタイルを下の段へ併合するか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#squashSegments}）。 */
    public void squash(boolean on) { segments.squash(on); }

    boolean squash() { return segments.squash(); }

    /** 段の画素（試験）。 */
    public RetainedSegments segments() { return segments; }

    /** 保つ層 {@code i} のタイルの面（無ければ null。試験）。 */
    public TileSurface layerTiles(int i) { return i < tiles.length ? tiles[i] : null; }
}
