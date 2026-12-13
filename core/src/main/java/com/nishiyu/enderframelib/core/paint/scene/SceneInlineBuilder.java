package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.Display;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.layout.fragment.BoxGeometry;
import com.nishiyu.enderframelib.core.layout.fragment.FirstLine;
import com.nishiyu.enderframelib.core.layout.fragment.InlineFlow;
import com.nishiyu.enderframelib.core.layout.fragment.LayoutSession;
import com.nishiyu.enderframelib.core.layout.fragment.LineFragment;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;
import com.nishiyu.enderframelib.core.layout.fragment.WritingModeConverter;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link SceneEmitter} のインライン整形出力の組み立て（インライン要素・文字の節・行の断片・ブロックインインライン）。
 */
final class SceneInlineBuilder {
    private SceneInlineBuilder() { }

    record Child(Object item, float x, float y) { }

    /**
     * 行を置いた箱の論理の座標の枠（M8-2）: 書字方向 {@code wm} と箱の論理の大きさ {@code (inline, block)}。行の片・インラインの箱・原子の
     * 論理の矩形を、箱の border-box の左上からの物理の矩形へ写す（{@link WritingModeConverter}）。横書きは {@link #HORIZONTAL}（写さない）。
     */
    record Frame(int wm, float inline, float block) {
        static final Frame HORIZONTAL = new Frame(0, 0, 0);

        static Frame of(int wm, float inline, float block) {
            return wm == 0 ? HORIZONTAL : new Frame(wm, inline, block);
        }

        float[] rect(float x, float y, float w, float h) {
            return wm == 0 ? new float[]{x, y, w, h} : WritingModeConverter.rect(wm, x, y, w, h, inline, block);
        }
    }

    static final class Draft {
        BoxNode box;
        HtmlNode node;
        ComputedStyle style;
        Display display;
        boolean anonymous, text, placed, interactive;
        float x, y, w, h, mT, mR, mB, mL, pT, pR, pB, pL, bT, bR, bB, bL;
        float[] collapsedBorders;
        float scrollWidth, scrollHeight, lineHeight;
        ComputedStyle firstLine;
        float[] firstLineBgRect;
        final List<SceneRun> runs = new ArrayList<>(0);
        final List<Child> children = new ArrayList<>(0);

        void add(Object child, float cx, float cy) {
            children.add(new Child(child, cx, cy));
        }
    }

    static void inlineChildren(BoxNode owner, BoxNode latestOwner, Draft parent, Map<BoxNode, Draft> boxes,
                               float cbw, LayoutSession session) {
        for (int i = 0, n = owner.flow.size(); i < n; i++) {
            BoxNode c = owner.flow.get(i), lc = latestOwner.flow.get(i);
            if (c.kind == BoxKind.NONE || c.kind.atomicInline()) continue;
            if (outOfFlow(c)) continue;
            if (c.kind == BoxKind.CONTENTS) {
                inlineChildren(c, lc, parent, boxes, cbw, session);
                continue;
            }
            Draft d = inlineDraft(c, lc, cbw, session);
            parent.add(d, 0f, 0f);
            boxes.put(c, d);
            if (c.kind != BoxKind.TEXT) inlineChildren(c, lc, d, boxes, cbw, session);
        }
    }

    static void collectAncestors(BoxNode owner, BoxNode latestOwner, BoxNode target, Draft ownerDraft,
                                 Map<BoxNode, Draft> boxes, float cbw, LayoutSession session) {
        if (!boxes.containsKey(target)) ancestors(owner, latestOwner, target, ownerDraft, boxes, cbw, true, session);
    }

    static Draft ancestors(BoxNode owner, BoxNode latestOwner, BoxNode target, Draft ownerDraft,
                           Map<BoxNode, Draft> boxes, float cbw, boolean withTarget, LayoutSession session) {
        List<BoxNode> path = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        if (!pathTo(owner, target, -1, path, at)) return null;
        Draft parent = ownerDraft;
        BoxNode cur = latestOwner;
        for (int i = 1, end = withTarget ? path.size() : path.size() - 1; i < end; i++) {
            BoxNode n = path.get(i);
            cur = cur.flow.get(at.get(i));
            if (n.kind == BoxKind.CONTENTS) continue;
            if (outOfFlow(n)) return null;
            Draft d = boxes.get(n);
            if (d == null) {
                d = inlineDraft(n, cur, cbw, session);
                if (parent == ownerDraft) inFlowOrder(ownerDraft, d, n, owner, latestOwner);
                else parent.add(d, 0f, 0f);
                boxes.put(n, d);
            }
            parent = d;
        }
        return parent;
    }

    /**
     * 行を持たない（空の）インラインの箱の下書き {@code d} を、箱 {@code owner} の下書きの子の並びに文書の順で差し込む（M9-2C ②。末尾に足すと
     * 後の兄弟のブロックの層より後になり、置いた流れの外の層が後の兄弟の上に出る）。番号の無い子（行の無名の箱）は飛ばす。
     */
    private static void inFlowOrder(Draft ownerDraft, Draft d, BoxNode n, BoxNode owner, BoxNode latestOwner) {
        Map<Object, Integer> order = SceneNodes.flowOrder(owner, latestOwner);
        Integer mine = order.get(n);
        List<Child> kids = ownerDraft.children;
        int at = kids.size();
        if (mine != null) {
            for (int i = 0; i < kids.size(); i++) {
                Object it = kids.get(i).item();
                Object box = it instanceof Draft k ? k.box : it instanceof SceneLayer l ? l.box : null;
                Integer o = box != null ? order.get(box) : null;
                if (o != null && o > mine) {
                    at = i;
                    break;
                }
            }
        }
        kids.add(at, new Child(d, 0f, 0f));
    }

    private static boolean pathTo(BoxNode from, BoxNode target, int index, List<BoxNode> path, List<Integer> at) {
        path.add(from);
        at.add(index);
        if (from == target) return true;
        if (from.kind == BoxKind.INLINE || from.kind == BoxKind.CONTENTS || path.size() == 1) {
            for (int i = 0, n = from.flow.size(); i < n; i++) {
                if (pathTo(from.flow.get(i), target, i, path, at)) return true;
            }
        }
        path.remove(path.size() - 1);
        at.remove(at.size() - 1);
        return false;
    }

    private static Draft inlineDraft(BoxNode c, BoxNode lc, float cbw, LayoutSession session) {
        Draft d = new Draft();
        d.box = lc;
        d.node = SceneNodes.nodeOf(c);
        d.style = new ComputedStyle(lc.style);
        d.display = SceneNodes.displayOf(c, d.node, d.style).blockified(d.style);
        d.text = c.kind == BoxKind.TEXT;
        d.interactive = !d.text && d.node != null && lc.values.interactive();
        d.lineHeight = InlineFlow.lineHeight(c.style, session.face(c.style));
        if (!d.text) {
            BoxGeometry g = BoxGeometry.physical(c.style, cbw, session); // 描く縁は物理の辺
            d.mT = g.mT; d.mR = g.mR; d.mB = g.mB; d.mL = g.mL;
            d.pT = g.pT; d.pR = g.pR; d.pB = g.pB; d.pL = g.pL;
            d.bT = g.bT; d.bR = g.bR; d.bB = g.bB; d.bL = g.bL;
        }
        return d;
    }

    static float[] fitInline(Draft b) {
        float x0 = Float.POSITIVE_INFINITY, y0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
        for (SceneRun f : b.runs) {
            if (!f.isText()) continue;
            x0 = Math.min(x0, f.x()); y0 = Math.min(y0, f.y());
            x1 = Math.max(x1, f.x() + f.w()); y1 = Math.max(y1, f.y() + f.h());
        }
        float[] blocks = null;
        for (Child c : b.children) {
            if (c.item instanceof SceneLayer sl) {
                blocks = union(blocks, new float[]{c.x, c.y, c.x + sl.w, c.y + sl.h});
                continue;
            }
            if (!(c.item instanceof Draft cd)) continue;
            if (cd.placed) {
                blocks = union(blocks, new float[]{cd.x, cd.y, cd.x + cd.w, cd.y + cd.h});
                continue;
            }
            float[] r = fitInline(cd);
            if (r == null) continue;
            x0 = Math.min(x0, r[0]); y0 = Math.min(y0, r[1]); x1 = Math.max(x1, r[2]); y1 = Math.max(y1, r[3]);
        }
        float[] own = blocks == null ? spanBounds(b) : union(spanBounds(b), blocks);
        if (x0 > x1 && own == null) return null;
        if (own != null) {
            b.x = own[0];
            b.y = own[1];
            b.w = own[2] - own[0];
            b.h = own[3] - own[1];
            return x0 > x1 ? own : new float[]{Math.min(x0, own[0]), Math.min(y0, own[1]), Math.max(x1, own[2]), Math.max(y1, own[3])};
        }
        b.x = 0f;
        b.y = 0f;
        b.w = x1 - x0;
        b.h = y1 - y0;
        return new float[]{x0, y0, x1, y1};
    }

    /**
     * 行 {@code lines}（原点は箱の論理の座標の {@code (ox, oy)}）を描く断片にする。断片・原子の位置は {@code fr} で物理へ写す（M8-2）。
     */
    static void lines(Draft block, LineFragment[] lines, float ox, float oy, Frame fr, Map<BoxNode, Draft> boxes,
                      PrevLayers prev, BoxNode firstLineOwner, SceneEmitter emitter, LayoutSession session,
                      boolean inFlexOrGrid, boolean blocksFloat) {
        if (lines == null) return;
        if (firstLineOwner != null && lines.length > 0) {
            block.firstLine = new ComputedStyle(firstLineOwner.firstLine());
            LineFragment l0 = lines[0];
            if (l0.width() > 0 && l0.height() > 0) {
                block.firstLineBgRect = fr.rect(ox + l0.x(), oy + l0.y(), l0.width(), l0.height());
            }
        }
        for (int li = 0; li < lines.length; li++) {
            LineFragment l = lines[li];
            boolean first = li == 0 && firstLineOwner != null;
            for (PlacedFragment a : l.atoms()) {
                float[] r = fr.rect(ox + l.x() + a.x(), oy + l.y() + a.y(), a.frag().width, a.frag().height);
                block.add(emitter.buildBlock(a.frag(), r[0], r[1], prev, inFlexOrGrid, blocksFloat, false,
                        Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY), r[0], r[1]);
            }
            for (LineFragment.Span sp : l.spans()) {
                Draft eb = boxes.get(sp.box());
                if (eb != null) {
                    float[] r = fr.rect(ox + l.x() + sp.x(), oy + l.y() + sp.y(), sp.width(), sp.height());
                    eb.runs.add(new SceneRun(r[0], r[1], r[2], r[3], null, sp.baseline(), sp.startEdge(), sp.endEdge(), null, fr.wm()));
                }
            }
            LineFragment.Piece[] ps = l.pieces();
            for (int i = 0, j; i < ps.length; i = j) {
                LineFragment.Piece p = ps[i];
                j = i + 1;
                Draft tb = boxes.get(p.text());
                if (tb == null) continue;
                Style st = first ? FirstLine.of(tb.style.typed(), firstLineOwner.style, firstLineOwner.firstLine()) : p.text().style;
                ComputedStyle fl = first ? new ComputedStyle(st) : null;
                // 縦はレイアウトが記録した文字の並びの位置（上端・高さ・字を描くベースライン。M8-6 ④）を読むだけ
                float fy = LayoutUnit.snap(oy + l.y() + p.top());
                String all = first ? FirstLine.transform(p.text().text, p.text().style, st) : p.text().text;
                // 描く順の文字列（右から左の片は逆順。行の中の片の並べ替えはレイアウトが済ませた。M8-6 ①）。同じ節の片が視覚の順で隙間なく
                // 続けば（向きの変わる所で割れた片）1 つの命令にまとめる（字の詰めが片の境目でも 1 つの並びと同じに掛かる）
                String text = l.visual(i, all.substring(p.start(), p.end()));
                float right = p.x() + p.width(), w = p.width();
                while (j < ps.length && continues(ps[j], p, right)) {
                    text += l.visual(j, all.substring(ps[j].start(), ps[j].end()));
                    right = ps[j].x() + ps[j].width();
                    w = right - p.x();
                    j++;
                }
                // 文字の命令は行の片（同じ文字の節が行の中で続く範囲）ごとに 1 つ。位置と幅はレイアウトが測った片の値で、語に分けて
                // 測り直さない（M5-4a。以前は語ごとに送り幅を測り直し、語ごとに命令を作っていた）
                float[] r = fr.rect(ox + l.x() + p.x(), fy, w, p.height());
                tb.runs.add(new SceneRun(r[0], r[1], r[2], r[3], text, p.base(), true, true, fl, fr.wm()));
            }
        }
    }

    /** 片 {@code q} が、右の端 {@code right} で終わる同じ節の片 {@code p} の視覚の順の続きか（同じ縦の位置で隙間が無い）。 */
    private static boolean continues(LineFragment.Piece q, LineFragment.Piece p, float right) {
        return q.text() == p.text() && Math.abs(q.x() - right) < 0.01f && q.top() == p.top() && q.height() == p.height()
                && q.base() == p.base();
    }

    static SceneLayer freezeInline(Draft d, boolean parentInFlexOrGrid, boolean parentBlocksFloat,
                                   int vw, int vh, SceneEmitter emitter) {
        SceneChildren kids = freezeChildren(d.children, d.display, vw, vh, emitter);
        Display.Inner inner = d.display != null ? d.display.inner() : null;
        boolean flexGrid = inner == Display.Inner.FLEX || inner == Display.Inner.GRID;
        boolean blocksFloat = inner == Display.Inner.FLEX || inner == Display.Inner.GRID || inner == Display.Inner.TABLE
                || inner == Display.Inner.TABLE_ROW_GROUP || inner == Display.Inner.TABLE_ROW;
        SceneLayerProps.Computed p = SceneLayerProps.compute(
                d.box, SceneNodes.tagOf(d.box, d.node), d.style, d.display, d.w, d.h,
                d.bT, d.bR, d.bB, d.bL, d.pT, d.pR, d.pB, d.pL, d.mT, d.mR, d.mB, d.mL,
                d.anonymous, d.interactive,
                parentInFlexOrGrid, parentBlocksFloat, kids, false, vw, vh);
        int nid = d.node == null ? 0 : d.node.nodeId();
        SceneRun[] runArr = d.runs.isEmpty() ? SceneLayer.NO_RUNS : d.runs.toArray(SceneLayer.NO_RUNS);
        emitter.countBuilt();
        return new SceneLayer(nid, d.x, d.y, d.w, d.h, p.transform(), p.clip(), p.corners(),
                p.effects(), p.sticky(), DrawOps.EMPTY, kids, d.box, null, d.node, d.style, d.display,
                d.bT, d.bR, d.bB, d.bL, d.pT, d.pR, d.pB, d.pL, d.mT, d.mR, d.mB, d.mL,
                d.collapsedBorders, null, d.scrollWidth, d.scrollHeight, d.lineHeight, null, d.firstLine, d.firstLineBgRect,
                runArr, null, p.kind(), p.zIndex(), p.layerFlags(), p.propagatedLayers(), null, emitter);
    }

    static SceneChildren freezeChildren(List<Child> children, Display parentDisplay, int vw, int vh,
                                        SceneEmitter emitter) {
        if (children.isEmpty()) return SceneChildren.EMPTY;
        Display.Inner inner = parentDisplay != null ? parentDisplay.inner() : null;
        boolean flexGrid = inner == Display.Inner.FLEX || inner == Display.Inner.GRID;
        boolean blocksFloat = inner == Display.Inner.FLEX || inner == Display.Inner.GRID || inner == Display.Inner.TABLE
                || inner == Display.Inner.TABLE_ROW_GROUP || inner == Display.Inner.TABLE_ROW;
        int n = children.size();
        SceneLayer[] arr = new SceneLayer[n];
        for (int i = 0; i < n; i++) {
            Child c = children.get(i);
            arr[i] = c.item instanceof SceneLayer sl ? sl
                    : freezeInline((Draft) c.item, flexGrid, blocksFloat, vw, vh, emitter);
        }
        return chunkSingleArray(arr);
    }

    static SceneChildren chunkSingleArray(SceneLayer[] arr) {
        int n = arr.length;
        if (n == 0) return SceneChildren.EMPTY;
        if (n <= 32) {
            return SceneChildren.of(new SceneChunk[]{SceneChunk.of(null, arr)}, new float[]{0f}, new float[]{0f});
        }
        int groups = (n + 31) / 32;
        SceneChunk[] chunks = new SceneChunk[groups];
        float[] cx = new float[groups];
        float[] cy = new float[groups];
        for (int g = 0; g < groups; g++) {
            int from = g * 32, to = Math.min(n, from + 32);
            SceneLayer[] slice = new SceneLayer[to - from];
            System.arraycopy(arr, from, slice, 0, slice.length);
            chunks[g] = SceneChunk.of(null, slice);
        }
        return SceneChildren.of(chunks, cx, cy);
    }

    static java.util.Set<BoxNode> directChildren(BoxNode owner) {
        java.util.Set<BoxNode> out = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(owner.flow.toList());
        return out;
    }

    private static boolean outOfFlow(BoxNode b) {
        if (b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT) return false;
        Position p = b.style.box.position;
        return p == Position.ABSOLUTE || p == Position.FIXED;
    }

    private static float[] union(float[] a, float[] b) {
        if (a == null) return b;
        return new float[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[2], b[2]), Math.max(a[3], b[3])};
    }

    private static float[] spanBounds(Draft b) {
        float x0 = Float.POSITIVE_INFINITY, y0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
        SceneRun first = null;
        for (SceneRun f : b.runs) {
            if (f.isText()) continue;
            if (first == null) first = f;
            if (f.w() <= 0 || f.h() <= 0) continue;
            x0 = Math.min(x0, f.x()); y0 = Math.min(y0, f.y());
            x1 = Math.max(x1, f.x() + f.w()); y1 = Math.max(y1, f.y() + f.h());
        }
        if (x0 <= x1) return new float[]{x0, y0, x1, y1};
        return first == null ? null : new float[]{first.x(), first.y(), first.x() + first.w(), first.y() + first.h()};
    }
}
