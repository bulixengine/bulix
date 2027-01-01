package io.github.bulixengine.api.accessibility;

import io.github.bulixengine.api.frame.ElementHandle;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** 読み上げの木が変わったことの知らせ（{@link ViewAccessibility#onUpdate}。計画書 BX-222A）。変わらない値で、利用者は実装しない。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AccessibilityUpdate {

    /** 変わった後の木。 */
    AccessibilityTree tree();

    /**
     * 頼まれなくても読む文（{@code aria-live}・{@code role=alert}・{@code role=status}・{@code <output>} の中で増えたか変わった文字。文書の順）。無ければ空。
     */
    List<Announcement> announcements();

    /** 頼まれなくても読む文 1 つ。 */
    @ApiStatus.AvailableSince("2.0")
    @ApiStatus.NonExtendable
    interface Announcement {

        /** 読む文。 */
        String text();

        /** 今読んでいる文を止めて、すぐ読むか。 */
        AccessibilityNode.Live live();

        /** 文の変わった所の要素（{@code aria-live} などの付いた要素）。 */
        ElementHandle element();
    }
}
