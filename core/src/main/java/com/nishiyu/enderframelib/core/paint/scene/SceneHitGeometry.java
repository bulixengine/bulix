package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.DomValues;
import com.nishiyu.enderframelib.core.css.CustomProperties;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.Visibility;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.media.ImageChoice;
import com.nishiyu.enderframelib.core.css.SourceSizes;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.replaced.ReplacedElements;
import com.nishiyu.enderframelib.core.scene3d.Scene3DTags;

import java.util.Map;

/**
 * {@link SceneHitTest} の幾何・要素別当たり判定・スクロールコンテナ列挙・局所座標変換（M3b-3）。
 */
final class SceneHitGeometry {
    private SceneHitGeometry() { }

    static SceneHit hitScrollbars(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        Style st = l.style != null ? l.style.typed() : null;
        if (st == null || st.box.scrollbarWidth == CssKeywords.ScrollbarWidth.NONE) return null;
        if (st.inheritedPaint.pointerEvents == CssKeywords.PointerEvents.NONE) return null;
        if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
        int bar = 4;
        float curX = s.scroll.scrollX(l), curY = s.scroll.scrollY(l);
        if (l.scrollWidth > l.w + 2f && l.w > 12f) {
            float tx = lx + l.bL + 2f, ty = ly + l.h - l.bB - bar - 2f;
            float tw = l.w - l.bL - l.bR - 4f;
            float thumbW = Math.round(Math.max(12f, tw * (l.w / l.scrollWidth)));
            float maxX = Math.max(1f, l.scrollWidth - l.w);
            float thumbX = tx + (tw - thumbW) * Math.clamp(curX / maxX, 0f, 1f);
            if (px >= thumbX && px <= thumbX + thumbW && py >= ty && py <= ty + bar) {
                return new SceneHit(l, px - thumbX, py - ty, "_sb_h", thumbX, ty, null);
            }
            if (px >= tx && px <= tx + tw && py >= ty && py <= ty + bar) {
                return new SceneHit(l, px - tx, py - ty, "_sb_ht", tx, ty, null);
            }
        }
        if (l.scrollHeight > l.h + 2f && l.h > 12f) {
            float tx = lx + l.w - l.bR - bar - 2f, ty = ly + l.bT + 2f;
            float th = l.h - l.bT - l.bB - 4f;
            float thumbH = Math.round(Math.max(12f, th * (l.h / l.scrollHeight)));
            float maxY = Math.max(1f, l.scrollHeight - l.h);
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

    static SceneHit hitSelf(SceneLayer l, float lx, float ly, float originX, float originY,
                            double px, double py, HitScratch s) {
        if (l.anonymous() || l.tag.isEmpty()) return null;
        String tag = l.tag;
        if ("root".equals(tag)) return null;
        Style st = l.style != null ? l.style.typed() : null;
        if (st != null && (st.inheritedPaint.pointerEvents == CssKeywords.PointerEvents.NONE
                || st.inherited.visibility != Visibility.VISIBLE)) {
            return null;
        }
        if (l.isEmptyCellHidden()) return null;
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
        if (l.ops().runCount() > 0 && !ElementTraits.isNonFragmented(tag) && !ReplacedElements.isHost(tag)
                && l.stackingKind != StackingKind.ATOMIC && !ReplacedElements.isReplacedTag(tag)) {
            if (!isInteractiveOrOpaque(l, st)) return null;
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
        if (ElementTraits.isFieldset(tag)) {
            SceneLayer legend = renderedLegend(l);
            if (legend != null) {
                float shift = Math.max(0f, (legend.h - l.bT) / 2f);
                hitY = ly + shift;
                hitH = Math.max(0f, l.h - shift);
            }
        }
        double localX = px - lx, localY = py - hitY;
        if (localX < 0 || localX > l.w || localY < 0 || localY > hitH) return null;
        // 角丸の角の外は当たらない（CSS Backgrounds 3 §5.3。描く形と同じ。M9-1 ⑥）
        if (l.corners != null && l.corners.signedDistance((float) (px - lx), (float) (py - ly)) > 0f) return null;
        if (!isInteractiveOrOpaque(l, st)) return null;
        if (ElementTraits.isImage(tag) && l.values().has("data-hit-alpha") && s.ctx.alphaHitTest() != null && st != null) {
            float iw = Math.max(0f, l.w - l.bL - l.bR), ih = Math.max(0f, l.h - l.bT - l.bB);
            double ix = px - (lx + l.bL), iy = py - (ly + l.bT);
            if (ix < 0 || ix > iw || iy < 0 || iy > ih) return null;
            ImageChoice chosen = SourceSizes.forImg(l.values().attrs(), (int) s.dyn.viewportW(), (int) s.dyn.viewportH(), 1.0f);
            String src = Style.or(st.rare.src, chosen != null ? chosen.url() : l.values().attr("src", ""));
            ImageFitMode fit = ImageFitMode.of(st.rare.objectFit);
            int threshold = parseAlphaThreshold(l.values().attr("data-hit-alpha"));
            if (!s.ctx.alphaHitTest().isOpaque(l, src, threshold, ix, iy, iw, ih, fit, st.visual.objectPosition, st.inherited.fontSize)) {
                return null;
            }
        }
        if (s.ctx.accept() != null && !s.ctx.accept().test(l)) return null;
        return new SceneHit(l, localX, localY, null, lx, hitY, null);
    }

    private static SceneLayer renderedLegend(SceneLayer fieldset) {
        SceneChildren sc = fieldset.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer c : sc.chunks[k].layers) {
                if (sc.isRenderedLegend(c)) {
                    return c.display != null && c.display.isNone() ? null : c;
                }
            }
        }
        return null;
    }

    private static int parseAlphaThreshold(String v) {
        if (v == null || v.isBlank()) return 128;
        try {
            return Math.max(0, Math.min(255, Integer.parseInt(v.trim())));
        } catch (NumberFormatException e) {
            return 128;
        }
    }

    private static boolean isInteractiveOrOpaque(SceneLayer l, Style st) {
        String tag = l.tag;
        if (ElementTraits.isFormControl(tag) || ElementTraits.isAnchor(tag)) return true;
        if (ElementTraits.isBuiltinReplacedMedia(tag) || ElementTraits.isMediaPlayer(tag)
                || ReplacedElements.isHost(tag) || Scene3DTags.isScene(tag)) {
            return true;
        }
        if (ElementTraits.isClickActivated(tag)) return true;
        DomValues values = l.values();
        if (ElementTraits.isLabel(tag) && values.has("for")) return true;
        if (values.has("title") || values.has("data-tooltip") || values.has("draggable") || values.hasEventHandlers()) return true;
        if (l.interactive()) return true;
        if (st != null) {
            if ((st.backgroundColor() & 0xFF000000) != 0) return true;
            CustomProperties custom = st.custom;
            if (custom != null) {
                for (Map.Entry<String, String> e : custom.asMap().entrySet()) {
                    String k = e.getKey();
                    if (k != null && k.regionMatches(true, 0, "on", 0, 2)) return true;
                }
            }
        }
        return false;
    }

    static boolean isVisible(SceneLayer l, float lx, float ly, PropertyTrees dyn) {
        if (l.displayNone() || ElementTraits.isOption(l.tag)) return false;
        return !l.contentVisibilityAuto() || dyn.scroll.nearViewport(lx, ly, l.w, l.h);
    }

    static boolean isValueControl(SceneLayer l) {
        return ElementTraits.isValueControl(l.tag);
    }

    static boolean withinChildClip(SceneLayer l, float lx, float ly, double px, double py) {
        String tag = l.tag;
        if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag) || "#text".equals(tag)) return true;
        if (l.clipsX() && (px < lx + l.bL || px > lx + l.w - l.bR)) return false;
        if (l.clipsY() && (py < ly + l.bT || py > ly + l.h - l.bB)) return false;
        // 両方向を切る箱は内側の角丸の外の子を描かない（描画と同じ式。M9-1 ⑥）
        return !(l.clipsX() && l.clipsY() && InnerCorners.outsideCurve(l, px - lx, py - ly));
    }

    /** 層 {@code l}（位置 {@code (lx, ly)}）の {@code clip-path} の外の点か（自分にも子孫にも当たらない。CSS Masking 1 §5.1。M9-1 ⑥）。 */
    static boolean clippedOut(SceneLayer l, float lx, float ly, double px, double py) {
        return l.clip != null && l.clip.signedDistance((float) (px - lx), (float) (py - ly)) > 0f;
    }

    /** 点 {@code (px, py)} を層 {@code l}（位置 {@code (lx, ly)}）の今の姿勢の逆で戻す（姿勢は変形の木 {@link TransformTree#local} の 1 つ。M3d-4）。 */
    static void toLayerSpace(SceneLayer l, float lx, float ly, double px, double py, HitScratch s) {
        float[] pose = s.pose;
        if (!s.dyn.transform.local(l, pose)) {
            s.ptX = px;
            s.ptY = py;
            return;
        }
        TransformTree.inverse(px, py, lx, ly, l.w, l.h, pose, s.pt2);
        s.ptX = s.pt2[0];
        s.ptY = s.pt2[1];
    }

    // ------------------------------------------------------------------
    // スクロールコンテナ列挙と localCoords
    // ------------------------------------------------------------------

    static void collectScrollRoot(SceneLayer root, double px, double py, HitScratch s) {
        toLayerSpace(root, 0f, 0f, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        float cox = s.scroll.childOriginX(root, 0f, 0f);
        float coy = s.scroll.childOriginY(root, 0f, 0f);
        float pw = s.dyn.viewportW(), ph = s.dyn.viewportH();
        OofBases outerBases = s.enterBases(root, cox, coy);
        collectScrollZ(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST, s);
        collectScrollChildren(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s);
        collectScrollZ(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, SceneLayer.LAYER_NEG, s);
        s.bases = outerBases;
    }

    private static void collectScrollLayer(SceneLayer l, float lx, float ly, float originX, float originY,
                                           float portX, float portY, float portW, float portH,
                                           double px, double py, HitScratch s) {
        if (!isVisible(l, lx, ly, s.dyn)) return;
        toLayerSpace(l, lx, ly, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        if (clippedOut(l, lx, ly, cpx, cpy)) return;
        boolean only = s.routesOnly;
        boolean inside = !isValueControl(l) && withinChildClip(l, lx, ly, cpx, cpy);
        if (inside || (!isValueControl(l) && l.routes != null)) { // 切り抜きの外は通した流れの外の層だけ（M9-2 ①）
            s.routesOnly = only || !inside;
            OofBases outerBases = s.bases;
            try {
                float cox = s.scroll.childOriginX(l, lx, originX);
                float coy = s.scroll.childOriginY(l, ly, originY);
                s.enterBases(l, cox, coy);
                float npx = ScrollTree.childPortX(l, lx, portX);
                float npy = ScrollTree.childPortY(l, ly, portY);
                float npw = ScrollTree.childPortW(l, portW);
                float nph = ScrollTree.childPortH(l, portH);
                if (l.stackingKind == StackingKind.STACKING) {
                    collectScrollZ(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, SceneLayer.LAYER_POSZ, s);
                    collectScrollChildren(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s);
                    collectScrollZ(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, SceneLayer.LAYER_NEG, s);
                } else {
                    collectScrollChildren(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s);
                }
            } finally {
                s.routesOnly = only;
                s.bases = outerBases;
            }
        }
        if (only) return; // 祖先の切り抜きの外: 自分はスクロールの的にならない
        String tag = l.tag;
        // 利用者がスクロールできる箱はシーンの印（スクロールバーを描く箱。overflow の軸の組の読み替えは StyleFacts の 1 か所。M9-1 ⑥）
        boolean scrollable = "html".equals(tag) || "body".equals(tag) || l.wantsScrollbars();
        if (scrollable && !l.anonymous() && !"root".equals(tag)) {
            Style st = l.style != null ? l.style.typed() : null;
            if (st == null || (st.inheritedPaint.pointerEvents != CssKeywords.PointerEvents.NONE
                    && st.inherited.visibility == Visibility.VISIBLE)) {
                double localX = cpx - lx, localY = cpy - ly;
                if (localX >= 0 && localX <= l.w && localY >= 0 && localY <= l.h) {
                    s.addScrollHit(new SceneHit(l, localX, localY, null, lx, ly, null));
                }
            }
        }
    }

    private static void collectScrollZ(SceneLayer root, float rx, float ry, float cox, float coy,
                                       float px, float py, float pw, float ph,
                                       double cpx, double cpy, int mask, HitScratch s) {
        if ((root.children.propagatedLayers & mask) == 0) return;
        int base = s.zSize;
        SceneHitTest.collectZPass(root, rx, ry, cox, coy, px, py, pw, ph, cpx, cpy, mask, s);
        int end = s.zSize;
        if (end == base) return;
        try {
            s.sortZ(base, end);
            for (int i = end - 1; i >= base; i--) {
                HitScratch.ZNode e = s.z(i);
                boolean only = s.routesOnly;
                OofBases outerBases = s.bases;
                s.routesOnly = e.routesOnly;
                s.bases = e.bases;
                try {
                    collectScrollLayer(e.layer, e.lx, e.ly, e.originX, e.originY,
                            e.portX, e.portY, e.portW, e.portH, e.px, e.py, s);
                } finally {
                    s.routesOnly = only;
                    s.bases = outerBases;
                }
            }
        } finally {
            s.zSize = base;
        }
    }

    private static void collectScrollChildren(SceneLayer container, float cx, float cy, float cox, float coy,
                                              float portX, float portY, float portW, float portH,
                                              double cpx, double cpy, HitScratch s) {
        SceneChildren sc = container.children;
        if (sc.size == 0) return;
        boolean cull = s.ctx.allowCull() && container.isOrigin();
        double relX = cpx - cox, relY = cpy - coy;
        for (int k = sc.chunks.length - 1; k >= 0; k--) {
            SceneChunk chunk = sc.chunks[k];
            if (chunk.layers.length == 0) continue;
            float chx = sc.chunkX[k], chy = sc.chunkY[k];
            if (cull && !chunk.hasDynamicBounds && !s.moving.contains(chunk) && (relX < chx + chunk.minX || relX > chx + chunk.maxX
                    || relY < chy + chunk.minY || relY > chy + chunk.maxY)) continue;
            for (int i = chunk.layers.length - 1; i >= 0; i--) {
                SceneLayer child = chunk.layers[i];
                if (child.stackingKind == StackingKind.STACKING) {
                    if (child.isTopLayer() || child.zIndex != 0) continue;
                }
                boolean only = s.routesOnly, hosted = only && OofRoute.hosts(container, child);
                if (only && !hosted && child.routes == null) continue; // 祖先の切り抜きの外: 通す列の道と通された層だけ（M9-2 ①）
                if (cull && !child.hasDynamicBounds() && !s.moving.contains(child) && child.isOrigin()
                        && (!child.isScrollContainer() || (child.clipsX() && child.clipsY()))) {
                    double lxRel = relX - chx - child.x, lyRel = relY - chy - child.y;
                    if (lxRel < child.boundsMinX || lxRel > child.boundsMaxX
                            || lyRel < child.boundsMinY || lyRel > child.boundsMaxY) continue;
                }
                s.scroll.place(container, cx, cy, cox, coy, portX, portY, portW, portH, chx, chy, child, s.bases, s.res3);
                if (hosted) s.routesOnly = false;
                try {
                    collectScrollLayer(child, s.res3[0], s.res3[1], cox, coy, portX, portY, portW, portH, cpx, cpy, s);
                } finally {
                    s.routesOnly = only;
                }
            }
        }
    }

    static SceneHit findLocalCoords(SceneLayer layer, float lx, float ly, float originX, float originY,
                                    float portX, float portY, float portW, float portH,
                                    double px, double py, HtmlNode target, HitScratch s) {
        toLayerSpace(layer, lx, ly, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        if (!layer.anonymous() && layer.node == target) {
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
                for (SceneLayer child : c.layers) {
                    s.scroll.place(layer, lx, ly, cox, coy, npx, npy, npw, nph, chx, chy, child, s.bases, s.res3);
                    SceneHit hit = findLocalCoords(child, s.res3[0], s.res3[1], cox, coy, npx, npy, npw, nph, cpx, cpy, target, s);
                    if (hit != null) return hit;
                }
            }
            return null;
        } finally {
            s.bases = outerBases;
        }
    }
}
