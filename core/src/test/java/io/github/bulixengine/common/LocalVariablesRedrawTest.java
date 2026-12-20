package io.github.bulixengine.common;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.dom.Bindings;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.model.FontResolver;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * テンプレート変数（{@code {{@…}}}）を生きている文書へ写したら、次のフレームの絵に出る（M6f-7C。写しが文字の節を黙って書き換え、変更台帳に
 * 載らなかったので、ビューは組み直さず前のフレームの文字のまま描いた。MOD の HUD がゲームの中で {@code {{@fps}}} のまま見えた）。
 */
class LocalVariablesRedrawTest {

    private static String drawnText(StandaloneHost h) {
        StringBuilder out = new StringBuilder();
        for (TestItem item : TestItems.of(h)) if (item.text() != null) out.append(item.text()).append(' ');
        return out.toString();
    }

    @Test
    void appliedVariablesAreDrawnInTheNextFrame() {
        StandaloneHost h = new StandaloneHost("<html><body><p id=p>{{@fps}} FPS</p></body></html>", 200, 100, FontResolver.FALLBACK);
        SoftwareRenderBackend be = new SoftwareRenderBackend(200, 100);
        h.frame(1000, be, true);
        assertTrue(drawnText(h).contains("{{@fps}} FPS"), drawnText(h));
        var root = h.ui().rootNode();
        var template = root.cloneNode(true); // 原文（表示の木とは別の写し）
        assertTrue(Bindings.applyLocalVariables(template, root, Map.of("@fps", "60")));
        h.frame(1016, be, false);
        assertTrue(drawnText(h).contains("60 FPS"), "写した値が次のフレームに出る: " + drawnText(h));
        h.close();
    }
}
