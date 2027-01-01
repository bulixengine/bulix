package io.github.bulixengine.api.accessibility;

import io.github.bulixengine.api.frame.ElementHandle;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 頁の読み上げの木の、ある時の写し（{@link ViewAccessibility#tree}。計画書 BX-222A）。DOM と ARIA から作り、読むものだけを持つ: 描かない要素・
 * {@code aria-hidden}・{@code inert}・モーダルの外は無く、役割も名前も無い入れ物（{@code div} など）は、子を親へ上げて省く。
 *
 * <p>作った後は変わらないので、どのスレッドへ渡して読んでもよい。中身の同じ木は {@code equals} で等しい。利用者は実装しない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AccessibilityTree {

    /** 根（役割は {@link AccessibilityRole#DOCUMENT}、名前は文書の題）。 */
    AccessibilityNode root();

    /**
     * 今読むべき節: フォーカスのある節か、その {@code aria-activedescendant} が指す節（一覧の中の、選びかけの項目など）。フォーカスが無ければ空。
     */
    Optional<AccessibilityNode> focused();

    /** 要素の節（木に出ない要素・木を作った後の要素・前の文書の要素なら空。文字の節は返さない）。 */
    Optional<AccessibilityNode> node(ElementHandle element);

    /** 木を作った文書の世代（{@link ElementHandle#documentGeneration} と同じ数え方）。 */
    long documentGeneration();
}
