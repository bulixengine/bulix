package io.github.bulixengine.host;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * ホストが自分で行う取得の口（画像・動画の範囲取得・配布物のダウンロード。PUBLIC_API_DESIGN の M6f-7G-4）。{@link #create} はエンジンの取得と
 * 同じ守り方の実装を返す: 解決した全てのアドレスを {@link NetworkPolicy} で確かめてからそのアドレスへ直に繋ぎ（確かめた後に DNS を引き直さない）、
 * TLS は元のホスト名で証明書を確かめ、転送（リダイレクト。5 段まで）は自分で追って 1 段ごとに同じ確かめをやり直し、本文は上限で打ち切る。
 *
 * <p>どのスレッドから呼んでもよい（呼んだスレッドで取得を待つ）。描画と論理のスレッドからは呼ばない。試験や独自の通信路のために自分で実装してもよい。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface HttpFetcher {

    /** {@code policy} に従う取得の口（規則は取得のたびに読む）。 */
    static HttpFetcher create(NetworkPolicy policy) {
        return BulixEngine.platform().httpFetcher(java.util.Objects.requireNonNull(policy, "policy"));
    }

    /** URL の形・許すホスト・解決したアドレスを確かめる（取得はしない）。外部を許さない・形が悪い・確かめに失敗すれば false。 */
    boolean isUrlAllowed(String url);

    /** 本文を最大 {@code maxBytes} バイトまでメモリへ取る（画像・SVG など小さな資源）。越えたら {@link IOException}。 */
    byte[] fetchBytes(String url, long maxBytes) throws IOException;

    /**
     * 規則の許すホストの代わりに、完全に一致するホストの集合 {@code trustedHosts} だけを許して取る（利用者が有効にした公式の配布元から取るとき。
     * 集合はコードの定数にし、設定から受けない）。転送の先も集合で確かめる。
     */
    byte[] fetchBytesFromTrustedHosts(String url, long maxBytes, Set<String> trustedHosts) throws IOException;

    /** {@link #fetchBytesFromTrustedHosts} の、本文をファイル {@code target} へ流して書く版（上書きする）。 */
    void downloadFromTrustedHosts(String url, long maxBytes, Set<String> trustedHosts, Path target) throws IOException;

    /**
     * 本文をメモリに持たずに流す（動画の範囲取得）。{@code rangeHeader}（例 {@code bytes=0-}）はそのまま上流へ送り、416 を含む応答の頭と本文を
     * {@code consumer} へ渡す。上流が Range を無視して 200 を返したときの切り出しは呼び手が行う。転送を解いた最終の URL は短い間覚え、同じ URL の
     * 次の範囲では転送を辿り直さない（覚えた先も規則で確かめ直す）。
     */
    void streamRange(String url, long maxBytes, @Nullable String rangeHeader, StreamConsumer consumer) throws IOException;

    /** {@link #streamRange} の応答の頭（範囲の応答をそのまま返せるよう、要る値だけ）。 */
    record StreamHead(int status, long contentLength, @Nullable String contentRange, @Nullable String contentType,
                      @Nullable String acceptRanges) {}

    /** {@link #streamRange} の本文の受け手。{@code body} は戻った後に閉じる。 */
    @FunctionalInterface
    interface StreamConsumer {
        void accept(StreamHead head, InputStream body) throws IOException;
    }
}
