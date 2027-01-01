package io.github.bulixengine.test_support.renderer_checks;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 文書全体（ビューポート）のスクロールの場面（BX-356。計画書 §3.6）。CPU（{@code ViewportScrollTest}）・GL（{@code GlViewportScrollTest}）・
 * Vulkan（{@code :core-vulkan} の {@code VkViewportScrollTest}）が、差分で描いた画素を毎フレーム全面で描いた画素と比べる
 * （{@link PartialRepaintCheck#script}）。
 *
 * <p>長い文書をホイール・{@code scrollTo}・キー（PageDown・End・Home）・アンカーで動かす。ビューポートに置いた {@code position: fixed} の帯、
 * ビューポートに貼り付く {@code sticky} の見出し、スクロールで動く絶対配置の箱、内側のスクロールの箱を持つ。</p>
 */
public final class ViewportScrollScenes {
    private ViewportScrollScenes() { }

    public static final int W = 320, H = 240;

    /** 長い文書（帯 40 本・高さ 4,000px）: 固定の帯・sticky の見出し・絶対配置の箱・内側のスクロールの箱・アンカーの的。 */
    public static String html() {
        StringBuilder sb = new StringBuilder("<style>html,body{margin:0}.band{height:100px}"
                + "#bar{position:fixed;left:0;bottom:0;width:100%;height:16px;background:#222}"
                + "#head{position:sticky;top:0;height:20px;background:#fc0}"
                + "#abs{position:absolute;left:200px;top:700px;width:60px;height:60px;background:#0aa}"
                + "#inner{height:120px;overflow:auto;background:#eee}#inner div{height:40px;border-bottom:1px solid #999}</style>"
                + "<div id=head>head</div><div id=abs></div><div id=bar></div>");
        for (int i = 0; i < 40; i++) {
            if (i == 3) {
                sb.append("<div id=inner>");
                for (int k = 0; k < 10; k++) sb.append("<div>row ").append(k).append("</div>");
                sb.append("</div>");
            }
            int c = (i * 47) % 256;
            sb.append("<div class=band ").append(i == 25 ? "id=target " : "").append("style='background:rgb(")
                    .append(c).append(',').append(255 - c).append(',').append((i * 91) % 256).append(")'>band ").append(i).append("</div>");
        }
        return sb.toString();
    }

    /**
     * 中身をビューポートの中身の層にできる長い文書（BX-356 ④）: {@link #html} から sticky の見出しを外し、fixed の帯に z-index を付け（中身の
     * 位置指定の項目より後に描く）、内側のスクロールの箱を重ねの文脈にした（スクロールバーを根の後の段に描かない）。
     */
    public static String retainedHtml() {
        String h = html().replace("<div id=head>head</div>", "").replace("#bar{position:fixed;", "#bar{position:fixed;z-index:5;")
                .replace("#inner{height:120px;overflow:auto;", "#inner{height:120px;overflow:auto;position:relative;z-index:0;");
        if (h.contains("id=head") || !h.contains("z-index:5") || !h.contains("z-index:0")) throw new IllegalStateException("場面の置き換えが外れた");
        return h;
    }

    /** 1 フレームごとに 1 つずつ行う手順（減速して動くスクロールは何フレームかに分かれる）。 */
    public static List<Consumer<StandaloneHost>> steps() {
        List<Consumer<StandaloneHost>> s = new ArrayList<>();
        s.add(h -> h.document().getDefaultView().scrollTo(0, 130));
        s.add(h -> h.document().getDefaultView().scrollTo(0, 260));
        s.add(h -> h.document().getDefaultView().scrollBy(0, -45));
        s.add(h -> {
            h.mouseMove(100, 60);
            h.scroll(0, -1);
        });
        for (int i = 0; i < 6; i++) s.add(h -> { });
        s.add(h -> h.keyDown(io.github.bulixengine.platform.window.KeyCodes.PAGE_DOWN, 0));
        for (int i = 0; i < 6; i++) s.add(h -> { });
        s.add(h -> h.document().getElementById("target").scrollIntoView());
        for (int i = 0; i < 6; i++) s.add(h -> { });
        s.add(h -> h.keyDown(io.github.bulixengine.platform.window.KeyCodes.END, 0));
        for (int i = 0; i < 6; i++) s.add(h -> { });
        s.add(h -> h.document().getDefaultView().scrollTo(0, 900));
        s.add(h -> h.document().getElementById("abs").setAttribute("style", "background:#a0a"));
        s.add(h -> h.document().getElementById("bar").setAttribute("style", "background:#c22")); // スクロールした所で留まる帯だけが変わる
        s.add(h -> h.document().getDefaultView().scrollBy(0, 37));
        s.add(h -> h.document().getDefaultView().scrollTo(0, 0));
        return s;
    }
}
