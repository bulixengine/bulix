package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.CSSStyleSheet;
import io.github.bulixengine.web.StyleSheetList;
import java.util.Iterator;
import io.github.bulixengine.web.DOMException;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 1 つの文書のスタイルシートの源（CSSOM §6.1。M6f-3D）: 文書の木の {@code <style>}・{@code <link rel=stylesheet>}（持ち主のシート）と、
 * Java から採用した構築されたシート（{@code adoptedStyleSheets}）。持ち主のシートは木の変化（要素の挿入・削除・中身・属性）で版を進め、
 * 描く側（{@code common.Document}）が版の違いを見て作者スタイルを集め直す。以前は読み込みのときに 1 回だけ集め、後から DOM に足した
 * {@code <style>} は当たらなかった。
 *
 * <p>集めた CSS（{@link #ownerCss}）は文書順に、{@code <style>} の中身（CSSOM で規則を変えたシートはその規則）と、読める {@code <link>} の
 * 中身を連ねる。{@code media} 属性は {@code @media} で包み、無効にしたシートと {@code type} が CSS でない {@code <style>} は入れない。
 * {@code <template>} の中は読まない。シートの写し（{@link #styleSheets}）は問われたときだけ作り、要素ごとに使い回す。</p>
 */
public final class DocumentSheets {

    private final HtmlDocument document;

    /** 採用したシート（{@code adoptedStyleSheets}。採用の順。不変の写しを差し替える）。 */
    private List<DomStyleSheet> adopted = List.of();
    /** 採用したシートの CSS を採用順に連ねたもの（不変の値。採用かシートが変わったときだけ作り直す。読み手は {@code ==} で比べてよい）。 */
    private String adoptedCss = "";

    /** 集めた持ち主のシートの CSS（不変の値。木が変わると捨て、次に問われたときに集め直す。読み手は {@code ==} で比べてよい）。 */
    private @Nullable String ownerCss;
    /** {@code document.styleSheets} の一覧（問われたときに作る）と、今の木の並び（木が変わると捨てる）。 */
    private @Nullable StyleSheetList list;
    private @Nullable List<CSSStyleSheet> ordered;
    /** 持ち主の要素ごとのシート（CSSOM で問われたときに作る）と、作ったときの中身。 */
    private final Map<HtmlNode, Owned> owned = new IdentityHashMap<>();
    /** {@code <link>} の中身を読む関数（集めるときに渡されたもの）。 */
    private @Nullable Function<String, String> resourceText;

    private record Owned(DomStyleSheet sheet, String source) {}

    DocumentSheets(HtmlDocument document) {
        this.document = document;
    }

    // ---- 採用したシート ----

    String adoptedCss() { return adoptedCss; }

    List<CSSStyleSheet> adopted() { return List.copyOf(adopted); }

    void setAdopted(List<CSSStyleSheet> sheets) {
        List<DomStyleSheet> next = new ArrayList<>(sheets.size());
        for (CSSStyleSheet sheet : sheets) {
            if (!(sheet instanceof DomStyleSheet d) || d.constructorDocument() != document || d.ownerNode() != null) {
                throw new DOMException("Only stylesheets constructed by this document's window can be adopted.", "NotAllowedError");
            }
            next.add(d);
        }
        adopted = List.copyOf(next);
        rebuildAdoptedCss();
    }

    /** シートの規則・無効の印が変わった（{@link DomStyleSheet}）。 */
    void sheetChanged(DomStyleSheet sheet) {
        if (sheet.ownerNode() != null) ownerChanged();
        else if (adopted.contains(sheet)) rebuildAdoptedCss();
    }

    private void rebuildAdoptedCss() {
        StringBuilder sb = new StringBuilder();
        for (DomStyleSheet sheet : adopted) sb.append(sheet.cssText());
        String css = sb.toString();
        if (css.equals(adoptedCss)) return;
        adoptedCss = css;
        document.sheetSourcesChanged();
    }

    // ---- 持ち主のシート ----

    /** シートの持ち主になり得る要素（{@code <style>}・{@code <link>}）。 */
    static boolean isOwner(HtmlNode n) {
        return n.nodeType == NodeType.ELEMENT && ("style".equals(n.tag) || "link".equals(n.tag));
    }

    /** {@code subtree} の中に持ち主があるか（挿入・削除の知らせ。部分木を 1 回たどる）。 */
    static boolean containsOwner(HtmlNode subtree) {
        if (isOwner(subtree)) return true;
        for (HtmlNode c : subtree.children) if (c.nodeType == NodeType.ELEMENT && containsOwner(c)) return true;
        return false;
    }

    /** 変わった節 {@code n}（属性・中身・子の並び）が持ち主のシートに効くなら集めた CSS を捨てる。 */
    void nodeChanged(HtmlNode n) {
        if (isOwner(n) || n.nodeType == NodeType.TEXT && n.parent() != null && "style".equals(n.parent().tag)) ownerChanged();
    }

    void ownerChanged() {
        ownerCss = null;
        ordered = null;
        document.sheetSourcesChanged();
    }

    /** 今の木の持ち主のシートの CSS（木が変わらない間は同じ参照）。{@code resolver} は {@code <link>} の中身を読む。 */
    String ownerCss(@Nullable Function<String, String> resolver) {
        if (resolver != null) resourceText = resolver;
        String css = ownerCss;
        if (css == null) {
            StringBuilder sb = new StringBuilder();
            collect(document, sb, resourceText, this);
            ownerCss = css = sb.toString();
        }
        return css;
    }

    /** {@code document.styleSheets}: 木の順の持ち主のシート（生きた一覧。文書ごとに 1 つ。問われたときに作る）。 */
    StyleSheetList styleSheets() {
        if (list == null) list = new LiveList();
        return list;
    }

    /** 今の並び（木が変わるまで使い回す。{@code <link disabled>} と読めない {@code <link>} は入らない。無効にしたシートは入る）。 */
    private List<CSSStyleSheet> current() {
        List<CSSStyleSheet> now = ordered;
        if (now == null) {
            List<CSSStyleSheet> out = new ArrayList<>();
            owners(document, out);
            ordered = now = List.copyOf(out);
        }
        return now;
    }

    private final class LiveList implements StyleSheetList {
        @Override public int getLength() { return current().size(); }

        @Nullable
        @Override
        public CSSStyleSheet item(int index) {
            List<CSSStyleSheet> now = current();
            return index >= 0 && index < now.size() ? now.get(index) : null;
        }

        @Override public Iterator<CSSStyleSheet> iterator() { return current().iterator(); }
    }

    /** 持ち主の要素 {@code el} のシート（{@code HTMLStyleElement#sheet}）。接続していない・シートを持たない要素は null。 */
    @Nullable
    CSSStyleSheet sheetOf(HtmlNode el) {
        if (!el.isConnected() || !isOwner(el)) return null;
        String source = source(el, resourceText);
        if (source == null) return null;
        Owned o = owned.get(el);
        if (o == null || !o.source().equals(source)) {
            DomStyleSheet sheet = new DomStyleSheet(document, el);
            sheet.load(source);
            o = new Owned(sheet, source);
            owned.put(el, o);
        }
        return o.sheet();
    }

    private void owners(HtmlNode n, List<CSSStyleSheet> out) {
        for (HtmlNode c : n.children) {
            if (c.nodeType != NodeType.ELEMENT || "template".equals(c.tag)) continue;
            if (isOwner(c) && !("link".equals(c.tag) && c.hasAttribute("disabled"))) {
                CSSStyleSheet s = sheetOf(c);
                if (s != null) out.add(s);
            }
            owners(c, out);
        }
    }

    /** 要素の中身の CSS（{@code <style>} は中身、{@code <link>} は読めた中身）。シートを持たないなら null。 */
    @Nullable
    private static String source(HtmlNode el, @Nullable Function<String, String> resolver) {
        if ("style".equals(el.tag)) {
            String type = el.getAttribute("type");
            if (type != null && !type.isEmpty() && !type.equalsIgnoreCase("text/css")) return null;
            return el.getTextContent().trim();
        }
        String href = el.getAttribute("href");
        if (href == null || !isStylesheetRel(el.getAttributeOr("rel", ""))) return null;
        String css = resolver != null ? resolver.apply(href) : null;
        return css == null || css.isEmpty() ? null : css;
    }

    /** {@code rel} が {@code stylesheet} の字句を持ち、{@code alternate} でない（HTML §4.6.7.20。代わりのシートは既定では当てない）。 */
    private static boolean isStylesheetRel(String rel) {
        boolean sheet = false;
        for (String token : rel.toLowerCase(Locale.ROOT).split("[\\t\\n\\f\\r ]+")) {
            if (token.equals("alternate")) return false;
            if (token.equals("stylesheet")) sheet = true;
        }
        return sheet;
    }

    /**
     * {@code root} の下の持ち主のシートの CSS を文書順に {@code css} へ足す（読み込みと木の変化の後の、ただ 1 つの集め方）。{@code sheets} が
     * あれば CSSOM で規則を変えたシートと無効の印を読む。
     */
    public static void collect(HtmlNode root, StringBuilder css, @Nullable Function<String, String> resolver, @Nullable DocumentSheets sheets) {
        for (HtmlNode c : root.children) {
            if (c.nodeType != NodeType.ELEMENT || "template".equals(c.tag)) continue;
            if (isOwner(c) && !c.hasAttribute("disabled")) {
                String source = source(c, resolver);
                Owned o = sheets != null && source != null ? sheets.owned.get(c) : null;
                if (o != null && o.sheet().isDisabled()) source = null;
                else if (o != null && o.source().equals(source) && o.sheet().modified()) source = o.sheet().cssText().trim();
                if (source != null && !source.isEmpty()) {
                    String media = c.getAttribute("media");
                    boolean wrap = media != null && !media.isBlank() && !media.trim().equalsIgnoreCase("all");
                    if (wrap) css.append("@media ").append(media.trim()).append(" {\n");
                    css.append(source).append('\n');
                    if (wrap) css.append("}\n");
                }
            }
            collect(c, css, resolver, sheets);
        }
    }
}
