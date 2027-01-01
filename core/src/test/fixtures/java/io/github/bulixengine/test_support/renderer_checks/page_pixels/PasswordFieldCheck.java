package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import io.github.bulixengine.test_support.RendererMaker;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.api.form.HTMLInputElement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * パスワードの欄の画素から、値が分からないこと（BX-410）: 元の文字の違う、伏せ字の数の同じ値が、どの場面でも同じ画素になる。CPU（{@code PasswordSecrecyTest}）と
 * GPU（{@code PagePixelsContract}）が同じ場面を描く。
 */
public final class PasswordFieldCheck {
    private PasswordFieldCheck() { }

    private static final int W = 320, H = 60;
    /** どれも伏せ字 5 つ。幅の違う字・空白・絵文字・結合文字・右から左の字・全角の字。 */
    private static final String[] VALUES = {"abcde", "iiiii", "WWWWW", "a b c", "1\uD83D\uDE0034e\u0301", "\u0645\u0631\u062D\u0628\u0627", "\u6F22\u5B57\u304B\u306A\uFF01"};
    private static final String[] STYLES = {"", "font:20px serif;letter-spacing:3px", "text-align:right;color:#c00", "text-transform:uppercase;direction:rtl", "width:40px;text-overflow:ellipsis",
            "border-radius:8px;background:#ffd;font-weight:bold"};
    /** 欄の場面: 触らない・フォーカス・全て選択。 */
    private static final List<Consumer<HTMLInputElement>> SCENES = List.of(t -> { }, HTMLInputElement::focus, t -> {
        t.focus();
        t.select();
    });
    private static final int SELECTED = 2;

    /**
     * 値ごとの絵の違う場面の名前（{@code target} で描く。合格なら空）。描画器は値ごとに 1 つ開き、場面の間で使い回す（GPU の装置を開くのは重い）。描き直さずに
     * 前の場面の絵を返せば、どの値も同じになってしまうので、選択の色の付いた場面の絵が、付かない場面と違うことも見る。
     */
    public static List<String> run(RendererMaker target) {
        List<String> wrong = new ArrayList<>();
        for (float dpr : new float[] {1f, 1.5f}) {
            List<int[]> first = null;
            for (String value : VALUES) {
                List<int[]> now = pictures(target, dpr, value);
                if (first == null) first = now;
                for (int i = 0; i < now.size(); i++) {
                    String at = STYLES[i / SCENES.size()] + " / 場面 " + i % SCENES.size() + " / " + dpr + " / " + value;
                    if (!Arrays.equals(first.get(i), now.get(i))) wrong.add(at);
                    if (i % SCENES.size() == SELECTED && Arrays.equals(now.get(i), now.get(i - SELECTED))) wrong.add(at + "（選択の色が無い）");
                }
            }
        }
        return wrong;
    }

    /** 1 つの値の、全ての見た目と場面の絵（見た目ごとに {@link #SCENES} の順）。 */
    private static List<int[]> pictures(RendererMaker target, float dpr, String value) {
        List<int[]> out = new ArrayList<>();
        try (RenderBackend be = target.make(Math.round(W * dpr), Math.round(H * dpr), dpr)) {
            for (String style : STYLES) for (Consumer<HTMLInputElement> scene : SCENES) out.add(pixels(be, style, value, scene));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    private static int[] pixels(RenderBackend be, String style, String value, Consumer<HTMLInputElement> scene) {
        String html = "<!DOCTYPE html><style>body{margin:8px}input{font:16px sans-serif;" + style + "}</style><input id=t type=password>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            HTMLInputElement t = (HTMLInputElement) v.document().getElementById("t");
            t.setValue(value);
            t.focus();
            t.setSelectionRange(value.length(), value.length());
            t.blur();
            scene.accept(t);
            v.frame(10_016L, be, true);
            return be.pixmap().copy().pixels();
        }
    }
}
