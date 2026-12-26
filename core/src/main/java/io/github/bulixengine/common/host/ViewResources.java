package io.github.bulixengine.common.host;

import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.HostServices;
import io.github.bulixengine.core.dom.node.HostVocabulary;
import io.github.bulixengine.core.dom.node.UserErrors;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.budget.ResourcePool;
import io.github.bulixengine.core.paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.font.WebFonts;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.host.PixelSink;
import io.github.bulixengine.host.TextureHandle;
import io.github.bulixengine.host.TextureKind;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.common.view.LogicLoop;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.HostGpu;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * ビュー（{@link EngineSurface}）が開いた物の持ち主（M6a-10）: 拡張・{@code @font-face} の登録簿・ビューの文脈・書体・文書のホストと論理の実行列・画像と
 * 動画と音の出口・描画器・追加の出力。開いた物は全て {@link OwnedResources} に渡すので、作る途中で失敗したときも、閉じるときも、同じ経路で
 * 逆の順に 1 度だけ閉じる。ビューはこれを 1 つの欄で持ち、閉じ終えると欄ごと手放す: 閉じたビューの取っ手から、ここにある物へは届かない。
 *
 * <p>{@link #drawing} の物は描画の側の仕事と重ねない（呼び手がビューの描画の錠の中で使い、閉じる）。</p>
 */
final class ViewResources implements ViewOutputs.Backends {
    private final OwnedResources all;
    /** 利用者のコードの例外の受け口（{@code View.Builder#onError}。無ければログ）。ほかの物を閉じる間の例外も受けるので、最後に閉じる。 */
    final UserErrors errors;
    /**
     * 描画の側が使う物（画像と動画と音の出口・描画器・追加の出力）。先に閉じる。追加の出力は利用者がどのスレッドからでも閉じられるので、出し入れは
     * これ自身の錠の中で行う。
     */
    private final OwnedResources drawing = new OwnedResources();
    final ExtensionInstaller.Installed extensions;
    /** このビューの {@code @font-face} の登録簿（文書を替える・閉じるときに中身を捨てる。開いた書体のファイルはプロセスで共有する資源）。 */
    final WebFonts webFonts;
    /**
     * このビューの文脈（M6a-0）: 作ったときの global の差し込み口に、このビューの翻訳・資源・{@code @font-face} の登録簿とエンジンの作業スレッドの
     * 池を足したもの。論理の側（{@link LogicLoop} が作ったときの文脈を持つ）・描画・入力・資源の非同期の取得（頼んだスレッドの文脈を持つ）がこの
     * 文脈を使い、global は書き換えない。閉じると差し込み口を既定へ戻す（文脈そのものは閉じたビューが持ち続ける）。
     */
    final EngineContext context;
    /** 文書・入力・フレーム・論理の実行列。 */
    final StandaloneHost host;
    final ViewOutputs outputs;
    @Nullable final PixelSink sink;
    private final ViewSetup.BackendFactory factory;
    /** GPU 描画のときだけ。最初に作れた実装（リサイズで作り直すときも同じものを使う）。 */
    private final GpuBackendProvider[] gpuProvider = new GpuBackendProvider[1];
    /** 描画器の資源を数える予算（M9-2J。エンジンの予算）。大きさを変えて作り直した描画器も同じ予算で数える。 */
    private final ResourcePool budget;
    /** ホストの GL の文脈と共有して描くか（描き終えたら、ホストの文脈が結果を読めるよう GPU の側で待たせる。M6f-7B）。 */
    private final boolean onHostGl;
    private volatile RenderBackend backend;

    /**
     * ビューの物を開く。途中で失敗すれば、開いた物を全て閉じて投げる。
     *
     * @param handles  このビューのハンドルの印
     * @param windowed 窓に出すビューか（窓の描画器が描くので、自分の描画器は 1 画素の置き場だけ）
     */
    static ViewResources open(ViewSpec s, EngineResources engine, Object handles, boolean windowed) {
        OwnedResources all = new OwnedResources();
        UserErrors errors = UserErrors.to(s.onError());
        all.own(errors::close);
        try {
            // 拡張は最初の文書の解析より前に入れる（重なりや拡張の例外なら、ほかに何も作らずに投げる。M6f-5A）。ビューの語彙は空から始め、このビューに
            // 入れた拡張だけを持つ（global の語彙〈MOD の画面の文脈〉を黙って受け継がない）
            ExtensionInstaller.Installed extensions = ExtensionInstaller.install(s.extensions(), HostVocabulary.EMPTY, errors);
            all.own(extensions.view()::close);
            all.own(extensions.cleanup()); // 画像の出所と描き手を使い終えた後に片付ける（M6f-10）
            WebFonts webFonts = new WebFonts();
            all.own(webFonts::close); // 他のビューとプロセスの登録簿は変えない
            var base = EngineContext.global().host().withVocabulary(extensions.vocabulary());
            EngineContext context = new EngineContext(ViewSetup.services(s, base, webFonts, engine.workers()));
            all.own(() -> context.updateHost(h -> HostServices.DEFAULTS));
            ViewResources[] made = new ViewResources[1];
            EngineContext.runWith(context, () -> made[0] = new ViewResources(all, errors, extensions, webFonts, context, s, engine, handles, windowed));
            return made[0];
        } catch (RuntimeException | Error e) {
            all.closeAfter(e);
            throw e;
        }
    }

    private ViewResources(OwnedResources all, UserErrors errors, ExtensionInstaller.Installed extensions, WebFonts webFonts, EngineContext context,
                          ViewSpec s, EngineResources engine, Object handles, boolean windowed) {
        this.all = all;
        this.errors = errors;
        this.extensions = extensions;
        this.webFonts = webFonts;
        this.context = context;
        this.sink = s.sink();
        this.budget = engine.pool();
        this.onHostGl = s.hostGpu() instanceof HostGpu.OpenGl;
        FontResolver fonts = HostFonts.over(ViewSetup.fonts(s, webFonts), extensions.fonts(), errors); // 拡張の字形をホストが描く書体（M6f-7F）
        // ビューの DPR はビューが持ち（M6a-6。@media (resolution)・srcset）、描画器の大きさもビューの値から決める
        this.host = new StandaloneHost(null, s.width(), s.height(), s.devicePixelRatio(), fonts,
                s.workerThread() ? LogicLoop.worker("bulix-view-logic", errors) : new LogicLoop(LogicLoop.CALLER));
        all.own(host::finishClose); // 論理の実行列も止める（ワーカーのスレッドは最初の仕事で始まる）
        host.ui().errors(errors);
        host.ui().scripts(s.scripts());
        all.own(drawing);
        ImageProvider images = ViewSetup.images(s, engine.images(), engine.videoDecoder(), extensions);
        drawing.own(() -> ViewSetup.closeImages(images));
        if (s.audio() != null) ViewSetup.audio(images, new ViewAudio(handles, host::drawingDocument, s.audio()));
        host.images(images);
        this.factory = ViewSetup.backends(s, fonts, images, gpuProvider, engine);
        this.backend = windowed ? account(new SoftwareRenderBackend(1, 1, 1f)) : createBackend(s.width(), s.height(), s.devicePixelRatio());
        this.outputs = new ViewOutputs(this, host::targetsChanged);
    }

    /** ビューの描画器。 */
    RenderBackend backend() {
        return backend;
    }

    /** 大きさ {@code width × height}・細かさ {@code dpr} の描画器（ビューと追加の出力が使う）。 */
    @Override
    public RenderBackend createBackend(int width, int height, float dpr) {
        return account(factory.create(width, height, dpr));
    }

    /** 描画器の持ち主になり、ビューの資源の会計と計測器につなぐ。 */
    private RenderBackend account(RenderBackend b) {
        synchronized (drawing) {
            drawing.own(b);
        }
        b.account(budget.open("view"));
        b.profiler(host.ui().profiler());
        return b;
    }

    @Override
    public void closeBackend(RenderBackend b) {
        synchronized (drawing) {
            drawing.release(b);
        }
    }

    /** ビューの描画器を替え、前のものを返す（{@link #closeBackend} で閉じる）。 */
    RenderBackend replaceBackend(RenderBackend next) {
        RenderBackend old = backend;
        backend = next;
        return old;
    }

    /** 描画器 {@code b} の色のテクスチャ（{@code width × height} 画素。GPU でなければ空。ビューと追加の出力の 1 つの経路）。 */
    @Override
    public Optional<TextureHandle> texture(RenderBackend b, int width, int height) {
        GpuBackendProvider p = gpuProvider[0];
        if (p == null) return Optional.empty();
        TextureKind kind = p.api() == GpuApi.GL ? TextureKind.OPENGL_TEXTURE : TextureKind.VULKAN_IMAGE;
        return Optional.of(new TextureHandle(kind, ((GpuRenderBackend) b).colorTexture(), width, height));
    }

    /** ホストの GL の文脈と共有するなら、戻った後にホストの文脈が色のテクスチャを読めるよう GPU の側で描き終えるのを待たせる（M6f-7B）。 */
    void waitForHostRead(RenderBackend b) {
        // CPU は止めない。Vulkan はホストと同じキューに出すので、ホストが後から出す命令は順に読む
        if (onHostGl && b instanceof GpuRenderBackend g) g.waitForRender();
    }

    /** 描画の側が使う物を閉じる（ビューの描画の錠の中で。音の出口を 2 本のスレッドから同時に呼ばない）。 */
    void closeDrawing() {
        outputs.closeAll();
        synchronized (drawing) {
            drawing.close();
        }
    }

    /** 残りを閉じる（論理の側が文書を外し終え、{@link #closeDrawing} を済ませた後に）。 */
    void close() {
        all.close();
    }

    /** ビューを作れなかった: 開いた物を全て閉じる（失敗は {@code cause} に添える）。 */
    void closeAfter(Throwable cause) {
        all.closeAfter(cause);
    }
}
