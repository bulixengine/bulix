import com.nishiyu.enderframelib.api.WebViewSurface;
import java.util.function.Consumer;

/**
 * 監視モードの見本 {@code eye.html} の振る舞い（台本の {@code wire} が名指しする）: 光のボタンを押すと、反射の遅れ 200 ms の後に
 * 瞳孔が縮んで戻る。時刻は面の時計（{@code setTimeout}）なので、台本どおりに流せば毎回同じフレームで始まる。
 * このファイルは監視モードがフォルダから読んでコンパイルする（Gradle はコンパイルしない）。保存すると、比べる元の版の配線と比べ直す。
 */
public final class EyeWiring implements Consumer<WebViewSurface> {
    @Override
    public void accept(WebViewSurface s) {
        var pupil = s.dom().getElementById("pupil");
        s.dom().getElementById("light").addEventListener("click", e -> s.setTimeout(() -> pupil.setAttribute("class", "react"), 200));
    }
}
