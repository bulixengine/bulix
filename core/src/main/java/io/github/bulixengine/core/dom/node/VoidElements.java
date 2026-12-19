package io.github.bulixengine.core.dom.node;

import java.util.Locale;
import java.util.Set;

/**
 * 空要素（閉じタグを持たない要素）の定義。標準の空要素（HTML §13.1.2）は不変の表で、ホストの独自の空要素は面ごとの文脈の語彙
 * （{@link HostVocabulary#voidElements}。解析器が解析の初めに 1 回引く）が持つ。以前はクラスパスの宣言（ServiceLoader）とテストの登録を
 * プロセスに 1 つの可変の表に持っていた（M6f-5A で消した）。
 */
public final class VoidElements {
    private VoidElements() {}

    /** HTML の標準の空要素。 */
    public static final Set<String> TAGS = Set.of(
            "area", "base", "basefont", "bgsound", "br", "col", "embed", "frame", "hr", "img", "input",
            "keygen", "link", "meta", "param", "source", "track", "wbr"
    );

    /** 標準の空要素か（直列化が使う。HTML の直列化は標準の空要素だけ閉じタグを省く）。 */
    public static boolean isVoid(String tagName) {
        return tagName != null && TAGS.contains(tagName.toLowerCase(Locale.ROOT));
    }

    /** 標準の空要素か、文脈が持ち込んだ空要素 {@code host}（小文字）か（解析器が使う）。 */
    public static boolean isVoid(String tagName, Set<String> host) {
        if (tagName == null) return false;
        String t = tagName.toLowerCase(Locale.ROOT);
        return TAGS.contains(t) || (!host.isEmpty() && host.contains(t));
    }
}
