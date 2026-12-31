package io.github.bulixengine.core.l1_base.media.os_decoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 動画と音の見本（{@code core/src/test/resources/media}。ffmpeg で作った 160×90・2 秒。{@code dev} だけに置き、配布用の枝に入れない）。
 * {@code :core} とデスクトップのモジュールの試験が、リポジトリ直下を作業ディレクトリにして同じ見本を読む。
 */
public final class MediaSamples {
    private MediaSamples() {}

    /** 見本の置き場。 */
    public static Path path(String name) {
        return Path.of("core/src/test/resources/media", name);
    }

    public static byte[] bytes(String name) throws IOException {
        Path p = path(name);
        if (!Files.isRegularFile(p)) throw new IOException("見本が無い: " + p.toAbsolutePath());
        return Files.readAllBytes(p);
    }
}
