package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.dom.element.ElementDefinition;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.box.DomValues;
import io.github.bulixengine.core.dom.node.HtmlNode;


/**
 * {@link SceneHitTest} の幾何・要素別当たり判定（ホイールの的の選び方を含む）・局所座標変換（M3b-3）。
 */
final class SceneHitGeometry {
    private SceneHitGeometry() { }

    static SceneHit hitScrollbars(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        if (s.scrollMode) return null; // ホイールの的は箱自身（スクロールバーは箱の中）
        if (l.hidesScrollbars() || l.source().ignoresPointer()) return null;
        if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
        int bar = 4;
        float curX = s.scroll.scrollX(l), curY = s.scroll.scrollY(l);
        if (l.userScrollsX() && l.scrollWidth() > l.w + 2f && l.w > 12f) {
            float tx = lx + l.bL() + 2f, ty = ly + l.h - l.bB() - bar - 2f;
            float tw = l.w - l.bL() - l.bR() - 4f;
            float thumbW = Math.round(Math.max(12f, tw * (l.w / l.scrollWidth())));
            float maxX = Math.max(1f, l.scrollWidth() - l.w);
            float thumbX = tx + (tw - thumbW) * Math.clamp(curX / maxX, 0f, 1f);
            if (px >= thumbX && px <= thumbX + thumbW && py >= ty && py <= ty + bar) {
                return new SceneHit(l, px - thumbX, py - ty, "_sb_h", thumbX, ty, null);
            }
            if (px >= tx && px <= tx + tw && py >= ty && py <= ty + bar) {
                return new SceneHit(l, px - tx, py - ty, "_sb_ht", tx, ty, null);
            }
        }
        if (l.userScrollsY() && l.scrollHeight() > l.h + 2f && l.h > 12f) {
            float tx = lx + l.w - l.bR() - bar - 2f, ty = ly + l.bT() + 2f;
            float th = l.h - l.bT() - l.bB() - 4f;
            float thumbH = Math.round(Math.max(12f, th * (l.h / l.scrollHeight())));
            float maxY = Math.max(1f, l.scrollHeight() - l.h);
            float thumbY = ty + (th - thumbH) * Math.clamp(curY / maxY, 0f, 1f);
            if (px >= tx && px <= tx + bar && py >= thumbY && py <= thumbY + thumbH) {
                return new SceneHit(l, px - tx, py - thumbY, "_sb_v", tx, thumbY, null);
            }
            if (px >= tx && px <= tx + bar && py >= ty && py <= ty + th) {
                return new SceneHit(l, px - tx, py - ty, "_sb_vt", tx, ty, null);
            }
        }
        return null;
    }

    /**
     * 層 {@code l} 自身の当たり（候補を選ぶ所: 入力に固有の {@code pointer-events}・{@code visibility}・不透明か・{@code inert} はここだけで見る。M9-2D）。
     * ホイールの的を集める問いでは、スクロールできる箱を集めて null を返す（走査を止めない）。
     */
    static SceneHit hitSelf(SceneLayer l, float lx, float ly, float originX, float originY,
                            double px, double py, HitScratch s) {
        if (l.def().role() == ElementRole.SCENE) { // 3D の板の中が先（P6c）
            SceneHit in = PanelHits.through(l, lx, ly, px, py, s);
            if (in != null) return in;
        }
        if (s.scrollMode) {
            addScrollTarget(l, lx, ly, px, py, s);
            return null;
        }
        if (l.anonymous()) return null;
        ElementDefinition def = l.def();
        if (def.role() == ElementRole.DOCUMENT) return null;
        if (!l.source().takesPointer() || l.source().isEmptyCellHidden()) return null;
        if (l.isText()) {
            DrawOps runs = l.ops();
            if (l.runsFromSelf()) { // 断片は層自身から（M3b-5b）
                originX = lx;
                originY = ly;
            }
            for (int i = runs.runCount() - 1; i >= 0; i--) {
                String t = runs.runText(i);
                if (t == null || t.isBlank()) continue;
                float rx = originX + runs.runX(i), ry = originY + runs.runY(i);
                double rxLoc = px - rx, ryLoc = py - ry;
                if (rxLoc >= 0 && rxLoc <= runs.runW(i) && ryLoc >= 0 && ryLoc <= runs.runH(i)) {
                    if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
                    return new SceneHit(l, rxLoc, ryLoc, null, rx, ry, runs.run(i));
                }
            }
            return null;
        }
        if (l.ops().runCount() > 0 && def.fragmented() && l.stackingKind() != StackingKind.ATOMIC) {
            if (!isInteractiveOrOpaque(l)) return null;
            DrawOps runs = l.ops();
            for (int i = runs.runCount() - 1; i >= 0; i--) {
                if (runs.runIsText(i)) continue;
                float rx = originX + runs.runX(i), ry = originY + runs.runY(i);
                double rxLoc = px - rx, ryLoc = py - ry;
                if (rxLoc >= 0 && rxLoc <= runs.runW(i) && ryLoc >= 0 && ryLoc <= runs.runH(i)) {
                    if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
                    return new SceneHit(l, rxLoc, ryLoc, null, rx, ry, runs.run(i));
                }
            }
            return null;
        }
        if (l.w <= 0f || l.h <= 0f) return null;
        float hitY = ly, hitH = l.h;
        if (def.role() == ElementRole.FIELDSET) {
            SceneLayer legend = renderedLegend(l);
            if (legend != null) {
                float shift = Math.max(0f, (legend.h - l.bT()) / 2f);
                hitY = ly + shift;
                hitH = Math.max(0f, l.h - shift);
            }
        }
        double localX = px - lx, localY = py - hitY;
        if (localX < 0 || localX > l.w || localY < 0 || localY > hitH) return null;
        // 角丸の角の外は当たらない（CSS Backgrounds 3 §5.3。描く形と同じ。M9-1 ⑥）
        if (l.corners() != null && l.corners().signedDistance((float) (px - lx), (float) (py - ly)) > 0f) return null;
        if (!isInteractiveOrOpaque(l)) return null;
        if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
        return new SceneHit(l, localX, localY, null, lx, hitY, null);
    }

    /**
     * 利用者がスクロールできる箱（シーンの印 {@link SceneLayer#wantsScrollbars}。ビューポート〔文書の根の箱〕も同じ印。M8-23。以前は {@code html}・{@code body} を
     * 名前で常に的にしていた）で点を含むなら的に足す。
     */
    private static void addScrollTarget(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        if (!l.wantsScrollbars() || l.anonymous()) return;
        if (!l.source().takesPointer()) return;
        double localX = px - lx, localY = py - ly;
        if (localX >= 0 && localX <= l.w && localY >= 0 && localY <= l.h) s.addScrollHit(new SceneHit(l, localX, localY, null, lx, ly, null));
    }

    private static SceneLayer renderedLegend(SceneLayer fieldset) {
        SceneChildren sc = fieldset.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer c : sc.chunks[k].layers) {
                if (sc.isRenderedLegend(c)) {
                    return c.displayNone() ? null : c;
                }
            }
        }
        return null;
    }

    private static boolean isInteractiveOrOpaque(SceneLayer l) {
        if (l.def().hitTarget()) return true;
        DomValues values = l.values();
        if (l.def().forwardsClick() && values.has("for")) return true;
        if (values.has("title") || values.has("draggable") || values.hasEventHandlers()) return true;
        return l.interactive() || l.source().styleMakesTarget();
    }

    static boolean isVisible(SceneLayer l, float lx, float ly, PropertyTrees dyn) {
        if (l.displayNone() || l.def().role() == ElementRole.OPTION) return false;
        return !l.contentVisibilityAuto() || dyn.scroll.nearViewport(lx, ly, l.w, l.h);
    }

    static boolean paintsValue(SceneLayer l) {
        return l.def().paintsValue();
    }

    static boolean withinChildClip(SceneLayer l, float lx, float ly, double px, double py) {
        ElementRole role = l.def().role();
        if (role == ElementRole.DOCUMENT || role == ElementRole.TEXT) return true; // 描画と同じ（ビューポートの縁は描画先の縁。M8-23）
        if (clippedOut(l, lx, ly, px, py)) return false;
        if (l.clipsX() && (px < lx + l.bL() || px > lx + l.w - l.bR())) return false;
        if (l.clipsY() && (py < ly + l.bT() || py > ly + l.h - l.bB())) return false;
        // 両方向を切る箱は内側の角丸の外の子を描かない（描画と同じ式。M9-1 ⑥）
        return !(l.clipsX() && l.clipsY() && InnerCorners.outsideCurve(l, px - lx, py - ly));
    }

    /** 層 {@code l}（位置 {@code (lx, ly)}）の {@code clip-path}・古い {@code clip} の外の点か（自分にも子孫にも当たらない。CSS Masking 1 §5.1。M9-1 ⑥）。 */
    static boolean clippedOut(SceneLayer l, float lx, float ly, double px, double py) {
        return l.clip() != null && l.clip().signedDistance((float) (px - lx), (float) (py - ly)) > 0f;
    }

    /** 点 {@code (px, py)} を層 {@code l}（位置 {@code (lx, ly)}）の今の姿勢の逆で戻す（姿勢は変形の木 {@link TransformTree#local} の 1 つ。M3d-4）。 */
    static void toLayerSpace(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        float[] pose = s.pose;
        if (!s.dyn.transform.local(l, pose, s.poseScratch())) {
            s.ptX = px;
            s.ptY = py;
            return;
        }
        TransformTree.inverse(px, py, lx, ly, l.w, l.h, pose, s.pt2);
        s.ptX = s.pt2[0];
        s.ptY = s.pt2[1];
    }

    // ------------------------------------------------------------------
    // localCoords
    // ------------------------------------------------------------------

    static SceneHit findLocalCoords(SceneLayer layer, float lx, float ly, float originX, float originY,
                                    float portX, float portY, float portW, float portH,
                                    double px, double py, HtmlNode target, int number, HitScratch s) {
        toLayerSpace(layer, lx, ly, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        if (!layer.anonymous() && layer.node() == target) {
            return new SceneHit(layer, cpx - lx, cpy - ly, null, lx, ly, null);
        }
        SceneChildren sc = layer.children;
        if (sc.size == 0) return null;
        float cox = s.scroll.childOriginX(layer, lx, originX);
        float coy = s.scroll.childOriginY(layer, ly, originY);
        float npx = ScrollTree.childPortX(layer, lx, portX);
        float npy = ScrollTree.childPortY(layer, ly, portY);
        float npw = ScrollTree.childPortW(layer, portW);
        float nph = ScrollTree.childPortH(layer, portH);
        OofBases outerBases = s.enterBases(layer, cox, coy);
        try {
            for (int k = 0; k < sc.chunks.length; k++) {
                SceneChunk c = sc.chunks[k];
                float chx = sc.chunkX[k], chy = sc.chunkY[k];
                if (number > 0 && !c.unbuiltBelow && !(number >= c.nodeLo && number <= c.nodeHi)) continue; // 番号を含まない部分木へ下りない
                for (SceneLayer child : c.layers) {
                    if (number > 0 && !child.children.unbuiltBelow && !(number >= child.nodeLo() && number <= child.nodeHi())) continue;
                    if (child.def().role() == ElementRole.SCENE_PANEL) { // 点を板の面へ写す（P6c）
                        SceneHit in = PanelHits.localCoords(child, target, number, s);
                        if (in != null) return in;
                        continue;
                    }
                    s.scroll.place(layer, lx, ly, cox, coy, npx, npy, npw, nph, chx, chy, child, s.bases, s.res3);
                    SceneHit hit = findLocalCoords(child, s.res3[0], s.res3[1], cox + chx, coy + chy, npx, npy, npw, nph, cpx, cpy, target, number, s);
                    if (hit != null) return hit;
                }
            }
            return null;
        } finally {
            s.bases = outerBases;
        }
    }
}
