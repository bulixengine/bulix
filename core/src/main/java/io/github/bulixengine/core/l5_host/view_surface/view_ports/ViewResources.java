package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l5_host.engine_context.HostServices;
import io.github.bulixengine.core.l2_document.dom.document_object.HostVocabulary;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.WebFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.frame_handoff.ViewOutputs;
import io.github.bulixengine.core.l5_host.host_media.HostFonts;
import io.github.bulixengine.core.l5_host.host_media.ViewAudio;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineResources;
import io.github.bulixengine.core.l5_host.view_surface.extension_install.ExtensionInstaller;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.frame.PixelSink;
import io.github.bulixengine.api.frame.TextureHandle;
import io.github.bulixengine.api.frame.TextureKind;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.spi.gpu.HostGpu;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuBackendProvider;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * ビュー（{@code EngineSurface}）が開いた物の持ち主（BX-382）: 拡張・{@code @font-face} の登録簿・ビューの文脈・書体・文書のホストと論理の実行列・画像と
 * 動画と音の出口・描画器・追加の出力。開いた物は全て {@link OwnedResources} に渡すので、作る途中で失敗したときも、閉じるときも、同じ経路で
 * 逆の順に 1 度だけ閉じる。ビューはこれを 1 つの欄で持ち、閉じ終えると欄ごと手放す: 閉じたビューの取っ手から、ここにある物へは届かない。
 *
 * <p>{@link #drawing} の物は描画の側の仕事と重ねない（呼び手がビューの描画の錠の中で使い、閉じる）。</p>
 */
public final class ViewResources implements ViewOutputs.Backends {
    private final OwnedResources all;
    /** 利用者のコードの例外の受け口（{@code View.Builder#onError}。無ければログ）。ほかの物を閉じる間の例外も受けるので、最後に閉じる。 */
    public final UserErrors errors;
    /**
     * 描画の側が使う物（画像と動画と音の出口・描画器・追加の出力）。先に閉じる。追加の出力は利用者がどのスレッドからでも閉じられるので、出し入れは
     * これ自身の錠の中で行う。
     */
    private final OwnedResources drawing = new OwnedResources();
    public final ExtensionInstaller.Installed extensions;
    /** このビューの {@code @font-face} の登録簿（文書を替える・閉じるときに中身を捨てる。開いた書体のファイルはプロセスで共有する資源）。 */
    public final WebFonts webFonts;
    /**
     * このビューの文脈（BX-337）: 作ったときの global の差し込み口に、このビューの翻訳・資源・{@code @font-face} の登録簿とエンジンの作業スレッドの
     * 池を足したもの。論理の側（{@link LogicLoop} が作ったときの文脈を持つ）・描画・入力・資源の非同期の取得（頼んだスレッドの文脈を持つ）がこの
     * 文脈を使い、global は書き換えない。閉じると差し込み口を既定へ戻す（文脈そのものは閉じたビューが持ち続ける）。
     */
    public final EngineContext context;
    /** 文書・入力・フレーム・論理の実行列。 */
    public final StandaloneHost host;
    public final ViewOutputs outputs;
    @Nullable public final PixelSink sink;
    private final ViewSetup.BackendFactory factory;
    /** GPU 描画のときだけ。最初に作れた実装（追加の出力も同じものを使う）。 */
    private final GpuBackendProvider[] gpuProvider = new GpuBackendProvider[1];
    /** 描画器の資源を数える予算（BX-313J。エンジンの予算）。 */
    private final ResourcePool budget;
    /** ホストの GPU で描くなら、その渡し方。 */
    @Nullable private final HostGpu hostGpu;
    private final RenderBackend backend;

    /**
     * ビューの物を開く。途中で失敗すれば、開いた物を全て閉じて投げる。
     *
     * @param handles  このビューのハンドルの印
     * @param windowed 窓に出すビューか（窓の描画器が描くので、自分の描画器は 1 画素の置き場だけ）
     */
    public static ViewResources open(ViewSpec s, EngineResources engine, Object handles, boolean windowed) {
        OwnedResources all = new OwnedResources();
        UserErrors errors = UserErrors.to(s.onError());
        all.own(errors::close);
        try {
            // 拡張は最初の文書の解析より前に入れる（重なりや拡張の例外なら、ほかに何も作らずに投げる。BX-363A）。ビューの語彙は空から始め、このビューに
            // 入れた拡張だけを持つ（global の語彙〈MOD の画面の文脈〉を黙って受け継がない）
            ExtensionInstaller.Installed extensions = ExtensionInstaller.install(s.extensions(), HostVocabulary.EMPTY, errors);
            all.own(extensions.view()::close);
            all.own(extensions.cleanup()); // 画像の出所と描き手を使い終えた後に片付ける（BX-374）
            WebFonts webFonts = new WebFonts();
            all.own(webFonts::close); // 他のビューとプロセスの登録簿は変えない
            var base = EngineContext.global().host().document(d -> d.withVocabulary(extensions.vocabulary()));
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
        this.hostGpu = s.hostGpu();
        FontResolver fonts = HostFonts.over(ViewSetup.fonts(s, webFonts), extensions.fonts(), errors); // 拡張の字形をホストが描く書体（BX-365F）
        // ビューの DPR はビューが持ち（BX-351。@media (resolution)・srcset）、描画器の大きさもビューの値から決める
        this.host = new StandaloneHost(null, s.width(), s.height(), s.devicePixelRatio(), fonts,
                s.workerThread() ? LogicLoop.worker("bulix-view-logic", errors) : new LogicLoop(LogicLoop.CALLER, errors));
        all.own(host::finishClose); // 論理の実行列も止める（ワーカーのスレッドは最初の仕事で始まる）
        host.ui().errors(errors);
        host.ui().scripts(s.scripts());
        all.own(drawing);
        ImageProvider images = ViewSetup.images(s, engine.images(), engine.videoDecoder(), extensions, errors);
        drawing.own(() -> ViewSetup.closeImages(images));
        if (s.audio() != null) ViewSetup.audio(images, new ViewAudio(handles, host::drawingDocument, s.audio()));
        host.images(images);
        this.factory = ViewSetup.backends(s, fonts, images, gpuProvider, engine);
        this.backend = windowed ? account(new SoftwareRenderBackend(1, 1, 1f)) : createBackend(s.width(), s.height(), s.devicePixelRatio());
        this.outputs = new ViewOutputs(this, host::targetsChanged);
    }

    /** ビューの描画器。 */
    public RenderBackend backend() {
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

    /** 描画器 {@code b} の色のテクスチャ（{@code width × height} 画素。GPU でないか、描いた絵が無ければ空。ビューと追加の出力の 1 つの経路）。 */
    @Override
    public Optional<TextureHandle> texture(RenderBackend b, int width, int height) {
        if (!(b instanceof GpuRenderBackend gpu) || !gpu.holdsPicture()) return Optional.empty();
        TextureKind kind = switch (hostGpu != null ? hostGpu.api() : gpuProvider[0].api()) {
            case GL -> TextureKind.OPENGL_TEXTURE;
            case VULKAN -> TextureKind.VULKAN_IMAGE;
            case HOST -> TextureKind.HOST_TEXTURE;
            case AUTO -> throw new IllegalStateException("描く API が決まっていない");
        };
        return Optional.of(new TextureHandle(kind, gpu.colorTexture(), width, height));
    }

    /** 描画の側が使う物を閉じる（ビューの描画の錠の中で。音の出口を 2 本のスレッドから同時に呼ばない）。 */
    public void closeDrawing() {
        outputs.closeAll();
        synchronized (drawing) {
            drawing.close();
        }
    }

    /** 残りを閉じる（論理の側が文書を外し終え、{@link #closeDrawing} を済ませた後に）。 */
    public void close() {
        all.close();
    }

    /** ビューを作れなかった: 開いた物を全て閉じる（失敗は {@code cause} に添える）。 */
    public void closeAfter(Throwable cause) {
        all.closeAfter(cause);
    }
}
