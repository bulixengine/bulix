package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipChainPart;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DamageRegion;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DirtyRect;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.FilterScratch;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.LayerFx;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.PixelBlend;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.PixmapPool;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.Rows;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import java.util.ArrayList;
import java.util.List;

/**
 * CPU ラスタの「描画先」まわりの状態を束ねる: 根の {@link Pixmap}（実際に塗るまで確保しない）・いま描いている先・
 * グループの層のスタック・CPU が塗った範囲（{@link DirtyRect}）・層用 Pixmap のプール。
 *
 * <p>{@code SoftwareRenderBackend} は「記録（姿勢・クリップ・範囲）」と {@link GpuSink} への問い合わせだけを行い、
 * 画素の置き場と層の合成（フィルター → クリップ → 背景 → マスク → 不透明度・混合モード）はここが受け持つ。
 * {@link GpuSink} を知るのは、GPU の描画先を読み戻して CPU で混ぜるとき（{@link #closeCpuLayer}）だけ。
 * スレッドセーフではない。
 */
public final class CpuRaster {

    /** 開いている層。{@code parentDirty} は層を開く前の（親の）描いた範囲。GPU の層は {@code pixmap} が null。 */
    public static final class Layer {
        public final Group group;
        public final Pixmap pixmap;
        final int[] parentDirty;
        /** 錨の祖先の切り抜き（{@link Group#clip} をデバイス画素にしたもの。無ければ null）。フィルターの出力と貼る背景を切る（BX-322 ①）。 */
        final Clip ancestors;
        /** 中の項目が掛けない祖先の連鎖（この層か外側の層が重ねるときに掛ける。{@link ItemClips#skip}。無ければ null）。 */
        final List<ClipChainPart> skip;
        Pixmap maskPixmap;
        int[] maskRegion;

        Layer(Group group, Pixmap pixmap, int[] parentDirty, Clip ancestors, List<ClipChainPart> skip) {
            this.group = group;
            this.pixmap = pixmap;
            this.parentDirty = parentDirty;
            this.ancestors = ancestors;
            this.skip = skip;
        }

        public boolean isMask() {
            return group.mask();
        }
    }

    private final int w, h;
    private final PixmapPool pool;
    private final FilterScratch fx;
    private final DirtyRect dirty = new DirtyRect();
    private final ArrayList<Layer> layers = new ArrayList<>();
    /** 診断の口（命令は {@link StripQueue}、層の処理はここから渡す）。 */
    public final RasterProbe probe = new RasterProbe();
    /** 根の描画先。CPU が実際に画素を塗るまで確保しない。 */
    private Pixmap root;
    /** いま描いている先（グループの層の中なら、その層）。根を指すときは {@link #root}（未確保なら null）。 */
    private Pixmap target;
    /**
     * UA の塗りの色（事前乗算）と、根のグループの下へ後から敷く色（根が閉じた群のフレームだけ塗りの色。でなければ 0 で、根は塗りの色で消す）、
     * フレームの終わりに敷く範囲（全面か汚れたタイル。BX-322 ②）。
     */
    private int clear, canvas;
    private boolean underAll;
    private DamageRegion underTiles;
    /**
     * 根へ直に重ねる {@code backdrop-filter} が読む背景（BX-305。null なら根の画素そのもの）: 保つ層の描画器は段ごとに根の画素へ描くので、
     * 根の画素には今の段の中身しか無い。背景は下の段と層を重ねた絵から作る（{@code RetainedLayers}）。
     */
    BackdropSource backdropSource;

    public void backdropSource(BackdropSource v) { backdropSource = v; }

    /** 根へ直に重ねる {@code backdrop-filter} の背景を作る口（BX-305）。 */
    public interface BackdropSource {
        /**
         * 読む範囲（{@code areas} の 5〜8 語。{@link LayerFx#backdropArea}。デバイス画素）の背景の絵を、全部 0 の画素 {@code into}（根と同じ
         * 大きさ）へ描き、描いた範囲（読む範囲を含む。画面の中）を返す。根の画素の今の中身（描く順でこの要素より前のもの）も含める。
         */
        int[] compose(Pixmap into, int[] areas);
    }

    public CpuRaster(int w, int h) {
        this(w, h, new PixmapPool(w, h), new FilterScratch());
    }

    /** フィルターの作業用の画素 {@code fx} を別の描画先と分け合う描画先（保つ層の画素。BX-302 ②）。 */
    public CpuRaster(int w, int h, FilterScratch fx) {
        this(w, h, new PixmapPool(w, h), fx);
    }

    /**
     * 作業用の画素のプール {@code pool}（{@code w × h}）とフィルターの作業用の画素 {@code fx} を別の描画先と分け合う描画先（保つ層の段の
     * 作業用の画素）。
     */
    CpuRaster(int w, int h, PixmapPool pool, FilterScratch fx) {
        if (pool.width() != w || pool.height() != h) throw new IllegalArgumentException("プールの大きさが違う");
        this.w = w;
        this.h = h;
        this.pool = pool;
        this.fx = fx;
    }

    /** フィルターの作業用の画素（画面と保つ層の描画先で分け合う）。 */
    public FilterScratch filterScratch() {
        return fx;
    }

    /** 作業用の画素のプール（グループの層・マスク・背景の複写）。 */
    PixmapPool pool() {
        return pool;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    // ------------------------------------------------------------------ 描画先

    /** 根の描画先。初めて必要になったときに確保する。 */
    public Pixmap root() {
        Pixmap r = root;
        if (r == null) root = r = new Pixmap(w, h);
        return r;
    }

    public boolean isRootAllocated() {
        return root != null;
    }

    /**
     * 根の描画先を借りた画素 {@code pm}（{@code w × h}。透明）にする（保つ層の描画先。BX-301: 層の画素はタイルの面に持ち、描く間だけ作業用の
     * 画素を借りる）。層が開いていないときに呼ぶ。
     */
    public void adopt(Pixmap pm) {
        if (pm.width() != w || pm.height() != h) throw new IllegalArgumentException("大きさが違う");
        root = pm;
        target = pm;
        dirty.reset();
    }

    /** 根の描画先を外して返す（無ければ null）。描いた範囲も空にする。返した画素は借りた側が透明へ戻す。 */
    public Pixmap release() {
        Pixmap pm = root;
        root = null;
        target = null;
        dirty.reset();
        return pm;
    }

    /** いまの描画先。根を指していて未確保なら、ここで確保する（画素を書く直前に呼ぶ）。 */
    public Pixmap target() {
        Pixmap t = target;
        return t != null ? t : (target = root());
    }

    public int targetWidth() {
        return target != null ? target.width() : w;
    }

    public int targetHeight() {
        return target != null ? target.height() : h;
    }

    // ------------------------------------------------------------------ 汚れ範囲

    public DirtyRect dirty() {
        return dirty;
    }

    /** CPU が描いた範囲 {@code {x0, y0, x1, y1}}。何も描いていなければ null。 */
    public int[] dirtyBounds() {
        return dirty.bounds();
    }

    /** 根の描画先を {@code color}（事前乗算）で全面塗り直す。 */
    public void clearAll(int color) {
        java.util.Arrays.fill(root().pixels(), color);
    }

    /** 根の描画先の {@code [x0,x1) × [y0,y1)} を {@code color}（事前乗算）で塗り直す。 */
    void clearRect(int x0, int y0, int x1, int y1, int color) {
        Pixmap r = root();
        int[] px = r.pixels();
        int w = r.width();
        for (int y = y0; y < y1; y++) java.util.Arrays.fill(px, y * w + x0, y * w + x1, color);
    }

    /** 汚れているタイルだけを {@code color}（事前乗算）で塗り直す（差分描画）。 */
    void clearTiles(DamageRegion damage, int color) {
        Pixmap r = root();
        int[] px = r.pixels();
        int w = r.width(), h = r.height();
        for (int ty = 0, ny = damage.tilesY(); ty < ny; ty++) {
            for (int tx = 0, nx = damage.tilesX(); tx < nx; tx++) {
                if (!damage.isTileDirty(tx, ty)) continue;
                int ax0 = tx * DamageRegion.TILE, ay0 = ty * DamageRegion.TILE;
                int ax1 = Math.min(w, ax0 + DamageRegion.TILE), ay1 = Math.min(h, ay0 + DamageRegion.TILE);
                for (int y = ay0; y < ay1; y++) java.util.Arrays.fill(px, y * w + ax0, y * w + ax1, color);
            }
        }
    }

    /** 描いた範囲を透明に戻し、汚れ範囲を空にする。 */
    public void clearDirty() {
        int[] b = dirty.bounds();
        if (b != null) {
            int[] px = root().pixels();
            for (int y = b[1]; y < b[3]; y++) java.util.Arrays.fill(px, y * w + b[0], y * w + b[2], 0);
        }
        dirty.reset();
    }

    // ------------------------------------------------------------------ フレーム

    /**
     * フレームを始める。{@code clear} は UA の塗りの色（事前乗算）。{@code isolated} なら根のグループは閉じた群で（{@link
     * io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame#isolatesRoot}）、透明の上に描いて塗りの色は後から下へ敷く（BX-322 ②）。
     */
    public void beginFrame(int clear, boolean isolated) {
        target = root;
        this.clear = clear;
        this.canvas = isolated ? clear : 0;
        underAll = false;
        underTiles = null;
    }

    /**
     * 根を全面で消して開く。根が閉じた群なら透明で消し、フレームの終わりに塗りの色を下へ敷く（合成 1 §3.1: ルートのグループの背景は透明なので、
     * mix-blend-mode は UA の地の色と混ざらない。根へ直に重ねる背景のフィルターの背景には塗りの色も入る〈{@link LayerFx#backdrop} の
     * {@code under}〉）。群でなければ塗りの色で消す（混ぜる子孫の無い文書は今までどおり白い地へ直に描く: 半透明が重なる画素の 8 ビットの丸めが
     * 透明の上で重ねてから敷くのと 1 違う。BX-322 ②）。
     */
    public void openCanvas() {
        clearAll(canvas != 0 ? 0 : clear);
        underAll = true;
    }

    /** 汚れたタイルだけを消して開く（{@link #openCanvas} の差分の版）。 */
    public void openCanvasTiles(DamageRegion damage) {
        clearTiles(damage, canvas != 0 ? 0 : clear);
        underTiles = damage;
    }

    /** このフレームの UA の塗りの色（事前乗算。{@link #beginFrame}）。 */
    public int clearColor() { return clear; }

    /** 保つ層の合成が段と層を重ねる地の色（根が閉じた群なら透明）。 */
    public int canvasFill() { return canvas != 0 ? 0 : clear; }

    /** 保つ層の合成が重ねた絵の下へ敷く色（根が閉じた群なら塗りの色。でなければ 0）。 */
    public int canvasUnder() { return canvas; }

    /** 開いた範囲（全面か汚れたタイル）の根の画素の下へ塗りの色を敷く。 */
    private void underlay() {
        Pixmap r = root();
        int[] px = r.pixels();
        int w = r.width(), h = r.height(), c = canvas;
        if (underAll) {
            Rows.forEach(0, h, (long) w * h, (ya, yb) -> {
                for (int y = ya; y < yb; y++) LayerFx.under(px, y * w, y * w + w, c);
            });
            return;
        }
        DamageRegion d = underTiles;
        for (int ty = 0, ny = d.tilesY(); ty < ny; ty++) {
            for (int tx = 0, nx = d.tilesX(); tx < nx; tx++) {
                if (!d.isTileDirty(tx, ty)) continue;
                int ax0 = tx * DamageRegion.TILE, ay0 = ty * DamageRegion.TILE;
                int ax1 = Math.min(w, ax0 + DamageRegion.TILE), ay1 = Math.min(h, ay0 + DamageRegion.TILE);
                for (int y = ay0; y < ay1; y++) LayerFx.under(px, y * w + ax0, y * w + ax1, c);
            }
        }
    }

    /** 開いたままの層を全部返し、描画先を根へ戻す（根を {@link #openCanvas} で開いたなら塗りの色を下へ敷く）。 */
    public void endFrame() {
        if (canvas != 0 && (underAll || underTiles != null)) underlay();
        underAll = false;
        underTiles = null;
        while (!layers.isEmpty()) {
            Layer l = layers.remove(layers.size() - 1);
            if (l.pixmap != null) pool.give(l.pixmap);
            if (l.maskPixmap != null) pool.give(l.maskPixmap);
        }
        target = root;
    }

    // ------------------------------------------------------------------ 層のスタック

    public int depth() {
        return layers.size();
    }

    public Layer layerAt(int i) {
        return layers.get(i);
    }

    public Layer top() {
        return layers.isEmpty() ? null : layers.get(layers.size() - 1);
    }

    /** 画素を持つ（CPU の）層が 1 つでも開いているか。 */
    public boolean hasCpuLayer() {
        for (Layer o : layers) if (o.pixmap != null) return true;
        return false;
    }

    /** GPU が持つ層（画素は持たない）を開いたことにする。 */
    public void pushGpuLayer(Group g, List<ClipChainPart> skip) {
        layers.add(new Layer(g, null, null, null, skip));
    }

    /** 一番内側の層の中の項目が掛けない祖先の連鎖（{@link Layer#skip}。層が無ければ null）。 */
    public List<ClipChainPart> skipChain() {
        return layers.isEmpty() ? null : layers.get(layers.size() - 1).skip;
    }

    /** CPU の層を開く。描画先を層へ切り替え、汚れ範囲は層の中のぶんだけを追う（親のぶんは層に預ける）。 */
    public void pushCpuLayer(Group g, Clip ancestors, List<ClipChainPart> skip) {
        Pixmap pm = pool.take();
        layers.add(new Layer(g, pm, dirty.toArray(), ancestors, skip));
        dirty.reset();
        target = pm;
    }

    /** 一番内側の層を外す（合成は {@link #closeCpuLayer}）。 */
    public Layer popLayer() {
        return layers.remove(layers.size() - 1);
    }

    // ------------------------------------------------------------------ 層の合成

    /**
     * {@link #popLayer} で外した CPU の層 {@code l} を閉じる。マスクの層は合成せず、中身の層に預ける。中身の層は
     * フィルター → クリップ → backdrop → マスク → 不透明度・混合モードの順に親へ重ねる。
     *
     * @param rootSink 根の GPU 描画先（なければ null）。GPU の層が足りず CPU の層に落ちたとき、背景（混合・
     *                 backdrop-filter が読む絵）は GPU 側にあるので、これを読み戻して CPU で混ぜ、結果を書き戻す
     * @param cpuLayer 外した後にも CPU の層が残っているか（{@link #hasCpuLayer}）
     * @param clamp    親へ重ねる範囲 {@code {x0, y0, x1, y1}} を 4 語ずつ 1 つ以上（差分描画の描き直す範囲。互いに重ならない。範囲を塊に分けた
     *                 フレームは塊ごと。BX-313K。null なら層の描いた範囲の全部。BX-303: フィルターの層は範囲の外の中身も描いてぼかすので、範囲の外へは
     *                 重ねない。BX-305: {@code backdrop-filter} も範囲の中だけ貼る）
     */
    public void closeCpuLayer(Layer l, GpuSink rootSink, boolean cpuLayer, int[] clamp) {
        Layer owner = l.isMask() ? layers.get(layers.size() - 1) : null;
        Pixmap parent = null;
        for (int i = layers.size() - 1; i >= 0 && parent == null; i--) parent = layers.get(i).pixmap;
        if (parent == null) parent = root(); // 開いた層の画素が無いときだけ根
        int[] region = dirty.toArray();
        boolean any = !dirty.isEmpty();
        dirty.set(l.parentDirty);
        target = parent;
        if (l.isMask()) {
            // マスクは合成せず、中身の層に預ける。描く画素が無いマスク（届いていない・読めない画像）は透明な黒で、中身の全てを消す
            // （CSS Masking 1 §6。以前は CPU だけがマスクなしと同じに描いた。BX-323B の 5）
            owner.maskPixmap = l.pixmap;
            owner.maskRegion = any ? region : new int[4];
            return;
        }
        LayerSpec spec = l.group.spec();
        boolean viaGpu = false;
        if (rootSink != null && !cpuLayer && spec != null && parent == root
                && (spec.blend() != BlendMode.NORMAL || spec.hasBackdrop())) {
            // blend だけなら層の描いた範囲しか背景を読まない。backdrop-filter はぼかしが範囲外を読むので全面
            Pixmap snap = !spec.hasBackdrop() && any ? rootSink.snapshotTarget(region) : rootSink.snapshotTarget();
            if (snap != null) {
                parent = snap;
                viaGpu = true;
            }
        }
        int[] gpuArea = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        if (viaGpu) {
            // 読み戻しで親の溜めた分が GPU へ流れた。以降の dirty は親の描いた範囲ではなく書き戻しの範囲だけを追う
            dirty.reset();
        }
        if (any && spec != null && !spec.filters().isEmpty()) {
            for (int k = 0; k < spec.filters().size(); k++) probe.layer(RasterProbe.Layer.FILTER, region);
            region = LayerFx.filter(l.pixmap, region, spec.filters(), l.group.map(), fx);
        }
        // 中身（中の項目は祖先の切り抜きを掛けずに描いた）とフィルターで外へ広がった画素は、祖先の切り抜きの中だけ（BX-322 ①）
        if (any && l.ancestors != null) LayerFx.clipTo(l.pixmap, region, l.ancestors);
        if (any && spec != null && spec.clip() != null) {
            probe.layer(RasterProbe.Layer.CLIP, region);
            LayerFx.clip(l.pixmap, region, spec.clip(), l.group.pose());
        }
        for (int c = 0, cn = clamp == null ? 1 : clamp.length / 4; spec != null && spec.hasBackdrop() && c < cn; c++) {
            int[] areas = LayerFx.backdropArea(parent.width(), parent.height(), spec.backdrop(), l.group.map(), l.group.pose(), spec.backdropShape(),
                    spec.clip(), l.ancestors, l.group.opacity());
            boolean outside = false;
            if (areas != null && clamp != null) { // 差分のフレームは描き直す範囲の中だけ貼る（範囲の外の親の画素は前のフレームの絵。BX-305）
                areas[0] = Math.max(areas[0], clamp[4 * c]);
                areas[1] = Math.max(areas[1], clamp[4 * c + 1]);
                areas[2] = Math.min(areas[2], clamp[4 * c + 2]);
                areas[3] = Math.min(areas[3], clamp[4 * c + 3]);
                outside = areas[2] <= areas[0] || areas[3] <= areas[1];
            }
            if (outside) {
                // 描き直す範囲に掛からない: 貼らない（走査器は、読む範囲が描き直す範囲に掛かれば読む範囲ごと範囲に入れる。BackdropRecord）
            } else if (areas != null) {
                Pixmap scratch = pool.take();
                int[] drawnBelow = null;
                if (backdropSource != null && parent == root && !viaGpu) { // 根へ直に重ねる: 下の段と層を重ねた背景を読む（BX-305）
                    drawnBelow = backdropSource.compose(scratch, areas);
                }
                // 根のグループへ直に重ねるなら、背景は塗りの色の上（下の段を重ねた絵は塗りの色を含む。BX-322 ②）
                int under = drawnBelow == null && (parent == root || viaGpu) ? canvas : 0;
                int[] area = LayerFx.backdrop(parent, scratch, drawnBelow != null, under, areas, spec.backdrop(), l.group.map(),
                        l.group.pose(), spec.backdropShape(), spec.clip(), l.ancestors, l.group.opacity(), fx);
                if (drawnBelow != null) {
                    int[] sp = scratch.pixels();
                    for (int y = drawnBelow[1]; y < drawnBelow[3]; y++) java.util.Arrays.fill(sp, y * w + drawnBelow[0], y * w + drawnBelow[2], 0);
                }
                pool.give(scratch);
                grow(viaGpu ? gpuArea : null, area);
                probe.layer(RasterProbe.Layer.BACKDROP, area);
            } else {
                probe.layer(RasterProbe.Layer.BACKDROP, null);
            }
        }
        if (any && l.maskPixmap != null) {
            probe.layer(RasterProbe.Layer.MASK, region);
            LayerFx.mask(l.pixmap, region, l.maskPixmap, l.maskRegion, spec.maskLuminance());
        }
        if (l.maskPixmap != null) {
            int[] mr = l.maskRegion;
            int[] mp = l.maskPixmap.pixels();
            for (int y = mr[1]; y < mr[3]; y++) java.util.Arrays.fill(mp, y * w + mr[0], y * w + mr[2], 0);
            pool.give(l.maskPixmap);
        }
        if (spec != null && spec.composite() != null) { // mask-composite のマスクの層: 層の全体を演算で下の層の結果へ重ねる（BX-323B ②）
            int[] area = LayerFx.composite(l.pixmap, any ? region : null, parent, l.parentDirty, spec.composite());
            if (area != null) grow(null, area);
            pool.give(l.pixmap);
            return;
        }
        int[] src = l.pixmap.pixels(), dst = parent.pixels();
        BlendMode blend = spec != null ? spec.blend() : BlendMode.NORMAL;
        int[] drawn = region;
        for (int c = 0, cn = clamp == null ? 1 : clamp.length / 4; any && c < cn; c++) {
            int[] part = drawn;
            if (clamp != null) {
                part = new int[]{Math.max(drawn[0], clamp[4 * c]), Math.max(drawn[1], clamp[4 * c + 1]), Math.min(drawn[2], clamp[4 * c + 2]),
                        Math.min(drawn[3], clamp[4 * c + 3])};
                if (part[2] <= part[0] || part[3] <= part[1]) continue;
            }
            probe.layer(RasterProbe.Layer.COMPOSITE, part);
            final float groupOpacity = l.group.opacity();
            final int cx0 = part[0], cx1 = part[2];
            final int width = w;
            Rows.forEach(part[1], part[3], (long) (cx1 - cx0) * (part[3] - part[1]), (ya, yb) -> {
                for (int y = ya; y < yb; y++) {
                    for (int x = cx0; x < cx1; x++) {
                        int px = src[y * width + x];
                        if (px == 0) continue;
                        if (groupOpacity < 1f) px = SoftShapes.scalePremul(px, groupOpacity);
                        dst[y * width + x] = blend == BlendMode.NORMAL ? SoftShapes.over(px, dst[y * width + x])
                                : PixelBlend.blend(blend, px, dst[y * width + x]);
                        src[y * width + x] = 0;
                    }
                }
            });
            grow(viaGpu ? gpuArea : null, part);
        }
        if (any && clamp != null) { // 範囲で切った: 範囲の外の描いた画素も消して返す（作業用の画素は透明で借りる）
            for (int y = Math.max(0, drawn[1]), ye = Math.min(h, drawn[3]); y < ye; y++) {
                java.util.Arrays.fill(src, y * w + Math.max(0, drawn[0]), y * w + Math.min(w, drawn[2]), 0);
            }
        }
        if (viaGpu && gpuArea[2] > gpuArea[0] && gpuArea[3] > gpuArea[1]) rootSink.overwriteTarget(parent, gpuArea);
        pool.give(l.pixmap);
    }

    /** 今の描く先（一番内側の CPU の層か根）へ、描き命令を通さずに画素を書いた範囲を、汚れ範囲に足す（保つ層を写した所。BX-303）。 */
    public void touched(int x0, int y0, int x1, int y1) {
        dirty.add(x0, y0, x1, y1);
    }

    /** {@code into} （null なら CPU の汚れ範囲）を {@code r} の分だけ広げる。 */
    private void grow(int[] into, int[] r) {
        if (into != null) {
            into[0] = Math.min(into[0], r[0]);
            into[1] = Math.min(into[1], r[1]);
            into[2] = Math.max(into[2], r[2]);
            into[3] = Math.max(into[3], r[3]);
            return;
        }
        dirty.add(r[0], r[1], r[2], r[3]);
    }
}
