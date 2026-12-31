package io.github.bulixengine.core.l2_document.dom.dom_types;

import io.github.bulixengine.host.ErrorReport;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 利用者のコードが投げた例外の、1 つのビューの受け口（BX-373。{@code View.Builder#onError}。受け手が無ければログ）。例外を受け止める所は全てここを通す。
 * どのスレッドからも呼べる（描き手の例外は描画の側から届く）。1 つのビューの部品は全て同じ受け口を持ち、ビューを閉じ終えると受け手を手放す
 * （{@link #close}。受け口を持ち続ける文書や部品から、利用者の受け手へは届かない。BX-382）。
 */
public final class UserErrors {
    private static final Logger LOGGER = LoggerFactory.getLogger(UserErrors.class);
    /** 受け手の無い受け口（ビューに付いていない文書・道具）。 */
    public static final UserErrors LOG = new UserErrors(null);

    private volatile @Nullable Consumer<? super ErrorReport> handler;

    private UserErrors(@Nullable Consumer<? super ErrorReport> handler) {
        this.handler = handler;
    }

    /** {@code handler} へ渡す受け口（{@code null} ならログ）。 */
    public static UserErrors to(@Nullable Consumer<? super ErrorReport> handler) {
        return handler == null ? LOG : new UserErrors(handler);
    }

    /** 受け手を手放す。以後の例外はログに残す。 */
    public void close() {
        handler = null;
    }

    /** 例外 {@code error} を 1 度報告する。受け手が投げても呼び手へは投げない（両方をログに残す）。 */
    public void report(ErrorReport.Source source, String detail, Throwable error) {
        Consumer<? super ErrorReport> h = handler;
        if (h != null) {
            try {
                h.accept(ErrorReport.of(source, detail, error));
                return;
            } catch (RuntimeException e) {
                LOGGER.error("例外の報告の受け手（onError）が例外を投げた", e);
            }
        }
        LOGGER.error("利用者のコードが例外を投げた（{} {}）", source, detail, error);
    }
}
