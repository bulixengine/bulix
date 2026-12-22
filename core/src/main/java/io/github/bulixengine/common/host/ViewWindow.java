package io.github.bulixengine.common.host;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.host.View;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * 公開の {@link View} を窓に出す（{@code View.Builder#openWindow(Consumer)} の実体。M6f-7W）。エンジンに窓用のビュー
 * （{@link EngineSurface} の {@code windowed}。自分の描画器を持たない）を 1 つ作り、その中身を窓（{@link WindowedView}。窓はビューを閉じない）に
 * 出して、窓を閉じるまで回す。内部のビューを二重に作らない: 入力と描画は窓がビューの中身へ直に渡し、ビューの文脈（書体・画像・作業スレッドの池）の
 * 中で回す。
 *
 * <p>順: ビューを作る（最初の文書を論理の側へ入れる）→ 論理の側へ初期化を入れる → 窓を開く。論理の側は入れた順に動くので、初期化は最初の
 * フレームの確定と窓からの入力より前に 1 度だけ動き、その結果が最初の表示に出る。窓のスレッドは初期化を待たずに出来事を回す。初期化が
 * 投げたら窓を閉じ、その例外を呼び手へ投げる。窓を閉じる・開けない・初期化が投げたときは、ここで作ったビュー（専用のエンジンを含む）を閉じる。</p>
 */
final class ViewWindow {
    /** 窓の題（単体のビューアと同じ）。 */
    static final String TITLE = "Bulix";

    private ViewWindow() {
    }

    /**
     * {@code engine} に {@code spec}（論理はワーカー）のビューを作り、窓の系 {@code system} の窓に出して、時計 {@code clock} で閉じるまで回す。
     * {@code setup} は論理の側で 1 度だけ呼ぶ。
     */
    static void open(WindowSystem system, Clock clock, EngineRuntime engine, ViewSpec spec, Consumer<? super View> setup) {
        EngineSurface surface;
        try {
            surface = engine.createView(spec, true);
        } catch (RuntimeException | Error e) {
            system.close();
            throw e;
        }
        Throwable failure = null;
        try {
            CompletableFuture<Void> ready = surface.post(window -> setup.accept(surface));
            ready.whenComplete((v, e) -> {
                if (e != null) system.wakeUp(); // 初期化が投げたら、眠っている窓の系を起こして回しを止める
            });
            Throwable[] loopFailure = new Throwable[1];
            surface.inContext(() -> {
                try {
                    run(system, clock, surface, spec, ready);
                } catch (RuntimeException | Error e) {
                    loopFailure[0] = e;
                }
            });
            failure = loopFailure[0] != null ? loopFailure[0] : setupFailure(ready);
        } catch (RuntimeException | Error e) {
            failure = e;
        } finally {
            try {
                surface.close();
            } catch (RuntimeException | Error e) {
                if (failure == null) failure = e;
            }
        }
        if (failure instanceof RuntimeException r) throw r;
        if (failure instanceof Error e) throw e;
        if (failure != null) throw new IllegalStateException("openWindow の初期化が失敗した", failure);
    }

    /** 窓を開いて、閉じるか初期化が投げるまで回す（ビューの文脈の中で呼ぶ）。窓と窓の系は戻る前に閉じる。 */
    private static void run(WindowSystem system, Clock clock, EngineSurface surface, ViewSpec spec,
                            CompletableFuture<Void> ready) {
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView window = app.openBorrowed(WindowSpec.of(TITLE, spec.width(), spec.height()).resizable(false)
                    .clearColor(overWhite(spec.clearColor())), surface.windowHost());
            surface.windowResized(window.cssWidth(), window.cssHeight()); // 窓が画面に合わせて替えた大きさ
            while (!app.windows().isEmpty() && !ready.isCompletedExceptionally()) {
                boolean drew = app.step();
                surface.windowResized(window.cssWidth(), window.cssHeight());
                if (!app.windows().isEmpty()) surface.windowFrame(clock.now(), drew); // 窓が 1 回描こうとした（M6f-7H-6）
                if (!drew && !app.windows().isEmpty() && !ready.isCompletedExceptionally()) system.waitEvents(app.idleWaitMs());
            }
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
            return null; // ビューを閉じて取り消した仕事（初期化が投げた取り消しは post が CompletionException で包む。M6f-7H-1）
        }
    }
}
