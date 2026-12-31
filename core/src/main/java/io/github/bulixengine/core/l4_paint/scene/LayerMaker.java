package io.github.bulixengine.core.l4_paint.scene;

import io.github.bulixengine.core.l2_document.css.model.Visibility;
import io.github.bulixengine.core.l2_document.box.Display;
import io.github.bulixengine.core.l2_document.css.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.Style;
import io.github.bulixengine.core.l2_document.css.TransitionStarts;
import io.github.bulixengine.core.l2_document.css.model.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.element.ElementRole;
import io.github.bulixengine.core.l3_layout.fragment.TableBorders;
import io.github.bulixengine.core.l4_paint.model.ElementType;

/**
 * 層 {@link SceneLayer} を 1 つ作る（BX-399C。以前は {@link SceneLayer} のコンストラクタ）: 描画命令を作る入力 {@link BoxPaint} から命令を作り、命令と子から
 * 部分木の値（包含矩形・補間の長さ・項目の数・印）を求め、絵・まとまりの性質・控えに分けて持たせる。組み立て器 {@link SceneEmitter} が 1 つ持ち、
 * 作業域は層を作る間だけ使う。
 */
final class LayerMaker {
    private SceneEmitter.OpsSource source;
    private int viewportW, viewportH;
    /** 命令の塗る範囲と補間を読む読み手と矩形（層を作るたびに作らない）。 */
    private final DrawOps.Cursor cursor = new DrawOps.Cursor();
    private final float[] bounds = new float[4];

    /** 命令を作る口 {@code source}（無ければ null で、層は行の断片だけを持つ）。 */
    void source(SceneEmitter.OpsSource source) { this.source = source; }

    SceneEmitter.OpsSource source() { return source; }

    void viewport(int w, int h) {
        viewportW = w;
        viewportH = h;
    }

    /**
     * 層を作る。{@code p} はスタイルから解いた値、{@code moreFlags} は組み立ての側だけが知る印、{@code runs} は行に置かれた断片（描画の中身の列の先頭に
     * 詰める。BX-203）、{@code tableBorders} は枠線を重ねる表の描く形（表の層だけ。ほかは null）。
     */
    SceneLayer make(float x, float y, float w, float h, LayerSource src, ComputedStyle style, Display display, SceneLayerProps.Computed p, int moreFlags,
                    SceneChildren children, CollapsedBorders tableBorders, SceneRun[] runs) {
        int flags = p.layerFlags() | moreFlags
                | (children.anchoredBelow ? SceneLayer.FLAG_ANCHORED_BELOW : 0)
                | (TableBorders.collapses(src.box) ? SceneLayer.FLAG_COLLAPSED_TABLE : 0)
                | (p.effects() != null && p.effects().hasBackdrop() || children.backdropBelow ? SceneLayer.FLAG_BACKDROP_BELOW : 0);
        // 見えない箱は節（子孫へ渡す変形・効果）だけを出す
        if (style.typed().inherited.visibility != Visibility.VISIBLE || src.isEmptyCellHidden()) flags &= ~SceneLayer.FLAG_HAS_SELF;
        boolean runsFromSelf = (flags & SceneLayer.FLAG_TEXT) != 0 && src.frag != null;
        BoxPaint box = new BoxPaint(src, style, display, w, h, p.corners(), p.transform(), flags, children, runs.length > 0 ? DrawOps.ofRuns(runs) : DrawOps.EMPTY);
        DrawOps ops = ops(box);
        DrawOps mask = source != null && p.effects() != null && p.effects().masked() && box.hasNode() ? source.mask(box) : null;
        if (mask != null && mask.isEmpty()) mask = null;
        Style bd = src.box.backdrop();
        LayerGroup.Backdrop backdrop = bd == null ? null : new LayerGroup.Backdrop(bd.backgroundColor(), Style.num(bd.visual.opacity, 1f));
        LayerGroup.Motion motion = (flags & SceneLayer.FLAG_ANIMATES) != 0 ? motion(box, ops) : LayerGroup.Motion.NONE;
        boolean root = p.kind() == StackingKind.ROOT;
        SceneLayer[] stickies = root || (flags & SceneLayer.FLAG_SCROLL_CONTAINER) != 0 ? children.collectStickies() : SceneLayer.NO_LAYERS;
        LayerGroup group = LayerGroup.of(p, stickies, tableBorders, motion, mask, backdrop);

        // 包含矩形は塗る範囲（BX-227。描くフレームのカリングと当たり判定の足切り）: 枠・断片と命令の塗る範囲（影・字形の余白）・子孫。
        // 原点でない層の子は原点の節からの位置に並ぶので、自分の位置を引いて自分からの座標にする（断片と同じ）
        boolean clips = (flags & SceneLayer.FLAG_CLIPS_X) != 0 && (flags & SceneLayer.FLAG_CLIPS_Y) != 0
                && (p.propagatedLayers() & SceneLayer.LAYER_HOIST) == 0 && src.routes == null;
        contentInto(bounds, cursor, ops, x, y, w, h, flags, runsFromSelf, clips, children, p.effects());
        // 静的な変形は、変形の前と後の範囲の和を包含矩形にする（BX-236。以前は変形を持つ層をカリングから外していた。変形を描かない箱でも外さない）
        if (p.transform() != null) unionTransformed(bounds, p.transform(), w, h);
        return new SceneLayer(x, y, w, h, ops, children, group, src, p.kind(), flags, p.propagatedLayers(), style.typed().inheritedPaint.color, bounds,
                items(src.def().role(), flags, ops, group, children));
    }

    /** 箱 {@code box} の描画の中身（節を出さない箱・命令の口が無ければ断片だけの {@link BoxPaint#runs}）。 */
    private DrawOps ops(BoxPaint box) {
        if (source == null || !box.hasNode()) return box.runs; // 節を出す箱は錨の命令を持つ（自分を描かない節の箱も。BX-313G）
        // 文書の根の箱（ビューポート）は自分を描かない: 走査はキャンバスを描く（BX-356 でビューポートの大きさの箱になり、作るだけの命令が毎回の組み直しで掛かった）
        if (box.def.role() == ElementRole.DOCUMENT) return box.runs;
        DrawOps out = source.ops(box, viewportW, viewportH);
        if (out.runCount() != box.runs.runCount()) throw new IllegalStateException("命令は層の断片を写して作る");
        return out;
    }

    private LayerGroup.Motion motion(BoxPaint box, DrawOps ops) {
        int ms = ownMotionMs(ops, cursor);
        AnimationSpec anchor = null;
        if (ms != 0) {
            cursor.reset(ops);
            while (anchor == null && cursor.nextEntry()) if (cursor.isAnchor()) anchor = cursor.animDef(); // 節の錨は層の命令の最初の錨
        }
        AnimationSpec text = source != null ? source.textColorAnimation(box) : AnimationSpec.NONE;
        Style st = box.style.typed();
        boolean transitions = TransitionStarts.declares(st.visual)
                && TransitionStarts.startingFor(TransitionStarts.of(st), AnimationSpec.CH_COLOR, null, st) != null;
        return new LayerGroup.Motion(anchor, ms, text.isEmpty() ? null : text, transitions);
    }

    /**
     * 自分の命令と子から、部分木が描く項目の数の上限（{@link SceneLayer#items}）。1 つの項目でも同じ画素を 2 度塗りうるものは 2 と数える: 文字は
     * 字どうしや装飾の線が重なり、{@code backdrop-filter} は箱の下へ背景を貼る（BX-399C。以前は透明な四角の命令が数に入って、偶然に 2 になっていた）。
     */
    private int items(ElementRole role, int flags, DrawOps ops, LayerGroup g, SceneChildren children) {
        int n = 0;
        // 自分を描く箱だけが自分の項目を数える（節を出すだけの箱は錨の命令しか持たない。BX-313G）
        if ((flags & SceneLayer.FLAG_HAS_SELF) != 0) n += ops.isEmpty() || role == ElementRole.HTML || role == ElementRole.BODY ? 2 : ownItems(ops, g);
        if ((flags & (SceneLayer.FLAG_WANTS_SCROLLBARS | SceneLayer.FLAG_CLIPS_TEXT)) != 0 || g.tableBorders != null || g.effects != null && g.effects.masked()
                || g.backdrop != null) {
            n += 2; // background-clip: text の背景はマスクの文字と 2 つ以上の項目（BX-323B ②）
        }
        for (int k = 0; k < children.chunks.length && n < 2; k++) n += children.chunks[k].items;
        return Math.min(2, n);
    }

    private int ownItems(DrawOps ops, LayerGroup g) {
        if (g.effects != null && g.effects.hasBackdrop()) return 2;
        if (ops.count() != 1) return ops.count();
        cursor.reset(ops);
        return cursor.next() && cursor.type() == ElementType.TEXT ? 2 : 1;
    }

    /** 自分の変形の前の包含矩形（{@link SceneLayer#contentBounds}）を {@code b} へ書く。{@code clips} は子孫を全て枠の中に描くか。 */
    static void contentInto(float[] b, DrawOps.Cursor cursor, DrawOps ops, float x, float y, float w, float h, int flags, boolean runsFromSelf, boolean clips,
                            SceneChildren children, LayerEffects effects) {
        b[0] = 0f; b[1] = 0f; b[2] = Math.max(0f, w); b[3] = Math.max(0f, h);
        ops.inkInto(cursor, b, runsFromSelf ? 0f : -x, runsFromSelf ? 0f : -y);
        if (!clips && children.chunks.length > 0) {
            boolean origin = (flags & SceneLayer.FLAG_IS_ORIGIN) != 0;
            float fx = origin ? 0f : -x, fy = origin ? 0f : -y;
            for (int k = 0; k < children.chunks.length; k++) {
                SceneChunk c = children.chunks[k];
                if (c.layers.length == 0) continue;
                float cx = children.chunkX[k] + fx, cy = children.chunkY[k] + fy;
                if (cx + c.minX < b[0]) b[0] = cx + c.minX;
                if (cy + c.minY < b[1]) b[1] = cy + c.minY;
                if (cx + c.maxX > b[2]) b[2] = cx + c.maxX;
                if (cy + c.maxY > b[3]) b[3] = cy + c.maxY;
            }
        }
        float reach = effects != null ? effects.filterReach() : 0f;
        b[0] -= reach;
        b[1] -= reach;
        b[2] += reach;
        b[3] += reach;
    }

    /**
     * 命令 {@code ops} の補間が描き続けさせる長さ（{@link SceneLayer#motionMs}。キーフレームは遅れ＋長さ×回数、遷移は長さに、それぞれ 50 ms を足す。
     * 無限に続けば {@link SceneLayer#MOTION_FOREVER}）。
     */
    static int ownMotionMs(DrawOps ops, DrawOps.Cursor c) {
        if (ops == null || ops.isEmpty()) return 0;
        if (c == null) c = new DrawOps.Cursor();
        long ext = 0;
        for (c.reset(ops); c.nextEntry(); ) { // 箱の変形・不透明度の補間は錨の記録が持つ
            AnimationSpec spec = c.animDef();
            if (spec != null && spec.durationMs() > 0 && !spec.frames().isEmpty()) {
                if (spec.infinite()) return SceneLayer.MOTION_FOREVER;
                ext = Math.max(ext, spec.delayMs() + (long) Math.ceil(spec.durationMs() * spec.iterationCount()) + 50);
            }
            if (c.transitionDuration() > 0) ext = Math.max(ext, c.transitionDuration() + 50L);
        }
        return (int) Math.min(ext, SceneLayer.MOTION_FOREVER - 1L);
    }

    /**
     * 範囲 {@code b}（自分からの座標）に、変形 {@code t} で写した範囲を足す。写し方は描画の姿勢と同じ {@code T(原点 + 移動) · R · skewX · S · T(-原点)}
     * （原点は枠の大きさに対する割合）で、4 隅の外接矩形を取る。
     */
    static void unionTransformed(float[] b, Transform2D t, float w, float h) {
        double ox = w * t.originX(), oy = h * t.originY();
        double rad = Math.toRadians(t.rotate()), cos = Math.cos(rad), sin = Math.sin(rad);
        double k = t.skew() != 0f ? Math.tan(Math.toRadians(t.skew())) : 0d;
        // 行列 R · skewX · S = [[cos, cos·k − sin], [sin, sin·k + cos]] · diag(sx, sy)
        double a = cos * t.sx(), bb = sin * t.sx(), c = (cos * k - sin) * t.sy(), d = (sin * k + cos) * t.sy();
        double ex = ox + t.tx(), ey = oy + t.ty();
        float x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3];
        for (int i = 0; i < 4; i++) {
            double px = ((i & 1) == 0 ? x0 : x1) - ox, py = ((i & 2) == 0 ? y0 : y1) - oy;
            float qx = (float) (ex + a * px + c * py), qy = (float) (ey + bb * px + d * py);
            if (!Float.isFinite(qx) || !Float.isFinite(qy)) continue;
            if (qx < b[0]) b[0] = qx;
            if (qy < b[1]) b[1] = qy;
            if (qx > b[2]) b[2] = qx;
            if (qy > b[3]) b[3] = qy;
        }
    }
}
