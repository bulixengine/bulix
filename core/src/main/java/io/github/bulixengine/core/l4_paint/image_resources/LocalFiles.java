package io.github.bulixengine.core.l4_paint.image_resources;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 画像の {@code src} をローカルのファイルとして読むときの線引き（BX-263 ⑥・決定 BO）。ホストが基準のディレクトリを渡したときだけ読み、
 * 読めるのはその下の通常ファイルで、{@link ImageFetcher#MAX_BYTES} 以下のものだけ。{@code ..} とシンボリックリンクで基準の外へ
 * 出るものは読まない。
 */
final class LocalFiles {

    private LocalFiles() {}

    /** 基準のディレクトリの実パス（シンボリックリンクを解いた形）。 */
    static Path root(Path directory) {
        try {
            Path real = directory.toRealPath();
            if (!Files.isDirectory(real)) throw new IllegalArgumentException("not a directory: " + directory);
            return real;
        } catch (IOException e) {
            throw new IllegalArgumentException("not a directory: " + directory, e);
        }
    }

    /**
     * {@code src}（{@code file:}・絶対パス・{@code root} からの相対パス）を読んでよいファイルにする。{@code root} が null・
     * 基準の外・通常ファイルでない・大きすぎるときは null。パスとして読めない名前は {@link RuntimeException}（呼び出し側が「無い」と覚える）。
     */
    static Path resolve(Path root, String src) throws IOException {
        Path real = resolveMedia(root, src);
        return real != null && Files.size(real) <= ImageFetcher.MAX_BYTES ? real : null;
    }

    /**
     * {@code src} が {@code file:} 以外の URL のスキーム（{@code item:diamond}・{@code avatar:bob} ほか。英字で始まり英数字と {@code + - .}、
     * 2 文字以上。1 文字は Windows の駆動の名前）で始まるか。そういう名前はファイルの名前として読まない（BX-363B。拡張が登録していない
     * スキームの URL が、POSIX では {@code item:diamond} という名前のファイルへ届いていた）。
     */
    static boolean hasForeignScheme(String src) {
        int colon = src.indexOf(':');
        if (colon < 2) return false;
        for (int i = 0; i < colon; i++) {
            char c = src.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (i > 0 && ((c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.'));
            if (!ok) return false;
        }
        return !src.regionMatches(true, 0, "file:", 0, 5);
    }

    /**
     * {@link #resolve} と同じ線引きで、大きさの上限を置かない（動画。分離器が塊で読むので丸ごと読まない）。
     */
    static Path resolveMedia(Path root, String src) throws IOException {
        if (root == null || hasForeignScheme(src)) return null;
        Path p = src.regionMatches(true, 0, "file:", 0, 5) ? Path.of(URI.create(src)) : Path.of(src);
        p = p.isAbsolute() ? p : root.resolve(p);
        if (!Files.isRegularFile(p)) return null;
        Path real = p.toRealPath(); // .. とシンボリックリンクを解いた実パスで、基準の下かを見る
        return real.startsWith(root) ? real : null;
    }
}
