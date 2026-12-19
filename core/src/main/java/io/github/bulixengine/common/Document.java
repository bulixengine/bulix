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
        this.root = root;
        this.sheet = sheet;
        this.authorCss = authorCss;
        syncSheet();
    }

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

    /** 採用したシートが変わり、{@link #sheet} が古くなったら true。 */
    public boolean adoptedRulesChanged() {
        return root instanceof HtmlDocument hd && hd.adoptedCss() != adoptedCss;
    }

    public String authorCss() {
        return authorCss != null ? authorCss : "";
    }

    public io.github.bulixengine.web.Document dom() {
        return root instanceof io.github.bulixengine.web.Document d ? d : null;
    }
}
