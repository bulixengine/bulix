package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.cssom.StyleSheetList;
import java.util.Iterator;
import io.github.bulixengine.api.dom.DOMException;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 1 つの文書のスタイルシートの源（CSSOM §6.1。BX-361D）: 文書の木の {@code <style>}・{@code <link rel=stylesheet>}（持ち主のシート）と、
 * Java から採用した構築されたシート（{@code adoptedStyleSheets}）。持ち主のシートは木の変化（要素の挿入・削除・中身・属性）で版を進め、
 * 描く側（{@code core.l5_host.document_loading.Document}）が版の違いを見て作者スタイルを集め直す。以前は読み込みのときに 1 回だけ集め、後から DOM に足した
 * {@code <style>} は当たらなかった。
 *
 * <p>CSS の並び（{@link #pageSheets}）は文書順に、{@code <style>} の中身（CSSOM で規則を変えたシートはその規則）と、読める {@code <link>} の
 * 中身、その後ろに採用したシートを 1 枚ずつ持つ（BX-409。以前は 1 本の字句につなぎ、{@code media} を {@code @media} で包んだので、閉じ忘れと
 * 2 枚目の {@code @import} が壊れた）。無効にしたシートと {@code type} が CSS でない {@code <style>} は入れない。
 * {@code <template>} の中は読まない。シートの写し（{@link #styleSheets}）は問われたときだけ作り、要素ごとに使い回す。</p>
 */
public final class DocumentSheets {

    private final HtmlDocument document;

    /** 採用したシート（{@code adoptedStyleSheets}。採用の順。不変の写しを差し替える）。 */
    private List<DomStyleSheet> adopted = List.of();
    /** 採用したシートの CSS（採用順。無効のシートと空のシートは入れない。不変の並びを差し替える）。 */
    private List<PageSheet> adoptedCss = List.of();

    /** 文書の CSS の並び（不変の値。中身が同じ間は同じ実体で、読み手は {@code ==} で比べてよい）と、源が変わって集め直しを待っているか。 */
    private List<PageSheet> pageSheets = List.of();
    private boolean stale = true;
    /** {@code document.styleSheets} の一覧（問われたときに作る）と、今の木の並び（木が変わると捨てる）。 */
    private @Nullable StyleSheetList list;
    private @Nullable List<CSSStyleSheet> ordered;
    /** 持ち主の要素ごとのシート（CSSOM で問われたときに作る）と、作ったときの中身。 */
    private final Map<HtmlNode, Owned> owned = new IdentityHashMap<>();

    private record Owned(DomStyleSheet sheet, String source) {}

    DocumentSheets(HtmlDocument document) {
        this.document = document;
    }

    // ---- 採用したシート ----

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
        List<PageSheet> css = new ArrayList<>(adopted.size());
        for (DomStyleSheet sheet : adopted) if (!sheet.cssText().isEmpty()) css.add(PageSheet.of(sheet.cssText()));
        if (css.equals(adoptedCss)) return;
        adoptedCss = List.copyOf(css);
        stale = true;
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
        for (HtmlNode c : subtree.children()) if (c.nodeType == NodeType.ELEMENT && containsOwner(c)) return true;
        return false;
    }

    /** 変わった節 {@code n}（属性・中身・子の並び）が持ち主のシートに効くなら、次に問われたときに集め直す。 */
    void nodeChanged(HtmlNode n) {
        if (isOwner(n) || n.nodeType == NodeType.TEXT && n.parent() != null && "style".equals(n.parent().tag)) ownerChanged();
    }

    void ownerChanged() {
        stale = true;
        ordered = null;
        document.sheetSourcesChanged();
    }

    /**
     * 今の文書の CSS の並び（文書順の持ち主のシート、その後ろに採用したシート。中身が変わらない間は同じ参照）。{@code resolver} は {@code <link>} の
     * 中身を読む。
     */
    List<PageSheet> pageSheets(@Nullable Function<String, String> resolver) {
        if (stale) {
            List<PageSheet> now = new ArrayList<>();
            collect(document, now, resolver);
            now.addAll(adoptedCss);
            if (!now.equals(pageSheets)) pageSheets = List.copyOf(now);
            stale = false;
        }
        return pageSheets;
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

    /**
     * 持ち主の要素 {@code el} のシート（{@code HTMLStyleElement#sheet}）。接続していない・シートを持たない要素は null。{@code <link>} の中身は文書を
     * 持つビューの資源から読む（ビューに入っていない文書の {@code <link>} はシートを持たない）。
     */
    @Nullable
    CSSStyleSheet sheetOf(HtmlNode el) {
        if (!el.isConnected() || !isOwner(el)) return null;
        String source = source(el, document.owner().resourceText());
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
        for (HtmlNode c : n.children()) {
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
            return el.getTextContent(); // 末尾の改行も字句（閉じていない文字列は、改行で切れると宣言ごと無効になる）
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

    /** {@code root} の下の持ち主のシートを文書順に {@code out} へ足す（CSSOM で規則を変えたシートはその規則。無効のシートは入れない）。 */
    private void collect(HtmlNode root, List<PageSheet> out, @Nullable Function<String, String> resolver) {
        for (HtmlNode c : root.children()) {
            if (c.nodeType != NodeType.ELEMENT || "template".equals(c.tag)) continue;
            if (isOwner(c) && !c.hasAttribute("disabled")) {
                String source = source(c, resolver);
                Owned o = source != null ? owned.get(c) : null;
                if (o != null && o.sheet().isDisabled()) source = null;
                else if (o != null && o.source().equals(source) && o.sheet().modified()) source = o.sheet().cssText();
                if (source != null && !source.isBlank()) {
                    String media = c.getAttribute("media");
                    boolean always = media == null || media.isBlank() || media.trim().equalsIgnoreCase("all");
                    out.add(new PageSheet(c, "link".equals(c.tag) ? c.getAttribute("href") : null, always ? null : media.trim(), source));
                }
            }
            collect(c, out, resolver);
        }
    }
}
