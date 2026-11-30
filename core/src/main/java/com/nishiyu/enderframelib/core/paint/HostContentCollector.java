package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.OpItem;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.HostContent;
import com.nishiyu.enderframelib.core.paint.model.ScrollContentInfo;
import com.nishiyu.enderframelib.core.paint.scene.DynamicSceneState;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 描画器の準備（{@link FrameDamage#prepare}）で、ホストが自分の描画系で描く中身（{@link HostContent}）を集める（M3b-4.24b。以前は準備が
 * 表示項目の列 {@code FrameComposer} を組みながら集めていた。列は無くなり、走査器は描くときにシーンをたどる）。ホストが聞かない描画器
 * （{@link HostContent.Filter#NONE}）は何もしない。
 *
 * <p>描くフレームと同じ見えるチャンクをたどり（{@link SceneTraversal}）、ホストが欲しいと答えた項目だけを値で集める。前に集めた結果は、シーンの根が
 * 同じ実体で、カリングの有無・聞く相手が同じで、スクロール量が集めたときのまま（カリングしないときは中身を 1 つの節にまとめていないコンテナの分だけ）
 * なら使い回す（計画書 §2.3 の表の L4c。以前の列の使い回しと同じ鍵）。描画器が 1 つ持つ。スレッドセーフではない。</p>
 */
public final class HostContentCollector {
    private SceneTraversal traversal;
    private Map<String, Keyframes> keyframes;
    private float dpr = Float.NaN;
    private int width = -1, height = -1;
    private SceneLayer lastRoot;
    private HostContent.Filter lastHost = HostContent.Filter.NONE;
    private boolean lastCulled;
    private List<HostContent> last = List.of();
    private Map<HtmlNode, float[]> scrollAtBuild = Map.of();
    private final Set<HtmlNode> handled = Collections.newSetFromMap(new IdentityHashMap<>());
    private long builds;

    /** フレーム {@code f} のホストが描く中身（重ね描きの分を含み、描かない節の分を除く。聞く相手が無ければ空）。 */
    public List<HostContent> collect(RenderFrame f, HostContent.Filter host) {
        if (host == null || host == HostContent.Filter.NONE) return List.of();
        SceneSource s = f.scene();
        List<HostContent> scene = s != null ? fromScene(f, s, host) : List.of();
        List<HostContent> out = scene;
        if (f.overlays().count() > 0) out = fromOverlays(f.overlays(), host, new ArrayList<>(scene));
        if (f.exclude() != null && s != null && !out.isEmpty()) {
            it.unimi.dsi.fastutil.ints.IntSet gone = f.exclude().nodesIn(s.scene());
            if (!gone.isEmpty()) {
                List<HostContent> kept = new ArrayList<>(out.size());
                for (HostContent c : out) if (!gone.contains(c.owner())) kept.add(c);
                out = kept;
            }
        }
        return out;
    }

    private List<HostContent> fromScene(RenderFrame f, SceneSource s, HostContent.Filter host) {
        DynamicSceneState dyn = s.dynamic();
        int w = Math.round(dyn.viewportW), h = Math.round(dyn.viewportH);
        if (traversal == null || s.keyframes() != keyframes || Float.compare(s.devicePixelRatio(), dpr) != 0) {
            traversal = new SceneTraversal(w, h, s.keyframes());
            traversal.setDevicePixelRatio(s.devicePixelRatio());
            keyframes = s.keyframes();
            dpr = s.devicePixelRatio();
            width = w;
            height = h;
            lastRoot = null;
        } else if (w != width || h != height) {
            traversal.setViewport(w, h);
            width = w;
            height = h;
            lastRoot = null;
        }
        ScrollState scroll = dyn.scroll;
        boolean cull = f.offsets().isEmpty();
        if (s.scene().root != lastRoot || cull != lastCulled || host != lastHost
                || scroll.hasUncheckedChange(scrollAtBuild, cull ? Set.of() : handled)) {
            List<HostContent> got = new ArrayList<>(4);
            traversal.walk(s.scene(), dyn, cull ? new float[]{0f, 0f, w, h} : null, new SceneTraversal.Visitor() {
                @Override public void anchor(WalkAnchor a) { }

                @Override
                public void item(OpItem it, WalkAnchor parent, boolean mask) {
                    if (wants(it, host)) got.add(HostContent.of(it));
                }
            });
            last = got.isEmpty() ? List.of() : got;
            handled.clear();
            for (ScrollContentInfo c : traversal.contents()) handled.add(c.node());
            scrollAtBuild = scroll.snapshot();
            lastRoot = s.scene().root;
            lastCulled = cull;
            lastHost = host;
            builds++;
        }
        return last;
    }

    private final ItemComposer overlayComposer = new ItemComposer();

    /** 重ね描き（{@link OverlayOps}）のうちホストが欲しいと答えた項目を値で集める（M3b-4.30b。以前は値の項目の列）。 */
    private List<HostContent> fromOverlays(DrawOps overlays, HostContent.Filter host, List<HostContent> out) {
        overlayComposer.composeOverlay(overlays, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { }

            @Override
            public void item(OpItem it, WalkAnchor parent, boolean mask) {
                if (wants(it, host)) out.add(HostContent.of(it));
            }
        });
        return out;
    }

    private static boolean wants(PaintItem it, HostContent.Filter host) {
        return HostContent.asksHost(it) && host.wants(it.type(), it.text(), HostContent.fontFamilyOf(it),
                it.events() != null ? it.events() : Map.of());
    }

    /** シーンから集めた回数の累計（使い回しの確かめ用）。 */
    public long builds() { return builds; }

    /** 前に集めた結果を捨てる（次は必ず集める）。 */
    public void reset() {
        lastRoot = null;
        last = List.of();
        scrollAtBuild = Map.of();
        handled.clear();
    }
}
