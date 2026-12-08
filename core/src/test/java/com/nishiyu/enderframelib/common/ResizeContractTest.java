package com.nishiyu.enderframelib.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** M8-5 ③: 視口に依る箱（直交する書字方向の根・絶対位置の箱の {@code vw}/{@code vh}）はリサイズで前回の断片を使い回さない。 */
class ResizeContractTest {
    // ---- リサイズ: 視口に依る箱は、前回の断片を使い回さずに解き直す

    private static List<String> sigs(StandaloneHost v) {
        return TestItems.of(v.ui()).stream()
                .map(MutationScenario::sig).toList();
    }

    /** 320x240 で描いてから大きさを変えた結果が、最初から変えた後の大きさで開いた面と一致する。 */
    private static void assertResizeMatchesScratch(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        var font = com.nishiyu.enderframelib.core.text.model.FontResolver.FALLBACK;
        try (var v = new StandaloneHost(html, 320, 240, font);
             var be = new MutationScenario.NoDraw()) {
            long now = 1000;
            v.frame(now, be, true);
            for (int[] size : new int[][] {{480, 160}, {200, 300}, {320, 240}}) {
                v.resize(size[0], size[1]);
                now += 16;
                v.frame(now, be, true);
                ResizeSettle.frameUntilApplied(v, be, now);
                List<String> inc = sigs(v);
                try (var fresh = new StandaloneHost(html, size[0], size[1], font);
                     var be2 = new MutationScenario.NoDraw()) {
                    fresh.frame(1000, be2, true);
                    assertEquals(sigs(fresh), inc, "リサイズ " + size[0] + "x" + size[1]);
                }
            }
        }
    }

    @Test
    void orthogonalRootFollowsViewportResize() {
        assertResizeMatchesScratch("<div style='width:300px'><div style='writing-mode:vertical-rl;height:50vh'>abc def ghi</div>"
                + "<div style='writing-mode:vertical-lr;block-size:30vw;inline-size:40vh'>x</div></div>");
    }

    /** 包含ブロックの高さが auto の直交する根の行の長さは初期包含ブロック（CSS Writing Modes 4 §7.3）: 視口の高さが変われば組み直す。 */
    @Test
    void orthogonalRootOnInitialContainingBlockFollowsResize() {
        assertResizeMatchesScratch("<div><div style='writing-mode:vertical-rl'>aaa bbb ccc ddd eee fff ggg hhh iii jjj kkk lll mmm nnn"
                + " ooo ppp qqq rrr sss ttt uuu vvv www xxx yyy zzz</div></div>");
    }

    /** {@code @position-try} の中の視口の単位は、リサイズで選び直しと位置を解き直す。 */
    @Test
    void atPositionTryWithViewportUnitsFollowsResize() {
        assertResizeMatchesScratch("<style>@position-try --p{top:anchor(--a top);left:10vw;width:20vw;height:10vh}</style>"
                + "<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:150px;top:150px;width:40px;height:20px;anchor-name:--a'></div>"
                + "<div style='position:absolute;position-anchor:--a;top:anchor(bottom);left:anchor(left);width:30vw;height:30vh;"
                + "position-try-fallbacks:--p'>t</div></div>");
    }

    @Test
    void positionTryFollowsViewportResize() {
        assertResizeMatchesScratch("<div style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;left:10px;top:10px;width:40vw;height:20vh;background:red'></div></div>");
    }
}
