package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.EngineRuntime;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowSystem;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * 公開の {@link View} を窓に出す（{@code View.Builder#openWindow(Consumer)} の実体。BX-365I）。エンジンに窓用のビュー
 * （{@link EngineSurface} の {@code windowed}。自分の描画器を持たない）を 1 つ作り、その中身を窓（{@link WindowedView}。窓はビューを閉じない）に
 * 出して、窓を閉じるまで回す。内部のビューを二重に作らない: 入力と描画は窓がビューの中身へ直に渡し、ビューの文脈（書体・画像・作業スレッドの池）の
 * 中で回す。
 *
 * <p>窓とビューは同時に用意する（BX-407B）: 呼んだスレッドは窓を開いて地の色を出し、出来事を回す。その間に別のスレッドがビューを作り（最初の文書を
 * 論理の側へ入れる）、続けて初期化を入れる。論理の側は入れた順に動くので、初期化は最初のフレームの確定と窓からの入力（待つ間に届いた分は窓が
 * 預かる）より前に 1 度だけ動き、その結果が最初の表示に出る。窓に触るのは、いつも呼んだスレッドだけ。</p>
 *
 * <p>初期化が投げたら窓を閉じ、その例外を呼び手へ投げる。窓を閉じる・開けない・ビューを作れない・初期化が投げたときは、ここで作ったビュー（専用の
 * エンジンを含む）を、作っている途中なら出来上がるのを待って閉じる。ビューも窓も作れないときは、ビューの例外を投げて窓の例外を添える。</p>
 */
public final class ViewWindow {
    /** 窓の題（単体のビューアと同じ）。 */
    static final String TITLE = "Bulix";

    private final WindowApp app;
    private final Clock clock;
    private final ViewSpec spec;
    private final Preparation<Made> preparing;
    private WindowedView window;
    private Made made;

    /** 作ったビューと、論理の側へ入れた初期化。 */
    private record Made(EngineSurface surface, CompletableFuture<Void> ready) implements AutoCloseable {
        @Override
        public void close() {
            surface.close();
        }
    }

    private ViewWindow(WindowApp app, Clock clock, ViewSpec spec, Preparation<Made> preparing) {
        this.app = app;
        this.clock = clock;
        this.spec = spec;
        this.preparing = preparing;
    }

    /**
     * {@code engine} に {@code spec}（論理はワーカー）のビューを作り、窓の系 {@code system} の窓に出して、時計 {@code clock} で閉じるまで回す。
     * {@code setup} は論理の側で 1 度だけ呼ぶ。
     */
    public static void open(WindowSystem system, Clock clock, EngineRuntime engine, ViewSpec spec, Consumer<? super View> setup) {
        try (OwnedResources mine = new OwnedResources()) { // 窓の系 → ビューの順に受け取り、逆順に閉じる（窓の系は run が先に閉じる）
            WindowApp app = mine.own(new WindowApp(system, clock));
            Preparation<Made> preparing = mine.own(Preparation.making("bulix-open", () -> {
                EngineSurface surface = engine.createView(spec, true);
                CompletableFuture<Void> ready = surface.post(window -> setup.accept(surface));
                ready.whenComplete((v, e) -> {
                    if (e != null) system.wakeUp(); // 初期化が投げたら、眠っている窓の系を起こして回しを止める
                });
                return new Made(surface, ready);
            }, system::wakeUp));
            ViewWindow opening = new ViewWindow(app, clock, spec, preparing);
            try {
                opening.run();
            } catch (RuntimeException | Error e) {
                Throwable first = opening.made == null ? preparing.failureAtEnd() : null;
                if (first != null && first != e) {
                    first.addSuppressed(e);
                    throw Preparation.rethrow(first);
                }
                throw e;
            } finally {
                if (opening.made != null) mine.own(opening.made);
            }
            Throwable failure = opening.made == null ? null : setupFailure(opening.made.ready);
            switch (failure) {
                case null -> { }
                case RuntimeException e -> throw e;
                case Error e -> throw e;
                case Throwable e -> throw new IllegalStateException("openWindow の初期化が失敗した", e);
            }
        }
    }

    /** 窓を開いて、閉じるか初期化が投げるまで回す。窓と窓の系は戻る前に閉じる（窓はビューの中身を描くので、ビューより先）。 */
    private void run() {
        try (app) {
            window = app.open(WindowSpec.of(TITLE, spec.width(), spec.height()).resizable(false)
                    .clearColor(overWhite(spec.clearColor())), this::content);
            boolean drew = false;
            while (made == null && !app.windows().isEmpty()) {
                drew = app.step();
                if (made == null && !app.windows().isEmpty()) app.system().waitEvents(app.idleWaitMs());
            }
            if (made == null) return; // ビューが出来る前に窓を閉じた
            boolean first = drew;
            made.surface.inContext(() -> follow(made.surface, first)); // この後はビューの文脈（書体・画像・作業スレッドの池）の中で回す
        }
    }

    /** 出来たビュー（まだなら null。作れなければ、その例外を投げる）。 */
    private WindowContent content() {
        if (!preparing.isDone()) return null;
        EngineSurface surface = (made = preparing.take()).surface;
        return new WindowContent(surface.windowHost(), null, false, surface::inContext,
                () -> surface.windowResized(window.cssWidth(), window.cssHeight())); // 窓が画面に合わせて替えた大きさ
    }

    /** ビューを出した窓を回す（{@code drew} は、出した回に描いたか）。 */
    private void follow(EngineSurface surface, boolean drew) {
        while (true) {
            surface.windowResized(window.cssWidth(), window.cssHeight());
            if (!app.windows().isEmpty()) surface.windowFrame(clock.now(), drew); // 窓が 1 回描こうとした（BX-367F）
            if (app.windows().isEmpty() || made.ready.isCompletedExceptionally()) return;
            if (!drew) app.system().waitEvents(app.idleWaitMs());
            drew = app.step();
        }
    }

    /**
     * 窓の地の色: ビューの地の色 {@code argb}（既定は透明）を白の上に重ねた不透明の色（窓は後ろを透かさない。透明のままだと黒く出る。
     * 単体のビューアの窓と同じく、何も塗らない頁は白地）。
     */
    static int overWhite(int argb) {
        int a = argb >>> 24;
        if (a == 0xFF) return argb;
        int r = ((argb >> 16) & 0xFF) * a / 255 + (255 - a);
        int g = ((argb >> 8) & 0xFF) * a / 255 + (255 - a);
        int b = (argb & 0xFF) * a / 255 + (255 - a);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** 初期化の例外（済んでいない・成功したなら null）。 */
    private static Throwable setupFailure(CompletableFuture<Void> ready) {
        if (!ready.isDone()) return null; // 初期化の前に窓を閉じた（ビューを閉じれば初期化は動かない）
        try {
            ready.join();
            return null;
        } catch (CompletionException e) {
            return e.getCause() != null ? e.getCause() : e;
        } catch (CancellationException e) {
            return null; // ビューを閉じて取り消した仕事（初期化が投げた取り消しは post が CompletionException で包む。BX-367A）
        }
    }
}
