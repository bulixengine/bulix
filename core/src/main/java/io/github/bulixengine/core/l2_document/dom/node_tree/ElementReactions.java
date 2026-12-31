package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * 要素の振る舞い（拡張の {@code ElementBehavior}。計画書 §2.5 の BX-363A）を、文書の DOM の変化に結ぶ（文書 1 つに 1 つ）。
 *
 * <p><b>知らせ方</b>: 文書の木の付け外し（{@link HtmlDocument#indexSubtree}・{@link HtmlDocument#unindexSubtree}）と属性の変化で、
 * 表（{@link Table}）に載った要素の知らせ（接続・切断・属性）を起きた順に溜め、文書のマイクロタスクの checkpoint で 1 つずつ渡す（DOM の
 * 変化の最中に利用者のコードを呼ばない。{@code MutationObserver} と同じ時点）。溜めるときの状態で決めた順をそのまま再生する（付けて外せば
 * 接続と切断が続けて届く）。振る舞いは要素ごとに最初の接続で作り、節のまれな欄（{@link NodeRare#behaviors}）に置く（要素を手放せば一緒に
 * 集められる）。表が空の文書はこの部品を持たない（{@link HtmlDocument#behaviors}）。</p>
 *
 * <p>論理の側だけが触る（ロックを持たない）。状態は文書に閉じる。</p>
 */
public final class ElementReactions {

    /** 振る舞い 1 つ（拡張の振る舞いを包む内部の口）。 */
    public interface Behavior {
        void connected();

        void attributeChanged(String name, @Nullable String oldValue, @Nullable String newValue);

        void disconnected();
    }

    /** 要素の振る舞いを作る（{@code element} は節。最初の接続で 1 回だけ呼ぶ）。 */
    @FunctionalInterface
    public interface Factory {
        Behavior create(HtmlNode element);
    }

    /**
     * 結び方: 作り方と見張る属性（タグの振る舞いだけが使う。属性の振る舞いは自分の属性を見張る）。
     *
     * @param origin 登録した拡張の名前（重なりの知らせに使う）
     */
    public record Binding(Factory factory, Set<String> observed, String origin) {
        public Binding {
            java.util.Objects.requireNonNull(factory, "factory");
            observed = Set.copyOf(observed);
        }
    }

    /** ビューの不変の表（タグ名 → 結び方、{@code data-*} の属性名 → 結び方。どちらも小文字）。 */
    public record Table(Map<String, Binding> byTag, Map<String, Binding> byAttribute) {
        public static final Table EMPTY = new Table(Map.of(), Map.of());

        public Table {
            byTag = Map.copyOf(byTag);
            byAttribute = Map.copyOf(byAttribute);
        }

        public boolean isEmpty() {
            return byTag.isEmpty() && byAttribute.isEmpty();
        }
    }

    private enum Kind { CONNECT, DISCONNECT, ATTRIBUTE }

    /** 溜めた知らせ（{@code attrs} は接続のときにあった振る舞いの属性。無ければ null）。 */
    private record Reaction(Kind kind, HtmlNode node, @Nullable String name, @Nullable String oldValue, @Nullable String newValue,
                            String @Nullable [] attrs) {}

    /** 要素の振る舞い 1 つ（{@code attribute} はタグの振る舞いなら null）。 */
    private static final class Slot {
        final Behavior behavior;
        final Binding binding;
        @Nullable final String attribute;
        boolean connected;

        /** 例外の報告に添える名前（タグ、または見張る属性）。 */
        final String name;

        Slot(Behavior behavior, Binding binding, @Nullable String attribute, String name) {
            this.name = name;
            this.behavior = behavior;
            this.binding = binding;
            this.attribute = attribute;
        }
    }

    /** 要素の振る舞いの組（{@link NodeRare#behaviors} に置く）。作った文書の部品だけが使う（別の文書へ移した要素の組は使い回さない。BX-374）。 */
    private static final class Slots {
        final ElementReactions owner;
        final List<Slot> list = new ArrayList<>(1);

        Slots(ElementReactions owner) {
            this.owner = owner;
        }

        @Nullable
        Slot find(@Nullable String attribute) {
            for (Slot s : list) if (java.util.Objects.equals(s.attribute, attribute)) return s;
            return null;
        }

        boolean anyConnected() {
            for (Slot s : list) if (s.connected) return true;
            return false;
        }
    }

    private final HtmlDocument document;
    private final Table table;
    private final ArrayDeque<Reaction> pending = new ArrayDeque<>();
    private boolean flushQueued;
    private boolean ended;
    /** 振る舞いがつながっている要素（文書の終わりに切断を知らせる。つながった順）。 */
    private final Set<HtmlNode> live = new LinkedHashSet<>();

    private ElementReactions(HtmlDocument document, Table table) {
        this.document = document;
        this.table = table;
    }

    /**
     * ビューの拡張の要素の振る舞いを文書 {@code document} に結ぶ（ビューが文書を入れたときに 1 回。論理の側）。今つながっている要素の接続を
     * 溜め、以後の付け外しと属性の変化を知らせる。空の表・結んだ文書・終えた文書なら何もしない。
     */
    public static void install(HtmlDocument document, Table table) {
        if (document.reactions != null || table == null || table.isEmpty() || document.ended) return;
        ElementReactions r = new ElementReactions(document, table);
        document.reactions = r;
        for (HtmlNode child : document.children) r.attachTree(child);
    }

    private void attachTree(HtmlNode node) {
        attached(node);
        for (HtmlNode child : node.children) attachTree(child);
    }

    // ---- 文書から（DOM の変化の最中。溜めるだけ）

    /** {@code node} が文書につながった（部分木の節ごと）。 */
    void attached(HtmlNode node) {
        if (ended || node.nodeType != NodeType.ELEMENT || node.isPseudoNode) return;
        String[] attrs = behaviorAttributes(node);
        if (attrs == null && !table.byTag().containsKey(node.tag)) return;
        enqueue(new Reaction(Kind.CONNECT, node, null, null, null, attrs));
    }

    /** {@code node} が文書から外れた（部分木の節ごと）。 */
    void detached(HtmlNode node) {
        if (ended || node.nodeType != NodeType.ELEMENT) return;
        boolean bound = table.byTag().containsKey(node.tag) || behaviorAttributes(node) != null
                || (own(node) instanceof Slots s && s.anyConnected());
        if (bound) enqueue(new Reaction(Kind.DISCONNECT, node, null, null, null, null));
    }

    /** つながっている {@code node} の属性 {@code name} が変わった。 */
    void attributeChanged(HtmlNode node, String name, @Nullable String oldValue, @Nullable String newValue) {
        if (ended) return;
        Binding tag = table.byTag().get(node.tag);
        if (!table.byAttribute().containsKey(name) && (tag == null || !tag.observed().contains(name))) return;
        enqueue(new Reaction(Kind.ATTRIBUTE, node, name, oldValue, newValue, null));
    }

    /** 文書の終わり: 溜めた知らせを捨て、つながっている振る舞いへ切断を知らせて、参照を手放す。2 度目からは何もしない。 */
    void end() {
        if (ended) return;
        ended = true;
        pending.clear();
        for (HtmlNode node : new ArrayList<>(live)) {
            Slots slots = own(node);
            if (slots != null) {
                for (Slot s : slots.list) disconnect(s);
                node.rare.behaviors = null;
            }
        }
        live.clear();
    }

    /** 振る舞いの属性のうち {@code node} が持つもの（無ければ null）。 */
    private String @Nullable [] behaviorAttributes(HtmlNode node) {
        if (table.byAttribute().isEmpty()) return null;
        List<String> found = null;
        for (int i = 0, n = node.attributeCount(); i < n; i++) {
            String a = node.attributeName(i);
            if (table.byAttribute().containsKey(a)) {
                if (found == null) found = new ArrayList<>(1);
                found.add(a);
            }
        }
        return found == null ? null : found.toArray(new String[0]);
    }

    private void enqueue(Reaction r) {
        pending.add(r);
        if (flushQueued) return;
        flushQueued = true;
        document.window().microtasks().queue(this::flush);
    }

    // ---- マイクロタスクから（溜めた順に渡す）

    private void flush() {
        flushQueued = false;
        Reaction r;
        while (!ended && (r = pending.poll()) != null) {
            if (!claim(r.node())) continue;
            switch (r.kind()) {
                case CONNECT -> connectAll(r);
                case DISCONNECT -> disconnectAll(r.node());
                case ATTRIBUTE -> attribute(r);
            }
        }
    }

    /**
     * {@code node} の知らせをこの文書が渡してよいか。別の文書（ビュー）の部品が作った振る舞いが付いていれば、{@code node} が今この文書のものなら
     * 元の部品に切断させて手放させ、そうでなければ（この文書から出ていった後に残った知らせ）渡さない。1 つの要素に 2 つの文書の振る舞いが
     * 同時に付くことはない（BX-374）。
     */
    private boolean claim(HtmlNode node) {
        Slots slots = slotsOf(node);
        if (slots == null || slots.owner == this) return true;
        if (node.getOwnerDocument() != document) return false;
        slots.owner.release(node, slots);
        return true;
    }

    /** 別の文書へ移った {@code node} の振る舞いを切断して手放す。 */
    private void release(HtmlNode node, Slots slots) {
        live.remove(node);
        for (Slot s : slots.list) disconnect(s);
        if (node.rare.behaviors == slots) node.rare.behaviors = null;
    }

    private void connectAll(Reaction r) {
        HtmlNode node = r.node();
        Binding tag = table.byTag().get(node.tag);
        if (tag != null) connect(node, slot(node, tag, null));
        Slots slots = slotsOf(node);
        if (slots != null) { // 外れている間に属性を外した振る舞いは捨てる（つながっていない間の属性の変化は知らせない）
            for (Slot s : new ArrayList<>(slots.list)) {
                if (s.attribute != null && !contains(r.attrs(), s.attribute)) slots.list.remove(s);
            }
        }
        if (r.attrs() != null) {
            for (String a : r.attrs()) connect(node, slot(node, table.byAttribute().get(a), a));
        }
    }

    @Nullable
    private static Slots slotsOf(HtmlNode node) {
        return node.rare != null && node.rare.behaviors instanceof Slots s ? s : null;
    }

    /** この文書の部品が作った振る舞いの組（無ければ null）。 */
    @Nullable
    private Slots own(HtmlNode node) {
        Slots s = slotsOf(node);
        return s != null && s.owner == this ? s : null;
    }

    private void disconnectAll(HtmlNode node) {
        Slots slots = slotsOf(node);
        if (slots == null) return;
        for (Slot s : slots.list) disconnect(s);
        if (!slots.anyConnected()) live.remove(node);
    }

    private void attribute(Reaction r) {
        HtmlNode node = r.node();
        String name = r.name();
        Slots slots = slotsOf(node);
        Binding tag = table.byTag().get(node.tag);
        if (tag != null && tag.observed().contains(name) && slots != null) {
            Slot t = slots.find(null);
            if (t != null && t.connected) call(t, () -> t.behavior.attributeChanged(name, r.oldValue(), r.newValue()));
        }
        Binding byAttr = table.byAttribute().get(name);
        if (byAttr == null) return;
        Slot s = slots == null ? null : slots.find(name);
        if (r.newValue() == null) { // 属性を外した: 切断して捨てる
            if (s != null) {
                disconnect(s);
                slots.list.remove(s);
                if (!slots.anyConnected()) live.remove(node);
            }
        } else if (s != null && s.connected) {
            call(s, () -> s.behavior.attributeChanged(name, r.oldValue(), r.newValue()));
        } else {
            connect(node, slot(node, byAttr, name));
        }
    }

    /** {@code node} の振る舞い（無ければ作って置く。作るのに失敗したら null）。 */
    @Nullable
    private Slot slot(HtmlNode node, Binding binding, @Nullable String attribute) {
        Slots slots = slotsOf(node);
        if (slots != null) {
            Slot s = slots.find(attribute);
            if (s != null) return s;
        }
        String name = attribute != null ? attribute : node.tag;
        Behavior b;
        try {
            b = binding.factory().create(node);
        } catch (RuntimeException e) {
            report(name, e);
            return null;
        }
        if (b == null) return null;
        if (slots == null) {
            slots = new Slots(this);
            node.rare().behaviors = slots;
        }
        Slot s = new Slot(b, binding, attribute, name);
        slots.list.add(s);
        return s;
    }

    /** 振る舞いへ接続を知らせる（知らせの中で外した要素の切断は、溜めた知らせとして後に届く）。 */
    private void connect(HtmlNode node, @Nullable Slot s) {
        if (s == null || s.connected) return;
        s.connected = true;
        live.add(node);
        call(s, s.behavior::connected);
    }

    private void disconnect(Slot s) {
        if (!s.connected) return;
        s.connected = false;
        call(s, s.behavior::disconnected);
    }

    private void call(Slot s, Runnable r) {
        try {
            r.run();
        } catch (RuntimeException e) {
            report(s.name, e);
        }
    }

    private static boolean contains(String @Nullable [] a, String v) {
        if (a == null) return false;
        for (String s : a) if (s.equals(v)) return true;
        return false;
    }

    /** HTML の report the exception（リスナーの例外と同じ扱い。ほかの知らせは続ける）。 */
    private void report(String name, Throwable e) {
        document.window().errors().report(io.github.bulixengine.host.ErrorReport.Source.BEHAVIOR, name, e);
    }
}
