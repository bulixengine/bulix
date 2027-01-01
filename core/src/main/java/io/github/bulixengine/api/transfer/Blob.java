package io.github.bulixengine.api.transfer;

import java.util.concurrent.CompletionStage;
import org.jetbrains.annotations.ApiStatus;

/** 不変の生のバイト列（File API §3 Interface Blob。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Blob {

    /** バイト数（{@code size}）。 */
    long getSize();

    /** 正規化された MIME 型（{@code type}。小文字 ASCII、不正・省略時は空文字）。 */
    String getType();

    /** 全体を切り出した新しい {@link Blob}（{@code slice()}）。 */
    Blob slice();

    /** {@code start} から末尾までを切り出した新しい {@link Blob}。 */
    Blob slice(long start);

    /** {@code start} から {@code end}（排他）までを切り出した新しい {@link Blob}。 */
    Blob slice(long start, long end);

    /** {@code start} から {@code end}（排他）までを指定 MIME 型で切り出した新しい {@link Blob}。 */
    Blob slice(long start, long end, String contentType);

    /** UTF-8 の文字列として読む（{@code text()}）。 */
    CompletionStage<String> text();

    /** バイト列の写しとして読む（{@code bytes()}）。 */
    CompletionStage<byte[]> bytes();
}
