package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.text.font.FontFaceRules;
import com.nishiyu.enderframelib.core.text.font.FontSources;

/**
 * 1 つのビューを 1 つの窓に出す（計画書 §3.8 M6c ①）: 窓の出来事を CSS px にしてビューの入力へ渡し（{@link StandaloneHost} の口。
 * 規則は {@code InputRouter}）、確定したフレームを窓の描画先に描いて出す。窓の大きさと倍率の変化では描画先とビューを追わせ、
 * その場で 1 フレーム描く（窓の大きさの変更の間は OS がメッセージの回しを握る。握る間の拍 {@link #pulse()} でもフレームを進める）。
 * 窓の種類（Win32・GLFW・試験の偽物）に依らない。
 *
 * <p>窓を開いたスレッドだけが触る。ビュー・窓・画像の読み方・書体の出所を受け取って持ち、{@link #close()} で全て閉じる。</p>
 */
public final class WindowedView implements WindowEvents, AutoCloseable {
    /** OS の描き直しの求め（{@link #refresh()}）を間引く間隔（ms）。 */
    private static final long REFRESH_INTERVAL_MS = 8;

    private final StandaloneHost view;
    private final ImageProvider.Web images;
    private final FontSources fonts;
    private final Clock clock;
    private final PlatformWindow window;
    private int cssW, cssH;
    private float scale;
    private boolean drawn;
    private long lastRefresh = Long.MIN_VALUE;

    /**
     * {@code system} に窓 {@code spec} を開き、{@code view}（大きさは {@code spec} の CSS px で作ってあること）を出す。{@code fonts}
     * （{@code null} 可）は {@code @font-face} の取れた書体を見て測り直すのに使う。{@code spec.images()}（{@code null} 可）は {@code view} にも渡しておくこと
     * （取れた画像での描き直しは {@link StandaloneHost} が見る）。
     * キーの名前とクリップボードをこの窓のものにする。開けなければ受け取った物を閉じて投げる。
     */
    public WindowedView(WindowSystem system, WindowSpec spec, StandaloneHost view, FontSources fonts, Clock clock) {
        this.view = view;
        this.images = spec.images();
        this.fonts = fonts;
        this.clock = clock;
        this.cssW = spec.width();
        this.cssH = spec.height();
        PlatformWindow w;
        try {
            w = system.open(spec, this);
        } catch (RuntimeException | Error e) {
            closeResources();
            throw e;
        }
        this.window = w;
        this.scale = w.contentScale();
        view.clock(clock);
        view.input().keyNames(w.keyNames());
        view.setClipboard(w.clipboard());
        sync(w.pixelWidth(), w.pixelHeight(), w.contentScale()); // OS が画面に合わせて縮めた窓・倍率の掛かった窓はその大きさで描く
    }

    public StandaloneHost view() {
        return view;
    }

    public PlatformWindow window() {
        return window;
    }

    /** 今の表示領域の CSS px の幅・高さと倍率（試験と診断用）。 */
    public int cssWidth() {
        return cssW;
    }

    public int cssHeight() {
        return cssH;
    }

    public float scale() {
        return scale;
    }

    /** 閉じるよう求められたか。 */
    public boolean closeRequested() {
        return window.closeRequested();
    }

    /**
     * 窓の画素の大きさ・倍率を描画先とビューへ写す。変わったか。CSS px は画素を倍率で割って丸める（描画先の画素は CSS px × 倍率なので、
     * 窓と 1 画素ずれることがある。ずれた分は描かない）。
     */
    private boolean sync(int pxW, int pxH, float s) {
        if (pxW <= 0 || pxH <= 0 || !(s > 0f)) return false;
        int w = Math.max(1, Math.round(pxW / s)), h = Math.max(1, Math.round(pxH / s));
        boolean same = w == cssW && h == cssH && s == scale;
        cssW = w;
        cssH = h;
        scale = s;
        window.target().resize(w, h, s); // 描画先は自分の大きさと比べて、同じなら作り直さない
        if (same) return false;
        view.resize(w, h);
        return true;
    }

    /**
     * 1 フレーム進める: 取れた書体があれば測り直しを頼み、ビューのフレームを描いて窓へ出す（取れた画像はビューが見る）。描いたか。
     * 最初のフレームは描けるまで必ず描く。
     */
    public boolean tick(long nowMs) {
        if (fonts != null && fonts.consumeLoaded()) {
            view.post(FontFaceRules::reloadOutlineFonts); // 書体の登録はレイアウトが読むので論理のスレッドで替える
            view.fontsChanged();
        }
        return frame(nowMs, !drawn);
    }

    /** ビューのフレームを描いて窓へ出す。描いたか。 */
    public boolean frame(long nowMs, boolean force) {
        PresentTarget target = window.target();
        if (!view.frame(nowMs, target.backend(), force)) return false;
        target.present();
        drawn = true;
        return true;
    }

    // ------------------------------------------------------------------ 窓の出来事（開く途中に届いたものは捨てる）

    @Override
    public void mouseMoved(double x, double y) {
        if (window != null) view.mouseMove(x / scale, y / scale);
    }

    @Override
    public void mouseLeft() {
        if (window != null) view.mouseLeave();
    }

    @Override
    public void mouseButton(int button, boolean down) {
        if (window != null) view.mouseButton(down, button);
    }

    @Override
    public void wheel(double dx, double dy) {
        if (window != null) view.scroll(dx, dy);
    }

    @Override
    public void key(int key, int mods, boolean down) {
        if (window == null) return;
        if (down) view.keyDown(key, mods);
        else view.keyUp(key, mods);
    }

    @Override
    public void character(int codePoint) {
        if (window != null) view.charTyped(codePoint);
    }

    @Override
    public void resized(int width, int height) {
        if (window != null && sync(width, height, scale)) frame(clock.millis(), true);
    }

    @Override
    public void scaleChanged(float s) {
        if (window != null && sync(window.pixelWidth(), window.pixelHeight(), s)) frame(clock.millis(), true); // 窓の今の大きさで
    }

    @Override
    public void refresh() {
        if (window == null) return;
        long now = clock.millis();
        if (lastRefresh != Long.MIN_VALUE && now - lastRefresh < REFRESH_INTERVAL_MS) return;
        lastRefresh = now;
        frame(now, true);
    }

    @Override
    public void pulse() {
        if (window != null) tick(clock.millis()); // OS がループを握る間も主ループと同じく、動いている物だけを進めて描く
    }

    @Override
    public void close() {
        try {
            if (window != null) window.close();
        } finally {
            closeResources();
        }
    }

    private void closeResources() {
        try {
            view.close(); // 文書を閉じ、論理のワーカーを止める
        } finally {
            if (images != null) images.close();
            if (fonts != null) fonts.close();
        }
    }
}
