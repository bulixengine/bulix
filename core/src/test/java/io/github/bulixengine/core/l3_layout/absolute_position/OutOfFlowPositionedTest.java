package io.github.bulixengine.core.l3_layout.absolute_position;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * 流れの外に出る箱の判定は {@link BoxNode#outOfFlowPositioned} の 1 か所（BX-357 B2。以前は配置の {@code OutOfFlow#is} と行の中の場面の
 * 組み立て {@code SceneInlineBuilder} が同じ判定を別々に持っていた）。{@code absolute}・{@code fixed} だけが流れの外で、{@code relative}・
 * {@code sticky}・{@code static} は流れの中。{@code display: none} の印と文字の箱は位置の指定があっても流れの外に数えない。
 */
class OutOfFlowPositionedTest {

    private static void collect(BoxNode b, Map<String, Boolean> out) {
        if (b.kind == BoxKind.TEXT) out.merge("#text", b.outOfFlowPositioned(), Boolean::logicalOr);
        else if (b.node != null && b.node.getAttribute("id") != null) out.put(b.node.getAttribute("id"), b.outOfFlowPositioned());
        for (BoxNode c : b.flow.toList()) collect(c, out);
    }

    @Test
    void onlyAbsoluteAndFixedBoxesLeaveTheFlow() {
        SpikeView v = new SpikeView("<html><body style='margin:0;position:relative'>"
                + "<div id=abs style='position:absolute'>a</div><div id=fix style='position:fixed'>f</div>"
                + "<div id=rel style='position:relative'>r</div><div id=sticky style='position:sticky;top:0'>s</div>"
                + "<div id=static>t</div><span id=ispan style='position:absolute'>i</span>"
                + "<div id=gone style='display:none;position:absolute'>n</div></body></html>", 400, 300);
        Map<String, Boolean> got = new TreeMap<>();
        collect(v.compileOnly(), got);
        Map<String, Boolean> want = new TreeMap<>(Map.of("abs", true, "fix", true, "ispan", true, "rel", false, "sticky", false,
                "static", false, "#text", false));
        if (got.containsKey("gone")) want.put("gone", false);
        got.keySet().retainAll(want.keySet());
        assertEquals(want, got);
    }
}
