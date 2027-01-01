package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 入れ子になったラベル・{@code summary}・リンク・部品のクリックで動く要素を、実機の Chrome の表（{@code chrome_comparison/activation/chrome-clicks.txt}。{@code scripts/chrome-recordings/click-activation.mjs}）と
 * 突き合わせる（BX-390）。{@code progress}・{@code meter} のラベルは、前は自分のクリックを受け直して、1 回のクリックで際限なく回った。
 */
class ClickActivationChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/activation/chrome-clicks.txt");

    @Test
    void everyNestingActsLikeChrome() throws IOException {
        String[] blocks = Files.readString(TABLE).replace("\r", "").strip().split("\n\n+");
        String style = blocks[0].lines().filter(l -> l.startsWith("style ")).findFirst().orElseThrow().substring(6);
        List<String> wrong = new ArrayList<>();
        int cases = 0;
        for (int i = 1; i < blocks.length; i++) {
            String[] lines = blocks[i].split("\n");
            for (int k = 1; k < lines.length; k++, cases++) {
                String[] row = lines[k].split(" => ", 2);
                String ours = click("<!DOCTYPE html><style>" + style + "</style><body>" + lines[0] + "<i id=q></i>", row[0].equals("押す")); // リンクの行き先
                if (!ours.equals(row[1])) wrong.add(lines[0] + "\n  " + row[0] + "\n    Chrome " + row[1] + "\n    今     " + ours);
            }
        }
        assertTrue(cases >= 120, "表の件数が少ない: " + cases);
        assertEquals("", String.join("\n", wrong), wrong.size() + " / " + cases);
    }

    /** 結果の書き方は道具と同じ。 */
    private static String click(String html, boolean user) {
        List<String> errors = new ArrayList<>(), clicks = new ArrayList<>();
        try (View view = BulixEngine.html(html).size(800, 600).manualTime().onError(r -> errors.add(r.toString())).build()) {
            Document d = view.window().getDocument();
            d.addEventListener("click", e -> clicks.add(name((Element) e.getTarget())));
            view.frame(0, true);
            HTMLElement hit = (HTMLElement) d.getElementById("hit");
            if (user) {
                DOMRect r = hit.getBoundingClientRect();
                view.input().dispatch(HostInput.pointerMove(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2));
                view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            } else {
                hit.click();
            }
            view.frame(16, true);
            if (!errors.isEmpty()) return "例外 " + errors.getFirst();
            List<String> states = new ArrayList<>();
            for (Node n : d.querySelectorAll("input[type=checkbox],input[type=radio],details")) {
                states.add(n instanceof HTMLInputElement i ? (i.isChecked() ? "on" : "off") : ((Element) n).hasAttribute("open") ? "open" : "closed");
            }
            Element target = d.querySelector(":target"), focused = d.getActiveElement();
            return String.join(" ", clicks) + " | " + String.join(" ", states) + " | " + (target == null ? "" : "#" + target.getId()) + " | " + (focused == null ? "body" : name(focused));
        }
    }

    private static String name(Element e) {
        return e.getLocalName() + (e.getId().isEmpty() || e.getId().equals("hit") ? "" : "#" + e.getId());
    }
}
