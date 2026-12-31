package io.github.bulixengine.platform.window;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalLong;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * OS との間のドラッグ＆ドロップで運ぶファイル 1 つ（BX-361G）。
 *
 * <p>保護段階（{@code dragenter} / {@code dragover}）では名前・MIME 型・更新時刻だけを使い、
 * 中身（{@link #openStream}・{@link #readBytes}）は受け入れられた {@code drop} の直前まで読まない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class DragFile {

    /** 中身を開く口（読むたびに新しい流れを返す。どのスレッドからも呼ばれうる）。 */
    @FunctionalInterface
    public interface Source {
        InputStream open() throws IOException;
    }

    private final String name;
    private final String mimeType;
    private final long modifiedMillis;
    private final long size;
    private final @Nullable Path path;
    private final Source source;

    private DragFile(String name, String mimeType, long modifiedMillis, long size, @Nullable Path path, Source source) {
        this.name = Objects.requireNonNull(name, "name");
        this.mimeType = mimeType != null ? mimeType.toLowerCase(Locale.ROOT) : "";
        this.modifiedMillis = modifiedMillis;
        this.size = size;
        this.path = path;
        this.source = Objects.requireNonNull(source, "source");
    }

    /** ファイルシステムの {@link Path} から遅延読み取りのファイルを作る（名前・種類・更新時刻・大きさは今の値）。 */
    public static DragFile ofPath(Path path) {
        Objects.requireNonNull(path, "path");
        Path fileName = path.getFileName();
        String name = fileName != null ? fileName.toString() : path.toString();
        return new DragFile(name, probeMime(path, name), readModifiedMillis(path), readSize(path), path, () -> Files.newInputStream(path));
    }

    /** すでにメモリにあるバイト列から作る（防御的コピー）。 */
    public static DragFile ofBytes(String name, String mimeType, long modifiedMillis, byte[] bytes) {
        byte[] copy = Objects.requireNonNull(bytes, "bytes").clone();
        return new DragFile(name, mimeType, modifiedMillis, copy.length, null, () -> new ByteArrayInputStream(copy));
    }

    /** 要るときに {@code source} を開いて読むファイル（種類・更新時刻・大きさ・パスは無し。{@link #mimeType(String)} ほかで足す）。 */
    public static DragFile of(String name, Source source) {
        return new DragFile(name, "", 0, -1, null, source);
    }

    /** MIME 型だけを替えたもの。 */
    public DragFile mimeType(String mimeType) {
        return new DragFile(name, mimeType, modifiedMillis, size, path, source);
    }

    /** 最終更新時刻（UNIX エポックからのミリ秒）だけを替えたもの。 */
    public DragFile modifiedMillis(long modifiedMillis) {
        return new DragFile(name, mimeType, modifiedMillis, size, path, source);
    }

    /** 大きさ（バイト）だけを替えたもの。 */
    public DragFile size(long bytes) {
        if (bytes < 0) throw new IllegalArgumentException("size must be >= 0: " + bytes);
        return new DragFile(name, mimeType, modifiedMillis, bytes, path, source);
    }

    /** 元のファイルのパスだけを替えたもの（OS へドラッグするときにパスが要る経路が使う）。 */
    public DragFile path(@Nullable Path path) {
        return new DragFile(name, mimeType, modifiedMillis, size, path, source);
    }

    /** パスを含まないファイル名。 */
    public String name() {
        return name;
    }

    /** 小文字化した MIME 型（不明なら空文字）。 */
    public String mimeType() {
        return mimeType;
    }

    /** 最終更新時刻（UNIX エポックからのミリ秒。不明なら 0）。 */
    public long modifiedMillis() {
        return modifiedMillis;
    }

    /** 中身の大きさ（バイト。読まずに分かるときだけ。大きすぎるファイルを読む前に断るのに使う）。 */
    public OptionalLong size() {
        return size < 0 ? OptionalLong.empty() : OptionalLong.of(size);
    }

    /** 元のファイルパス（メモリ上のファイルは {@code null}）。 */
    @Nullable
    public Path path() {
        return path;
    }

    /**
     * 中身を少しずつ読む流れを開く（受け入れられた {@code drop} のときだけ呼ぶ。閉じるのは呼び手）。
     *
     * @throws IOException 開けない（消えた・権限が無い）
     */
    public InputStream openStream() throws IOException {
        return source.open();
    }

    /**
     * 中身のバイト列を全て読む（受け入れられた {@code drop} のときだけ呼ぶ）。
     *
     * @throws IOException 読めない（空のファイルなら空の配列で、失敗とは区別できる）
     */
    public byte[] readBytes() throws IOException {
        try (InputStream in = source.open()) {
            return in.readAllBytes();
        }
    }

    private static long readSize(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return -1;
        }
    }

    private static long readModifiedMillis(Path path) {
        try {
            FileTime ft = Files.getLastModifiedTime(path);
            return ft.toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private static String probeMime(Path path, String name) {
        try {
            String probed = Files.probeContentType(path);
            if (probed != null && !probed.isBlank()) return probed.toLowerCase(Locale.ROOT);
        } catch (IOException | SecurityException ignored) {
            // 拡張子表へ落ちる
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return switch (ext) {
            case "txt", "log" -> "text/plain";
            case "html", "htm" -> "text/html";
            case "css" -> "text/css";
            case "js", "mjs" -> "text/javascript";
            case "json" -> "application/json";
            case "xml" -> "application/xml";
            case "csv" -> "text/csv";
            case "md" -> "text/markdown";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "svg" -> "image/svg+xml";
            case "pdf" -> "application/pdf";
            case "zip" -> "application/zip";
            default -> "";
        };
    }
}
