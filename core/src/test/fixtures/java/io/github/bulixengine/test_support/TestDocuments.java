package io.github.bulixengine.test_support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 試験・計測・比較の道具が入力に使う実文書（showcase・voidwave・machine_ui ほか）の置き場。
 *
 * <p>MOD の同梱の文書を写したもので、:core の試験は MOD のファイルを読まない（計画書 BX-339・決定 DL）。MOD の側で文書を直しても
 * :core のゴールデンと計測は動かない。直すなら両方を直す。MOD の試験はクラスパスの {@link #CLASSPATH_DIR} から読む。</p>
 */
public final class TestDocuments {
    /** リポジトリ直下からの置き場（比較の道具 {@code core/src/benchmark/other_engines/*.js} も同じ場所を読む）。 */
    public static final Path DIR = Path.of("core/src/test/fixtures/resources/documents");
    /** 共有の部品（{@code core/src/test/fixtures}）のクラスパスの上の置き場。 */
    public static final String CLASSPATH_DIR = "/documents/";

    private TestDocuments() { }

    public static Path path(String name) {
        return DIR.resolve(name);
    }

    /** 本文（改行は LF にそろえる）。 */
    public static String read(String name) throws IOException {
        return Files.readString(path(name), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
