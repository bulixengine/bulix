package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/**
 * Parses a string of HTML into a new, inert {@link Document} (HTML §8.5.1 DOMParser).
 *
 * <p>作った文書はビューに属さず、描かれず、スクリプトを動かさない（{@code <script>} は要素として残る）。読み書きは公開の DOM で行い、
 * どのスレッドから触ってもよいが、1 つの文書を同時に 2 つのスレッドから触らない。独自要素（拡張の {@code ElementSpec#expand}）は
 * 作った側の拡張で展開し、後の {@code innerHTML}・{@code outerHTML} も同じ規則で展開する。{@link Window#newDOMParser} はそのビューの
 * 拡張、{@code BulixEngine#newDOMParser} はエンジンの既定の拡張を使う（BX-365E）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DOMParser {

    /**
     * {@code string} を {@code type} の文書として解析する（{@code parseFromString(string, type)}）。受けるのは {@code "text/html"}
     * だけで、XML の種別（{@code text/xml}・{@code application/xml}・{@code application/xhtml+xml}・{@code image/svg+xml}）は
     * {@code NotSupportedError}、それ以外は {@code TypeError} に当たる {@link IllegalArgumentException}。
     */
    Document parseFromString(String string, String type);
}
