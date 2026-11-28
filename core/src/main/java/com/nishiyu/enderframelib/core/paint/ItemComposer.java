package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipChainPart;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderHints;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;

import java.util.List;

/**
 * 描画命令（{@link DrawOps}。使い回すカーソルで読む）に毎フレームの文脈（基準の位置・原点・祖先のクリップ・親の錨・祖先の文字色）を足して
 * 描く項目にし、走査の受け手（{@link SceneTraversal.Visitor}）へ渡す（M3b-4.24b。以前の一時アダプタの組み立て {@code OpComposer} を
 * 列でなく走査の受け手へ渡す形にした。項目と命令のメタ・ID のオブジェクトは M3b-4.30 で消す）。
 *
 * <p>座標を整数に丸めるのはここ 1 箇所だけ。命令の座標は基準（層自身か原点の節）からなので、基準の絶対位置から項目の原点
 * （自分の節・祖先の節・絶対）の整数の位置を引いた差を足してから、左右（上下）の辺を丸める。</p>
 *
 * <p>項目の親の錨（{@link WalkAnchor}）もここで決める: 箱の錨（{@link DrawOps#ANCHOR}）の親は、組んでいる箱の子の親の錨（自分の錨を出す
 * 祖先の箱か、スクロールの中身の節）。それ以外の項目の親は、同じ箱の組み立ての中で先に組んだ同じ ID の節（文字の影の層の錨・つまみの節）か、
 * 組んでいる箱の錨。節の種類の項目は描かず、錨として受け手へ渡す。</p>
 */
final class ItemComposer {
    private final DrawOps.Cursor cursor = new DrawOps.Cursor();
    /** 1 つの箱の中で、同じメタ（同一性）と同じずれから作ったメタを使い回す。 */
    private RenderMeta[] metaSrc = new RenderMeta[16];
    private RenderMeta[] metaDst = new RenderMeta[16];
    private long[] metaShift = new long[16];
    private int metaCount;
    private RenderMeta lineSrc, lineOut;
    private int lineBase, lineH;

    /** 受け手と、これから組む項目がマスク画像の項目か（走査が決める）。 */
    SceneTraversal.Visitor out;
    boolean mask;
    /** 錨の ID → 組むときに足す移動量（走査が書く。最初の錨にだけ足して消す）。 */
    java.util.Map<String, float[]> moves;

    // ---- 1 つの箱を組み立てる間だけ使う ----
    private float layerX, layerY, originX, originY;
    private int selfX, selfY, nodeX, nodeY;
    private ClipRect frameClip;
    private String anchorParentId;
    private WalkBox textBox;
    private BoxAnimation textAnimator;
    private AnimationSpec textAnim;
    private WalkBox self;
    private String selfKey;
    private SceneTraversal.AnchorSlot anchorParent;
    /** 組んでいる箱の錨に載せる層の指定（無ければ null）。 */
    private LayerSpec selfSpec;
    /** 錨だけを組む（{@link #composeAnchor}）。 */
    private boolean anchorOnly;
    /** この組み立てで組んだ節の錨（同じ組み立ての中の項目の親を引く。数個）。 */
    private String[] nodeIds = new String[8];
    private WalkAnchor[] nodeAnchors = new WalkAnchor[8];
    private int nodeCount;

    /** 原点からの座標で集めた命令（{@link OpList#beginFinal}）を、そのまま丸めて項目にする。{@code self} は組んでいる箱（無ければ null）。 */
    void composeFinal(OpList ops, WalkBox self) {
        clearNodes();
        setSelf(self, null);
        this.anchorParent = null;
        DrawOps.Cursor c = cursor.reset(ops.ops);
        while (c.next()) emit(toItem(c, 0f, 0f, 0, 0, lineMeta(c, c.meta())), c.flags());
        lineSrc = null;
        lineOut = null;
        setSelf(null, null);
    }

    /**
     * 毎フレーム層の局所座標で集めた命令（{@link OpList#beginLocal}）を項目にする。命令は層の整数の原点からなので、基準の位置はどちらも層の整数の原点。
     * {@code textBox} は祖先の文字色のアニメーションを解く文字の箱（無ければ null）。
     */
    void composeLocal(OpList ops, WalkBox node, ClipRect frameClip, String anchorParentId, SceneTraversal.AnchorSlot anchorParent,
                      WalkBox self, LayerSpec spec, WalkBox textBox, BoxAnimation animator) {
        begin(ops.originX, ops.originY, ops.originX, ops.originY, ops.originX, ops.originY, node, frameClip, anchorParentId,
                anchorParent, self, spec, textBox, animator);
        DrawOps.Cursor c = cursor.reset(ops.ops);
        while (c.next()) emit(compose(c), c.flags());
        end();
    }

    /**
     * 層に記憶した命令（祖先を組み立てまで残したもの）を、箱 {@code box} の今の位置で項目にする。
     *
     * @param node           {@link DrawOps#ORIGIN_NODE} の命令の原点にする祖先の節（無ければ絶対座標）
     * @param frameClip      箱のクリップ（命令のメタのクリップが null なら、これを継ぐ。null 可）
     * @param anchorParentId 箱の錨に入れる親の錨の ID（無ければ null）
     * @param anchorParent   箱の錨の親（無ければ null）
     * @param spec           箱の錨に載せる層の指定（無ければ null）
     */
    void composeLayer(DrawOps ops, WalkBox box, WalkBox node, ClipRect frameClip, String anchorParentId,
                      SceneTraversal.AnchorSlot anchorParent, LayerSpec spec, BoxAnimation animator) {
        WalkBox op = box.originParent();
        begin(box.x(), box.y(), op != null ? op.x() : 0f, op != null ? op.y() : 0f,
                Math.round(box.x()), Math.round(box.y()), node, frameClip, anchorParentId, anchorParent, box, spec, box, animator);
        DrawOps.Cursor c = cursor.reset(ops);
        while (c.next()) emit(compose(c), c.flags());
        end();
    }

    /**
     * 箱 {@code box} の錨だけを、描く前に組む（祖先の錨より先に描く {@code ::backdrop} の親。描くときは同じ錨を使う）。命令に錨が無ければ何もしない。
     */
    void composeAnchor(DrawOps ops, WalkBox box, WalkBox node, ClipRect frameClip, String anchorParentId,
                       SceneTraversal.AnchorSlot anchorParent, LayerSpec spec, BoxAnimation animator) {
        anchorOnly = true;
        try {
            WalkBox op = box.originParent();
            begin(box.x(), box.y(), op != null ? op.x() : 0f, op != null ? op.y() : 0f,
                    Math.round(box.x()), Math.round(box.y()), node, frameClip, anchorParentId, anchorParent, box, spec, box, animator);
            DrawOps.Cursor c = cursor.reset(ops);
            while (c.next()) {
                if ((c.flags() & DrawOps.ANCHOR) == 0) continue;
                DisplayItem item = compose(c);
                WalkAnchor a = new WalkAnchor(selfSpec != null ? BoxItemPainter.withLayer(item, selfSpec) : item,
                        anchorParent != null ? anchorParent.anchor() : null);
                applyMove(a);
                box.setAnchor(a, true);
                break;
            }
            end();
        } finally {
            anchorOnly = false;
        }
    }

    private void setSelf(WalkBox box, LayerSpec spec) {
        self = box;
        selfKey = box != null && box.node != null ? box.node.key() : null;
        selfSpec = spec;
    }

    /** 項目を親の錨と一緒に受け手へ渡す（節の種類は錨にして渡す。クラスの説明の規則）。 */
    private void emit(DisplayItem item, int flags) {
        if ((flags & DrawOps.ANCHOR) != 0) {
            WalkAnchor a = self != null ? self.takeEarlyAnchor() : null;
            if (a == null) {
                a = new WalkAnchor(selfSpec != null ? BoxItemPainter.withLayer(item, selfSpec) : item,
                        anchorParent != null ? anchorParent.anchor() : null);
                applyMove(a);
            }
            if (self != null) self.setAnchor(a, false);
            addNode(a);
            out.anchor(a);
            return;
        }
        String pid = item.hints().parentId();
        WalkAnchor parent = null;
        if (pid != null) {
            for (int k = nodeCount - 1; k >= 0 && parent == null; k--) if (pid.equals(nodeIds[k])) parent = nodeAnchors[k];
            if (parent == null && pid.equals(selfKey)) parent = self.anchor();
        }
        if (item.type() == ElementType.NODE) {
            WalkAnchor a = new WalkAnchor(item, parent);
            applyMove(a);
            addNode(a);
            out.anchor(a);
            return;
        }
        out.item(item, parent, mask);
    }

    private void applyMove(WalkAnchor a) {
        if (moves == null || moves.isEmpty() || a.item.id() == null) return;
        float[] m = moves.remove(a.item.id());
        if (m != null) a.move(m[0], m[1]);
    }

    private void addNode(WalkAnchor a) {
        if (nodeCount == nodeIds.length) {
            nodeIds = java.util.Arrays.copyOf(nodeIds, nodeCount * 2);
            nodeAnchors = java.util.Arrays.copyOf(nodeAnchors, nodeCount * 2);
        }
        nodeIds[nodeCount] = a.item.id();
        nodeAnchors[nodeCount++] = a;
    }

    /** 直前の組み立てで組んだ、ID が {@code id} の節の錨（無ければ null。組み立ての後、次の組み立てまで有効）。 */
    WalkAnchor lastNode(String id) {
        for (int k = nodeCount - 1; k >= 0; k--) if (id.equals(nodeIds[k])) return nodeAnchors[k];
        return null;
    }

    private void clearNodes() {
        for (int i = 0; i < nodeCount; i++) {
            nodeIds[i] = null;
            nodeAnchors[i] = null;
        }
        nodeCount = 0;
    }

    /** 次の組み立てまで残した節の錨を手放す（走査の終わり）。 */
    void release() { clearNodes(); }

    private RenderMeta lineMeta(DrawOps.Cursor op, RenderMeta m) {
        if (m == null || !op.hasLine()) return m;
        int b = Float.floatToRawIntBits(op.baseline()), h = Float.floatToRawIntBits(op.lineHeight());
        if (m == lineSrc && b == lineBase && h == lineH) return lineOut;
        lineSrc = m;
        lineBase = b;
        lineH = h;
        lineOut = op.lineMeta(m);
        return lineOut;
    }

    private void begin(float layerX, float layerY, float originX, float originY, int selfX, int selfY, WalkBox node,
                       ClipRect frameClip, String anchorParentId, SceneTraversal.AnchorSlot anchorParent, WalkBox self,
                       LayerSpec spec, WalkBox textBox, BoxAnimation textAnimator) {
        metaCount = 0;
        clearNodes();
        this.anchorParent = anchorParent;
        setSelf(self, spec);
        this.layerX = layerX;
        this.layerY = layerY;
        this.originX = originX;
        this.originY = originY;
        this.selfX = selfX;
        this.selfY = selfY;
        this.nodeX = node != null ? Math.round(node.x()) : 0;
        this.nodeY = node != null ? Math.round(node.y()) : 0;
        this.frameClip = frameClip;
        this.anchorParentId = anchorParentId;
        this.textBox = textBox;
        this.textAnimator = textAnimator;
        this.textAnim = null;
    }

    private void end() {
        lineSrc = null;
        lineOut = null;
        frameClip = null;
        anchorParentId = null;
        textBox = null;
        textAnimator = null;
        textAnim = null;
        setSelf(null, null);
        anchorParent = null;
        for (int i = 0; i < metaCount; i++) {
            metaSrc[i] = null;
            metaDst[i] = null;
        }
        metaCount = 0;
    }

    private DisplayItem compose(DrawOps.Cursor op) {
        int flags = op.flags();
        int rx, ry;
        switch (op.origin()) {
            case DrawOps.ORIGIN_SELF -> { rx = selfX; ry = selfY; }
            case DrawOps.ORIGIN_NODE -> { rx = nodeX; ry = nodeY; }
            default -> { rx = 0; ry = 0; }
        }
        boolean fromOrigin = (flags & DrawOps.BASE_ORIGIN_PARENT) != 0;
        float bx = fromOrigin ? originX : layerX, by = fromOrigin ? originY : layerY;
        String parentId = (flags & DrawOps.ANCHOR) != 0 ? anchorParentId : null;
        DisplayItem item = toItem(op, bx, by, rx, ry, lineMeta(op, composeMeta(op.meta(), bx, by, rx, ry, parentId)));
        if (!anchorOnly && (flags & DrawOps.INHERIT_TEXT_COLOR_ANIM) != 0 && textBox != null) {
            if (textAnim == null) textAnim = ancestorTextColorAnimation(textBox, textAnimator);
            if (textAnim != item.animDef()) {
                item = new DisplayItem(item.id(), item.baseNodeId(), item.type(), item.text(), item.events(), item.transitionDuration(),
                        textAnim, item.fitMode(), item.meta(), item.key(), item.cell());
            }
        }
        return item;
    }

    /**
     * 文字の色のアニメーションを祖先から継ぐ。{@code animation} は継承されないが、祖先の {@code color} を補間すると継承した文字の色も一緒に変わる
     * （CSS Animations 1 §3）。途中の要素が自分の色を持っていれば、そこから先には届かない。
     */
    static AnimationSpec ancestorTextColorAnimation(WalkBox text, BoxAnimation animator) {
        int inherited = text.style().typed().inheritedPaint.color;
        for (WalkBox a = text.paintParent(); a != null && a.style() != null; a = a.paintParent()) {
            com.nishiyu.enderframelib.core.css.Style as = a.style().typed();
            if (as.inheritedPaint.color != inherited) break;
            if (as.visual.animation != null || as.visual.animationName != null) {
                AnimationSpec anim = animator.parseAnimationDef(a.style(), a.w(), a.h(), as.inheritedPaint.color, 0)
                        .withChannels(AnimationSpec.CH_COLOR);
                if (!anim.isEmpty()) return anim;
            }
            WalkBox p = a.paintParent();
            if (p != null && p.style() != null && a.style().typed().inheritedPaint.color != p.style().typed().inheritedPaint.color) break;
        }
        return AnimationSpec.NONE;
    }

    private RenderMeta composeMeta(RenderMeta meta, float bx, float by, int rx, int ry, String parentId) {
        if (meta == null) return null;
        float sx = bx - rx, sy = by - ry;
        long shift = shift(sx, sy);
        if (parentId == null) {
            for (int i = 0; i < metaCount; i++) {
                if (metaSrc[i] == meta && metaShift[i] == shift) return metaDst[i];
            }
        }
        ClipRect c = meta.clipRect();
        ClipRect nc = c == null ? frameClip : rebase(c, frameClip, bx, by, rx, ry);
        RenderHints h = meta.hints();
        RenderHints nh = h;
        if ((sx != 0f || sy != 0f) && h != RenderHints.NONE) {
            if (nh.shadowShape() != null) nh = nh.withShadowShape(nh.shadowShape().offset(sx, sy));
            if (nh.shaderGradient() != null) nh = nh.withShaderGradient(nh.shaderGradient().offset(sx, sy));
        }
        if (parentId != null) nh = nh.withParentId(parentId);
        RenderMeta res = nc == c && nh == h ? meta
                : new RenderMeta(nc, meta.borderRadii(), meta.circleBorder(), meta.fontHeight(), meta.baseline(), meta.lineHeight(),
                        meta.originX(), meta.originY(), meta.itemCount(), meta.interactiveState(), meta.roundedBorder(), nh);
        if (parentId == null) {
            if (metaCount == metaSrc.length) {
                metaSrc = java.util.Arrays.copyOf(metaSrc, metaCount * 2);
                metaDst = java.util.Arrays.copyOf(metaDst, metaCount * 2);
                metaShift = java.util.Arrays.copyOf(metaShift, metaCount * 2);
            }
            metaSrc[metaCount] = meta;
            metaDst[metaCount] = res;
            metaShift[metaCount] = shift;
            metaCount++;
        }
        return res;
    }

    /** 部品が狭めたクリップを、箱のクリップ {@code frameClip} の上へ連鎖の 1 つずつ積み直す（絶対座標に直してから項目の原点を引く）。 */
    private static ClipRect rebase(ClipRect c, ClipRect frameClip, float bx, float by, int rx, int ry) {
        List<ClipChainPart> chain = c.chain();
        ClipRect cur = frameClip;
        for (int i = 0, n = chain.size(); i < n; i++) {
            ClipChainPart p = chain.get(i);
            float[] r = p.rect();
            float x0 = r[0] + bx, y0 = r[1] + by, x1 = r[2] + bx, y1 = r[3] + by;
            r[0] = x0 - rx;
            r[1] = y0 - ry;
            r[2] = x1 - rx;
            r[3] = y1 - ry;
            boolean ell = r.length >= 12;
            cur = BoxDecorations.intersectClipRect(cur, x0, y0, x1, y1,
                    r[4], r[5], r[6], r[7],
                    ell ? r[8] : 0f, ell ? r[9] : 0f, ell ? r[10] : 0f, ell ? r[11] : 0f,
                    ell, p.ownerId(), ClipRect.appendChain(cur, r, p.ownerId(), rx, ry));
        }
        return cur;
    }

    private static long shift(float sx, float sy) {
        return (((long) Float.floatToRawIntBits(sx)) << 32) | (Float.floatToRawIntBits(sy) & 0xFFFFFFFFL);
    }

    /** 命令の座標を絶対座標（基準 {@code (bx, by)} を足す）にしてから項目の原点 {@code (rx, ry)} を引き、辺を丸める。 */
    private static DisplayItem toItem(DrawOps.Cursor op, float bx, float by, int rx, int ry, RenderMeta meta) {
        float x = op.x(), y = op.y();
        if (bx != 0f) x += bx;
        if (by != 0f) y += by;
        if (rx != 0) x -= rx;
        if (ry != 0) y -= ry;
        int left = Math.round(x);
        int top = Math.round(y);
        int width = Math.round(x + op.w()) - left;
        int height = Math.round(y + op.h()) - top;
        return new DisplayItem(op.id(), op.baseNodeId(), op.type(), left, top, width, height, op.text(), op.color(), op.bgColor(),
                op.events(), op.radius(), op.opacity(), op.tx(), op.ty(), op.sx(), op.sy(), op.rot(),
                op.transitionDuration(), op.animDef(), op.fitMode(), meta, op.key());
    }
}
