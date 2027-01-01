package example.consumer;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.button;
import static io.github.bulixengine.api.ui.UI.onClick;
import static io.github.bulixengine.api.ui.UI.render;
import static io.github.bulixengine.api.ui.UI.style;
import static io.github.bulixengine.api.ui.UI.text;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ViewLifecycleListener;
import io.github.bulixengine.spi.window.WindowSystem;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 実窓の外部利用例（BX-367F・BX-365I）: 公開の {@code View.Builder#openWindow(setup)} で窓を開き、初回表示・入力・更新・終了の印を出す。
 * 窓へのクリックと閉じる操作は外の駆動（{@code window-drive.ps1}。OS の窓の通知を送る）が行う。窓いっぱいのボタンを押すと地の色と
 * 文字が替わる。
 *
 * <pre>
 * WINDOW-SYSTEM &lt;名前&gt;     選ばれる窓の系（優先度の高い使えるもの）
 * WINDOW-FIRST-FRAME          最初に描いたフレーム
 * WINDOW-CLICKED              ボタンのクリックを論理の側で受けた
 * WINDOW-UPDATED-FRAME        クリックの後に描いたフレーム
 * WINDOW-CLOSED               窓を閉じて openWindow から戻った（ビューの onClosed の後）
 * WINDOW-EVENT &lt;種類&gt; x y    論理の側が受けた入力の出来事（診断。届かない入力と、届いてもクリックにならない入力を分ける）
 * </pre>
 */
public final class WindowCheck {
    public static void main(String[] args) {
        WindowSystem chosen = WindowSystem.load(null);
        System.out.println("WINDOW-SYSTEM " + chosen.name());
        chosen.close();
        AtomicBoolean firstFrame = new AtomicBoolean();
        AtomicInteger clicks = new AtomicInteger();
        AtomicBoolean updated = new AtomicBoolean();
        AtomicBoolean closed = new AtomicBoolean();
        BulixEngine.html("<body style='margin:0'></body>").size(320, 200)
                .lifecycleListener(new ViewLifecycleListener() {
                    @Override
                    public void onFrame(double nowMs, boolean drew) {
                        if (!drew) return;
                        if (firstFrame.compareAndSet(false, true)) say("WINDOW-FIRST-FRAME");
                        if (clicks.get() > 0 && updated.compareAndSet(false, true)) say("WINDOW-UPDATED-FRAME");
                    }

                    @Override
                    public void onClosed() {
                        closed.set(true);
                    }
                })
                .openWindow(view -> {
                    var doc = view.window().getDocument();
                    for (String type : new String[] {"pointerover", "pointerdown", "pointerup", "pointerleave", "click"}) {
                        doc.addEventListener(type, e -> say("WINDOW-EVENT " + e.getType()
                                + (e instanceof io.github.bulixengine.api.event.MouseEvent m ? " " + m.getClientX() + " " + m.getClientY() : "")), true);
                    }
                    var count = signal(0);
                    render(button(style("position:fixed;inset:0;width:100%;height:100%;border:0;font-size:24px"),
                            style("background", computed(count, n -> n == 0 ? "#cc2222" : "#22aa22")),
                            onClick(e -> {
                                count.update(n -> n + 1);
                                if (clicks.incrementAndGet() == 1) say("WINDOW-CLICKED");
                            }),
                            text(count, n -> n == 0 ? "click me" : "clicked " + n)), view.window().getDocument().getBody());
                });
        say(closed.get() ? "WINDOW-CLOSED" : "WINDOW-RETURNED-WITHOUT-CLOSE");
        if (!firstFrame.get() || clicks.get() == 0 || !updated.get() || !closed.get()) System.exit(1);
    }

    static void say(String marker) {
        System.out.println(marker);
        System.out.flush();
    }
}
