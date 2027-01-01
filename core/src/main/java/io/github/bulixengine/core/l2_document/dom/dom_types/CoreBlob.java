package io.github.bulixengine.core.l2_document.dom.dom_types;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.transfer.Blob;
import io.github.bulixengine.api.transfer.BlobPropertyBag;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.jetbrains.annotations.Nullable;

/**
 * File API の {@link Blob} / {@link File} 実装（BX-361F）。バイト列は不変の防御的コピーとして保持する。
 */
public class CoreBlob implements Blob {

    private final byte[] bytes;
    private final String type;

    CoreBlob(byte[] bytes, String type) {
        this.bytes = bytes;
        this.type = normalizeType(type);
    }

    public static Blob create(@Nullable List<Object> parts, @Nullable BlobPropertyBag options) {
        boolean nativeEndings = options != null && "native".equals(options.getEndings());
        String type = options != null ? options.getType() : "";
        return new CoreBlob(assemble(parts, nativeEndings), type);
    }

    public static File createFile(@Nullable List<Object> parts, @Nullable String name, @Nullable FilePropertyBag options, long defaultLastModified) {
        boolean nativeEndings = options != null && "native".equals(options.getEndings());
        String type = options != null ? options.getType() : "";
        long lastModified = options != null ? options.getLastModified() : defaultLastModified;
        return new CoreFile(assemble(parts, nativeEndings), type, name != null ? name : "", lastModified);
    }

    /**
     * 中身を読めなかった {@link File}（OS のドラッグで渡ったファイルが消えた・権限が無いなど）。名前・種類・時刻・大きさは分かる値のままで、
     * {@code text()}・{@code bytes()} は {@code NotReadableError} で失敗する（File API §7.1。空のファイルと区別できるように。BX-374）。
     */
    public static File createUnreadableFile(String name, FilePropertyBag options, long size, Throwable cause) {
        return new UnreadableFile(options.getType(), name, options.getLastModified(), size, cause);
    }

    static byte[] assemble(@Nullable List<Object> parts, boolean nativeEndings) {
        if (parts == null || parts.isEmpty()) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String lineSep = nativeEndings ? System.lineSeparator() : null;
        for (Object part : parts) {
            if (part == null) continue;
            if (part instanceof CoreBlob b) {
                out.writeBytes(b.bytes);
            } else if (part instanceof byte[] arr) {
                out.writeBytes(arr);
            } else if (part instanceof Blob b) {
                out.writeBytes(b.bytes().toCompletableFuture().join());
            } else {
                String s = part instanceof String str ? str : String.valueOf(part);
                if (nativeEndings && !"\n".equals(lineSep)) {
                    s = s.replace("\r\n", "\n").replace('\r', '\n').replace("\n", lineSep);
                }
                out.writeBytes(s.getBytes(StandardCharsets.UTF_8));
            }
        }
        return out.toByteArray();
    }

    /** File API §3.2: 0x0020..0x007E 以外の文字があれば空文字、それ以外は ASCII 小文字化。 */
    static String normalizeType(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return "";
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x0020 || c > 0x007E) return "";
        }
        return raw.toLowerCase(Locale.ROOT);
    }

    @Override
    public long getSize() {
        return bytes.length;
    }

    @Override
    public String getType() {
        return type;
    }

    @Override
    public Blob slice() {
        return slice(0, bytes.length, "");
    }

    @Override
    public Blob slice(long start) {
        return slice(start, bytes.length, "");
    }

    @Override
    public Blob slice(long start, long end) {
        return slice(start, end, "");
    }

    @Override
    public Blob slice(long start, long end, String contentType) {
        long size = bytes.length;
        long relStart = start < 0 ? Math.max(size + start, 0) : Math.min(start, size);
        long relEnd = end < 0 ? Math.max(size + end, 0) : Math.min(end, size);
        long span = Math.max(relEnd - relStart, 0);
        byte[] sliced = span == 0 ? new byte[0] : Arrays.copyOfRange(bytes, (int) relStart, (int) (relStart + span));
        return new CoreBlob(sliced, contentType);
    }

    @Override
    public CompletionStage<String> text() {
        return CompletableFuture.completedFuture(new String(bytes, StandardCharsets.UTF_8));
    }

    @Override
    public CompletionStage<byte[]> bytes() {
        return CompletableFuture.completedFuture(bytes.clone());
    }

    private static final class UnreadableFile extends CoreFile {
        private final long size;
        private final Throwable cause;

        UnreadableFile(String type, String name, long lastModified, long size, Throwable cause) {
            super(new byte[0], type, name, lastModified);
            this.size = size;
            this.cause = cause;
        }

        @Override
        public long getSize() {
            return size;
        }

        @Override
        public Blob slice(long start, long end, String contentType) {
            return this; // 切り出しても読めない
        }

        @Override
        public CompletionStage<String> text() {
            return CompletableFuture.failedFuture(failure());
        }

        @Override
        public CompletionStage<byte[]> bytes() {
            return CompletableFuture.failedFuture(failure());
        }

        private DOMException failure() {
            DOMException e = new DOMException("File could not be read: " + getName(), "NotReadableError");
            e.initCause(cause);
            return e;
        }
    }

    /** {@link File} 実装。 */
    static class CoreFile extends CoreBlob implements File {
        private final String name;
        private final long lastModified;

        CoreFile(byte[] bytes, String type, String name, long lastModified) {
            super(bytes, type);
            this.name = name;
            this.lastModified = lastModified;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public long getLastModified() {
            return lastModified;
        }
    }
}
