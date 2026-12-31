package io.github.bulixengine.core.l2_document.dom.dom_types;

import java.util.Locale;
import java.util.Set;

/**
 * 空要素（閉じタグを持たない要素）の定義。HTML の標準の空要素（HTML §13.1.2）だけの不変の表で、解析と直列化が同じ表を引く。独自の
 * 空要素は持たない: 独自の要素の自己終了の印 {@code <x-a/>} は標準の解析どおり無視される（BX-363B。以前はホストが空要素を足せた）。
 */
public final class VoidElements {
    private VoidElements() {}

    /** HTML の標準の空要素。 */
    public static final Set<String> TAGS = Set.of(
            "area", "base", "basefont", "bgsound", "br", "col", "embed", "frame", "hr", "img", "input",
            "keygen", "link", "meta", "param", "source", "track", "wbr"
    );

    /** 標準の空要素か。 */
    public static boolean isVoid(String tagName) {
        return tagName != null && TAGS.contains(tagName.toLowerCase(Locale.ROOT));
    }
}
