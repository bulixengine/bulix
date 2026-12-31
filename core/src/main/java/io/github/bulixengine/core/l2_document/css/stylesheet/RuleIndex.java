package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.selector_matching.PseudoType;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 規則を右端の複合セレクタの id / class / タグで振り分けた索引。
 *
 * 何が壊れていたか: 以前は要素ごとにシートの全規則を順に照合していたので、規則が増えると要素数に比例して遅くなった。
 * ここでは、要素が持つ id・class・タグに当たる箱の規則だけを候補にする（どれにも当たらない規則は
 * 「全称」の箱に入り、毎回候補になる）。候補はカスケード順を保って返す。
 */
public final class RuleIndex {
    private final List<StyleRule> rules;
    private final Map<String, int[]> byId = new HashMap<>();
    private final Map<String, int[]> byClass = new HashMap<>();
    private final Map<String, int[]> byTag = new HashMap<>();
    private final int[] universal;
    /** 規則が 1 つでも掛かっている疑似要素の種類（無い種類は、要素ごとに解かなくても結果が決まる）。 */
    private final java.util.Set<PseudoType> pseudos = java.util.EnumSet.noneOf(PseudoType.class);

    private RuleIndex(List<StyleRule> rules) {
        this.rules = List.copyOf(rules);
        for (StyleRule rule : this.rules) {
            if (rule.pseudoElement != null) pseudos.add(rule.pseudoElement);
        }
        Map<String, List<Integer>> ids = new HashMap<>();
        Map<String, List<Integer>> classes = new HashMap<>();
        Map<String, List<Integer>> tags = new HashMap<>();
        List<Integer> rest = new ArrayList<>();
        for (int i = 0; i < this.rules.size(); i++) {
            Selector.SelectorToken subject = this.rules.get(i).parsedSelector().subject();
            if (subject.id != null) {
                ids.computeIfAbsent(subject.id, k -> new ArrayList<>()).add(i);
            } else if (!subject.classes.isEmpty()) {
                classes.computeIfAbsent(subject.classes.getFirst(), k -> new ArrayList<>()).add(i);
            } else if (!"*".equals(subject.tag)) {
                tags.computeIfAbsent(subject.tag, k -> new ArrayList<>()).add(i);
            } else {
                rest.add(i);
            }
        }
        ids.forEach((k, v) -> byId.put(k, toArray(v)));
        classes.forEach((k, v) -> byClass.put(k, toArray(v)));
        tags.forEach((k, v) -> byTag.put(k, toArray(v)));
        universal = toArray(rest);
    }

    /** この種類の疑似要素に掛かる規則があるか。 */
    public boolean hasPseudoRules(PseudoType type) {
        return pseudos.contains(type);
    }

    static RuleIndex build(List<StyleRule> rules) {
        return new RuleIndex(rules);
    }

    private static int[] toArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    /** {@code node} に当たり得る規則を、カスケード順（弱い順）で返す。照合はしていない。 */
    public List<StyleRule> candidates(HtmlNode node) {
        if (node == null) return List.of();
        int[] gathered = new int[16];
        int count = 0;
        int[][] groups = new int[4][];
        int groupCount = 0;
        groups[groupCount++] = universal;
        int[] tag = byTag.get(node.tag);
        if (tag != null) groups[groupCount++] = tag;
        String id = node.getAttribute("id");
        int[] idRules = id == null || id.isEmpty() ? null : byId.get(id);
        if (idRules != null) groups[groupCount++] = idRules;

        List<int[]> classGroups = null;
        String classAttr = node.getAttribute("class");
        if (classAttr != null && !classAttr.isBlank() && !byClass.isEmpty()) {
            for (String name : classAttr.trim().split("\\s+")) {
                int[] bucket = byClass.get(name);
                if (bucket == null) continue;
                if (classGroups == null) classGroups = new ArrayList<>();
                classGroups.add(bucket);
            }
        }

        for (int g = 0; g < groupCount; g++) {
            gathered = ensureCapacity(gathered, count + groups[g].length);
            System.arraycopy(groups[g], 0, gathered, count, groups[g].length);
            count += groups[g].length;
        }
        if (classGroups != null) {
            for (int[] bucket : classGroups) {
                gathered = ensureCapacity(gathered, count + bucket.length);
                System.arraycopy(bucket, 0, gathered, count, bucket.length);
                count += bucket.length;
            }
        }
        java.util.Arrays.sort(gathered, 0, count);
        List<StyleRule> out = new ArrayList<>(count);
        int previous = -1;
        for (int i = 0; i < count; i++) {
            // 同じ要素が同じ class を 2 回書いても（class="a a"）規則は 1 回だけ数える
            if (gathered[i] == previous) continue;
            previous = gathered[i];
            out.add(rules.get(gathered[i]));
        }
        return out;
    }

    private static int[] ensureCapacity(int[] array, int needed) {
        return needed <= array.length ? array : java.util.Arrays.copyOf(array, Math.max(needed, array.length * 2));
    }

    public int size() {
        return rules.size();
    }
}
