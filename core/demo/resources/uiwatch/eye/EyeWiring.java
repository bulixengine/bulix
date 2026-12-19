import io.github.bulixengine.host.View;
import java.util.function.Consumer;

/**
 * 監視モードの見本 {@code eye.html} の振る舞い（台本の {@code wire} が名指しする）: 光のボタンを押すと、反射の遅れ 200 ms の後に
 * 瞳孔が縮んで戻る。時刻は面の時計（Window の {@code setTimeout}）なので、台本どおりに流せば毎回同じフレームで始まる。
 * このファイルは監視モードがフォルダから読んでコンパイルする（Gradle はコンパイルしない）。保存すると、比べる元の版の配線と比べ直す。
 */
public final class EyeWiring implements Consumer<View> {
    @Override
    public void accept(View s) {
        var window = s.window();
        var pupil = window.getDocument().getElementById("pupil");
        window.getDocument().getElementById("light").addEventListener("click", e -> window.setTimeout(() -> pupil.setAttribute("class", "react"), 200));
    }
}
