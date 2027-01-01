package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.test_support.TestDocuments;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l4_paint.software_renderer.MotionPartialRepaintTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * 保つ画素の量と動く範囲（BX-301。計画書 §1.20 決定 CM・CN・§3.5d）: 段の併合は保つ層の動く範囲（補間の全部の時刻を覆う画面の範囲）で決まり、
 * 層は緩急の行き過ぎ・キーフレームの途中の値・回転と傾きを含めて動く範囲の外へ出ない（出れば形が変わるまで画面の全部を範囲にして全面で描く。
 * 数は {@link RetainedLayers#escapes}）。実際のページを 900×600 で描き続けても、保つ画素（16 KB のタイル）は動くページで 3 MB・showcase
 * （{@code backdrop-filter} 抜き）で 7 MB に収まり、持ち越す作業用の画素（毎フレーム中身を描き直す層の分だけ）は Humongous にならない。保つ画素は層を
 * 保たない描き方が毎フレーム作る画素（フィルターの作業用の画素など）と入れ替わるので、計画書の目標のヒープの差（動くページ 3 MB・showcase
 * 6 MB。2026-12-07 の実測は −2.3 MB・+2.6 MB）はこれより小さい。ヒープは別のプロセスで測る（{@code :core:memoryAndLatencyGate} の
 * {@code heap-pixels}）。
 */
class RetainedFootprintTest {
    private static final int W = 400, H = 300; // MotionPartialRepaintTest.Twin と同じ大きさ

    /** 動く範囲を見積もりにくい補間: 行き過ぎる緩急・途中で遠くへ出るキーフレーム・回転と拡大と傾き・遷移・段の緩急。 */
    private static final String MOTIONS = "<style>html,body{margin:0;background:transparent;font:12px sans-serif}"
            + "@keyframes over{from{transform:translateX(0)}to{transform:translateX(120px)}}"
            + "@keyframes detour{0%{transform:translate(0,0)}35%{transform:translate(140px,-30px) scale(1.6)}100%{transform:translate(20px,10px)}}"
            + "@keyframes twist{from{transform:rotate(-20deg) scale(.5) skewX(0deg)}to{transform:rotate(300deg) scale(1.3) skewX(25deg)}}"
            + "@keyframes hop{to{transform:translateY(-60px)}}"
            + ".a{position:absolute;width:30px;height:24px;background:#36c}"
            + ".s{position:absolute;width:40px;height:16px;background:#c63}"
            + ".t{transition:transform .3s cubic-bezier(.5,2.5,.5,1)}.t.on{transform:translate(90px,40px) rotate(45deg)}</style>"
            // 行き過ぎる緩急（y の最大 ≈ 1.44）と、手前へ戻る緩急（y の最小 ≈ −0.44）
            + "<div class=a style='left:10px;top:20px;animation:over .7s cubic-bezier(.5,2.5,.5,1) infinite alternate'></div>"
            + "<div class=a style='left:130px;top:60px;animation:over .6s cubic-bezier(.5,0,.5,-1.5) infinite'></div>"
            + "<div class=s style='left:300px;top:250px'></div>"
            + "<div class=a style='left:40px;top:120px;animation:detour 1.1s ease-in-out infinite'></div>"
            + "<div class=s style='left:20px;top:270px'></div>"
            + "<div class=a style='left:250px;top:80px;width:60px;animation:twist 1.3s linear infinite alternate'></div>"
            + "<div class=a style='left:330px;top:200px;animation:hop .9s steps(3,jump-both) infinite'></div>"
            + "<div id=tr class='a t' style='left:150px;top:180px'>t</div>";

    @Test
    void layersStayInsideTheirMotionEnvelopes() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(MOTIONS, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000;
            for (int i = 0; i < 160; i++) {
                if (i == 40) v.root().getNodeById("tr").setAttribute("class", "a t on");
                if (i == 100) v.root().getNodeById("tr").setAttribute("class", "a t");
                clock.advanceMillis(7);
                v.frame(t += 7, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            RetainedLayers rl = twin.partial.retainer();
            assertEquals(0, rl.escapes, "層が動く範囲の見積もりの外へ出た");
            // 見積もりは画面の全部へ逃げていない（小さな箱の動く範囲は画面の一部）
            int bounded = 0;
            for (int m = 0; m < 8; m++) {
                int[] e = rl.envelopeAt(m);
                if (e == null) break;
                if ((long) (e[2] - e[0]) * (e[3] - e[1]) < (long) W * H / 2) bounded++;
            }
            assertTrue(bounded >= 4, "動く範囲が画面の全部になった層が多い: " + bounded);
        }
    }

    @Test
    void realPagesHoldFewSparsePixels() throws IOException {
        String anim = Files.readString(TestDocuments.path("animation_test.html"));
        String show = Files.readString(Path.of("core/src/test/fixtures/resources/documents/demo-showcase.html"), StandardCharsets.UTF_8)
                .replace("</head>", "<style>*{backdrop-filter:none !important}</style></head>");
        check("animation_test", anim, 3L << 20);
        check("showcase", show, 7L << 20);
    }

    private static void check(String name, String html, long budget) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(900, 600, 1f);
             StandaloneHost v = new StandaloneHost(html, 900, 600, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(5_000_000_000L);
            v.clock(clock);
            long t = 5000;
            for (int i = 0; i < 120; i++) {
                clock.advanceMillis(16);
                v.frame(t += 16, be, true);
            }
            RetainedLayers rl = be.retainer();
            assertNotNull(rl);
            long held = rl.heldBytes();
            assertTrue(held > 0 && held <= budget, name + ": 保つ画素 " + held + " B が " + budget + " B を越える");
            // 毎フレーム中身を描き直す小さな層だけが作業用の画素を持ち越す（G1 の最小の領域 1 MB の半分を越える 1 枚の配列〈Humongous〉にならない）
            assertTrue(rl.scratchBytes() < 512 * 1024, name + ": 作業用の画素を大きく持ち越した: " + rl.scratchBytes());
            assertEquals(0, rl.escapes, name + ": 層が動く範囲の見積もりの外へ出た");
        }
    }
}
