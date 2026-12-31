package io.github.bulixengine.internal;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.MediaResource;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.media.VideoDecoder;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * {@link BulixEngine} の裏でエンジンとビューを作る実装の口（起動用の橋。{@link java.util.ServiceLoader} で実装へつなぐ）。公開の型は実装の
 * パッケージを参照しないので、実装（エンジン本体）がこれを提供する。利用者が直接触ることは無い。モジュールの外へ出さない接続用の
 * パッケージ {@code internal} に置く（BX-367D。公開の型の本体だけが参照し、署名には出さない。参照してよい組は {@code PublicApiLeakTest} の表）。
 */
@ApiStatus.Internal
public interface EnginePlatform {

    /** エンジンを作る（{@code owner} は {@link View#engine} が返す公開の型）。 */
    EngineInstance createEngine(EngineSpec spec, BulixEngine owner);

    /**
     * {@link View.Builder#openWindow(java.util.function.Consumer)} の実体: エンジン {@code engine} に {@code spec} のビューを作って窓に出し、
     * 最初の文書の後・初めて描く前・入力の前に論理の側で {@code setup} を 1 度呼び、窓を閉じるまで戻らない（BX-365I）。
     */
    void openWindow(EngineInstance engine, ViewSpec spec, java.util.function.Consumer<? super View> setup);

    /** 公式の Markdown の変換（{@link io.github.bulixengine.host.DocumentTransform#markdown()}）。 */
    String markdownToHtml(String markdown);

    /** 拡張 {@code extensions} の独自要素を展開する {@code DOMParser}（{@link BulixEngine#newDOMParser}）。 */
    io.github.bulixengine.web.DOMParser newDOMParser(List<io.github.bulixengine.extension.Extension> extensions);

    /** 公式の 3D 拡張（{@link io.github.bulixengine.host.OfficialExtensions#scene3d}。呼ぶたびに新しいもの）。 */
    io.github.bulixengine.extension.Extension scene3dExtension();

    /** {@link HttpFetcher#create} の実体（エンジンの取得と同じ実装）。 */
    HttpFetcher httpFetcher(NetworkPolicy policy);

    /** {@link io.github.bulixengine.host.OfficialDecoders#osVideo} の実体（{@code resources} が null なら、ホストの資源の動画を開かない）。 */
    VideoDecoder osVideoDecoder(io.github.bulixengine.platform.media.NativeCall nativeCall, HttpFetcher http, java.util.function.LongSupplier maxBytes,
                                java.util.function.@Nullable Function<String, @Nullable MediaResource> resources);

    /** {@link BulixEngine#preloadSystemFonts} の実体（プロセスに 1 つの書体の目録を裏で読み始める。2 度目からは何もしない）。 */
    void preloadSystemFonts();

    /** {@link BulixEngine#prewarm} の実体（プロセスで 1 回。戻り値は温めの終わり）。 */
    java.util.concurrent.CompletableFuture<Void> prewarm();
}
