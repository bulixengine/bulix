package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;

import io.github.bulixengine.core.l1_base.resource_access.DataUri;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code @font-face} の {@code src} を読む、Minecraft に依存しない {@link FontFaceRules.FontReader}。
 * ローカルのファイル・{@code file:}・{@code classpath:}・{@code data:}・{@code http(s)://} を引く。
 *
 * <p>{@code http(s)} は {@link SafeHttpClient}（SSRF 対策付き）で背景スレッドで取得し、取れるまでは null を返す
 * （描画をブロックしない）。取れたら {@link #consumeLoaded()} が true を返すので、呼び出し側は
 * {@link FontFaceRules#reloadOutlineFonts()} で登録し直して描き直す。取得結果は覚える。相対パスは
 * {@link #setBase} の文書の場所からの相対にする。
 */
public final class FontSources implements FontFaceRules.FontReader {

    /** 書体 1 つの上限。 */
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final int MAX_ENTRIES = 64;
    private static final byte[] PENDING = new byte[0];
    private static final byte[] FAILED = new byte[0];

    private final SafeHttpClient http;
    private final Map<String, byte[]> remote = new ConcurrentHashMap<>();
    private final AtomicBoolean loaded = new AtomicBoolean();
    /** 書体が届くたびに（取得のスレッドで）呼ぶ口（眠っている窓を起こす。BX-338）。 */
    private volatile Runnable onLoaded = () -> { };
    private final java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger();
    private volatile String base = "";
    /** 取得のスレッド（初めて要るときに作る。{@link #closed} と同じ錠の中で読み書きする）。 */
    private ExecutorService pool;
    /** 閉じた（以後は取得を始めず、始まっていない取得は失敗で終える）。 */
    private volatile boolean closed;

    /** @param http http(s) の取得に使うクライアント。null なら http は引かない */
    public FontSources(SafeHttpClient http) {
        this.http = http;
    }

    /**
     * 相対パスの基準になる文書の場所（ファイルのパス・{@code file:}・{@code http(s)} の URL）。空なら作業ディレクトリ。
     */
    public FontSources setBase(String documentLocation) {
        this.base = documentLocation == null ? "" : documentLocation;
        return this;
    }

    /** 背景の取得が 1 件でも終わっていたら true（呼ぶと戻る）。 */
    public boolean consumeLoaded() {
        return loaded.getAndSet(false);
    }

    /** 取れた書体があって、まだ {@link #consumeLoaded} で受けていないか（読むだけ）。 */
    public boolean hasLoaded() {
        return loaded.get();
    }

    /** 書体が届くたびに（取得のスレッドで）{@code listener} を呼ぶ（BX-338。null で外す）。 */
    public void onLoaded(Runnable listener) {
        onLoaded = listener != null ? listener : () -> { };
    }

    /** 取得中の件数。 */
    public int pending() {
        return inFlight.get();
    }

    /** 取得を止める: まだ始まっていない取得は失敗で終え、取得のスレッドを止める。以後は、済んでいる書体だけを答える。2 度目からは何もしない。 */
    public synchronized void close() {
        closed = true;
        if (pool != null) for (Runnable waiting : pool.shutdownNow()) waiting.run();
    }

    /** {@code data:} の URL だけを読む読み手（ファイル・HTTP を読まない。読み手を持たないホストの面の既定。BX-337）。 */
    public static FontFaceRules.FontReader dataUrls() {
        return source -> {
            if (source == null) return null;
            String src = source.trim();
            return DataUri.is(src) ? DataUri.decode(src, MAX_BYTES) : null;
        };
    }

    @Override
    public byte[] read(String source) throws IOException {
        if (source == null || source.isBlank()) return null;
        String src = source.trim();
        if (DataUri.is(src)) return DataUri.decode(src, MAX_BYTES); // 復号の前に長さで断る（BX-263 ⑤）
        if (ResourceUrls.isClasspath(src)) return readClasspath(src.substring("classpath:".length()));
        String resolved = resolve(src);
        if (resolved == null) return null;
        if (ResourceUrls.isHttp(resolved)) return readHttp(resolved);
        Path path = resolved.startsWith("file:") ? Path.of(URI.create(resolved)) : Path.of(resolved);
        if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) return null;
        return Files.readAllBytes(path);
    }

    /** ローカルのファイルならそのパス（上限以内の通常ファイルだけ）。それ以外（data: / classpath: / http）は null。 */
    @Override
    public Path locate(String source) throws IOException {
        if (source == null || source.isBlank()) return null;
        String src = source.trim();
        if (DataUri.is(src) || ResourceUrls.isClasspath(src)) return null;
        String resolved = resolve(src);
        if (resolved == null || ResourceUrls.isHttp(resolved)) return null;
        Path path = resolved.startsWith("file:") ? Path.of(URI.create(resolved)) : Path.of(resolved);
        return Files.isRegularFile(path) && Files.size(path) <= MAX_BYTES ? path : null;
    }

    /** {@code src} を絶対の場所にする。絶対でなければ基準からの相対。 */
    String resolve(String src) {
        if (ResourceUrls.isHttp(src) || src.startsWith("file:")) return src;
        // C:\fonts\a.ttf のようなドライブ付きの絶対パスは、スキームではない
        boolean drive = src.length() > 2 && Character.isLetter(src.charAt(0)) && src.charAt(1) == ':'
                && (src.charAt(2) == '\\' || src.charAt(2) == '/');
        if (!drive && src.indexOf(':') > 0) return null; // ns:path（Minecraft のリソース）などは別の読み手の役目
        if (drive || src.startsWith("/") || base.isEmpty()) {
            return src;
        }
        if (ResourceUrls.isHttp(base)) {
            return URI.create(base).resolve(src.replace(" ", "%20")).toString();
        }
        Path b = base.startsWith("file:") ? Path.of(URI.create(base)) : Path.of(base);
        Path dir = Files.isDirectory(b) ? b : b.toAbsolutePath().getParent();
        return dir == null ? src : dir.resolve(src).normalize().toString();
    }

    private static byte[] readClasspath(String path) throws IOException {
        try (InputStream in = FontSources.class.getResourceAsStream(path.startsWith("/") ? path : "/" + path)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private byte[] readHttp(String url) {
        if (http == null) return null;
        byte[] hit = remote.get(url);
        if (hit == FAILED || hit == PENDING) return null;
        if (hit != null) return hit;
        if (remote.size() >= MAX_ENTRIES) return null;
        synchronized (this) {
            if (closed || remote.putIfAbsent(url, PENDING) != null) return null;
            if (pool == null) {
                pool = Executors.newFixedThreadPool(2, r -> {
                    Thread t = new Thread(r, "bulix-font-fetch");
                    t.setDaemon(true);
                    return t;
                });
            }
            inFlight.incrementAndGet();
            pool.execute(() -> {
                byte[] result = FAILED;
                try {
                    if (!closed) result = http.fetchBytes(url, MAX_BYTES);
                    if (result == null || result.length == 0) result = FAILED;
                } catch (IOException | RuntimeException e) {
                    // 取れない書体は使わない（FAILED のまま）
                } finally {
                    remote.put(url, result);
                    loaded.set(true);
                    inFlight.decrementAndGet();
                    onLoaded.run();
                }
            });
        }
        return null;
    }
}
