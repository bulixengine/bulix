package io.github.bulixengine.platform.window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * OS との間のドラッグ＆ドロップで運ぶファイル 1 つ（M6f-3G）。
 *
 * <p>保護段階（{@code dragenter} / {@code dragover}）では名前・MIME 型・更新時刻だけを使い、
 * 中身（{@link #readBytes()}）は受け入れられた {@code drop} の直前まで読まない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class DragFile {
    private final String name;
    private final String mimeType;
    private final long modifiedMillis;
    private final @Nullable Path path;
    private final Supplier<byte[]> content;

    private DragFile(String name, String mimeType, long modifiedMillis, @Nullable Path path, Supplier<byte[]> content) {
        this.name = Objects.requireNonNull(name, "name");
        this.mimeType = mimeType != null ? mimeType.toLowerCase(Locale.ROOT) : "";
        this.modifiedMillis = modifiedMillis;
        this.path = path;
        this.content = Objects.requireNonNull(content, "content");
    }

    /** ファイルシステムの {@link Path} から遅延読み取りのファイルを作る。 */
    public static DragFile ofPath(Path path) {
        Objects.requireNonNull(path, "path");
        Path fileName = path.getFileName();
        String name = fileName != null ? fileName.toString() : path.toString();
        String mime = probeMime(path, name);
        long modified = readModifiedMillis(path);
        return new DragFile(name, mime, modified, path, () -> readPathBytes(path));
    }

    /** すでにメモリにあるバイト列から作る（防御的コピー）。 */
    public static DragFile ofBytes(String name, String mimeType, long modifiedMillis, byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        byte[] copy = bytes.clone();
        return new DragFile(name, mimeType, modifiedMillis, null, () -> copy.clone());
    }

    /** 遅延供給から作る（パス無し）。 */
    public static DragFile ofSupplier(String name, String mimeType, long modifiedMillis, Supplier<byte[]> content) {
        return new DragFile(name, mimeType, modifiedMillis, null, content);
    }

    /** 遅延供給と元のパスから作る（OS へドラッグするときにパスが要る経路向け）。 */
    public static DragFile ofSupplier(String name, String mimeType, long modifiedMillis, @Nullable Path path, Supplier<byte[]> content) {
        return new DragFile(name, mimeType, modifiedMillis, path, content);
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

    /** 元のファイルパス（メモリ上のファイルは {@code null}）。 */
    @Nullable
    public Path path() {
        return path;
    }

    /** 中身のバイト列を読む（受け入れられた {@code drop} のときだけ呼ぶ。失敗時は空配列）。 */
    public byte[] readBytes() {
        byte[] bytes = content.get();
        return bytes != null ? bytes : new byte[0];
    }

    private static byte[] readPathBytes(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            return new byte[0];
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
