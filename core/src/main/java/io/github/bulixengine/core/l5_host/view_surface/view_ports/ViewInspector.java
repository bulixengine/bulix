package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l5_host.user_input.popup_controls.ElementInspector;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.CascadeTrace;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.api.frame.ViewFrames;
import io.github.bulixengine.api.devtools.BoxEdges;
import io.github.bulixengine.api.devtools.Declaration;
import io.github.bulixengine.api.devtools.ElementReport;
import io.github.bulixengine.api.devtools.FrameWork;
import io.github.bulixengine.api.devtools.Inspector;
import io.github.bulixengine.api.devtools.LayerReport;
import io.github.bulixengine.api.devtools.MatchedRule;
import io.github.bulixengine.api.devtools.StageTime;
import io.github.bulixengine.api.dom.DOMRect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 公開の {@link Inspector} の実装（1 つのビューに 1 つ。BX-362C）。どれも呼んだときだけ動き、フレームの組み立てには何も足さない
 * （段の時間はビューの計測器を入れたときだけ測る）。要素の規則はビューの今のスタイルの出どころで照らし直し、箱・層は最後に確定した
 * シーンから読む（{@link ElementInspector} と同じ値）。
 */
public final class ViewInspector implements Inspector {

    private final Consumer<String> logicSide;
    private final Function<HtmlNode, ElementHandle> handleOf;
    private final ViewFrames frames;
    private final StandaloneHost view;
    private final ViewInputPort handles;
    private final Supplier<ResourceUsage> resources;

    /** {@code logicSide} は論理の側でなければ投げる検査（引数は呼んだ口の名前）、{@code handleOf} は今の文書の節のハンドルを作る口。 */
    public ViewInspector(Consumer<String> logicSide, Function<HtmlNode, ElementHandle> handleOf, ViewFrames frames, StandaloneHost view,
                  ViewInputPort handles, Supplier<ResourceUsage> resources) {
        this.logicSide = logicSide;
        this.handleOf = handleOf;
        this.frames = frames;
        this.view = view;
        this.handles = handles;
        this.resources = resources;
    }

    @Override
    public Optional<ElementReport> element(ElementHandle element) {
        HtmlNode node = handles.liveOrRejectForeign(element);
        logicSide.accept("Inspector#element()");
        if (node == null || node.nodeType != NodeType.ELEMENT) return Optional.empty();
        EngineView ui = view.ui();
        SceneLocation box = ui.locate(node);
        if (box == null || box.displayNone()) return Optional.empty();
        DOMRect border = new DOMRect(box.x(), box.y(), box.w(), box.h());
        List<MatchedRule> rules = new ArrayList<>();
        Map<String, Declaration> declarations = new LinkedHashMap<>();
        MatchedRules matched = ui.v3().matchedRules(node);
        if (matched != null) {
            List<CascadeTrace.Entry> trace = CascadeTrace.of(matched);
            for (CascadeTrace.Entry e : trace) {
                rules.add(new MatchedRule(MatchedRule.Source.valueOf(e.source().name()), e.selector(), origin(e.origin()), e.layer(),
                        e.important(), e.declarations()));
            }
            CascadeTrace.winners(trace).forEach((name, w) -> declarations.put(name, new Declaration(w.value(), w.entry())));
        }
        HtmlNode cb = containingBlock(ui, node);
        ElementHandle cbHandle = cb != null ? handleOf.apply(cb) : null;
        List<DOMRect> fragments = fragments(ui, node);
        DOMRect transformed = frames.committed().flatMap(f -> f.bounds(element)).orElse(border);
        return Optional.of(new ElementReport(ElementInspector.selectorOf(node), border,
                new BoxEdges(box.mT(), box.mR(), box.mB(), box.mL()), new BoxEdges(box.bT(), box.bR(), box.bB(), box.bL()),
                new BoxEdges(box.pT(), box.pR(), box.pB(), box.pL()), cbHandle, fragments, rules, declarations,
                layer(box.layer(), transformed)));
    }

    @Override
    public void profile(boolean on) {
        view.ui().profiler().enable(on);
    }

    @Override
    public List<StageTime> stages() {
        List<StageTime> out = new ArrayList<>();
        for (StageProfiler.StageStats s : view.ui().profiler().snapshot()) {
            out.add(new StageTime(s.stage().label(), s.count(), s.meanMs(), s.p50Ms(), s.p95Ms(), s.maxMs(), s.totalMs()));
        }
        return List.copyOf(out);
    }

    @Override
    public void resetStages() {
        view.ui().profiler().reset();
    }

    @Override
    public FrameWork work() {
        logicSide.accept("Inspector#work()");
        EngineView ui = view.ui();
        return new FrameWork(ui.committedFrames(), ui.restyledNodes(), ui.laidOutBoxes());
    }

    @Override
    public ResourceUsage resources() {
        return resources.get();
    }

    /** 断片: 段組の列ごとに切り出した層の border box。層が 1 つ以下なら {@code getClientRects}（行に分かれたインラインの箱は今は外接矩形 1 つ）。 */
    private static List<DOMRect> fragments(EngineView ui, HtmlNode node) {
        List<SceneLocation> parts = ui.locateAll(node);
        if (parts.size() < 2) return node instanceof HtmlElement el ? el.getClientRects() : List.of();
        List<DOMRect> out = new ArrayList<>(parts.size());
        for (SceneLocation p : parts) out.add(new DOMRect(p.x(), p.y(), p.w(), p.h()));
        return out;
    }

    private static MatchedRule.Origin origin(CascadeOrigin o) {
        return switch (o) {
            case USER_AGENT -> MatchedRule.Origin.USER_AGENT;
            case USER -> MatchedRule.Origin.USER;
            case AUTHOR, INLINE -> MatchedRule.Origin.AUTHOR; // style 属性は作者のオリジン（出どころは MatchedRule.Source）
        };
    }

    private static LayerReport layer(SceneLayer l, DOMRect transformed) {
        return new LayerReport(LayerReport.Stacking.valueOf(l.stackingKind().name()), l.zIndex(), l.transform() != null, transformed,
                l.clipsDescendants(), l.clip() != null);
    }

    /**
     * 包含ブロックを作る要素（CSS 2 §10.1・CSS Position 3 §2.1）: 固定配置は変形などで固定配置を囲う祖先、絶対配置は位置指定か
     * それを囲う性質の祖先、ほかは最も近いブロック容器・整形の文脈を作る祖先。無ければ（初期包含ブロック）null。
     */
    private static HtmlNode containingBlock(EngineView ui, HtmlNode node) {
        Style own = typed(ui, node);
        Position pos = own != null ? own.box.position : Position.STATIC;
        for (HtmlNode a = node.parent(); a != null; a = a.parent()) {
            if (a.nodeType != NodeType.ELEMENT) continue;
            ComputedStyle cs = ui.v3().styleOf(a);
            if (cs == null) continue;
            Style st = cs.typed();
            boolean holds = switch (pos) {
                case FIXED -> st.facts.containsFixed;
                case ABSOLUTE -> st.box.position != Position.STATIC || st.facts.containsFixed || st.facts.containsAbsolute;
                default -> Display.of(a, cs.typed()).containsBlocks();
            };
            if (holds) return a;
        }
        return null;
    }

    private static Style typed(EngineView ui, HtmlNode node) {
        ComputedStyle cs = ui.v3().styleOf(node);
        return cs != null ? cs.typed() : null;
    }
}
