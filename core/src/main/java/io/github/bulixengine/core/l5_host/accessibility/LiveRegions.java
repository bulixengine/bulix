package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityNode.Live;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.accessibility.AccessibilityTree;
import io.github.bulixengine.api.accessibility.AccessibilityUpdate.Announcement;
import io.github.bulixengine.api.frame.ElementHandle;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 頼まれなくても読む文（{@code aria-live}。BX-222A）: 領域ごとに前に見た文字を覚え、増えたか変わった文字だけを答える（{@code aria-atomic} なら領域の全体）。
 * 消えただけの変化は読まない。組み替えの途中（{@code aria-busy}）の領域は、終わってからまとめて読む。{@code onUpdate} の受け手がある間だけ持つ。
 */
public final class LiveRegions {
    /** 領域の要素 → 前に見た文字の並び。 */
    private Map<ElementHandle, List<String>> seen = new HashMap<>();
    /** 前に見た木の文書の世代（まだ見ていなければ -1）。 */
    private long generation = -1;

    /** 読む文 1 つ。 */
    private record Said(String text, Live live, ElementHandle element) implements Announcement {}

    /** 次の木 {@code tree} を見て、前の木から増えた文を返す（文書の最初の木では、今ある文字を覚えるだけ）。 */
    public List<Announcement> next(AccessibilityTree tree) {
        boolean first = tree.documentGeneration() != generation;
        if (first) seen = new HashMap<>();
        generation = tree.documentGeneration();
        Map<ElementHandle, List<String>> now = new HashMap<>();
        List<Announcement> out = new ArrayList<>(0);
        visit(tree.root(), now, out);
        seen = now;
        return first ? List.of() : List.copyOf(out);
    }

    private void visit(AccessibilityNode n, Map<ElementHandle, List<String>> now, List<Announcement> out) {
        if (n.live().isPresent()) {
            List<String> before = seen.getOrDefault(n.element(), List.of());
            if (n.busy()) {
                now.put(n.element(), before);
            } else {
                List<String> after = new ArrayList<>();
                collect(n, n, after);
                now.put(n.element(), List.copyOf(after));
                String said = String.join(" ", added(before, after, ((AccessibleNode) n).states().has(States.ATOMIC)));
                if (!said.isEmpty()) out.add(new Said(said, n.live().get(), n.element()));
            }
        }
        for (AccessibilityNode c : n.children()) visit(c, now, out);
    }

    /** 領域 {@code region} の中の文字（中の別の領域は、そちらが読む）。 */
    private static void collect(AccessibilityNode n, AccessibilityNode region, List<String> out) {
        if (n != region && n.live().isPresent()) return;
        if (n.role() == AccessibilityRole.TEXT) {
            out.add(n.name().strip());
        } else if (n.children().isEmpty() && n != region) {
            String s = (n.name() + " " + n.value().orElse("")).strip();
            if (!s.isEmpty()) out.add(s);
        }
        for (AccessibilityNode c : n.children()) collect(c, region, out);
    }

    /** {@code before} から {@code after} への変化のうち読む所: 前後の同じ所を除いた残り（{@code whole} なら、変わっていれば全部）。 */
    private static List<String> added(List<String> before, List<String> after, boolean whole) {
        if (before.equals(after)) return List.of();
        int from = 0, was = before.size(), to = after.size();
        while (from < was && from < to && before.get(from).equals(after.get(from))) from++;
        while (was > from && to > from && before.get(was - 1).equals(after.get(to - 1))) {
            was--;
            to--;
        }
        return from == to ? List.of() : whole ? after : after.subList(from, to);
    }
}
