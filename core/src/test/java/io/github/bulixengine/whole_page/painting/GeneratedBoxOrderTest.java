package io.github.bulixengine.whole_page.painting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import org.junit.jupiter.api.Test;

/**
 * 流れの外の {@code ::before}・{@code ::after} の重なりの順（CSS 2.2 付録 E: 同じ段は木の順）: {@code ::before} は後ろの位置指定の兄弟の奥、{@code ::after} は
 * 前の兄弟の手前。描く順と、押した要素の両方を見る。期待値は Chrome の
 * {@code elementFromPoint} と画素。
 */
class GeneratedBoxOrderTest {
    private static final int RED = 0xFFFF0000, GREEN = 0xFF00FF00;

    /** 疑似要素 | 容器の宣言 | 子の宣言 | 子が手前か。 */
    private static final String[] CASES = {
            "before | display:block | position:relative | true",
            "before | display:block | isolation:isolate | true",
            "before | display:block | opacity:.999 | true",
            "before | display:block | transform:translate(0) | true",
            "before | display:block | position:relative;z-index:0 | true",
            "before | display:flex | position:relative | true",
            "before | display:grid | position:relative | true",
            "before | display:block | position:static | false",
            "before | display:block | position:relative;z-index:-1 | false",
            "after | display:block | position:relative | false",
            "after | display:block | position:relative;z-index:1 | true"};

    @Test
    void generatedBoxesPaintInTreeOrder() {
        for (String line : CASES) {
            String[] f = line.split(" \\| ");
            check(line, f[0], f[1], f[2], Boolean.parseBoolean(f[3]));
        }
    }

    private static void check(String name, String which, String host, String child, boolean front) {
        try (View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0}#w{position:relative;width:100px;height:40px;" + host + "}#c{width:100px;height:40px;background:#0f0;" + child
                + "}#w::" + which + "{content:'';position:absolute;inset:0;background:#f00}</style><div id=w><div id=c></div></div>").size(200, 100).manualTime().build()) {
            v.frame(0, true);
            String[] clicked = {null};
            v.window().getDocument().addEventListener("click", e -> clicked[0] = ((Element) e.getTarget()).getId());
            v.input().dispatch(HostInput.pointerMove(50, 20));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            v.frame(16, true);
            assertEquals(front ? "c" : "w", clicked[0], name);
            int pixel = v.pixels()[20 * v.pixelWidth() + 50];
            assertEquals(front, (pixel >> 8 & 255) > 200, () -> name + ": 画素 " + Integer.toHexString(pixel) + "（子が手前なら " + Integer.toHexString(front ? GREEN : RED) + "）");
        }
    }
}
