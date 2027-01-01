package io.github.bulixengine.core.l5_host.document_loading;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_object.PageSheet;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public class Document {
    public HtmlNode root;
    /** {@link #sheets} を重ねたシート（{@link #rebuildSheet} が作る）。 */
    public StyleSheet sheet;

    /**
     * 文書の CSS の並び（BX-409）: 呼び手が渡した CSS、その後ろに、文書の {@code <style>}・{@code <link>} と Java から採用したシート
     * （{@link HtmlDocument#pageSheets}）。1 枚ずつ解析して、この順に重ねる。
     */
    public List<PageSheet> sheets;

    /** {@link #sheets} の頭の、文書の外から渡した CSS。 */
    private final List<PageSheet> before;
    /** {@link #sheets} に取り込んだ、文書の側の並び（{@code ==} で比べる）。 */
    private List<PageSheet> taken;

    public Document(HtmlNode root) {
        this(root, List.of());
    }

    /** {@code before} は、文書の CSS より前に重ねる CSS。 */
    Document(HtmlNode root, List<PageSheet> before) {
        this.root = root;
        this.before = before;
        take(ofPage());
    }

    private List<PageSheet> ofPage() {
        return root instanceof HtmlDocument hd ? hd.pageSheets(SheetLoader.effectiveResourceTextResolver()) : List.of();
    }

    private void take(List<PageSheet> page) {
        taken = page;
        if (before.isEmpty()) {
            sheets = page;
            return;
        }
        List<PageSheet> all = new ArrayList<>(before);
        all.addAll(page);
        sheets = List.copyOf(all);
    }

    /** {@link #sheets} からシートを作る（{@code dppx} は解像度のメディア特性）。 */
    public void rebuildSheet(int width, int height, float dppx) {
        sheet = SheetLoader.build(SheetLoader.userCss(), sheets, MediaEnvironment.of(width, height).withResolution(dppx));
    }

    /** 文書の {@code <style>}・{@code <link>} か、Java から採用したシートが変わり、{@link #sheet} が古くなったかもしれなければ true。 */
    public boolean sheetSourcesChanged() {
        return ofPage() != taken;
    }

    /** 変わった CSS の並びを取り込んで、シートを作り直す（{@link #sheetSourcesChanged} のとき）。CSS が変わらなければ作り直さず false。 */
    public boolean refreshSheetSources(int width, int height, float dppx) {
        List<PageSheet> was = sheets;
        take(ofPage());
        if (sameCss(was, sheets)) return false;
        StyleSheet replaced = sheet;
        rebuildSheet(width, height, dppx);
        if (replaced != null) sheet.keepKeyframes(replaced);
        return true;
    }

    /** 持ち主を問わず、同じ CSS の並びか。 */
    private static boolean sameCss(List<PageSheet> a, List<PageSheet> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!a.get(i).sameCss(b.get(i))) return false;
        return true;
    }

    public io.github.bulixengine.api.dom.Document dom() {
        return root instanceof io.github.bulixengine.api.dom.Document d ? d : null;
    }
}
