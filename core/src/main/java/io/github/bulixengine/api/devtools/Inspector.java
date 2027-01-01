package io.github.bulixengine.api.devtools;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.api_bridge.InspectableView;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つのビューの診断（BX-362C）: 要素に掛かった規則と勝った宣言・箱と包含ブロックと断片・層と変換とクリップ、段ごとの時間、
 * 組み直した量、資源の使用量を、求めたときだけ読み出す。診断を使わない間は何も走査せず、ビューを起こさない（段の時間は
 * {@link #profile} で入れたときだけ測る）。
 *
 * <pre>{@code
 * Inspector in = Inspector.of(view);
 * in.element(handle).ifPresent(e -> System.out.println(e.selector() + " " + e.declarations().get("color")));
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface Inspector {

    /** {@code view} の診断。Bulix の作ったビューでなければ {@link IllegalArgumentException}。 */
    static Inspector of(View view) {
        Objects.requireNonNull(view, "view");
        if (view instanceof InspectableView v) return v.inspector();
        throw new IllegalArgumentException("Bulix のビューではない: " + view.getClass().getName());
    }

    /**
     * 要素の診断（論理の側から呼ぶ。ワーカー方式は {@code view.post(window -> …)} の中）。規則は今の状態（ホバー・フォーカス・容器）で
     * 照らし直し、箱は最後に確定したフレームの値。前の世代・外した要素・箱の無い要素（{@code display: none}）なら空。他のビューの
     * ハンドルは {@link IllegalArgumentException}。
     */
    Optional<ElementReport> element(ElementHandle element);

    /** 段ごとの時間を測るか（既定は測らない。どのスレッドからでも）。止めても集計は残る。 */
    void profile(boolean on);

    /** 測った段ごとの時間（標本のある段だけ。段の順）。 */
    List<StageTime> stages();

    /** 段ごとの時間の集計を消す。 */
    void resetStages();

    /** 確定したフレームの数と、これまでに組み直した量。 */
    FrameWork work();

    /** 資源の使用量（{@code BulixEngine#budget} の予算に数える値）。 */
    ResourceUsage resources();
}
