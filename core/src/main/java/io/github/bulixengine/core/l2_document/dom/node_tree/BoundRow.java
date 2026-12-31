package io.github.bulixengine.core.l2_document.dom.node_tree;

import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 一覧（{@code data-list}・{@code data-for}）の 1 行（BX-382）: どの一覧の、どの鍵の、何番目の行かと、項目の値・行の節（雛形の順）。行の節の束縛
 * （{@link NodeBinding#row}）がこれを指すので、どの行かを節の属性や位置から推し量らない。項目か位置の替わった行は、節を引き継いで新しく作る。
 */
@ApiStatus.Internal
public final class BoundRow {
    public final HtmlNode list;
    /** 行の鍵（項目の鍵か番号。行の中の id の後ろにも付く）。一覧ごと写した行の写しは null で、どの項目とも合わない。 */
    @Nullable
    public final String key;
    public final int index;
    /** {@code data-for="名前 in 一覧"} の名前（無ければ null）。 */
    @Nullable
    public final String alias;
    public final Map<String, String> item;
    /** 行の節。中身は作った側が埋め、その後は変えない。 */
    public final HtmlNode[] nodes;
    /** どこにも値の無い名前に、行の中の欄（{@code data-model}）が決めた値。 */
    public final Map<String, String> fields;

    /** {@code item} の新しい行（節はこれから作る）。 */
    public BoundRow(HtmlNode list, String key, int index, @Nullable String alias, Map<String, String> item, int nodes) {
        this(list, key, index, alias, item, new HtmlNode[nodes], new HashMap<>(0));
    }

    /** この行の、位置か項目の替わった物。 */
    public BoundRow moved(int index, @Nullable String alias, Map<String, String> item) {
        return new BoundRow(list, key, index, alias, item, nodes, fields);
    }

    private BoundRow(HtmlNode list, @Nullable String key, int index, @Nullable String alias, Map<String, String> item, HtmlNode[] nodes,
                     Map<String, String> fields) {
        this.list = list;
        this.key = key;
        this.index = index;
        this.alias = alias;
        this.item = item;
        this.nodes = nodes;
        this.fields = fields;
    }

    /** 一覧ごと写した行の節 {@code node}（写した一覧に値を写すときに、その一覧の行と入れ替わる）。 */
    static BoundRow copied(HtmlNode list, HtmlNode node) {
        return new BoundRow(list, null, -1, null, Map.of(), new HtmlNode[]{node}, Map.of());
    }
}
