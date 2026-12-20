package io.github.bulixengine.common;

import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public class Document {
    public HtmlNode root;
    public StyleSheet sheet;
    public String authorCss;

    public Document(HtmlNode root, StyleSheet sheet, String authorCss) {
        this(root, sheet, authorCss, root instanceof HtmlDocument hd ? hd.ownerSheetsCss(DocumentLoader.effectiveResourceTextResolver()) : "");
    }

    /** {@code ownerCss} は {@code authorCss} の末尾にある、文書が集めた持ち主のシートの CSS（{@link HtmlDocument#ownerSheetsCss} が返した値そのもの）。 */
    Document(HtmlNode root, StyleSheet sheet, String authorCss, String ownerCss) {
        this.root = root;
        this.sheet = sheet;
        this.authorCss = authorCss;
        this.ownerCss = ownerCss;
        syncSheet();
    }

    /**
     * {@link #authorCss} の末尾の、文書の {@code <style>}・{@code <link>} から集めた部分（{@link HtmlDocument#ownerSheetsCss} の値。{@code ==}
     * で比べる）。木が変わって集め直した値が違えば、この部分だけを替える（前にある部分はホストが渡した CSS。M6f-3D）。
     */
    private String ownerCss = "";

    /** {@link #sheet} を文書の木（インライン svg の描画が読む）へ反映する。シートを差し替えたら呼ぶ。 */
    public void syncSheet() {
        if (root instanceof HtmlDocument hd) hd.authorSheet = sheet;
    }

    /** {@link #sheet} を作ったときに取り込んだ採用規則の CSS（{@link HtmlDocument#adoptedCss()} の値。{@code ==} で比べる）。 */
    private String adoptedCss = "";

    /** シートを作る元の CSS: 読み込んだ作者スタイル＋文書が採用したシート（{@code adoptedStyleSheets}。{@link HtmlDocument#adoptedCss()}）。 */
    String effectiveCss() {
        String base = authorCss != null ? authorCss : "";
        if (!(root instanceof HtmlDocument hd)) return base;
        String adopted = adoptedCss = hd.adoptedCss();
        return adopted.isEmpty() ? base : base + "\n" + adopted;
    }

    /** シートを作り直す（読み込んだ作者スタイル＋Java から採用した規則。{@code dppx} は解像度のメディア特性）。 */
    public void rebuildSheet(int width, int height, float dppx) {
        sheet = new UiDocumentCompiler().buildStyleSheet(effectiveCss(), width, height);
        sheet.updateMediaEnvironment(sheet.mediaEnvironment().withResolution(dppx));
        syncSheet();
    }

    /** 採用したシートか文書の {@code <style>}・{@code <link>} が変わり、{@link #sheet} が古くなったら true。 */
    public boolean sheetSourcesChanged() {
        return root instanceof HtmlDocument hd && (hd.adoptedCss() != adoptedCss || hd.ownerSheetsCss(DocumentLoader.effectiveResourceTextResolver()) != ownerCss);
    }

    /**
     * 変わったシートの源を取り込んでシートを作り直す（{@link #sheetSourcesChanged} のとき。文書の {@code <style>}・{@code <link>} の部分は集め直して
     * {@link #authorCss} の末尾を替える）。CSS が変わらなければ作り直さず false。
     */
    public boolean refreshSheetSources(int width, int height, float dppx) {
        if (!(root instanceof HtmlDocument hd)) return false;
        String before = authorCss();
        String now = hd.ownerSheetsCss(DocumentLoader.effectiveResourceTextResolver());
        if (now != ownerCss) {
            if (!now.equals(ownerCss)) {
                String base = before.endsWith(ownerCss) ? before.substring(0, before.length() - ownerCss.length()) : before;
                authorCss = base + now;
            }
            ownerCss = now;
        }
        if (authorCss().equals(before) && hd.adoptedCss() == adoptedCss) return false;
        rebuildSheet(width, height, dppx);
        return true;
    }

    public String authorCss() {
        return authorCss != null ? authorCss : "";
    }

    public io.github.bulixengine.web.Document dom() {
        return root instanceof io.github.bulixengine.web.Document d ? d : null;
    }
}
