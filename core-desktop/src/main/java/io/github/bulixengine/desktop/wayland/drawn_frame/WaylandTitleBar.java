package io.github.bulixengine.desktop.wayland.drawn_frame;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;

import java.util.function.LongSupplier;

/**
 * 自前の枠の題の棒（計画書 §3.8 BX-258 ②）: エンジン自身が小さな文書として描く。棒は {@code app-region: drag}・ボタンは {@code no-drag}
 * で、どこを掴むと窓が動くかは頁と同じ当たり判定（公開のフレームの {@code regionAt}）で決め、ボタンの押下は文書の {@code click} を
 * Java から受けて窓の操作にする（HTML と CSS には何も足さない。決定 CH）。最大化・前面か・使えるボタンは {@code body} の class で
 * 見た目を替える。公開のビュー（BX-365A）が CPU で描いた画素（{@link #pixels()}）を枠が窓の面の画素へ合成する。窓の系のスレッドだけが触る（論理の側も呼び手の
 * スレッドで回す）。
 */
public final class WaylandTitleBar implements AutoCloseable {
    /** 題の棒の高さ（論理 px）。 */
    public static final int HEIGHT = 32;
    /** ボタンの右端からの中心（論理 px。閉じる・最大化・最小化の順）。試験も同じ値で押す。 */
    public static final int CLOSE_X = 19, MAXIMIZE_X = 49, MINIMIZE_X = 79;

    private static final String PAGE = """
            <!DOCTYPE html><html><head><style>
            html, body { margin: 0; height: 100%; overflow: hidden; background: transparent }
            #bar { position: absolute; left: 0; top: 0; right: 0; bottom: 0; box-sizing: border-box; app-region: drag;
                   background: #ebebeb; color: #2e2e2e; border-bottom: 1px solid #d6d6d6;
                   font: bold 13px sans-serif; line-height: 31px; text-align: center }
            body.inactive #bar { background: #f6f6f6; color: #8c8c8c }
            #title { position: absolute; left: 96px; right: 96px; top: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis }
            .b { position: absolute; top: 4px; width: 24px; height: 24px; border-radius: 12px; app-region: no-drag; color: inherit;
                 background: rgba(0, 0, 0, 0.08) }
            .b:hover { background: rgba(0, 0, 0, 0.16) }
            .b:active { background: rgba(0, 0, 0, 0.26) }
            .b i { position: absolute; display: block; background: currentColor }
            #close { right: 7px } #maximize { right: 37px } #minimize { right: 67px }
            body.no-max #maximize, body.no-min #minimize { display: none }
            #close i { left: 6px; top: 11px; width: 12px; height: 2px }
            #close i.a { transform: rotate(45deg) } #close i.b2 { transform: rotate(-45deg) }
            #minimize i { left: 7px; top: 15px; width: 10px; height: 2px }
            #maximize i { left: 7px; top: 7px; width: 10px; height: 10px; box-sizing: border-box; border: 2px solid; background: none }
            body.max #maximize i { left: 7px; top: 9px; width: 8px; height: 8px }
            body.max #maximize i.r { left: 9px; top: 7px; width: 8px; height: 8px; border-width: 2px 2px 0 0 }
            #maximize i.r { display: none } body.max #maximize i.r { display: block }
            </style></head><body>
            <div id="bar"><div id="title"></div>
            <div class="b" id="minimize"><i></i></div>
            <div class="b" id="maximize"><i></i><i class="r"></i></div>
            <div class="b" id="close"><i class="a"></i><i class="b2"></i></div></div>
            </body></html>
            """;

    /** ボタンの求め（窓の操作）。 */
    public interface Actions {
        void minimize();

        void toggleMaximize();

        void close();
    }

    private final LongSupplier clock;
    private final OwnedResources mine = new OwnedResources();
    private final View view;
    private int width, scale;
    private String classes;
    private int[] pixels;
    private int pixelWidth, pixelHeight;
    private long drawn;

    WaylandTitleBar(String title, int width, int scale, LongSupplier clock, Actions actions) {
        this.clock = clock;
        this.width = width;
        this.scale = scale;
        // 公開のビュー（BX-365A。前は内部の StandaloneHost と CPU の描画先）: 呼び手方式・手で進める時計で、窓の系のスレッドが論理も描画も回す
        this.view = mine.own(BulixEngine.html(PAGE).size(width, HEIGHT).devicePixelRatio(scale).clearColor(0).manualTime().build()); // 専用のエンジンも閉じる
        try {
            view.post(w -> {
                var doc = w.getDocument();
                doc.getElementById("title").setTextContent(title);
                listen(doc.getElementById("minimize"), actions::minimize);
                listen(doc.getElementById("maximize"), actions::toggleMaximize);
                listen(doc.getElementById("close"), actions::close);
            }).join();
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    private static void listen(Element button, Runnable action) {
        button.addEventListener("click", e -> {
            if (e instanceof io.github.bulixengine.api.event.MouseEvent m && m.getButton() != 0) return;
            action.run();
        });
    }

    /** 大きさ（論理 px の幅）と倍率・見た目の状態を合わせる。変わったら描き直して出したか。 */
    boolean layout(int width, int scale, boolean maximized, boolean activated, boolean canMinimize, boolean canMaximize) {
        String next = (maximized ? "max " : "") + (activated ? "" : "inactive ") + (canMinimize ? "" : "no-min ") + (canMaximize ? "" : "no-max");
        boolean changed = width != this.width || scale != this.scale || !next.equals(classes);
        if (!changed && pixels != null) return false;
        if (!next.equals(classes)) {
            view.post(w -> w.getDocument().getBody().setClassName(next.trim())).join();
            classes = next;
        }
        this.width = width;
        this.scale = scale;
        view.resize(width, HEIGHT, scale); // 同じ大きさと倍率なら何もしない
        return draw(true);
    }

    /** 変わった物があれば描いて出す（ポインタの移動の後に呼ぶ）。描いたか。 */
    public boolean draw(boolean force) {
        if (!view.frame(clock.getAsLong() / 1_000_000L, force)) return false;
        pixels = view.pixels(); // 次に描くまで有効（描くのは窓の系のスレッドだけ）
        pixelWidth = view.pixelWidth();
        pixelHeight = view.pixelHeight();
        drawn++;
        return true;
    }

    public void mouseMoved(double x, double y) {
        view.input().dispatch(HostInput.pointerMove(x, y));
    }

    public void mouseLeft() {
        view.input().dispatch(HostInput.pointerLeave());
    }

    public void mouseButton(int button, boolean down) {
        if (button >= 0 && button < MouseButton.values().length) view.input().dispatch(HostInput.pointerButton(MouseButton.values()[button], down));
    }

    /** 点（論理 px）が掴んで窓を動かす所か（ボタンの上でなければそう）。 */
    public boolean caption(double x, double y) {
        return view.frames().drawn().map(f -> f.regionAt(x, y)).orElse(WindowRegion.CLIENT) == WindowRegion.CAPTION;
    }

    public int[] pixels() {
        return pixels;
    }

    /** 描いた回（描くたびに増える）。 */
    public long drawn() {
        return drawn;
    }

    public int pixelWidth() {
        return pixelWidth;
    }

    public int pixelHeight() {
        return pixelHeight;
    }

    @Override
    public void close() {
        mine.close();
    }
}
