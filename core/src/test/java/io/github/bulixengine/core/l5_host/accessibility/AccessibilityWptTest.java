package io.github.bulixengine.core.l5_host.accessibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityTree;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.NodeList;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 名前と役割を、WPT（{@code accname}・{@code html-aam}・{@code wai-aria}。76f161bdd16e の写しが {@code wpt/accessibility/}）が要素の属性に書いた期待
 * （{@code data-expectedlabel}・{@code data-expectedrole}・{@code class="ex-generic"}）と照らす（BX-222A）。頁のスクリプトは、同じ期待をブラウザの口で確かめる
 * だけなので、外して読む。満たさない期待は {@link #KNOWN} に理由と一緒に書いてある物だけ。
 */
class AccessibilityWptTest {
    private static final Path PAGES = Path.of("core/src/test/resources/wpt/accessibility");
    private static final Path KNOWN = Path.of("core/src/test/resources/chrome_comparison/accessibility/wpt-differences.txt");

    @Test
    void namesAndRolesMatchTheExpectationsWrittenInWpt() throws IOException {
        Map<String, String> known = new LinkedHashMap<>();
        for (String line : Files.readString(KNOWN).replace("\r", "").split("\n")) {
            if (line.startsWith("#")) continue;
            int at = line.lastIndexOf('\t');
            assertTrue(at > 0 && !line.substring(at + 1).isBlank(), "理由が無い: " + line);
            known.put(line.substring(0, at), line.substring(at + 1));
        }
        List<Path> pages;
        try (Stream<Path> s = Files.walk(PAGES)) {
            pages = s.filter(p -> p.toString().endsWith(".html")).sorted().toList();
        }
        int[] checked = new int[1];
        List<String> wrong = new ArrayList<>();
        for (Path page : pages) check(page, checked, m -> {
            if (known.remove(m) == null) wrong.add(m);
        });
        assertTrue(checked[0] >= 1120, "期待の数が少ない: " + checked[0]);
        assertEquals("", String.join("\n", wrong), wrong.size() + " / " + checked[0]);
        assertEquals("", String.join("\n", known.keySet()), "もう満たしている（wpt-differences.txt から外す）");
    }

    private static void check(Path page, int[] checked, java.util.function.Consumer<String> mismatch) throws IOException {
        String name = PAGES.relativize(page).toString().replace('\\', '/');
        try (View v = BulixEngine.html(Files.readString(page).replaceAll("(?s)<script.*?</script>", "")).size(800, 600).manualTime().build()) {
            v.frame(0, true);
            AccessibilityTree tree = v.accessibility().tree();
            NodeList list = v.window().getDocument().querySelectorAll("[data-expectedlabel],[data-expectedrole],.ex-generic");
            for (int i = 0; i < list.getLength(); i++) {
                Element el = (Element) list.item(i);
                Optional<AccessibilityNode> node = tree.node(v.elements().handle(el));
                String test = name + "\t" + String.valueOf(el.getAttribute("data-testname")).replaceAll("\\s+", " ");
                if (el.hasAttribute("data-expectedlabel")) {
                    checked[0]++;
                    String want = el.getAttribute("data-expectedlabel").strip().replaceAll("\\s+", " "), got = node.map(AccessibilityNode::name).orElse("");
                    if (!want.equals(got)) mismatch.accept(test + "\t名前\t" + want + "\t" + got);
                }
                if (el.hasAttribute("data-expectedrole") || el.getClassList().contains("ex-generic")) {
                    checked[0]++;
                    String want = plain(el.getAttribute("data-expectedrole")), got = plain(node.map(n -> n.role().ariaName()).orElse(""));
                    if (!want.equals(got)) mismatch.accept(test + "\t役割\t" + want + "\t" + got);
                }
            }
        }
    }

    /** 役割の無いこと（{@code generic}・{@code none}・空）は、どれも同じ。 */
    private static String plain(String role) {
        return role == null || role.equals("generic") || role.equals("none") ? "" : role;
    }
}
