package io.github.bulixengine.test_support.renderer_checks;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * パスワードの欄の画素から、値が分からないこと（BX-410）: 元の文字の違う、伏せ字の数の同じ値が、どの場面でも同じ画素になる。CPU（{@code PasswordSecrecyTest}）・GL
 * （{@code GlPasswordFieldTest}）・Vulkan（{@code VkPasswordFieldTest}）が同じ場面を描く。
 */
public final class PasswordFieldCheck {
    private PasswordFieldCheck() { }

    /** 1 倍の描画先 {@code (w, h, dpr)} を作る口。 */
    @FunctionalInterface
    public interface Target {
        RenderBackend make(int w, int h, float dpr);
    }

    private static final int W = 320, H = 60;
    /** どれも伏せ字 5 つ。幅の違う字・空白・絵文字・結合文字・右から左の字・全角の字。 */
    private static final String[] VALUES = {"abcde", "iiiii", "WWWWW", "a b c", "1\uD83D\uDE0034e\u0301", "\u0645\u0631\u062D\u0628\u0627", "\u6F22\u5B57\u304B\u306A\uFF01"};
    private static final String[] STYLES = {"", "font:20px serif;letter-spacing:3px", "text-align:right;color:#c00", "text-transform:uppercase;direction:rtl", "width:40px;text-overflow:ellipsis",
            "border-radius:8px;background:#ffd;font-weight:bold"};

    /** 値ごとの絵の違う場面の名前（{@code target} で描く。合格なら空）。 */
    public static List<String> run(Target target) {
        List<String> wrong = new ArrayList<>();
        for (float dpr : new float[] {1f, 1.5f}) {
            for (String style : STYLES) {
                List<Consumer<HTMLInputElement>> scenes = List.of(t -> { }, HTMLInputElement::focus, t -> {
                    t.focus();
                    t.select();
                });
                for (int i = 0; i < scenes.size(); i++) {
                    int[] first = null;
                    for (String value : VALUES) {
                        int[] now = pixels(target, dpr, style, value, scenes.get(i));
                        if (first == null) first = now;
                        else if (!java.util.Arrays.equals(first, now)) wrong.add(style + " / 場面 " + i + " / " + dpr + " / " + value);
                    }
                }
            }
        }
        return wrong;
    }

    private static int[] pixels(Target target, float dpr, String style, String value, Consumer<HTMLInputElement> scene) {
        String html = "<!DOCTYPE html><style>body{margin:8px}input{font:16px sans-serif;" + style + "}</style><input id=t type=password>";
        try (RenderBackend be = target.make(Math.round(W * dpr), Math.round(H * dpr), dpr); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            HTMLInputElement t = (HTMLInputElement) v.document().getElementById("t");
            t.setValue(value);
            t.focus();
            t.setSelectionRange(value.length(), value.length());
            t.blur();
            scene.accept(t);
            v.frame(10_016L, be, true);
            return be.pixmap().copy().pixels();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
