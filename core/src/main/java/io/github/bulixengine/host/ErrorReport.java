package io.github.bulixengine.host;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 利用者のコード（リスナー・タイマー・観測者・拡張の描き手など）が投げた例外の報告（HTML §8.1.4.3 report the exception）。
 * {@link View.Builder#onError} へ 1 度ずつ届く。例外を投げた呼び出しだけが終わり、ほかのリスナーとページは続く。
 *
 * <p>項目は後の版で増えることがある（作るのは {@link #of}）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class ErrorReport {
    /** 例外を投げた利用者のコードの種類。後の版で増えることがある（{@code switch} には {@code default} を置く）。 */
    public enum Source {
        /** イベントのリスナー（{@link ErrorReport#detail} はイベントの種類。例 {@code click}）。 */
        EVENT_LISTENER,
        /** {@code setTimeout}・{@code setInterval}。 */
        TIMER,
        /** {@code requestAnimationFrame}。 */
        ANIMATION_FRAME,
        /** {@code queueMicrotask}。 */
        MICROTASK,
        /** 観測者（{@link ErrorReport#detail} は {@code MutationObserver}・{@code ResizeObserver}・{@code IntersectionObserver}）。 */
        OBSERVER,
        /** 拡張の要素・属性の振る舞い（{@link ErrorReport#detail} は要素のタグ、属性の振る舞いなら {@code data-} の属性の名前）。 */
        BEHAVIOR,
        /** {@code <script>}（{@link ErrorReport#detail} は {@code src}。文書の中のスクリプトは空）。 */
        SCRIPT,
        /** 拡張の要素の描き手・ホストが描く書体（{@link ErrorReport#detail} は要素のタグ・書体の名前。毎フレーム呼ぶので、描き手ごとに最初の 1 度だけ届く）。 */
        RENDERER,
        /** 状態の束縛と購読（{@link ErrorReport#detail} は鍵。鍵ごとに最初の 1 度だけ届く）。 */
        STATE,
        /** ビューの作業スレッドで動いた、ほかの仕事（寿命の知らせなど。呼び手へ投げ直せないもの）。 */
        TASK
    }

    private final Source source;
    private final String detail;
    private final Throwable error;

    private ErrorReport(Source source, String detail, Throwable error) {
        this.source = Objects.requireNonNull(source, "source");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.error = Objects.requireNonNull(error, "error");
    }

    /** 報告を 1 つ作る（エンジンが作る。受け手の試験でも使える）。 */
    public static ErrorReport of(Source source, String detail, Throwable error) {
        return new ErrorReport(source, detail, error);
    }

    /** 例外を投げたコードの種類。 */
    public Source source() {
        return source;
    }

    /** 種類の中の名前（{@link Source} の各項目。無ければ空）。 */
    public String detail() {
        return detail;
    }

    /** 投げられた例外。 */
    public Throwable error() {
        return error;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ErrorReport r && source == r.source && detail.equals(r.detail) && error.equals(r.error);
    }

    @Override
    public int hashCode() {
        return Objects.hash(source, detail, error);
    }

    @Override
    public String toString() {
        return "ErrorReport[" + source + (detail.isEmpty() ? "" : " " + detail) + ": " + error + "]";
    }
}
