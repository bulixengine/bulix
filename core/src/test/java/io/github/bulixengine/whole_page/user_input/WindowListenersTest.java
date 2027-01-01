package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.input.HostInput;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * {@code Window} だけに登録した受け手にも、受け手がいるときだけ作るイベント（{@code scroll} と、ポインターの移動）が届く。配送の経路は文書の外の
 * {@code Window} まで続く（HTML Standard §8.1.7.2、DOM §2.9 の get the parent）。
 */
class WindowListenersTest {

    @Test
    void eventsReachAListenerOnTheWindowOnly() {
        try (View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0}</style><div style='height:2000px'></div>").size(200, 100).manualTime().build()) {
            v.frame(0, true);
            Map<String, Integer> seen = new TreeMap<>();
            for (String type : new String[] {"scroll", "pointermove", "mousemove"}) {
                v.window().addEventListener(type, e -> seen.merge(e.getType(), 1, Integer::sum));
            }
            v.input().dispatch(HostInput.pointerMove(20, 20));
            v.frame(1000, true); // 同じ要素の上の移動は、間隔をおいて送る（UiInput#hovered）
            v.input().dispatch(HostInput.pointerMove(40, 30));
            v.window().scrollTo(0, 120);
            v.frame(1016, true);
            assertEquals(Map.of("scroll", 1, "pointermove", 2, "mousemove", 2), seen);
        }
    }
}
