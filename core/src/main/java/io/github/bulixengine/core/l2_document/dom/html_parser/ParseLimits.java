package io.github.bulixengine.core.l2_document.dom.html_parser;

/**
 * {@link HtmlParser} の資源上限（解析の資源の上限はここ 1 か所。BX-351）。文字の節・属性の値の長さは上限に持たない（標準にも Chrome にも無い。
 * 以前は属性 4,096 字・文字の節 16,384 字・{@code <style>} の中身 1 MiB で黙って切り、長い {@code data:} の画像や本文が壊れた）。
 *
 * @param maxTokens 処理するトークン数（開始タグ・終了タグ・文字列・コメントの合計）の上限
 * @param maxDepth  要素の入れ子の深さの上限。DOM API で作る木も同じ値で断る（{@code HierarchyRequestError}）
 * @param strict    true ならトークン数・深さの上限を超えた時点で {@link HtmlLimitExceededException} を投げる。
 *                  false なら超過分を捨て、警告ログを 1 回出す
 * @param maxChars  入力の文字数の上限。超えたら strict に依らず解析を断る（{@link HtmlLimitExceededException}）。途中で切ると
 *                  タグや文字の途中で欠けるので、切って読むことはしない
 */
public record ParseLimits(int maxTokens, int maxDepth, boolean strict, int maxChars) {

    /** 入力の文字数の既定の上限（32 Mi 字。UTF-16 で 64 MiB）。 */
    public static final int DEFAULT_MAX_CHARS = 1 << 25;

    /** 既定値。信頼できない入力に対する上限としては緩め、実用の大きな文書（数万行）は通す。 */
    public static final ParseLimits DEFAULT = new ParseLimits(200_000, 256, false);

    public ParseLimits {
        if (maxTokens < 1) throw new IllegalArgumentException("maxTokens must be >= 1");
        if (maxDepth < 1) throw new IllegalArgumentException("maxDepth must be >= 1");
        if (maxChars < 1) throw new IllegalArgumentException("maxChars must be >= 1");
    }

    /** 入力の文字数は既定の上限（{@link #DEFAULT_MAX_CHARS}）。 */
    public ParseLimits(int maxTokens, int maxDepth, boolean strict) {
        this(maxTokens, maxDepth, strict, DEFAULT_MAX_CHARS);
    }

    /** 入力 {@code html} が文字数の上限を超えていれば断る。 */
    void checkInput(String html) {
        if (html != null && html.length() > maxChars) {
            throw new HtmlLimitExceededException("HTML Parser: input of " + html.length() + " chars exceeds the limit (" + maxChars + ").");
        }
    }

    /** 上限を超えたことを知らせる。 */
    public static final class HtmlLimitExceededException extends RuntimeException {
        public HtmlLimitExceededException(String message) {
            super(message);
        }
    }
}
