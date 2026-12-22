package io.github.bulixengine.common.document;

import io.github.bulixengine.core.dom.node.DocumentSheets;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.parser.HtmlParser;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.ApiStatus;


/**
 * 文書の読み込み（HTML の解析・独自タグの展開・外部の CSS の収集）。シートを組むのは {@link SheetLoader}。
 */
@ApiStatus.Internal
public class DocumentLoader {

    public static Document parseDocument(String html, String externalCss, int rootW, int rootH) {
        HtmlParser.DocumentParse parse = startDocument(html);
        while (parse.nextScript() != null) { } // スクリプトを動かさない解析
        return finishDocument(parse.root(), externalCss, rootW, rootH);
    }

    /**
     * 文書の解析を始める（{@code script} の終わりごとに止めながら進める。M6f-3C）。組み終えた木（またはスクリプトの前までの木）は
     * {@link #finishDocument} でシートと組みにする。入力は標準の HTML としてそのまま解析する: {@code <include>} の取り込みと Markdown の
     * 前処理は M6f-5B で消した（独自の構文は {@code view.load(source, transform)} の解析前の変換だけが直す）。長さでの黙った切り捨ては
     * しない（上限は ParseLimits のトークン数・深さ）。
     */
    public static HtmlParser.DocumentParse startDocument(String html) {
        return HtmlParser.startDocument(html == null ? "" : html);
    }

    /**
     * 組んだ木（スクリプトで止めた途中の木でもよい）の独自タグを展開し、節の番号を確定し、その時点の {@code <style>}・{@code <link>} から
     * シートを作る。
     */
    public static Document finishDocument(HtmlNode htmlRoot, String externalCss, int rootW, int rootH) {
        var macros = io.github.bulixengine.core.EngineContext.current().host().tagMacros();
        io.github.bulixengine.core.dom.node.CustomTagExpander.expand(htmlRoot, macros);
        if (htmlRoot instanceof io.github.bulixengine.core.dom.node.HtmlDocument hd) {
            hd.tagMacros(macros); // 後の innerHTML・DOMParser も同じ規則で展開する（M6f-7E）
            htmlRoot.sealNodeIds(); // 展開後の木で番号を確定する
        }

        String external = externalCss != null && !externalCss.isEmpty() ? externalCss + "\n" : "";
        // 文書の木なら持ち主のシートの CSS は文書が 1 回だけ集めて控える（シートを作る元と、後から変わったシートを差し替えるときの控えが
        // 同じ値。<link> の中身を 2 回読まず、外部の CSS が無ければ写さない）。断片の木は控えを持たないので、同じ集め方で足すだけ
        if (htmlRoot instanceof io.github.bulixengine.core.dom.node.HtmlDocument hd) {
            String ownerCss = hd.ownerSheetsCss(SheetLoader.effectiveResourceTextResolver());
            String authorCss = external.isEmpty() ? ownerCss : external + ownerCss;
            return new Document(htmlRoot, SheetLoader.buildStyleSheet(authorCss, rootW, rootH), authorCss, ownerCss);
        }
        StringBuilder combinedCss = new StringBuilder(external);
        collectStyleSheets(htmlRoot, combinedCss);
        String authorCss = combinedCss.toString();
        return new Document(htmlRoot, SheetLoader.buildStyleSheet(authorCss, rootW, rootH), authorCss);
    }

    /** {@code node} の下の {@code <style>}・{@code <link>} の CSS を文書順に足す（{@link DocumentSheets#collect}。木の変化の後と同じ集め方）。 */
    public static void collectStyleSheets(HtmlNode node, StringBuilder css) {
        DocumentSheets.collect(node, css, SheetLoader.effectiveResourceTextResolver(), null);
    }
}
