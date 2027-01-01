package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 部品の種類（{@code input} の {@code type}）は箱の木が 1 回決め、レイアウトは決めた種類だけを読む（BX-319 完了ゲート。番人 {@code css-parse}・
 * {@code dom-tag} の {@code ReplacedFlow}）。{@code type} は ASCII の大文字小文字を区別しない列挙の属性（HTML §2.3.3）で、以前は
 * レイアウトの幅と高さが文字列をそのまま比べ、{@code type=CHECKBOX} のチェックボックスを文字の入力欄の大きさ（幅 90）で組んだ
 * （ベースラインの判定と描画は大文字小文字を区別しない）。
 */
class ReplacedControlKindTest {

    private static final String HTML = "<html><body style='margin:0;font:16px sans-serif'><div>"
            + "<input id=c1 type=checkbox><input id=c2 type=CHECKBOX>"
            + "<input id=r1 type=radio><input id=r2 type=Radio>"
            + "<input id=g1 type=range><input id=g2 type=RANGE>"
            + "<input id=t1 type=text><input id=t2 type=TEXT>"
            + "</div></body></html>";

    private static void assertSameBox(LayoutFragment f, String lower, String upper) {
        float[] a = SpikeView.find(f, lower), b = SpikeView.find(f, upper);
        assertNotNull(a, lower);
        assertNotNull(b, upper);
        assertEquals(a[2], b[2], 0.01f, upper + " の幅が " + lower + " と違う");
        assertEquals(a[3], b[3], 0.01f, upper + " の高さが " + lower + " と違う");
    }

    @Test
    void inputTypesMatchCaseInsensitively() {
        var f = new SpikeView(HTML, 800, 300).frame();
        assertSameBox(f, "c1", "c2");
        assertSameBox(f, "r1", "r2");
        assertSameBox(f, "g1", "g2");
        assertSameBox(f, "t1", "t2");
    }
}
