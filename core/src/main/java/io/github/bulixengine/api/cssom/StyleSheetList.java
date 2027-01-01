package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 文書のシートの並び（CSSOM §6.1.4 StyleSheetList。{@link io.github.bulixengine.api.dom.Document#getStyleSheets Document#getStyleSheets}）。生きた一覧で、DOM に足した・外した {@code <style>}・
 * {@code <link>} がすぐ並びに出る。文書ごとに同じ一覧を返す。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface StyleSheetList extends Iterable<CSSStyleSheet> {

    int getLength();

    /** 添字 {@code index} のシート（範囲の外なら null）。 */
    @Nullable
    CSSStyleSheet item(int index);
}
