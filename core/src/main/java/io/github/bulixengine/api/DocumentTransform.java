package io.github.bulixengine.api;

import io.github.bulixengine.api_bridge.EnginePlatform;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 解析の前に、独自の構文で書いた文書を標準の HTML へ直す変換（{@code view.load(source, transform)} だけが使う）。通常の
 * {@code view.load(html)}・{@code innerHTML}・断片の解析は独自の構文を解かない: 独自の空要素・属性の別名・Markdown・取り込みのタグは、
 * この変換で標準の HTML（独自要素は開始と終了のタグの組）にしてから渡す。
 *
 * <p>変換はビューの論理の側で 1 回呼ばれる。例外を投げるか {@code null} を返すと、ビューは今の文書を保ち、
 * {@code ViewLifecycleListener#onLoadFailed} へ知らせる。</p>
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface DocumentTransform {

    /** {@code source} を標準の HTML にする。 */
    String toHtml(String source);

    /** この変換の後に {@code next} を掛ける。 */
    default DocumentTransform andThen(DocumentTransform next) {
        Objects.requireNonNull(next, "next");
        return source -> {
            String html = toHtml(source);
            if (html == null) throw new IllegalStateException("変換が null を返した");
            return next.toHtml(html);
        };
    }

    /**
     * 公式の Markdown の変換: {@code source} 全体を Markdown（CommonMark と GitHub の表・取り消し線・タスクの一覧・注記）として、標準の要素
     * （{@code h1}〜{@code h6}・{@code p}・{@code ul}/{@code ol}・{@code table}・{@code pre}/{@code code}・{@code blockquote}・{@code img}・
     * {@code a}）の断片にする。画像の参照先（{@code ![](item:…)}）は文書の画像と同じ解決の口を通る。
     */
    static DocumentTransform markdown() {
        EnginePlatform platform = BulixEngine.platform();
        return source -> platform.markdownToHtml(source == null ? "" : source);
    }
}
