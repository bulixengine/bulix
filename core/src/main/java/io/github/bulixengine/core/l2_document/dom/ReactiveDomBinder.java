package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.node_tree.BoundRow;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBinding;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * 状態の値（{@link BoundValues}）を文書へ写す（BX-382 で作り直した）。写す先と写した値は節の束縛（{@link NodeBinding}）が持ち、ここは 1 回の仕事の間だけの
 * 物で、フレームをまたいで何も覚えない。
 *
 * <ul>
 *   <li>値が変わった（{@link #apply}）: 変わった名前を読む所だけへ降りて写す。</li>
 *   <li>文書を入れた（{@link #applyAll}）: 全ての束縛へ写す。</li>
 *   <li>文書が変わった（{@link #fill}）: 足した・付け直した・束縛を変えた節を、変更台帳から探して写す。</li>
 * </ul>
 *
 * <p>どれも DOM の API と同じ口で書くので、規則の当て直し・{@code MutationObserver}・要素の振る舞い・次のフレームの予約は、スクリプトが書いたときと同じに
 * 届く。利用者のコードはマイクロタスクで動くので、写す途中に文書は変わらない。</p>
 */
public final class ReactiveDomBinder {
    private final BoundValues values;
    /** 変わった値の名前の印（{@link SelectorIndex#nameBits}）。 */
    private final long[] changed;
    /** 写した後で書き換わった物も今の値へ戻すか。 */
    private final boolean again;
    /** この仕事の間に、欄が初めて値を決めた名前（読む所を先に写し終えているかもしれない）。 */
    private final List<String> decided = new ArrayList<>(0);
    /** 文書の全体の値。 */
    private final Scope top = new Scope() {
        @Nullable
        @Override
        public String get(String key) { return values.values().get(key); }

        @Override
        public void decide(String key, String value) {
            values.values().put(key, value);
            decided.add(key);
        }
    };

    private ReactiveDomBinder(BoundValues values, Collection<String> changed, boolean again) {
        this.values = values;
        this.changed = new long[changed.size()];
        int i = 0;
        for (String key : changed) this.changed[i++] = SelectorIndex.nameBits(key);
        this.again = again;
    }

    /** {@code root} の下の全ての束縛へ写す。 */
    public static void applyAll(HtmlNode root, BoundValues values) { new ReactiveDomBinder(values, List.of(), false).run(root, true); }

    /** {@link #applyAll} に加えて、写した後でスクリプトや利用者が書き換えた所も今の値へ戻す。 */
    public static void applyAgain(HtmlNode root, BoundValues values) { new ReactiveDomBinder(values, List.of(), true).run(root, true); }

    /** 名前 {@code changed} の値を読む束縛へ写す。 */
    public static void apply(HtmlNode root, BoundValues values, Collection<String> changed) {
        new ReactiveDomBinder(values, changed, false).run(root, false);
    }

    private void run(HtmlNode root, boolean whole) {
        apply(root, top, whole);
        settle(root);
    }

    /** 欄が値を決めた名前を、先に写し終えた所へも写す。 */
    private void settle(HtmlNode root) {
        if (!decided.isEmpty()) apply(root, values, decided);
    }

    /**
     * 足した・付け直した・束縛を変えた節へ写す。節は、台帳 {@code ledger} の凍結前の変更（子の並び・属性・文字）から探す。写したことによる変更も台帳の後ろへ
     * 続く。
     */
    public static void fill(HtmlNode root, BoundValues values, ChangeLedger ledger) {
        if (root.binding() == null) return; // 束縛の無い文書
        ReactiveDomBinder binder = new ReactiveDomBinder(values, List.of(), false);
        Set<HtmlNode> parents = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; ; i++) {
            int count = ledger.pendingCount();
            if (count == Integer.MAX_VALUE) { // 個々の変更を持ちきれなかった
                applyAll(root, values);
                return;
            }
            if (i >= count) break;
            HtmlNode n = ledger.pendingNode(i);
            NodeBinding b = n != null ? n.binding() : null;
            if (b == null) continue;
            if (b.fresh()) binder.fill(root, n);
            else if (ledger.pendingIs(i, ChangeKind.CHILDREN) && parents.add(n)) {
                if (binder.awaitsRows(n, b)) binder.fill(root, n); // 中身がまだ無かった一覧
                else for (int c = 0; c < n.children().size(); c++) {
                    NodeBinding child = n.children().get(c).binding();
                    if (child != null && child.fresh()) binder.fill(root, n.children().get(c));
                }
            }
        }
        binder.settle(root);
    }

    private void fill(HtmlNode root, HtmlNode n) {
        Scope scope = scopeOf(root, n);
        if (scope != null) NodeBinding.readBelow(n, apply(n, scope, true));
    }

    /** {@code n} が読む値の表。文書に付いていないか、まだ行を作っていない一覧の中身（行の雛形になる。書かれたまま置く）なら null。 */
    @Nullable
    private Scope scopeOf(HtmlNode root, HtmlNode n) {
        if (n == root) return top;
        HtmlNode p = n.parent();
        Scope outer = p != null ? scopeOf(root, p) : null;
        if (outer == null) return null;
        BoundRow row = n.binding() != null ? n.binding().row() : null;
        if (row != null) return new RowScope(row, outer, decided);
        return p.binding() != null && awaitsRows(p, p.binding()) ? null : outer;
    }

    /** {@code <template>} の無い一覧で、まだ行を作っていないか。 */
    private boolean awaitsRows(HtmlNode n, NodeBinding b) {
        BindingPlan plan = BindingPlan.of(n, b);
        return plan != null && plan.list != null && b.rowTemplate() == null && !hasTemplate(n);
    }

    private boolean isChanged(long reads) {
        for (long key : changed) if ((reads & key) == key) return true;
        return false;
    }

    /**
     * {@code n} と子孫へ {@code scope} の値を写し、その部分木が読む値の名前の印を返す。{@code whole} か、まだ値を写していない部分木なら全てへ、そうで
     * なければ変わった名前を読む所だけへ写す。
     */
    private long apply(HtmlNode n, Scope scope, boolean whole) {
        NodeBinding b = n.binding();
        if (b == null) return 0;
        boolean all = whole || b.fresh();
        if (!all && !isChanged(b.reads())) return b.reads();
        BindingPlan plan = BindingPlan.of(n, b);
        long reads = all ? 0 : b.reads();
        if (plan != null) {
            reads |= plan.keys;
            if (all || isChanged(plan.keys)) plan.apply(n, b, scope, again);
        }
        reads |= plan != null && plan.list != null ? list(n, b, plan, scope, all) : children(n, scope, all);
        b.applied(reads);
        return reads;
    }

    private long children(HtmlNode n, Scope scope, boolean all) {
        long reads = 0;
        List<HtmlNode> kids = n.children();
        for (int i = 0; i < kids.size(); i++) {
            HtmlNode c = kids.get(i);
            NodeBinding b = c.binding();
            if (b == null) continue;
            boolean skip = !all && !b.fresh() && !isChanged(b.reads());
            reads |= skip ? b.reads() : apply(c, b.row() != null ? new RowScope(b.row(), scope, decided) : scope, all);
        }
        return reads;
    }

    // ---- 一覧（data-list・data-for）

    private long list(HtmlNode n, NodeBinding b, BindingPlan plan, Scope scope, boolean all) {
        List<Map<String, String>> items = values.lists().get(plan.list);
        if (items == null) return awaitsRows(n, b) ? 0 : children(n, scope, all);
        boolean whole = all;
        if (all || isChanged(plan.listKey)) {
            if (all) for (HtmlNode c : n.children()) if (c.binding() != null) c.binding().refresh();
            arrangeRows(n, b, plan, items, scope);
            whole = false; // 写し終えた新しい行のほかは、全てへ写す印を付けた
        }
        return children(n, scope, whole);
    }

    private static boolean hasTemplate(HtmlNode list) {
        for (HtmlNode c : list.children()) if (isTemplate(c)) return true;
        return false;
    }

    private static boolean isTemplate(HtmlNode n) {
        return n instanceof HtmlElement el && el.isTemplateElement();
    }

    /**
     * 行の雛形の節: {@code <template>} があればその中身（いくつあっても続けて）、無ければ前に行を作った物か、初めて行を作るときの一覧の中身。
     */
    private static List<HtmlNode> rowTemplate(HtmlNode list, NodeBinding b) {
        if (hasTemplate(list)) {
            List<HtmlNode> out = new ArrayList<>();
            for (HtmlNode c : list.children()) if (isTemplate(c)) out.addAll(((HtmlElement) c).getContent().children());
            b.rowTemplate(out);
            return out;
        }
        if (b.rowTemplate() == null) {
            boolean blank = true;
            for (HtmlNode c : list.children()) blank &= c.nodeType == NodeType.COMMENT || c.nodeType == NodeType.TEXT && c.text().isBlank();
            if (blank) return List.of();
            b.rowTemplate(List.copyOf(list.children()));
        }
        return b.rowTemplate();
    }

    /**
     * 一覧の子を {@code items} の行にする。同じ鍵の行は節ごと使い回し（付いたままで、フォーカス・スクロール量・打った文字を失わない）、足りない行は雛形の
     * 写しに値を写してから足す。行でない子は元の順で残り、行は前の行があった所（無ければ {@code <template>} の後）に並ぶ。
     */
    private void arrangeRows(HtmlNode list, NodeBinding b, BindingPlan plan, List<Map<String, String>> items, Scope scope) {
        boolean first = awaitsRows(list, b);
        List<HtmlNode> was = b.rowTemplate(), template = rowTemplate(list, b);
        List<HtmlNode> next = new ArrayList<>(), rows = new ArrayList<>(), made = new ArrayList<>();
        List<BoundRow> before = new ArrayList<>();
        int at = -1, afterTemplate = 0;
        for (HtmlNode c : list.children()) {
            BoundRow row = c.binding() != null ? c.binding().row() : null;
            if (row != null && row.list == list) {
                if (at < 0) at = next.size();
                if (row.nodes[0] == c && template.equals(was)) before.add(row); // 雛形が替わったら、行は全て作り直す
            } else if (!first || template.isEmpty()) {
                next.add(c);
                if (isTemplate(c)) afterTemplate = next.size();
            }
        }
        OldRows old = new OldRows(before);
        for (int i = 0; i < items.size() && !template.isEmpty(); i++) {
            Map<String, String> item = items.get(i);
            String given = item.getOrDefault("data-key", item.getOrDefault("id", item.get("key")));
            boolean keyed = given != null && !given.isEmpty();
            String name = keyed ? given : String.valueOf(i), key = (keyed ? "_k_" : "_row_") + name;
            BoundRow row = old.take(key);
            if (row == null) {
                row = new BoundRow(list, key, i, plan.alias, item, template.size());
                make(row, template, name, new RowScope(row, scope, decided));
                Collections.addAll(made, row.nodes);
            } else if (row.index != i || !row.item.equals(item) || !Objects.equals(row.alias, plan.alias)) {
                row = row.moved(i, plan.alias, item);
                for (HtmlNode n : row.nodes) NodeBinding.inRow(n, row);
            }
            Collections.addAll(rows, row.nodes);
        }
        next.addAll(at >= 0 ? at : afterTemplate, rows);
        list.arrangeChildren(next);
        for (HtmlNode n : made) n.binding().applied(n.binding().reads()); // 足す前に写した
    }

    /** 新しい行の節を雛形から作り、値を写す（{@code name} は項目の鍵か番号）。 */
    private void make(BoundRow row, List<HtmlNode> template, String name, Scope scope) {
        for (int k = 0; k < row.nodes.length; k++) {
            read(template.get(k));
            HtmlNode n = row.nodes[k] = NodeBuild.row(template.get(k));
            suffixIds(n, row.key);
            if (n.nodeType == NodeType.ELEMENT) n.setAttribute("data-row-key", name + "_" + k);
            NodeBinding.inRow(n, row);
            apply(n, scope, true);
        }
    }

    /** 雛形の節を読み解いておく（写しが同じ物を使う）。 */
    private static void read(HtmlNode n) {
        NodeBinding b = n.binding();
        if (b == null) return;
        BindingPlan.of(n, b);
        for (HtmlNode c : n.children()) read(c);
    }

    /** 行の中の id を行ごとに違う物にする。 */
    private static void suffixIds(HtmlNode n, String suffix) {
        if (!n.getId().isEmpty()) NodeBuild.appendAttribute(n, "id", suffix);
        for (HtmlNode c : n.children()) suffixIds(c, suffix);
    }

    /** 前の行を鍵で引く。同じ順で続く間は前から 1 つずつ合い、ずれた所から先だけ表を作る。同じ鍵の行は前から順に渡す。節の欠けた行は渡さない。 */
    private static final class OldRows {
        private final List<BoundRow> rows;
        private int next;
        /** 鍵 → まだ渡していない最初の行の番号と、同じ鍵の次の行の番号（無ければ -1）。 */
        @Nullable
        private Map<String, Integer> byKey;
        private int[] same;

        OldRows(List<BoundRow> rows) { this.rows = rows; }

        @Nullable
        BoundRow take(String key) {
            BoundRow row = null;
            if (byKey == null && next < rows.size() && key.equals(rows.get(next).key)) row = rows.get(next++);
            else {
                if (byKey == null) index();
                int i = byKey.getOrDefault(key, -1);
                if (i >= 0) {
                    row = rows.get(i);
                    byKey.put(key, same[i]);
                }
            }
            if (row != null) for (HtmlNode n : row.nodes) if (n.parent() != row.list) return null;
            return row;
        }

        private void index() {
            byKey = new HashMap<>();
            same = new int[rows.size()];
            for (int i = rows.size() - 1; i >= next; i--) {
                Integer later = byKey.put(rows.get(i).key, i);
                same[i] = later != null ? later : -1;
            }
        }
    }
}
