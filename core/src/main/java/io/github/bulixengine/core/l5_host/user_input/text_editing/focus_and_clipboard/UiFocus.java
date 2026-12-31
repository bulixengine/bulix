package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.ClickActivation;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.web.Node;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * キーボードフォーカスの移動（Minecraft 非依存）。{@code Tab} 順（{@code tabindex} の正の値が先、続いて 0 と自然に
 * フォーカスできる要素を文書順）と、十字キーの空間移動。ブラウザのフォーカス可能判定もここに置く。
 */
public final class UiFocus {
    private UiFocus() {}

    /** フォーカス移動の候補。{@code located} は描画シーン上の解決済み位置・大きさ。 */
    public record Candidate(HtmlNode node, SceneLocation located, int tabIndex, int order) {}

    /** 節が不活性（{@code inert} 属性の配下、またはモーダル {@code <dialog>} の外側）か。 */
    public static boolean isInert(HtmlNode node) {
        if (node == null) return false;
        HtmlNode root = node;
        while (root.parent() != null) root = root.parent();
        if (root instanceof HtmlDocument doc) return doc.interactionState().isInert(node);
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            if (cur.hasAttribute("inert")) return true;
        }
        return false;
    }

    /** クリックでフォーカスできるか（{@code tabindex} が負でもクリックならできる）。 */
    public static boolean isMouseFocusable(HtmlNode node) {
        return node != null && acceptsFocus(node) && !isInert(node);
    }

    /** フォーカスを受ける種類の要素で、今使えるか（描いているか・不活性かは見ない。頁の全体を 1 度に見る所が、祖先を辿り直さずに聞く。BX-222A）。 */
    public static boolean acceptsFocus(HtmlNode node) {
        return !node.hasAttribute("hidden") && !FormRules.isDisabled(node) && (explicitTabIndex(node) != null || isNaturallyFocusable(node));
    }

    /** クリックされた節から祖先を辿り、最初にフォーカスできる要素（無効な部品は飛ばす）。無ければ null（フォーカスを外す）。 */
    public static HtmlNode nearestFocusable(HtmlNode start) {
        for (HtmlNode n = start; n != null; n = n.parent()) {
            if (n.hasAttribute("hidden") || isInert(n)) return null;
            if (isMouseFocusable(n)) return n;
        }
        return null;
    }

    private static Integer explicitTabIndex(HtmlNode node) {
        String raw = node.getAttribute("tabindex");
        if (raw == null) return null;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isNaturallyFocusable(HtmlNode node) {
        return node.definition().naturallyFocusable(node.hasAttribute("href")) && (!node.is(ElementRole.SUMMARY) || ClickActivation.isSummary(node))
                || io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom.isEditingHost(node);
    }

    /** {@code Tab} で巡る順の候補。箱の無い（{@code display:none}）要素・無効・{@code hidden}・負の {@code tabindex} は含めない。 */
    public static List<Candidate> tabOrder(EngineView ui) {
        Map<HtmlNode, SceneLocation> boxes = SceneQuery.indexAllElements(ui.scene(), ui.propertyTrees()); // 窓の外の要素も巡る（BX-271）
        List<Candidate> out = new ArrayList<>();
        collect(ui, boxes, ui.rootNode(), out, new int[]{0});
        out.sort((a, b) -> {
            boolean aPos = a.tabIndex() > 0, bPos = b.tabIndex() > 0;
            if (aPos && bPos) {
                int c = Integer.compare(a.tabIndex(), b.tabIndex());
                if (c != 0) return c;
            } else if (aPos != bPos) {
                return aPos ? -1 : 1;
            }
            return Integer.compare(a.order(), b.order());
        });
        return out;
    }

    private static void collect(EngineView ui, Map<HtmlNode, SceneLocation> boxes, HtmlNode node,
                                List<Candidate> out, int[] order) {
        if (node == null || node.hasAttribute("hidden") || node.hasAttribute("inert")) return;
        SceneLocation loc = boxes.get(node);
        // display:none の部分木は箱があっても描かれない。ここから先へは降りない
        if (loc != null && loc.displayNone()) return;
        Integer tab = explicitTabIndex(node);
        boolean focusable = !FormRules.isDisabled(node) && !ui.interactionState().isInert(node)
                && (tab != null || isNaturallyFocusable(node));
        if (loc != null && focusable && (tab == null || tab >= 0) && !node.key().isEmpty()) {
            out.add(new Candidate(node, loc, tab != null ? tab : 0, order[0]++));
        }
        boolean closedDetails = node.is(ElementRole.DETAILS) && !node.hasAttribute("open");
        for (HtmlNode child : node.children()) {
            if (closedDetails && !child.is(ElementRole.SUMMARY)) continue; // 閉じた details の summary 以外
            collect(ui, boxes, child, out, order);
        }
    }

    /** {@code current} から {@code step}（+1 / -1）だけ {@code Tab} 順に進んだ要素。先頭・末尾は反対側へ回る。無ければ null。 */
    public static HtmlNode next(EngineView ui, HtmlNode current, int step) {
        List<Candidate> order = oneStopPerRadioGroup(tabOrder(ui), current, step);
        if (order.isEmpty()) return null;
        int at = -1;
        for (int i = 0; i < order.size(); i++) {
            if (order.get(i).node() == current) {
                at = i;
                break;
            }
        }
        for (int i = step > 0 ? 0 : order.size() - 1; at < 0 && current != null && i >= 0 && i < order.size(); i += step) {
            Candidate c = order.get(i); // 巡る順に入らない要素（tabindex が負）からは、文書順で次の要素へ（BX-402）
            if (c.tabIndex() == 0 && (current.compareDocumentPosition(c.node())
                    & (step > 0 ? Node.DOCUMENT_POSITION_FOLLOWING : Node.DOCUMENT_POSITION_PRECEDING)) != 0) return c.node();
        }
        int next = at < 0 ? (step > 0 ? 0 : order.size() - 1) : Math.floorMod(at + step, order.size());
        return order.get(next).node();
    }

    /**
     * ラジオボタンの組は {@code Tab} で 1 度だけ止まる（BX-402）: 選ばれているボタンに、どれも選ばれていなければ、入る側の端のボタンに。今の要素の組には
     * 止まらない（選ばれているボタンへは移る）。{@code current} は、位置を知るために残す。
     */
    private static List<Candidate> oneStopPerRadioGroup(List<Candidate> order, HtmlNode current, int step) {
        Map<FormRules.RadioGroup, HtmlNode> stops = new HashMap<>();
        for (Candidate c : step > 0 ? order : order.reversed()) {
            FormRules.RadioGroup group = FormRules.groupOf(c.node());
            if (group == null) continue;
            if (c.node().hasAttribute("checked")) stops.put(group, c.node());
            else stops.putIfAbsent(group, c.node());
        }
        if (stops.isEmpty()) return order;
        FormRules.RadioGroup in = current == null ? null : FormRules.groupOf(current);
        if (in != null && stops.containsKey(in) && !stops.get(in).hasAttribute("checked")) stops.put(in, current);
        List<Candidate> out = new ArrayList<>(order.size());
        for (Candidate c : order) {
            FormRules.RadioGroup group = FormRules.groupOf(c.node());
            if (group == null || c.node() == current || stops.get(group) == c.node()) out.add(c);
        }
        return out;
    }

    /**
     * 十字キー（GLFW のキーコード）による空間移動。向きの先にあり、主軸の距離 + 副軸の距離 × 2.5 が最小の候補。
     * 何も選ばれていなければ最初の候補。向きの先に候補が無ければ null。
     */
    public static HtmlNode spatial(EngineView ui, HtmlNode current, int key) {
        List<Candidate> all = tabOrder(ui);
        List<Candidate> cands = new ArrayList<>();
        for (Candidate c : all) {
            if (c.located() != null && c.located().w() > 0f && c.located().h() > 0f) cands.add(c);
        }
        if (cands.isEmpty()) return null;
        Candidate cur = null;
        for (Candidate c : cands) if (c.node() == current) cur = c;
        if (cur == null) return cands.get(0).node();

        double[] from = center(ui, cur);
        if (from == null) return null;
        boolean vertical = key == KeyCodes.UP || key == KeyCodes.DOWN;
        Candidate best = null;
        double bestScore = Double.MAX_VALUE;
        for (Candidate c : cands) {
            if (c == cur) continue;
            double[] to = center(ui, c);
            if (to == null) continue;
            double dx = to[0] - from[0], dy = to[1] - from[1];
            boolean ahead = switch (key) {
                case KeyCodes.UP -> dy < -2;
                case KeyCodes.DOWN -> dy > 2;
                case KeyCodes.LEFT -> dx < -2;
                case KeyCodes.RIGHT -> dx > 2;
                default -> false;
            };
            if (!ahead) continue;
            double score = (vertical ? Math.abs(dy) : Math.abs(dx)) + (vertical ? Math.abs(dx) : Math.abs(dy)) * 2.5;
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best != null ? best.node() : null;
    }

    /** 候補の画面の中心（絵に出ていない 3D の板の中なら null）。 */
    private static double[] center(EngineView ui, Candidate c) {
        SceneLocation loc = c.located();
        float[] r = PanelSpace.toScreen(ui, c.node(), new float[]{loc.x(), loc.y(), loc.w(), loc.h()});
        return r == null ? null : new double[]{r[0] + r[2] / 2.0, r[1] + r[3] / 2.0};
    }
}
