package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l1_base.resource_access.DataUri;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageHeader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 取得を待たずに読める画像のファイルの読み手（値。何も覚えない）: {@code data:}・クラスパスの資源・基準のディレクトリの下のファイル
 * （{@link LocalFiles} の線引き）。
 *
 * @param root      ローカルのファイルを読む基準のディレクトリ（実パス）。null なら読まない
 * @param classpath クラスパスの資源を探す範囲（BX-367F）
 */
public record ImageFiles(Path root, ClasspathResources classpath) {
    /** {@code data:} とエンジンのクラスパスの資源だけを読む。 */
    public static final ImageFiles DEFAULT = new ImageFiles(null, ClasspathResources.ENGINE_ONLY);

    /** {@code directory}（null 可）の下のファイルも読む。ディレクトリでなければ {@link IllegalArgumentException}。 */
    static ImageFiles under(Path directory, ClasspathResources classpath) {
        return new ImageFiles(directory == null ? null : LocalFiles.root(directory), classpath);
    }

    /** {@code src} の中身。無ければ null、パスとして読めない名前は {@link RuntimeException}。 */
    byte[] read(String src) throws IOException {
        if (DataUri.is(src)) return DataUri.decode(src, ImageFetcher.MAX_BYTES); // 復号の前に長さで断る（BX-263 ⑤）
        String resource = ResourceUrls.classpathResource(src);
        if (resource != null) {
            byte[] bytes = classpath.read(resource, ImageFetcher.MAX_BYTES);
            if (bytes != null) return bytes;
            // Linux / macOS の絶対パス（/tmp/a.gif など）も "/" で始まるので、リソースが無ければ実ファイルとして読む（基準の下だけ）
            if (ResourceUrls.isClasspath(src)) return null;
        }
        Path path = LocalFiles.resolve(root, src);
        return path == null ? null : Files.readAllBytes(path);
    }

    /** 固有の画素数（{@link ImageProvider#intrinsicSize} の形）。頭だけを読み、画素は復号しない。分からなければ null。 */
    public int[] size(String src) {
        try {
            byte[] head = head(src);
            return ImageProvider.withOrientation(ImageHeader.size(head), ExifOrientation.of(head));
        } catch (IOException | RuntimeException e) {
            return null; // パスとして読めない名前・読めないファイル
        }
    }

    /** {@code src} の頭（{@link ImageHeader#HEAD_BYTES} まで。{@code data:} は全体）。読めなければ null。 */
    private byte[] head(String src) throws IOException {
        if (DataUri.is(src)) return DataUri.decode(src, ImageFetcher.MAX_BYTES);
        String resource = ResourceUrls.classpathResource(src);
        if (resource != null) {
            byte[] head = classpath.head(resource, ImageHeader.HEAD_BYTES);
            if (head != null) return head;
            if (ResourceUrls.isClasspath(src)) return null;
        }
        Path path = LocalFiles.resolve(root, src);
        if (path == null) return null;
        try (InputStream in = Files.newInputStream(path)) {
            return in.readNBytes(ImageHeader.HEAD_BYTES);
        }
    }

    /** 動画のファイル {@code src} の {@code file:} の URI（基準の下の実在のファイルだけ）。読めなければ null。 */
    String videoUri(String src) {
        try {
            Path real = LocalFiles.resolveMedia(root, src);
            return real == null ? null : real.toUri().toString();
        } catch (IOException | RuntimeException e) {
            return null; // パスとして読めない名前
        }
    }
}
