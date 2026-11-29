package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.LayerContext;
import com.nishiyu.enderframelib.core.paint.RetainPlan;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.GpuAttempt;
import com.nishiyu.enderframelib.core.paint.emit.GpuLayerAttempt;
import com.nishiyu.enderframelib.core.paint.emit.GpuRoute;
import com.nishiyu.enderframelib.core.paint.model.ClipChainPart;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.port.GpuClip;
import com.nishiyu.enderframelib.core.paint.port.GpuScrollLayer;
import com.nishiyu.enderframelib.core.paint.port.GpuSink;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.HashMap;
import java.util.List;

/**
 * スクロールコンテナの中身を GPU の画布の保持層として扱うかの問い合わせ（M3b-4.28 で {@link SceneRasterizer} から切り出した）。
 * 走査器の {@code planRetained}・{@code drawRetained}・{@code beginRetained}・{@code endRetained} を受け、今の向き先（{@link GpuRoute}）が
 * GPU の画布のときだけ問う。CPU だけで描くフレーム・CPU の層の中では常に {@link RetainPlan#NONE}。
 */
final class ScrollRetain {
    private final GpuRoute route;
    private final CpuRaster raster;
    private final ItemClips clips;
    private final Matrix2D frame;

    /** 中身の節の ID → 保持する層の情報（このフレームで問い合わせたもの）。 */
    private final HashMap<String, GpuScrollLayer> info = new HashMap<>();
    private final double[] scratchBounds4 = new double[4];

    ScrollRetain(GpuRoute route, CpuRaster raster, ItemClips clips, Matrix2D frame) {
        this.route = route;
        this.raster = raster;
        this.clips = clips;
        this.frame = frame;
    }

    void beginFrame() {
        info.clear();
    }

    /**
     * 中身 {@code content} を保持した層として扱うか: 中身が層に向き（{@link LayerContext.Content#retainable}）、コンテナの切り取り
     * （中身のクリップの鎖のうちコンテナが持ち主の部品）がある間だけ、GPU の画布に問う。
     */
    RetainPlan plan(LayerContext.Content content) {
        if (route.current() == null || clips.recording()) return RetainPlan.NONE;
        if (!content.retainable()) return RetainPlan.NONE;
        String owner = content.ownerId();
        String id = content.id();
        Object token = content.token();
        ClipRect cr = content.clip();
        int x0 = 0, y0 = 0, x1 = raster.targetWidth(), y1 = raster.targetHeight();
        int partCount = 0;
        if (cr != null && !cr.chain().isEmpty()) {
            List<ClipChainPart> chain = cr.chain();
            for (int k = 0, cn = chain.size(); k < cn; k++) {
                ClipChainPart p = chain.get(k);
                if (owner.equals(p.ownerId()) && p.rectLength() >= 4) {
                    Resolved o = content.owner(p.ownerId());
                    Matrix2D pose = o != null ? o.pose() : frame;
                    double[] b = ItemClips.deviceBounds(pose, p.rectAt(0), p.rectAt(1), p.rectAt(2), p.rectAt(3), scratchBounds4);
                    x0 = Math.max(x0, (int) Math.floor(b[0]));
                    y0 = Math.max(y0, (int) Math.floor(b[1]));
                    x1 = Math.min(x1, (int) Math.ceil(b[2]));
                    y1 = Math.min(y1, (int) Math.ceil(b[3]));
                    partCount++;
                }
            }
        } else if (cr != null && owner.equals(cr.ownerId())) {
            Resolved o = content.owner(cr.ownerId());
            Matrix2D pose = o != null ? o.pose() : frame;
            double[] b = ItemClips.deviceBounds(pose, cr.minX(), cr.minY(), cr.maxX(), cr.maxY(), scratchBounds4);
            x0 = Math.max(x0, (int) Math.floor(b[0]));
            y0 = Math.max(y0, (int) Math.floor(b[1]));
            x1 = Math.min(x1, (int) Math.ceil(b[2]));
            y1 = Math.min(y1, (int) Math.ceil(b[3]));
            partCount++;
        }
        if (partCount == 0 || partCount > GpuSink.MAX_CLIPS || x1 <= x0 || y1 <= y0) return RetainPlan.NONE;
        Matrix2D nodePose = content.resolved().pose();
        RetainPlan fast = GpuLayerAttempt.planScrollBounds(route.current(), id, token, nodePose, x0, y0, x1, y1);
        if (fast == RetainPlan.NONE) return RetainPlan.NONE;
        if (fast == RetainPlan.SKIP) {
            GpuScrollLayer prev = info.get(id);
            if (prev != null && prev.token() == token && id != null && id.equals(prev.key())) {
                int[] pb = prev.bounds();
                if (pb[0] == x0 && pb[1] == y0 && pb[2] == x1 && pb[3] == y1) {
                    Matrix2D pp = prev.pose();
                    if (pp.a() != nodePose.a() || pp.b() != nodePose.b() || pp.c() != nodePose.c()
                            || pp.d() != nodePose.d() || pp.e() != nodePose.e() || pp.f() != nodePose.f()) {
                        info.put(id, new GpuScrollLayer(prev.key(), token, nodePose, prev.clip(), pb));
                    }
                    return RetainPlan.SKIP;
                }
            }
        }
        GpuScrollLayer layer = layerInfo(content, cr);
        if (layer == null) return RetainPlan.NONE;
        RetainPlan r = fast != null ? fast : GpuLayerAttempt.planScroll(route.current(), layer);
        if (r != RetainPlan.NONE) info.put(id, layer);
        return r;
    }

    /** 層の情報。コンテナの切り取りは、中身のクリップ {@code cr} の鎖のうち、持ち主がコンテナのもの。 */
    private GpuScrollLayer layerInfo(LayerContext.Content content, ClipRect cr) {
        Clip c;
        clips.context(content); // 持ち主（コンテナ）は中身の節の祖先
        try {
            c = clips.ownedBy(cr, content.ownerId());
        } finally {
            clips.context(null);
        }
        if (c == null) return null;
        GpuClip[] gc = GpuAttempt.gpuClips(c);
        if (gc == null || c.x1() <= c.x0() || c.y1() <= c.y0()) return null;
        return new GpuScrollLayer(content.id(), content.token(), content.resolved().pose(), gc, new int[]{c.x0(), c.y0(), c.x1(), c.y1()});
    }

    /** 保持済みの層を重ねる。 */
    void draw(LayerContext.Content content) {
        GpuLayerAttempt.drawScroll(route.current(), info.get(content.id()));
    }

    /** 保持する層への記録を始める（始めたら、記録の間はコンテナの切り取りを外してクリップを組む）。 */
    void begin(LayerContext.Content content) {
        if (GpuLayerAttempt.beginScroll(route.current(), info.get(content.id()))) clips.recordOwner(content.ownerId());
    }

    /** 保持する層への記録を終える。保持できなければ false。 */
    boolean end(LayerContext.Content content) {
        clips.recordOwner(null);
        return GpuLayerAttempt.endScroll(route.current(), info.get(content.id()));
    }
}
