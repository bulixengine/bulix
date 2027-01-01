package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.workloads.PageElements;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** 場面 1 つの進み方: 文書を開いて最初のフレームを描き、{@link #step} のたびに 1 か所を変えて 1 フレーム進める。 */
public final class GateScenario {
    static final int VIEWPORT_W = 800, VIEWPORT_H = 600;
    /** {@code fragment} の場面で 1 回に挿入する子の数。 */
    private static final int FRAGMENT_CHILDREN = 1_000;

    private final String scenario, html;
    private final RenderBackend renderer;
    private StandaloneHost view;
    private long now = 1000;

    // 変える節
    private final HtmlElement body;
    private final HtmlNode parent, anchor;
    private final HtmlNode[] hovered;
    private final HtmlText text;
    private final CardGridLive live;
    private HtmlNode added;
    private List<HtmlNode> fragmentChildren = List.of();

    GateScenario(String doc, String scenario, RenderBackend renderer) throws IOException {
        this.scenario = scenario;
        this.renderer = renderer;
        html = GateDocuments.html(doc);
        view = newView();
        view.frame(now, renderer, true);
        HtmlNode root = view.root();
        body = (HtmlElement) PageElements.first(root, "body");
        if (doc.matches("(large|varied|page|sibling)-list-.*")) {
            anchor = root.getNodeById("item-250");
            text = anchor.children().get(0) instanceof HtmlText t ? t : null;
            hovered = new HtmlNode[]{root.getNodeById("item-100"), root.getNodeById("item-101")};
        } else if (doc.startsWith("multicol-")) {
            anchor = root.getNodeById("p" + Integer.parseInt(doc.substring(doc.lastIndexOf('-') + 1)) / 2);
            text = (HtmlText) anchor.children().get(0);
            hovered = null;
        } else {
            HtmlNode button = PageElements.first(root, "button");
            anchor = button != null ? button : body.children().stream().filter(c -> c.nodeType == NodeType.ELEMENT).findFirst().orElse(body);
            text = PageElements.firstText(body);
            HtmlNode second = PageElements.next(root, "button", anchor);
            hovered = new HtmlNode[]{anchor, second != null ? second : anchor};
        }
        parent = anchor.parent();
        live = doc.startsWith("card-grid-") ? CardGridLive.of(view) : null;
    }

    /** 場面を {@code frames} フレーム進めた後のビュー。文書の文字列と、場面が覚えた節は残らない（保持ヒープに混ざらない）。 */
    public static StandaloneHost played(String doc, String scenario, int frames, RenderBackend renderer) throws IOException {
        GateScenario s = new GateScenario(doc, scenario, renderer);
        if (scenario.equals("open")) {
            for (int i = 0; i < 4; i++) s.view.frame(s.now += 16, renderer, true); // 開いたまま描き直すだけ（開き直さない）
        } else {
            for (int i = 0; i < frames; i++) s.step(i, false);
        }
        return s.view;
    }

    private StandaloneHost newView() {
        StandaloneHost v = new StandaloneHost(html, VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK);
        if (GateStages.WANTED) v.ui().useProfiler(GateStages.PROFILER);
        return v;
    }

    void close() { view.close(); }

    /** {@code animate} の場面のカードの 2 つの姿勢（変形と不透明度を 0.3 秒で補間する）。 */
    private static final String ANIMATE_OFF = "transition:transform .3s linear,opacity .3s linear";
    private static final String ANIMATE_ON = ANIMATE_OFF + ";transform:translateY(-6px) rotate(2deg);opacity:.75";

    /** {@code i} 番目の変化を起こして 1 フレーム進める。{@code full} なら、そのフレームで全てを作り直させる。 */
    void step(int i, boolean full) {
        switch (scenario) {
            case "hover" -> view.ui().edits().hover(hovered[i & 1]);
            case "text" -> text.setData((i & 1) == 0 ? "Row item A text " + (i & 7) : "Row item B text " + (i & 7));
            case "fontsize" -> body.setAttribute("style", (i & 1) == 0 ? "font-size:16px" : "font-size:15px");
            // BX-215: 毎フレーム新しい大きさ（字の記憶の鍵は 1/16 px）。見える字を全て塗り直す 1 フレーム（文字の準備の上限）
            case "glyphsize" -> body.setAttribute("style",
                    String.format(Locale.ROOT, "margin:8px;font-family:sans-serif;font-size:%.4fpx", 12 + (i + 40) * 0.0625));
            case "inherited" -> body.setAttribute("style", (i & 1) == 0 ? "color:#112233" : "color:#223344");
            case "child" -> {
                if ((i & 1) == 0) {
                    added = HtmlElement.create("li");
                    added.updateTextContent("inserted " + i);
                    parent.insertBefore(added, anchor);
                } else if (added != null) {
                    parent.removeChild(added);
                    added = null;
                }
            }
            case "fragment" -> {
                if ((i & 1) == 0) {
                    HtmlNode fragment = (HtmlNode) parent.getOwnerDocument().createDocumentFragment();
                    for (int k = 0; k < FRAGMENT_CHILDREN; k++) {
                        HtmlNode li = HtmlElement.create("li");
                        li.updateTextContent("fragment " + i + " row " + k);
                        fragment.appendChild(li);
                    }
                    fragmentChildren = List.copyOf(fragment.children());
                    parent.insertBefore(fragment, anchor);
                } else {
                    for (int k = fragmentChildren.size() - 1; k >= 0; k--) parent.removeChild(fragmentChildren.get(k));
                    fragmentChildren = List.of();
                }
            }
            case "scrolllive" -> live.step(view, i);
            case "animate" -> {
                if (i % 20 == 0) {
                    String style = ((i / 20) & 1) == 0 ? ANIMATE_ON : ANIMATE_OFF;
                    for (int k = 1; k <= 24; k++) ((HtmlElement) view.root().getNodeById("item-" + k)).setAttribute("style", style);
                }
            }
            case "class2000", "class2100" -> {
                int rows = Integer.parseInt(scenario.substring("class".length()));
                String cls = (i & 1) == 0 ? "on" : "";
                for (int k = 1; k <= rows; k++) ((HtmlElement) view.root().getNodeById("item-" + k)).setAttribute("class", cls);
            }
            case "resizeexact" -> view.ui().recomputeLayout(VIEWPORT_W - (i & 1), VIEWPORT_H);
            case "scroll" -> {
                // 点の下のスクロールコンテナ（内側の #scroller か文書）を 1 段下へ。端に着いたら先頭へ戻す
                if (!view.input().scrolling().wheel(100, 100, 0, -1)) view.input().scrolling().wheel(100, 100, 0, 1_000_000);
            }
            case "open" -> {
                view.close();
                view = newView();
                view.frame(now += 16, renderer, true);
                return;
            }
            default -> throw new IllegalArgumentException("未知のシナリオ: " + scenario);
        }
        if (full) view.ui().markInvalidation(InvalidationLevel.RELAYOUT);
        view.frame(now += 16, renderer, false);
    }
}
