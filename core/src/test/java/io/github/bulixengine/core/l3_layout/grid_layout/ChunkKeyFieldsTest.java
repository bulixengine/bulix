package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l3_layout.PackedFlags;
import io.github.bulixengine.core.l3_layout.flex_layout.FlexRun;
import io.github.bulixengine.core.l3_layout.flex_layout.FlexSegment;
import io.github.bulixengine.core.l3_layout.flex_layout.RunInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.ChunkInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowEntry;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.FlowSpan;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Edges;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatBreaks;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.table_layout.TableBand;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 塊の鍵（計画書 §2.3 の L3）の欄が、1 つ残らず使い回しの判定に効くこと（BX-399D）。鍵を比べる所は {@code equals} だけではない（鍵を作らずに今の値と
 * 比べる所・前回の物を使い続ける所がある）ので、型の比べ方でなく組み直した結果で見る: 前回の断片の鍵の欄を 1 つだけ別の値に替え、同じ箱・同じ制約で
 * 組み直して、その塊が使い回されなければよい。
 *
 * <p>欄は反射でたどる。鍵の型に欄を足して比べ忘れると、替えても使い回されるので落ちる。鍵に入らない欄（要約・出力）は {@link #OUTPUTS} に載せる。</p>
 */
class ChunkKeyFieldsTest {
    /** レイアウトの根のパッケージ（葉も含む。{@code model} はスクロール量など、鍵の外の型）。 */
    private static final String LAYOUT = "io.github.bulixengine.core.l3_layout";

    /** 鍵の型の中の、鍵に入らない欄（塊を組んだ結果。次のフレームが組み直さずに読む）。 */
    private static final Map<Class<?>, Set<String>> OUTPUTS = Map.of(
            FlexSegment.Input.class, Set.of("lines", "autos", "count", "natural", "above", "below", "used", "baseAligned", "baseFirst"),
            GridBand.Input.class, Set.of("rowSizes", "height", "contentH0", "baseFirst", "baseLast"),
            FlexRun.class, Set.of("items", "oof", "ordered", "v", "pass1", "sumOuter", "growable", "shrinkable", "shrinkAbove"),
            GridRun.class, Set.of("items", "oof", "spec", "sub", "ordered", "orth", "colDefinite", "rowDefinite", "leadC", "leadR", "defColEnd",
                    "defRowEnd", "autoColSpan", "autoRowSpan"),
            GridPlaced.class, Set.of("pos", "nextKey", "maxColEnd", "maxRowEnd"),
            GridCols.class, Set.of("agg", "items"));

    /** 替えても使い回してよい欄（{@code 型#欄} か、塊の鍵の中の道）と、その理由。 */
    private static final Map<String, String> UNREAD = Map.of(
            "input.rows.count", "帯が読むのは帯の行の定義だけで、行の数は r1 が持つ（samePattern）");

    /**
     * 塊が読んだときだけ比べる型（{@code FlowChunks#enters}。例えば {@code clear} を持つ箱が無い塊は、終わった float を比べない）。替えると断られる場面が
     * 1 つはあればよい。ほかの型の欄は、どの場面でも断られなければならない。
     */
    private static final Set<Class<?>> READ_ONLY_WHEN_USED = Set.of(FlowEntry.class, FlowEntry.Passed.class, FlowSpan.class, FloatBreaks.class);

    private record Case(String name, String html) { }

    private static Case page(String name, String style, String body) {
        return new Case(name, "<html><head><style>body{margin:0;font:12px monospace}" + style + "</style></head><body>" + body + "</body></html>");
    }

    private static String repeat(int n, java.util.function.IntFunction<String> item) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(item.apply(i));
        return sb.toString();
    }

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        // ---- ブロックの流れ
        String blocks = repeat(80, i -> "<p>row " + i + "</p>");
        out.add(page("flow", "p{margin:5px 0}", "<div id=c>" + blocks + "</div>"));
        out.add(page("flow/border", "p{margin:-2px 0 5px} #c{border:1px solid}", "<div id=c>" + blocks + "</div>"));
        out.add(page("flow/percent", "p{margin:5px 0;height:50%}", "<div id=c style='height:900px'>" + blocks + "</div>"));
        out.add(page("flow/empty-first", "p{margin:5px 0} i{display:block;margin:7px 0 -3px}", "<div id=c>" + repeat(40, i -> "<i></i>") + blocks + "</div>"));
        out.add(page("flow/floats", "p{margin:0} b{float:left;width:20px;height:70px} u{float:right;width:30px;height:900px}",
                "<div id=c>" + repeat(80, i -> i % 7 == 0 ? "<b></b>" : i == 3 ? "<u></u>" : "<p>row " + i + "</p>") + "</div>"));
        out.add(page("flow/clear", "p{margin:0} b{float:left;width:20px;height:40px} u{float:right;width:20px;height:30px} s{display:block;clear:both;margin-top:3px}",
                "<div id=c>" + repeat(100, i -> i % 9 == 0 ? "<b></b><u></u>" : i % 9 == 4 ? "<s></s>" : "<p>row " + i + "</p>") + "</div>"));
        out.add(page("flow/lines", "#c{text-indent:9px} #c::first-line{font-size:20px}", "<div id=c>" + repeat(20, i -> "word" + i + " <em>em" + i + "</em> ") + blocks + "</div>"));
        out.add(page("flow/mixed", "p{margin:4px 0} a{position:absolute;width:3px;height:3px}",
                "<div id=c>" + repeat(120, i -> i % 5 == 0 ? "<p>p" + i + "</p>" : i % 5 == 1 ? "<a></a>" : "text " + i + " <em>x</em> ") + "</div>"));
        out.add(page("flow/marker", "li{margin:0} i{display:block}", "<ul><li id=c>" + repeat(70, i -> "<i></i>") + "<p>x</p>" + repeat(70, i -> "<p>y</p>") + "</li></ul>"));
        out.add(page("flow/contents", "p{margin:2px 0} .k{display:contents}",
                "<div id=c>" + repeat(3, k -> "<div class=k>" + repeat(50, i -> "<p>row " + i + "</p>") + "</div>") + blocks + "</div>"));
        out.add(page("flow/legend", "p{margin:2px 0}", "<fieldset id=c>" + repeat(5, i -> "<p>a</p>") + "<legend>L</legend>" + blocks + "</fieldset>"));
        // ---- flex
        String items = repeat(80, i -> "<div class=i>item " + i + "</div>");
        out.add(page("flex", ".i{flex-grow:1}", "<div id=c style='display:flex'>" + items + "</div>"));
        out.add(page("flex/space", ".i{width:9px;flex:none}", "<div id=c style='display:flex;width:2000px;justify-content:space-around'>" + items + "</div>"));
        out.add(page("flex/auto", ".i{width:9px;flex:none;margin-left:auto}", "<div id=c style='display:flex;width:2003px;align-items:baseline'>" + items + "</div>"));
        out.add(page("flex/wrap", "", "<div id=c style='display:flex;flex-wrap:wrap;gap:3px 5px'>" + items + "</div>"));
        out.add(page("flex/wrap-stretch", "", "<div id=c style='display:flex;flex-wrap:wrap;height:3000px'>" + items + "</div>"));
        out.add(page("flex/wrap-between", "", "<div id=c style='display:flex;flex-wrap:wrap;height:3000px;align-content:space-between'>" + items + "</div>"));
        out.add(page("flex/column", "", "<div id=c style='display:flex;flex-direction:column'>" + items + "</div>"));
        out.add(page("flex/column-wrap", "", "<div id=c style='display:flex;flex-direction:column;flex-wrap:wrap;height:300px'>" + items + "</div>"));
        out.add(page("flex/legend", "", "<fieldset id=c style='display:flex;flex-wrap:wrap'><legend>L</legend>" + items + "</fieldset>"));
        // ---- grid
        out.add(page("grid", "", "<div id=c style='display:grid;grid-template-columns:repeat(3,1fr);gap:3px 5px'>" + items + "</div>"));
        out.add(page("grid/span", ".i:nth-child(9n){grid-row:span 2}", "<div id=c style='display:grid;grid-template-columns:repeat(3,auto)'>" + items + "</div>"));
        out.add(page("grid/whole", "", "<div id=c style='display:grid;grid-template-columns:[a] 90px [b] 1fr;grid-template-rows:[r] 1fr;height:2000px'>" + items + "</div>"));
        out.add(page("grid/min-height", "", "<div id=c style='display:grid;grid-template-columns:1fr 1fr;min-height:3000px'>" + items + "</div>"));
        out.add(page("grid/column", "", "<div id=c style='display:grid;grid-auto-flow:column;grid-template-rows:repeat(4,30px)'>" + items + "</div>"));
        out.add(page("grid/aligned", "", "<div id=c style='display:grid;grid-template-columns:90px 1fr'>" + items + "</div>")); // 行が塊の境にそろう
        // ---- 塊が 1 つの容器（塊が 2 つ以上だと、容器で 1 つの値を替えたときに隣の要約が作り直されて、比べ忘れが隠れる）
        String few = repeat(6, i -> "<div class=i>item " + i + "</div>");
        out.add(page("flow/one", "", "<div id=c>" + few + "</div>"));
        out.add(page("flex/one", "", "<div id=c style='display:flex'>" + few + "</div>"));
        out.add(page("flex/one-wrap", "", "<div id=c style='display:flex;flex-wrap:wrap'>" + few + "</div>"));
        out.add(page("grid/one", "", "<div id=c style='display:grid;grid-template-columns:90px 1fr'>" + few + "</div>"));
        out.add(page("grid/one-whole", "", "<div id=c style='display:grid;grid-template-columns:90px 1fr;height:300px'>" + few + "</div>"));
        // ---- 表（行の帯）
        String rows = repeat(80, i -> "<div class=r><div class=d>c" + i + "</div><div class=d>x</div></div>");
        String table = ".r{display:table-row} .d{display:table-cell;border:1px solid;padding:1px}";
        out.add(page("table", table, "<div id=c style='display:table;border-spacing:2px'>" + rows + "</div>"));
        out.add(page("table/height", table, "<div id=c style='display:table;height:4000px;width:300px'>" + rows + "</div>"));
        out.add(page("table/collapse", table, "<div id=c style='display:table;border-collapse:collapse'>" + rows + "</div>"));
        out.add(page("table/one", table, "<div id=c style='display:table'><div class=r><div class=d>c</div></div></div>"));
        out.add(page("table/group", table + " .g{display:table-row-group}", "<div id=c style='display:table'><div class=g>" + rows + "</div></div>"));
        return out;
    }

    /** 鍵の中の置き場 1 つ。 */
    private record Slot(Class<?> owner, String field, String path, Class<?> type, Supplier<Object> get, Consumer<Object> set) {
        String name() { return name(owner) + "#" + field; }

        static String name(Class<?> c) { return c.getName().substring(c.getName().lastIndexOf('.') + 1).replace('$', '.'); }
    }

    private final Map<String, Integer> refused = new TreeMap<>(), kept = new TreeMap<>();
    private final Set<String> wrong = new TreeSet<>();
    private final Set<Class<?>> met = new LinkedHashSet<>();

    @Test
    void everyFieldOfAChunkKeyDecidesTheReuse() throws Exception {
        for (Case c : cases()) run(c);
        Set<String> never = new TreeSet<>();
        for (Class<?> t : keyTypes()) {
            assertTrue(met.contains(t), "鍵の型 " + Slot.name(t) + " に当たる文書が無い");
            for (Field f : fields(t)) {
                if (OUTPUTS.getOrDefault(t, Set.of()).contains(f.getName())) continue;
                Map<String, Integer> bits = PackedFlags.of(t, f.getName());
                for (String field : bits.isEmpty() ? Set.of(f.getName()) : bits.keySet()) {
                    String name = Slot.name(t) + "#" + field;
                    if (!refused.containsKey(name)) never.add(name + (kept.containsKey(name) ? "（替えても使い回された）" : "（替える場面が無い）"));
                }
            }
        }
        assertAll(() -> assertEquals("", String.join("\n", never), "替えると断られる場面が 1 つも無い欄"),
                () -> assertEquals("", String.join("\n", wrong), "欄を替えても使い回された"));
    }

    /** 確かめる型: 塊の鍵の全て（{@link ChunkInput} を実装した型は自動で入る）と、たどって出会った、その中の値の型。 */
    private Set<Class<?>> keyTypes() throws Exception {
        Set<Class<?>> out = new LinkedHashSet<>(met);
        for (Class<?> t : ClassRefs.types("io/github/bulixengine/core/l3_layout")) {
            if (ChunkInput.class.isAssignableFrom(t) && !Modifier.isAbstract(t.getModifiers())) out.add(t);
        }
        out.add(TableBand.Input.class);
        out.removeIf(t -> t == FlowChunk.class);
        return out;
    }

    private void run(Case c) throws Exception {
        SpikeView v = new SpikeView(c.html, 600, 400);
        LayoutFragment root = v.frame();
        LayoutFragment f = byId(root, "c");
        assertNotNull(f, c.name + ": 容器の断片が無い");
        LayoutSession s = v.layout.session();
        List<FlowChunk> chunks = chunks(f);
        assertFalse(chunks.isEmpty(), c.name + ": 塊が無い");
        Set<FlowChunk> same = again(f, s);
        for (FlowChunk k : chunks) assertTrue(same.contains(k), c.name + ": 何も替えなければ、塊は全て使い回す");
        for (int k : new TreeSet<>(Arrays.asList(0, 1 % chunks.size(), chunks.size() / 2, chunks.size() - 1))) {
            FlowChunk chunk = chunks.get(k);
            for (String field : List.of("source", "space", "input")) {
                Field at = FlowChunk.class.getDeclaredField(field);
                Object held = read(at, chunk);
                if (held == null) continue; // flex・grid・表の塊は制約を持たない
                walk(slot(FlowChunk.class, at, chunk, ""), v, root, () -> again(f, s).contains(chunk), c.name + "[" + k + "] ");
                assertSame(held, read(at, chunk), "元へ戻した");
            }
        }
        assertTrue(again(f, s).containsAll(chunks), c.name + ": 元へ戻せば、塊は全て使い回す");
    }

    /** 置き場 {@code at} の値を替えて組み直し、中へ下りて同じことをする。 */
    private void walk(Slot at, SpikeView v, LayoutFragment root, Supplier<Boolean> reused, String where) throws Exception {
        Object held = at.get().get();
        if (held != null && inside(held.getClass())) {
            Class<?> t = held.getClass();
            met.add(t);
            for (Field f : fields(t)) {
                if (OUTPUTS.getOrDefault(t, Set.of()).contains(f.getName())) continue;
                walk(byValue(t) ? replaced(at, held, f) : slot(t, f, held, at.path() + "."), v, root, reused, where);
            }
            refused.merge(at.name(), 1, Integer::sum); // 中の欄のどれかが断る（下の検査が 1 つずつ見る）
            return;
        }
        if (held instanceof Object[] all && all.length > 0 && inside(all[0].getClass())) { // 2 つ目からの要約
            Object[] copy = all.clone();
            walk(new Slot(at.owner(), at.field(), at.path() + "[0]", all[0].getClass(), () -> ((Object[]) at.get().get())[0], x -> {
                Object[] now = copy.clone();
                now[0] = x;
                at.set().accept(now);
            }), v, root, reused, where);
            at.set().accept(all);
            return;
        }
        Map<String, Integer> bits = PackedFlags.of(at.owner(), at.field());
        for (String flag : bits.keySet()) { // 詰めた印は 1 つずつ替える
            int mask = bits.get(flag), now = (Integer) held, other = Integer.bitCount(mask) == 1 ? now ^ mask : now & ~mask | ((now & mask) == mask ? 0 : (now & mask) + Integer.lowestOneBit(mask));
            tryOther(new Slot(at.owner(), flag, at.path() + "." + flag, at.type(), at.get(), at.set()), held, other, reused, where);
        }
        if (!bits.isEmpty()) return;
        for (Object other : others(held, at.type(), v, root)) tryOther(at, held, other, reused, where);
    }

    /** 置き場 {@code at} の値 {@code held} を {@code other} に替えて組み直し、使い回されたかを数えて元へ戻す。 */
    private void tryOther(Slot at, Object held, Object other, Supplier<Boolean> reused, String where) {
        at.set().accept(other);
        boolean again;
        try {
            again = reused.get();
        } finally {
            at.set().accept(held);
        }
        (again ? kept : refused).merge(at.name(), 1, Integer::sum);
        if (again && !READ_ONLY_WHEN_USED.contains(at.owner()) && !UNREAD.containsKey(at.name()) && !UNREAD.containsKey(at.path())) {
            wrong.add(at.name() + " " + where + at.path() + ": " + text(held) + " → " + text(other));
        }
    }

    /** 中の欄を 1 つずつ替える型（鍵と、鍵の中の値の型）。それ以外は 1 つの値として替える。 */
    private static boolean inside(Class<?> t) {
        String p = t.getPackageName();
        return p.startsWith(LAYOUT) && !p.equals(LAYOUT + ".model") && !t.isEnum() && !t.isArray() && t != LayoutFragment.class && t != FloatSpace.class
                && t != GridTracks.Def.class && t != Edges.class;
    }

    /** {@code held} と違う値。 */
    private static List<Object> others(Object held, Class<?> type, SpikeView v, LayoutFragment root) {
        if (held == null && type == RunInput.Run[].class) return List.of(); // 要約が 2 つ以上の塊で見る
        if (held == null) return List.of(filled(type, v, root));
        if (held instanceof Float x) {
            List<Object> out = new ArrayList<>();
            out.add(x.isNaN() || x.isInfinite() ? 1f : x + 1);
            if (!x.isNaN()) out.add(Float.NaN);
            if (x == 0) out.add(-x); // 0 と -0
            return out;
        }
        if (held instanceof Integer x) return List.of(x + 1);
        if (held instanceof Boolean x) return List.of(!x);
        if (held instanceof Enum<?> e) {
            Object[] all = e.getDeclaringClass().getEnumConstants();
            return List.of(all[(e.ordinal() + 1) % all.length]);
        }
        if (held instanceof float[] a) {
            float[] longer = Arrays.copyOf(a, a.length + 1);
            if (a.length == 0) return List.of(longer);
            float[] b = a.clone();
            b[a.length - 1] += 1;
            return List.of(b, longer);
        }
        if (held instanceof int[] a) {
            int[] longer = Arrays.copyOf(a, a.length + 1);
            if (a.length == 0) return List.of(longer);
            int[] b = a.clone();
            b[a.length - 1] += 1;
            return List.of(b, longer);
        }
        if (held instanceof Object[] a) {
            Object[] b = Arrays.copyOf(a, a.length + 1);
            b[a.length] = filled(a.getClass().getComponentType(), v, root);
            return List.of((Object) b);
        }
        if (held instanceof List<?> l) {
            List<Object> b = new ArrayList<>(l);
            b.add(!l.isEmpty() && l.get(0) instanceof GridTracks.Def || l.isEmpty() ? GridTracks.Def.AUTO : List.of("other"));
            return List.of(b);
        }
        if (held instanceof FloatSpace sp) return List.of(sp.then(FloatSpace.EMPTY.add(false, 0, 5, 0, 1e6f), 0, 0));
        Object other = filled(type, v, root);
        assertTrue(other != held, "別の物を選ぶ: " + type);
        return List.of(other);
    }

    /** {@code type} の、どこの鍵にも入っていない値。 */
    private static Object filled(Class<?> type, SpikeView v, LayoutFragment root) {
        if (type == BoxNode.class) return v.boxRoot();
        if (type == BoxChunk.class) return v.boxRoot().flow.chunk(0);
        if (type == Style.class) return Style.DEFAULT;
        if (type == LayoutFragment.class) return root;
        if (type == float[].class) return new float[]{1};
        if (type == int[].class) return new int[]{1};
        if (type == Edges[].class) return new Edges[]{new Edges(1, 2, 3, 4)};
        if (type == BoxChunk[].class) return new BoxChunk[]{v.boxRoot().flow.chunk(0)};
        if (type == Edges.class) return new Edges(1, 2, 3, 4);
        if (type == MinMaxContext.class) return MinMaxContext.of(7);
        if (type == FlowEntry.Passed.class) return new FlowEntry.Passed(1e6f, 1, 2, 3);
        if (type == FloatBreaks.class) return new FloatBreaks(1, 2, 3);
        if (type == FlowSpan.class) return new FlowSpan(new BoxChunk[]{v.boxRoot().flow.chunk(0)}, new int[]{0}, new int[]{1}, new BoxChunk[0], null);
        if (type == ConstraintSpace.Extras.class) return new ConstraintSpace.Extras(null, null, new Fragmentainer(1, 2, false), null);
        throw new AssertionError("替える値を決めていない型 " + type + "（鍵の型に欄を足したら、ここにも足す）");
    }

    // ---- 組み直しと、断片の木

    private static LayoutFragment byId(LayoutFragment f, String id) {
        if (f.box != null && id.equals(f.box.node.getAttribute("id")) && f.flow != null) return f;
        LayoutFragment[] hit = {null};
        if (f.flow != null) f.flow.forEach((k, x, y) -> {
            if (hit[0] == null) hit[0] = byId(k, id);
        });
        return hit[0];
    }

    /** 同じ箱を同じ制約で、{@code f} を前回の断片として組み直し、できた塊。 */
    private static Set<FlowChunk> again(LayoutFragment f, LayoutSession s) {
        LayoutFragment now = s.engine(FormattingKind.of(f.box, f.space.writingMode)).layout(f.box, f.space, f, s);
        Set<FlowChunk> out = Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(chunks(now));
        return out;
    }

    /** 容器が自分で組む塊（表は、行グループの中の帯も）。 */
    private static List<FlowChunk> chunks(LayoutFragment f) {
        List<FlowChunk> out = new ArrayList<>();
        for (FlowChunk c : f.flow.chunks) {
            if (c.input != null) out.add(c);
            for (LayoutFragment k : c.frags) if (f.box.kind.tableContainer() && k != null && k.flow != null && c.input == null) out.addAll(Arrays.asList(k.flow.chunks));
        }
        return out;
    }

    // ---- 反射

    /** 型の欄（上位の型の欄も。{@link RunInput}）。 */
    private static List<Field> fields(Class<?> t) {
        List<Field> out = new ArrayList<>();
        for (Class<?> c = t; c.getName().startsWith("io.github.bulixengine"); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) out.add(f);
        }
        return out;
    }

    private static Object read(Field f, Object on) {
        try {
            f.setAccessible(true);
            return f.get(on);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /** 物 {@code on} の欄（その場で書く）。 */
    private static Slot slot(Class<?> owner, Field f, Object on, String path) {
        return new Slot(owner, f.getName(), path + f.getName(), f.getType(), () -> read(f, on), x -> {
            try {
                f.setAccessible(true);
                f.set(on, x);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        });
    }

    /**
     * 置き場 {@code at} にある値 {@code on} の欄（欄を替えた写しを {@code at} へ置く）。値で比べる型は同じ物が前回の鍵と今の値の両方に入る
     * （{@link MinMaxContext#NONE} など）ので、その場で書くと両方が変わって何も確かめない。
     */
    private static Slot replaced(Slot at, Object on, Field f) {
        Object[] now = {read(f, on)};
        Object held = now[0];
        return new Slot(on.getClass(), f.getName(), at.path() + "." + f.getName(), f.getType(), () -> now[0], x -> {
            now[0] = x;
            at.set().accept(x == held ? on : with(on, f, x));
        });
    }

    /** {@code on} の欄 {@code f} だけを {@code x} にした写し。 */
    private static Object with(Object on, Field f, Object x) {
        Class<?> t = on.getClass();
        try {
            if (t.isRecord()) {
                RecordComponent[] all = t.getRecordComponents();
                Object[] args = new Object[all.length];
                for (int i = 0; i < all.length; i++) args[i] = all[i].getName().equals(f.getName()) ? x : read(t.getDeclaredField(all[i].getName()), on);
                Constructor<?> make = t.getDeclaredConstructor(Arrays.stream(all).map(RecordComponent::getType).toArray(Class<?>[]::new));
                make.setAccessible(true);
                return make.newInstance(args);
            }
            Object copy = sun.reflect.ReflectionFactory.getReflectionFactory().newConstructorForSerialization(t, Object.class.getDeclaredConstructor()).newInstance();
            for (Field g : fields(t)) {
                Object v = read(g, on);
                g.set(copy, g.getName().equals(f.getName()) ? x : v);
            }
            return copy;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** 値で比べる型（{@code equals} を持つ）。それ以外は同じ物かで比べるので、その場で書く。 */
    private static boolean byValue(Class<?> t) {
        try {
            return t.getMethod("equals", Object.class).getDeclaringClass() != Object.class;
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(Object v) {
        return v instanceof float[] a ? Arrays.toString(a) : v instanceof int[] a ? Arrays.toString(a) : v instanceof Object[] a ? a.length + " 個" : String.valueOf(v);
    }
}
