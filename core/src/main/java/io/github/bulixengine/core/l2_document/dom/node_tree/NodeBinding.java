package io.github.bulixengine.core.l2_document.dom.node_tree;

import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 節に結んだ束縛（BX-382）: マークアップに書かれた {@code {{…}}} を含む字句（雛形）・それと束縛の属性を読み解いた物・最後に写した値・一覧の行。値を写すのは
 * {@code ReactiveDomBinder} で、ここは節に付く物だけを持つ。節の物なので、動かす・外して付け直す・文書を替えるのどれでも付いて行き、節を手放せば一緒に
 * 集められる（以前はビューが節ごとの控えの表を持ち、後から足した節には値が写らず、外した節は残り続けた）。
 *
 * <p>束縛のある節の祖先は、自分に何も結んでいなくても束縛を持つ（下に束縛があることの印。値を写すときは、束縛の無い所へ降りない）。</p>
 *
 * <p>雛形になるのは書かれた字句だけで、スクリプト・ホスト・利用者が DOM の API で書いた {@code {{…}}} はただの文字。束縛の属性（{@code data-bind} ほか）は、
 * 誰がいつ書いても束縛になる。</p>
 */
@ApiStatus.Internal
public final class NodeBinding {
    /** 値を写す前に書き換えられていた雛形（もう写さない）を表す、{@link #shown(int)} の値（実体で比べる）。 */
    public static final String LEFT = new String("left");
    private static final String[] NONE = new String[0];

    /** 雛形: 名前（文字は null）と書かれた字句の組の並び。写しと分け合うので、書き換えずに差し替える。 */
    private String[] templates = NONE;
    /** 束縛の属性を持つか。 */
    private boolean declares;
    /** まだ今の値を写していないか（作った・付いた・束縛が変わった）。次に写すときは、変わった値に依らず部分木の全てへ写す。 */
    private boolean fresh;
    /** 雛形と束縛の属性を読み解いた物（{@code BindingPlan}。まだなら null）。写しと分け合う。 */
    @Nullable
    private Object plan;
    /** 項目ごとの、最後に写した値（{@link #plan} の順で、先頭は雛形の順。まだの項目は null）。 */
    private String[] shown = NONE;
    /** この節と子孫が読む値の名前の印の和（{@link SelectorIndex#nameBits}。読まない名前を含んでもよい）。 */
    private long reads;
    @Nullable
    private BoundRow row;
    /** {@code data-show} で隠す前の、インラインの display（隠していない・無かったなら null）。 */
    @Nullable
    private String display;
    /** 一覧の、今の行を作った雛形の節（{@code <template>} の中身か、初めて行を作るときの一覧の中身。まだ作っていなければ null）。 */
    @Nullable
    private List<HtmlNode> rowTemplate;

    // ---- 節に付く・節から写る（このパッケージの中から）

    /** {@code n} の束縛。無ければ作り、束縛の無い祖先にも印の束縛を付ける。 */
    static NodeBinding ensure(HtmlNode n) {
        NodeBinding b = n.binding;
        if (b == null) {
            n.binding = b = new NodeBinding();
            b.fresh = true;
            mark(n.parent);
        }
        return b;
    }

    private static void mark(@Nullable HtmlNode from) {
        for (HtmlNode p = from; p != null && p.binding == null; p = p.parent) p.binding = new NodeBinding();
    }

    /** {@code child} が {@code parent} の子に加わった。 */
    static void attached(HtmlNode parent, HtmlNode child) {
        childChanged(parent, child);
        if (child.binding == null) return;
        child.binding.fresh = true;
        mark(parent);
    }

    /** {@code child} が {@code parent} の子から外れた。 */
    static void detached(HtmlNode parent, HtmlNode child) { childChanged(parent, child); }

    /** 一覧の {@code <template>} が増減したら、行の雛形が替わったので写し直す。 */
    private static void childChanged(HtmlNode parent, HtmlNode child) {
        NodeBinding b = parent.binding;
        if (b != null && b.declares && child instanceof HtmlElement el && el.isTemplateElement()) b.fresh = true;
    }

    /** 解析器が {@code n} に字句 {@code text} を書いた（{@code name} は属性の名前。文字は null）。 */
    static void written(HtmlNode n, @Nullable String name, @Nullable String text) {
        if (!isTemplate(text)) return;
        NodeBinding b = ensure(n);
        int at = b.templates.length;
        b.templates = Arrays.copyOf(b.templates, at + 2);
        b.templates[at] = name;
        b.templates[at + 1] = text;
        b.reread(at / 2);
    }

    /** 書かれた字句の末尾に {@code more} を足した（節の値はもう足した後）。 */
    static void extended(HtmlNode n, @Nullable String name, String more) {
        NodeBinding b = n.binding;
        int i = b == null ? -1 : b.templateOf(name);
        if (i < 0) {
            written(n, name, value(n, name));
            return;
        }
        String text = b.template(i) + more, last = b.shown(i);
        b.reread(b.templateCount());
        b.templates = b.templates.clone();
        b.templates[i * 2 + 1] = text;
        if (!isTemplate(text)) b.shown(i, b.templateCount(), LEFT);
        else if (last != null && last != LEFT) b.shown(i, b.templateCount(), last + more);
    }

    /** エンジンが解く雛形か（{@code {{@…}}} を含む字句はホストが解く）。 */
    private static boolean isTemplate(@Nullable String text) {
        return text != null && text.contains("{{") && !text.contains("{{@");
    }

    /** 属性 {@code name} が書かれた・消えた（書いた側を問わない。{@link AttributeMap} が知らせる）。 */
    static void attributeChanged(HtmlNode n, String name) {
        if (!isBindingAttribute(name)) return;
        NodeBinding b = ensure(n);
        b.declares = false;
        for (int i = 0, c = n.attributeCount(); i < c; i++) b.declares |= isBindingAttribute(n.attributeName(i));
        b.reread(b.templateCount());
    }

    private static boolean isBindingAttribute(String name) {
        return name.startsWith("data-") && switch (name) {
            case "data-bind", "data-model", "data-if", "data-show", "data-class", "data-list", "data-for",
                 "data-i18n", "data-i18n-placeholder", "data-i18n-title" -> true;
            default -> false;
        };
    }

    /**
     * 複製 {@code to} へ束縛を写す。書かれたままの字句は雛形のまま、値を写した後・書き換えた後の字句は見えているとおりの普通の字句になる。行の雛形の写し
     * （{@code forRow}）では、値を写した後の字句も書かれた字句へ戻す。
     */
    static void copy(HtmlNode from, HtmlNode to, boolean forRow) {
        NodeBinding b = from.binding;
        if (b == null || !b.bound()) return; // 印だけの束縛は、束縛のある子が付くときに付く
        String[] kept = b.templates;
        for (int i = b.templateCount() - 1; i >= 0; i--) {
            String name = b.templates[i * 2], text = b.template(i), last = b.shown(i) != null ? b.shown(i) : text;
            if (last != LEFT && last.equals(value(from, name)) && (forRow || last.equals(text))) {
                if (!last.equals(text)) put(to, name, text);
            } else {
                String[] rest = new String[kept.length - 2];
                System.arraycopy(kept, 0, rest, 0, i * 2);
                System.arraycopy(kept, i * 2 + 2, rest, i * 2, rest.length - i * 2);
                kept = rest;
            }
        }
        if (kept.length == 0 && !b.declares) return;
        NodeBinding c = ensure(to);
        c.templates = kept;
        c.declares = b.declares;
        c.plan = kept == b.templates ? b.plan : null;
        c.display = b.display;
        c.rowTemplate = b.rowTemplate;
    }

    @Nullable
    private static String value(HtmlNode n, @Nullable String name) {
        return name == null ? n.text : n.attrs.get(name);
    }

    private static void put(HtmlNode n, @Nullable String name, String value) {
        if (name == null) n.text = value;
        else n.attrsForWrite().put(name, value);
    }

    /** 次に値を写すときに読み解き直す（最後に写した値は、先頭の {@code keep} 個の雛形の分だけ残す）。 */
    private void reread(int keep) {
        plan = null;
        if (shown.length > keep) shown = keep == 0 ? NONE : Arrays.copyOf(shown, keep);
        fresh = true;
    }

    // ---- 値を写す側から

    /** この節に束縛があるか（無ければ、下に束縛があることの印）。 */
    public boolean bound() { return declares || templates.length > 0; }

    /** 束縛の属性を持つか。 */
    public boolean declares() { return declares; }

    public int templateCount() { return templates.length / 2; }

    /** {@code i} 番目の雛形の属性の名前（文字は null）。 */
    @Nullable
    public String templateName(int i) { return templates[i * 2]; }

    /** {@code i} 番目の雛形の字句。 */
    public String template(int i) { return templates[i * 2 + 1]; }

    private int templateOf(@Nullable String name) {
        for (int i = 0; i < templates.length; i += 2) if (java.util.Objects.equals(templates[i], name)) return i / 2;
        return -1;
    }

    @Nullable
    public Object plan() { return plan; }

    public void plan(Object plan) { this.plan = plan; }

    /** {@code i} 番目の項目に最後に写した値（まだなら null。もう写さない雛形は {@link #LEFT}）。 */
    @Nullable
    public String shown(int i) { return i < shown.length ? shown[i] : null; }

    /** {@code count} 個の項目の {@code i} 番目に {@code value} を写した。 */
    public void shown(int i, int count, String value) {
        if (shown.length < count) shown = Arrays.copyOf(shown, count);
        shown[i] = value;
    }

    public boolean fresh() { return fresh; }

    /** 次に写すとき、部分木の全てへ写す。 */
    public void refresh() { fresh = true; }

    public long reads() { return reads; }

    /** 部分木へ今の値を写した。部分木が読む値の名前の印は {@code reads}。 */
    public void applied(long reads) {
        this.reads = reads;
        fresh = false;
    }

    /** {@code n} の部分木が {@code reads} も読むようになった（祖先の印を広げる）。 */
    public static void readBelow(HtmlNode n, long reads) {
        for (HtmlNode p = n.parent; p != null; p = p.parent) p.binding.reads |= reads;
    }

    /** 節の属する行（行の節でなければ null）。 */
    @Nullable
    public BoundRow row() { return row; }

    /** {@code n} を行 {@code row} の節にする（次に写すとき、部分木の全てへ行の値を写す）。 */
    public static NodeBinding inRow(HtmlNode n, BoundRow row) {
        NodeBinding b = ensure(n);
        b.row = row;
        b.fresh = true;
        return b;
    }

    @Nullable
    public String display() { return display; }

    public void display(@Nullable String display) { this.display = display; }

    @Nullable
    public List<HtmlNode> rowTemplate() { return rowTemplate; }

    public void rowTemplate(List<HtmlNode> nodes) {
        rowTemplate = nodes;
        for (HtmlNode n : nodes) n.rare().template = true;
    }
}
