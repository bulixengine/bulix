package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

/**
 * WHATWG DOM Standard の {@link Text} インターフェースを実装したクラス。
 */
public class HtmlText extends HtmlNode implements Text {

    public HtmlText(String data) {
        super(NodeType.TEXT, "#text");
        this.text = data == null ? "" : isShortWhitespace(data) ? data.intern() : data;
    }

    /**
     * 要素の間の改行と字下げ（{@code "\n    "}）は文書の中・セッションの間で同じ文字列が大量に繰り返されるので、
     * 1 つを共有する（BX-136②: 空白の節 1 つあたり文字列と配列の約 53 バイト）。
     */
    private static boolean isShortWhitespace(String s) {
        int n = s.length();
        if (n == 0 || n > 64) return false;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c != ' ' && c != '\n' && c != '\t' && c != '\r') return false;
        }
        return true;
    }

    @Override protected HtmlNode emptyCopy() { return new HtmlText(text); }

    @Override
    public String getData() {
        return text;
    }

    @Override
    public void setData(String data) {
        NodeText.replaceData(this, 0, text.length(), data);
    }

    @Override
    public int getLength() {
        return text.length();
    }

    @Override
    public Text splitText(int offset) {
        if (offset < 0 || offset > text.length()) {
            throw new DOMException("Index out of bounds in splitText.", "IndexSizeError");
        }
        HtmlText rest = new HtmlText(text.substring(offset));
        rest.ownerDocument = ownerDocument;
        if (parent != null) {
            parent.insertBefore(rest, getNextSibling());
            if (ownerDocument != null) ownerDocument.positions().split(this, offset, rest);
        }
        NodeText.replaceData(this, offset, text.length() - offset, "");
        return rest;
    }

    /** 利用者の編集の {@link #replaceData}: 消す文字の分だけ、文字の印は縮む（頁が消したのなら、印は何も指さなくなる）。 */
    public void edit(int at, int count, String s) {
        taken(at, at + count);
        replaceData(at, count, s);
    }

    /** 利用者の編集が、{@code [from, to)} の文字をこれから替える（同じ文字に替わるなら、書き直しは起きない）。 */
    public void taken(int from, int to) {
        if (ownerDocument != null) ownerDocument.positions().taken(this, from, to);
    }

    /** 利用者の編集が、この節の {@code start} から後ろの文字を、節 {@code to} の {@code at} から後ろへ移す（移した先にはもう書いてある。文字の印が付いて移る）。 */
    public void moved(int start, HtmlText to, int at) {
        if (ownerDocument != null) ownerDocument.positions().moved(this, start, to, at);
    }

    /** この節の文字を全て、前の節 {@code to} の {@code at} から後ろへまとめた（この節は、この後で外す）。範囲と文字の印は、同じ文字を指したまま。 */
    public void joined(HtmlText to, int at) {
        if (ownerDocument != null) ownerDocument.positions().joined(this, to, at);
    }

    @Override
    public String substringData(int offset, int count) {
        return NodeText.substringData(this, offset, count);
    }

    @Override
    public void appendData(String data) {
        NodeText.replaceData(this, text.length(), 0, data);
    }

    @Override
    public void insertData(int offset, String data) {
        NodeText.replaceData(this, offset, 0, data);
    }

    @Override
    public void deleteData(int offset, int count) {
        NodeText.replaceData(this, offset, count, "");
    }

    @Override
    public void replaceData(int offset, int count, String data) {
        NodeText.replaceData(this, offset, count, data);
    }

    @Override
    public void remove() {
        super.remove();
    }

    @Nullable
    @Override
    public io.github.bulixengine.api.dom.Element getPreviousElementSibling() {
        return TreeOps.siblingElement(this, -1);
    }

    @Nullable
    @Override
    public io.github.bulixengine.api.dom.Element getNextElementSibling() {
        return TreeOps.siblingElement(this, 1);
    }

    @Override
    public String getWholeText() {
        if (parent == null) return text;
        int i = indexInParent();
        int start = i;
        while (start > 0 && parent.children.get(start - 1) instanceof HtmlText) start--;
        StringBuilder sb = new StringBuilder();
        for (int k = start; k < parent.children.size() && parent.children.get(k) instanceof HtmlText t; k++) sb.append(t.text);
        return sb.toString();
    }
}
