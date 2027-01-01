package io.github.bulixengine.test_support.renderer_checks.retained_layers;

/**
 * BX-276 の場面（画素の一致 {@link PartialRepaintCheck} と、RHI の命令を見る {@code GpuPartialRepaintRecordingTest} が共に使う）:
 * 散らばった 20 個の動く部品（ほかの動く部品と合わせて塊の上限 16 を超えるので合わせる）、2 つの塊にまたがる不透明度の層（層の鋏は塊ごとに 2 px 広げる）、止まったぼかしの層に
 * かかる動く部品（層は全面、重ねるのは塊の中だけ）、混合の層、角丸の切り抜きの中で動く部品、止まったカード。
 */
public final class ScatteredMotion {
    public static final int W = 600, H = 380;

    public static final String HTML = html();

    private ScatteredMotion() { }

    private static String html() {
        StringBuilder b = new StringBuilder("<style>body{margin:0;background:#eef;font:12px sans-serif}"
                + "@keyframes a{from{transform:translate(0,0)}to{transform:translate(14px,9px)}}"
                + "@keyframes r{from{transform:rotate(0deg)}to{transform:rotate(180deg)}}"
                + "@keyframes p{0%,100%{opacity:1}50%{opacity:.2}}"
                + "@keyframes c{from{background:#c33}to{background:#33c}}"
                + ".d{position:absolute;width:22px;height:16px;background:#c63;border-radius:4px}"
                + "#grp{position:absolute;left:0;top:0;width:560px;height:360px;opacity:.7}"
                + "#blur{position:absolute;left:220px;top:150px;width:120px;height:60px;filter:blur(2px)}"
                + "#blur b{display:block;margin:10px;width:60px;height:30px;background:#36c}"
                + "#mix{position:absolute;left:420px;top:40px;width:60px;height:40px;background:#0c9;mix-blend-mode:multiply;"
                + "animation:a 400ms infinite alternate}"
                + "#clip{position:absolute;left:40px;top:250px;width:90px;height:70px;border-radius:30px;overflow:hidden;background:#fff}"
                + "#clip i{display:block;width:50px;height:50px;background:#936;animation:r 500ms linear infinite}"
                + ".card{position:absolute;left:200px;top:260px;width:180px;height:60px;background:#fff;border:1px solid #99a}</style>"
                + "<div id=grp><div class=d style='left:12px;top:14px;animation:a 300ms infinite alternate'></div>"
                + "<div class=d style='left:520px;top:320px;animation:r 450ms linear infinite'></div></div>"
                + "<div id=blur><b></b></div>");
        String[] anim = {"a 350ms infinite alternate", "r 600ms linear infinite", "p 500ms infinite", "c 420ms infinite alternate"};
        int[][] at = {{60, 30}, {300, 20}, {500, 120}, {30, 180}, {460, 200}, {150, 110}, {360, 330}, {250, 90}, {100, 340}, {210, 140},
                {400, 100}, {560, 250}, {120, 60}, {330, 200}, {20, 100}, {480, 300}, {270, 330}, {560, 90}, {170, 200}, {420, 160}};
        for (int i = 0; i < at.length; i++) {
            b.append("<div class=d style='left:").append(at[i][0]).append("px;top:").append(at[i][1]).append("px;animation:")
                    .append(anim[i % anim.length]).append("'></div>");
        }
        return b.append("<div id=mix></div><div id=clip><i></i></div><div class=card>static card</div>").toString();
    }
}
