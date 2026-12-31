package io.github.bulixengine.core.l1_base.media.os_decoder;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 圧縮した JAR に入れた動画と音（MOD の JAR・資源パックの形。BX-404）。項目は先頭からしか読めない。開いた流れと閉じた流れを数え、閉じ忘れと
 * 2 度目の閉じる呼び出しを見つける。
 */
public final class PackedMedia {
    private final Path jar;
    public final AtomicInteger opened = new AtomicInteger(), open = new AtomicInteger(), mostOpen = new AtomicInteger();

    public PackedMedia(Path jar, Map<String, byte[]> files) throws IOException {
        this.jar = jar;
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.setLevel(Deflater.BEST_COMPRESSION);
            for (Map.Entry<String, byte[]> f : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(f.getKey()));
                zip.write(f.getValue());
                zip.closeEntry();
            }
        }
    }

    /** 項目 {@code name} を先頭から読む新しい流れ。 */
    public InputStream open(String name) throws IOException {
        URLConnection c = URI.create("jar:" + jar.toUri() + "!/" + name).toURL().openConnection();
        c.setUseCaches(false);
        InputStream in = c.getInputStream();
        opened.incrementAndGet();
        mostOpen.accumulateAndGet(open.incrementAndGet(), Math::max);
        return new FilterInputStream(in) {
            private boolean closed;

            @Override
            public void close() throws IOException {
                if (closed) throw new AssertionError("流れを 2 度閉じた: " + name);
                closed = true;
                open.decrementAndGet();
                super.close();
            }
        };
    }
}
