package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Text;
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
     * 1 つを共有する（A16②: 空白の節 1 つあたり文字列と配列の約 53 バイト）。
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

    @Override
    public String getData() {
        return text;
    }

    @Override
    public void setData(String data) {
        CharacterDataOps.replaceData(this, 0, text.length(), data);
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
        String secondHalf = text.substring(offset);
        String oldVal = this.text;
        this.text = text.substring(0, offset);
        MutationObserverManager.queueCharacterData(this, oldVal);
        DocumentLink.nodeChanged(this, null);

        HtmlText newText = new HtmlText(secondHalf);
        newText.ownerDocument = this.ownerDocument;
        if (ownerDocument != null) ownerDocument.rangesSplitText(this, offset, newText);
        if (this.parent != null) {
            this.parent.insertBefore(newText, this.getNextSibling());
        }
        return newText;
    }

    @Override
    public String substringData(int offset, int count) {
        return CharacterDataOps.substringData(this, offset, count);
    }

    @Override
    public void appendData(String data) {
        CharacterDataOps.replaceData(this, text.length(), 0, data);
    }

    @Override
    public void insertData(int offset, String data) {
        CharacterDataOps.replaceData(this, offset, 0, data);
    }

    @Override
    public void deleteData(int offset, int count) {
        CharacterDataOps.replaceData(this, offset, count, "");
    }

    @Override
    public void replaceData(int offset, int count, String data) {
        CharacterDataOps.replaceData(this, offset, count, data);
    }

    @Override
    public void remove() {
        super.remove();
    }

    @Nullable
    @Override
    public io.github.bulixengine.web.Element getPreviousElementSibling() {
        return TreeOps.siblingElement(this, -1);
    }

    @Nullable
    @Override
    public io.github.bulixengine.web.Element getNextElementSibling() {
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
