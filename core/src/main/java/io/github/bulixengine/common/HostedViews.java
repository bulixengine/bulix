package io.github.bulixengine.common;

import io.github.bulixengine.core.diag.StageProfiler;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.PreparedFrame;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.model.HostContent;
import io.github.bulixengine.core.paint.resource.HostTextures;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Element;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * MOD の画面のセッションを公開の {@link View} にした後に残る、エンジンの内部への橋（PUBLIC_API_DESIGN の M6f-7C。<b>7D で消す</b>）。
 *
 * <p>MOD のセッションは {@code BulixEngine#createView()} で作る公開のビューで、寸法・描画先・入力・当たり・重ね描きは公開の口だけを使う。
 * 公開の口がまだ無いもの（文書の宣言的な束縛・インラインの動作名・宣言した転送・テンプレート変数・サーバーの木の取り込み・MOD の書体・
 * 画像の読み方とホストが描く中身〈品物・ビットマップ書体の文字〉・計測器）は 7D の範囲で、ここの {@link Hooks} と静的な操作に集める。
 * フックは公開の拡張の口で 1 つのビューにだけ渡し（{@link #extension}。{@code services().provide}）、プロセスに 1 つの状態を持たない。
 * {@link EngineView} は MOD に見せない。</p>
 */
@ApiStatus.Internal
public final class HostedViews {

    private HostedViews() {}

    /**
     * MOD のビューのフック（7D の範囲）。既定は全て何もしない。描画の側のものは描画のスレッド、それ以外は論理の側で呼ぶ。
     */
    public interface Hooks {
        /** 書体の解決（null ならビューの既定）。ビューを作るときに 1 度だけ読む。 */
        default @Nullable FontResolver fonts() { return null; }

        /** 画像の読み方（null ならビューの既定）。ビューを作るときに 1 度だけ読む。 */
        default @Nullable ImageProvider images() { return null; }

        /** ホストが描く中身（GPU の描画器だけが読む。null なら無し）。描画器を作るたびに読む。 */
        default @Nullable HostTextures hostTextures() { return null; }

        /**
         * 描画の側: 描画器 {@code backend}（細かさ {@code dpr}）が描く前に、ホストが描く中身 {@code contents} を用意する。返した同期（GL の
         * {@code GLsync}。無ければ 0）をエンジンが GPU の側で待ってから描き、描き終えたら {@link #afterPaint} で返す。
         */
        default long beforePaint(List<HostContent> contents, float dpr) { return 0L; }

        /** 描画の側: {@link #beforePaint} が返した同期を描き終えたので消してよい。 */
        default void afterPaint(long fence) {}

        /** 段の時間を数える計測器（null ならビューのもの）。ビューを作るときに 1 度だけ読む。 */
        default @Nullable StageProfiler profiler() { return null; }

        /** 文書を結んだ（論理の側。最初のスクリプトの前）。 */
        default void documentAttached(Document document) {}

        /** 文書の状態を全て捨てた（論理の側）。 */
        default void closed() {}
    }

    /** フック {@code hooks} を 1 つのビューへ渡す拡張（{@code View.Builder#extension} に入れる）。 */
    public static Extension extension(Hooks hooks) {
        java.util.Objects.requireNonNull(hooks, "hooks");
        return ctx -> ctx.services().provide(Hooks.class, hooks);
    }

    /** 拡張 {@code installed} が渡したフック（無ければ null）。 */
    static @Nullable Hooks of(ExtensionInstaller.Installed installed) {
        return installed.find(Hooks.class).orElse(null);
    }

    /**
     * 描画の側: 準備したフレームをホストの中身を用意してから描く（{@link StandaloneHost} の描く 1 つの経路。フックが無ければそのまま描く）。
     */
    static void render(@Nullable Hooks hooks, RenderBackend backend, PreparedFrame prepared) {
        long fence = hooks == null || prepared.hostContents().isEmpty() ? 0L : hooks.beforePaint(prepared.hostContents(), backend.devicePixelRatio());
        try {
            if (fence != 0L && backend instanceof io.github.bulixengine.core.paint.gpu.GpuRenderBackend g) g.surface().waitForHost(fence);
            backend.render(prepared);
        } finally {
            if (fence != 0L) hooks.afterPaint(fence);
        }
    }

    // ---- 7D の範囲の論理の側の操作（ビューの論理の側から呼ぶ） ----

    private static StandaloneHost host(View view) {
        if (!(view instanceof EngineSurface s)) throw new IllegalArgumentException("エンジンが作ったビューでない");
        s.requireLogicSide("HostedViews");
        return s.view();
    }

    private static EngineView core(View view) {
        return host(view).ui();
    }

    // ---- サーバーの木の取り込みと、まだ送っていない入力の値（7D） ----

    /** サーバーの木が上書きした、まだ送っていない入力の文字・ホバーの印をクライアントの値で戻す。 */
    public static void applyLocalOverrides(View view) {
        host(view).input().applyLocalOverrides();
    }

    /** サーバーが入力の値を書いた（クライアントの覚えを合わせる）。 */
    public static void syncServerValueOverride(View view, String elementId, String value) {
        host(view).input().syncServerValueOverride(elementId, value);
    }

    /** サーバーの変異が属性を書いた節 {@code node} の、対話の状態と台帳を合わせる。 */
    public static void syncAttribute(View view, HtmlNode node, String attribute, boolean present) {
        core(view).edits().syncAttribute(node, attribute, present);
    }

    /** 要素の再生の操作（動画。7D）。表はどのスレッドから読んでもよい（描画の側の動画の再生が読む）。 */
    public static io.github.bulixengine.core.media.MediaControls media(View view) {
        if (!(view instanceof EngineSurface s)) throw new IllegalArgumentException("エンジンが作ったビューでない");
        return s.view().ui().interactionState().media();
    }

    /** 今の文書（作者の CSS と組んだスタイルシートを持つ。まだ無ければ null）。 */
    public static @Nullable Document document(View view) {
        return core(view).document();
    }

    /** サーバーのテンプレートから作った文書を入れる（0 以下の大きさは今の大きさ）。 */
    public static void loadTemplateDocument(View view, Document parsed, int width, int height) {
        core(view).loadTemplateDocument(parsed, width, height);
    }

    /** 根 {@code root} と作者の CSS で新しい文書を入れる。 */
    public static void installDocument(View view, HtmlNode root, String authorCss, int width, int height) {
        core(view).installDocument(root, authorCss, width, height);
    }

    /** 生きている文書の木を中身ごと差し替えた後で、スタイルシートと全体を組み直す。 */
    public static void reloadDocumentInPlace(View view, String authorCss, int width, int height) {
        core(view).reloadDocumentInPlace(authorCss, width, height);
    }

    /** スクロール量（サーバーの木の差し替えで保つ）。 */
    public static ScrollState scrollState(View view) {
        return core(view).scrollState();
    }

    /** 要素の対話の状態（サーバーの木の差し替えで保つホバー・フォーカス・押下）。 */
    public static io.github.bulixengine.core.dom.InteractionState interactionState(View view) {
        return core(view).interactionState();
    }
}
