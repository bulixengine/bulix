package io.github.bulixengine.web;

import io.github.bulixengine.api.dom.Document;
import org.jetbrains.annotations.ApiStatus;

/**
 * 文書 1 つの {@code Window}（HTML の Window に当たる。計画書 PUBLIC_API_DESIGN の M6f-2 の最小の受け口）。ビューの {@code load} のたびに
 * 新しい Window と文書に替わり、前の Window は前の文書を指したまま残る（前の文書へ向けた遅れた知らせは届かない）。
 * タイマー・{@code requestAnimationFrame}・寸法・スクロール・イベントは M6f-3A でここへ足す。
 *
 * <p>論理の側（ビューの {@code post} の中、または呼び手方式の呼び手）だけから使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface Window {

    /** この Window の文書。 */
    Document getDocument();
}
