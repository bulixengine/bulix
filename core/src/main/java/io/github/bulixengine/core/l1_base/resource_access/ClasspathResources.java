package io.github.bulixengine.core.l1_base.resource_access;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.Function;

/**
 * ビューがクラスパスの資源（{@code classpath:}・先頭が {@code /} の URL・{@code ns:path} の {@code /assets/<ns>/<path>}）を探す範囲
 * （BX-367F。事前レビュー B4）。
 *
 * <p>名前のあるモジュールの {@code Class#getResourceAsStream} は自分のモジュールの中しか探さないので、エンジンを名前のあるモジュール
 * （モジュールパス・NeoForge の jarJar）に載せると、利用者の JAR の資源が見えなくなっていた。探す順は次の 2 つで、どちらの載せ方でも同じ:</p>
 * <ol>
 *   <li>エンジン自身の資源（エンジンのモジュール。クラスパスではエンジンを読んだクラスローダー）。</li>
 *   <li>ビューの資源の口（{@code View.Builder#classpathResources}。渡さなければビューを作ったスレッドの文脈のクラスローダー
 *       〈無ければシステムのクラスローダー〉の {@link ClassLoader#getResourceAsStream}）。</li>
 * </ol>
 * 不変の値で、ビューの読み手が作るときに 1 度受け取る（プロセスに 1 つの状態を持たない）。
 */
public final class ClasspathResources {

    /** エンジン自身の資源だけを探す（内部の文脈・試験の既定）。 */
    public static final ClasspathResources ENGINE_ONLY = new ClasspathResources(null);

    private final Function<String, InputStream> opener;

    private ClasspathResources(Function<String, InputStream> opener) {
        this.opener = opener;
    }

    /**
     * エンジン自身の資源の後に {@code opener}（絶対の名前〈先頭が {@code /}〉を受けて開いた流れか null を返す）を探す。{@code opener} が null なら
     * エンジン自身の資源だけ。
     */
    public static ClasspathResources of(Function<String, InputStream> opener) {
        return opener == null ? ENGINE_ONLY : new ClasspathResources(opener);
    }

    /**
     * 資源 {@code name}（先頭が {@code /} の絶対の名前。{@link ResourceUrls#classpathResource} の結果）を開く。無ければ null。
     * {@code ..} を含む名前は開かない（クラスローダーによっては外へ出られる）。
     */
    public InputStream open(String name) {
        if (name == null || name.length() < 2 || name.charAt(0) != '/' || hasDotSegment(name)) return null;
        InputStream in = ClasspathResources.class.getResourceAsStream(name);
        if (in != null || opener == null) return in;
        return opener.apply(name);
    }

    /** 資源 {@code name} の全体（{@code max} バイトを越えるものは読まない）。無ければ null。 */
    public byte[] read(String name, int max) throws IOException {
        try (InputStream in = open(name)) {
            if (in == null) return null;
            byte[] bytes = in.readNBytes(max + 1);
            return bytes.length > max ? null : bytes;
        }
    }

    /** 資源 {@code name} の頭 {@code n} バイト。無ければ null。 */
    public byte[] head(String name, int n) throws IOException {
        try (InputStream in = open(name)) {
            return in == null ? null : in.readNBytes(n);
        }
    }

    private static boolean hasDotSegment(String name) {
        for (String segment : name.split("/", -1)) {
            if (segment.equals("..")) return true;
        }
        return false;
    }
}
