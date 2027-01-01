package io.github.bulixengine.whole_page.form_controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/**
 * select の部品の見た目を Chrome（Windows・ライトテーマ）に合わせる。Chrome を撮って確かめた描き方: {@code appearance: auto} の select は
 * OS の部品で角が丸く、{@code menulist-button}（CSS の箱に下向きのボタン）・{@code none} と、作者が枠線か背景を書いた select は CSS の箱
 * のまま角が四角い（UA の html.css の select は角を丸めない。作者の値が UA と同じ白い背景でも、書いたことで決まる）。作者の角丸はどの場合も効く。
 *
 * <p>何が壊れていたか: 以前は UA のスタイルシートが select の角を常に丸め、{@code menulist-button} が {@code auto} と同じ絵だった（WPT の
 * {@code css-ui/appearance-menulist-button-002}。BX-293 の完了ゲートで直した）。</p>
 */
class SelectAppearanceTest {
    private static final int BORDER = 0xFF767676;

    @Test
    void onlyAnUnstyledAutoSelectHasTheNativeRoundedCorners() {
        for (String rounded : new String[]{"", "appearance:auto", "-webkit-appearance:auto", "appearance:menulist", "appearance:button",
                "appearance:textfield", "color:red;padding:0 9px", "background:revert", "background-color:red;border-color:red;all:revert",
                "background:red;background:revert"}) {
            assertNotEquals(BORDER, corner(rounded), "「" + rounded + "」の select は部品の丸い角");
        }
        for (String square : new String[]{"appearance:menulist-button", "-webkit-appearance:menulist-button", "appearance:none",
                "background:yellow", "border-style:dashed", "appearance:auto;border:2px solid #767676",
                "background-color:white", "border-top-left-radius:2px;border-top-left-radius:0"}) {
            assertEquals(BORDER, corner(square), "「" + square + "」の select は CSS の箱の四角い角");
        }
        assertNotEquals(BORDER, corner("appearance:menulist-button", "<select multiple><option>a</option></select>"),
                "一覧の select の menulist-button は auto と同じ");
        assertNotEquals(BORDER, corner("appearance:none;border-radius:6px"), "作者の角丸は効く");
    }

    /** 左上の角の画素（白い地。四角い角なら枠の色そのもの）。 */
    private static int corner(String style) {
        return corner(style, "<select><option>select</option></select>");
    }

    private static int corner(String style, String select) {
        String html = "<style>body{margin:0}select{position:absolute;left:10px;top:10px;" + style + "}</style>" + select;
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(120, 60, 1f).clearColor(0xFFFFFFFF);
             StandaloneHost h = new StandaloneHost(html, 120, 60, FontResolver.FALLBACK)) {
            h.frame(1000, sw, true);
            return sw.pixmap().get(10, 10);
        }
    }
}
