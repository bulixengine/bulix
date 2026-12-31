package io.github.bulixengine.core.l5_host.document_loading;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_object.PageSheet;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;


/**
 * 文書の読み込み（HTML の解析・独自タグの展開）。シートを組むのは {@link SheetLoader}。
 */
@ApiStatus.Internal
public class DocumentLoader {

    public static Document parseDocument(String html, String externalCss, int rootW, int rootH) {
        HtmlParser.DocumentParse parse = startDocument(html);
        while (parse.nextScript() != null) { } // スクリプトを動かさない解析
        expand(parse.root());
        Document doc = new Document(parse.root(), externalCss == null || externalCss.isEmpty() ? List.of() : List.of(PageSheet.of(externalCss)));
        doc.rebuildSheet(rootW, rootH, 1f);
        return doc;
    }

    /**
     * 文書の解析を始める（{@code script} の終わりごとに止めながら進める。BX-361C）。組み終えた木（またはスクリプトの前までの木）は
     * {@link #finishDocument} で文書にする。入力は標準の HTML としてそのまま解析する: {@code <include>} の取り込みと Markdown の
     * 前処理は BX-363B で消した（独自の構文は {@code view.load(source, transform)} の解析前の変換だけが直す）。長さでの黙った切り捨ては
     * しない（上限は ParseLimits のトークン数・深さ）。
     */
    public static HtmlParser.DocumentParse startDocument(String html) {
        return HtmlParser.startDocument(html == null ? "" : html);
    }

    /**
     * 組んだ木（スクリプトで止めた途中の木でもよい）の独自タグを展開し、節の番号を確定して、文書にする。シートは、文書をビューに入れるときに
     * ビューの大きさで作る（{@link Document#rebuildSheet}。以前はここでも作り、すぐに作り直していた）。
     */
    static Document finishDocument(HtmlNode htmlRoot) {
        expand(htmlRoot);
        return new Document(htmlRoot);
    }

    private static void expand(HtmlNode htmlRoot) {
        var macros = io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().host().document().vocabulary().tagMacros();
        io.github.bulixengine.core.l2_document.dom.document_object.CustomTagExpander.expand(htmlRoot, macros);
        if (htmlRoot instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd) {
            hd.tagMacros(macros); // 後の innerHTML・DOMParser も同じ規則で展開する（BX-365E）
            htmlRoot.sealNodeIds(); // 展開後の木で番号を確定する
        }
    }
}
