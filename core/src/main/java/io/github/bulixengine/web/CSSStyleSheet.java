package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/**
 * スタイルシート（CSSOM §6.1.2 CSSStyleSheet）。今は {@link Window#newCSSStyleSheet} で作る構築されたシートだけで、
 * {@link Document#setAdoptedStyleSheets} で文書の作者スタイルの末尾に採用する。採用している文書は、規則の挿入・削除・
 * {@link #replaceSync}・{@link #setDisabled} を次のフレームで反映する。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CSSStyleSheet {

    /** 規則の並び（{@code cssRules}。生きた並び）。 */
    CSSRuleList getCssRules();

    /**
     * 規則 1 つを {@code index} の位置に入れる（{@code insertRule(rule, index)}）。
     *
     * @return 入れた位置
     * @throws DOMException 1 つの規則として読めない（{@code SyntaxError}）・位置が範囲外（{@code IndexSizeError}）
     */
    int insertRule(String rule, int index);

    /** 先頭に入れる（{@code insertRule(rule)}。{@code index} の既定は 0）。 */
    default int insertRule(String rule) {
        return insertRule(rule, 0);
    }

    /** @throws DOMException 位置が範囲外（{@code IndexSizeError}） */
    void deleteRule(int index);

    /** 全ての規則を {@code text} を読んだ規則に替える（{@code replaceSync}。{@code @import} は無視する）。 */
    void replaceSync(String text);

    /** 無効なシートは採用していても効かない（{@code disabled}）。 */
    boolean isDisabled();

    void setDisabled(boolean disabled);
}
