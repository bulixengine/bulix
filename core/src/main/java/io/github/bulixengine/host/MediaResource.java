package io.github.bulixengine.host;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * ホストが読む動画・音の中身 1 つ（{@link OfficialDecoders#osVideo(io.github.bulixengine.platform.media.NativeCall, HttpFetcher,
 * java.util.function.LongSupplier, java.util.function.Function)} に渡す。BX-404）。圧縮された JAR の中の動画も、メモリにもディスクにも写さずに流せる:
 *
 * <pre>{@code
 * VideoDecoder decoder = OfficialDecoders.osVideo(nativeCall, http, maxBytes, name -> {
 *     URL found = MyMod.class.getResource("/assets/" + name.replace(':', '/'));
 *     return found == null ? null : found::openStream;
 * });
 * }</pre>
 *
 * <p>先頭からしか読めない流れでは、先の位置へは読み捨てて進み、後ろへは {@link #open} をもう 1 度呼ぶ。普通の MP4・WebM・MP3 で呼ばれるのは、開くときに
 * 1〜2 回と、繰り返すたびに 1 回ほど。位置を指して読めるなら {@link #openChannel} で渡すと、読み捨てが無くなる。</p>
 *
 * <p>エンジンは、描画と論理のスレッドの外で 1 度に 1 つのスレッドから呼び、受け取った流れと口を必ず閉じる（同じ中身を 2 つの要素が再生すれば、
 * 要素ごとに開く）。</p>
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface MediaResource {

    /** 中身を先頭から読む新しい流れ。呼ぶたびに、同じ中身を返す。前の流れがまだ開いていることがある（2 本まで）。 */
    InputStream open() throws IOException;

    /** 中身を位置を指して読む新しい口（{@code size()} が中身の長さ）。無ければ null で、{@link #open} を使う。 */
    default @Nullable SeekableByteChannel openChannel() throws IOException {
        return null;
    }

    /** ローカルのファイル {@code file}。 */
    static MediaResource file(Path file) {
        Objects.requireNonNull(file, "file");
        return new MediaResource() {
            @Override
            public InputStream open() throws IOException {
                return Files.newInputStream(file);
            }

            @Override
            public SeekableByteChannel openChannel() throws IOException {
                return Files.newByteChannel(file);
            }
        };
    }
}
