package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.DOMParser;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@link DOMParser} の実装（HTML §8.5.1）。ビューに属さない文書を作り、文書の解析と同じ順で独自要素を展開して節の番号を確定する
 * （{@code DocumentLoader#finishDocument} の木の部分。シートは作らない）。展開の規則 {@code tagMacros} は文書に控え、後の
 * {@code innerHTML}・{@code outerHTML} も同じ規則で展開する（BX-365E。MOD のサーバーが公開の DOM で文書を持つための口）。
 */
public final class InertDocumentParser implements DOMParser {

    private static final Set<String> XML_TYPES = Set.of("text/xml", "application/xml", "application/xhtml+xml", "image/svg+xml");

    private final Map<String, TagMacro> tagMacros;

    public InertDocumentParser(Map<String, TagMacro> tagMacros) {
        this.tagMacros = Map.copyOf(tagMacros);
    }

    @Override
    public Document parseFromString(String string, String type) {
        Objects.requireNonNull(type, "type");
        if (XML_TYPES.contains(type)) {
            throw new DOMException("XML の文書の解析は扱わない: " + type, "NotSupportedError", DOMException.NOT_SUPPORTED_ERR);
        }
        if (!"text/html".equals(type)) throw new IllegalArgumentException("DOMParserSupportedType でない: " + type);
        HtmlNode root = NodeServices.get().parseDocument(string == null ? "" : string);
        if (!(root instanceof HtmlDocument doc)) throw new IllegalStateException("文書の解析が文書を返さなかった");
        CustomTagExpander.expand(doc, tagMacros);
        doc.tagMacros(tagMacros);
        doc.sealNodeIds();
        return doc;
    }
}
