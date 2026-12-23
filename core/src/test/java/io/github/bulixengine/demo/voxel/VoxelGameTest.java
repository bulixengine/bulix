package io.github.bulixengine.demo.voxel;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import io.github.bulixengine.extension.scene3d.TextureFilter;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLElement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** ブロックのゲーム（P6e の目標の場面）: 台本どおりに遊べて、塊の形をどこでどの順に組んでも同じ世界になる。 */
class VoxelGameTest {
    private static final int W = 480, H = 270;

    private static View view() throws Exception {
        return BulixEngine.html(Files.readString(Path.of("core/demo/resources/voxel/voxel.html"))).size(W, H).manualTime()
                .extension(OfficialExtensions.scene3d()).build();
    }

    @Test
    void theReplayWalksDigsPlacesAndUsesEveryScreen() throws Exception {
        try (View v = view()) {
            VoxelGame[] made = new VoxelGame[1];
            v.post(w -> made[0] = VoxelGame.in(v, Runnable::run, 100, 3)).join();
            VoxelGame g = made[0];
            Document doc = v.window().getDocument();
            VoxelReplay replay = new VoxelReplay(W, H);
            int before = g.commits();
            double[] start = g.position();
            for (int n = 0; n < VoxelReplay.FRAMES; n++) {
                replay.at(n, v.input()::dispatch);
                v.stepLogic(n * 1000.0 / 60);
                assertEquals(0, g.pendingChunks(), "同じスレッドで組めば、フレームの終わりに残らない");
                double[] at = g.position();
                for (double up : new double[] {0, 1.5}) {
                    int kind = g.block((int) Math.floor(at[0]), (int) Math.floor(at[1] - up), (int) Math.floor(at[2]));
                    assertFalse(Block.solid(kind), "体がブロックに入った: フレーム " + n + " " + Block.of(kind).name());
                }
                if (n == 200) assertNotNull(g.target(), "地面のブロックを見ている");
                if (n == VoxelReplay.BAG - 1) {
                    assertTrue(Math.hypot(g.position()[0] - start[0], g.position()[2] - start[2]) > 20, "歩いた");
                    assertTrue(g.commits() > before + 10, "壊す・置く・新しい塊で、形を組み直した");
                }
                if (n == VoxelReplay.BAG + 30) assertTrue(doc.getElementById("bag").getClassList().contains("open"), "持ち物");
                if (n == VoxelReplay.MENU + 20) {
                    assertTrue(doc.getElementById("menu").getClassList().contains("open"), "メニュー");
                    assertNull(doc.getPointerLockElement(), "メニューの間はカーソルを放す");
                }
                if (n == VoxelReplay.AGAIN - 1) assertEquals("ようこそ " + VoxelReplay.NAME, doc.getElementById("signSaid").getTextContent(), "看板に IME で書いた");
                if (n % 90 == 89) assertTrue(v.render(v.frames().committed().orElseThrow(), n * 1000.0 / 60));
            }
            assertSame(g.window().getElement(), doc.getPointerLockElement(), "また歩いている");
            assertTrue(Math.hypot(g.position()[0] - 0.5, g.position()[2] + 1.6) > 5, "看板の前から歩いた");
        }
    }

    @Test
    void aBlockIsDugCollectedCraftedAndPlaced() throws Exception {
        try (View v = view()) {
            VoxelGame[] made = new VoxelGame[1];
            v.post(w -> made[0] = VoxelGame.in(v, Runnable::run, 100, 2)).join();
            VoxelGame g = made[0];
            Document doc = v.window().getDocument();
            double[] time = {0};
            v.post(w -> g.stand(4.5, Terrain.VILLAGE, 7.5, 0, -1.1)).join();
            step(v, time, 5);
            press(v, MouseButton.LEFT, true, W * 0.95, H * 0.3); // 操作を始める
            press(v, MouseButton.LEFT, false, W * 0.95, H * 0.3);
            step(v, time, 2);
            int[] at = g.target();
            assertNotNull(at);
            while (g.block(at[0], at[1], at[2]) != Block.GRASS) { // 上に草花があれば、先に刈る
                press(v, MouseButton.LEFT, true, W * 0.95, H * 0.3);
                step(v, time, 8);
                press(v, MouseButton.LEFT, false, W * 0.95, H * 0.3);
                step(v, time, 2);
                at = g.target();
            }
            press(v, MouseButton.LEFT, true, W * 0.95, H * 0.3);
            step(v, time, 20);
            assertEquals(Block.GRASS, g.block(at[0], at[1], at[2]), "0.6 秒かかる");
            step(v, time, 20);
            press(v, MouseButton.LEFT, false, W * 0.95, H * 0.3);
            assertEquals(Block.AIR, g.block(at[0], at[1], at[2]), "掘れた");
            v.post(w -> g.stand(4.5, Terrain.VILLAGE, 7.0, 0, -1.1)).join();
            step(v, time, 90);
            long bag = icons(doc, "items");
            assertEquals(6, bag, "初めの 5 種類に、拾った土が加わった");

            v.input().dispatch(HostInput.keyDown("e", "KeyE", 0));
            v.input().dispatch(HostInput.keyUp("e", "KeyE", 0));
            step(v, time, 2);
            v.post(w -> ((HTMLElement) doc.getElementById("recipes").getChildren().item(0)).click()).join(); // 原木 → 板材
            assertEquals("31", doc.getElementById("belt").getChildren().item(3).getTextContent(), "原木を 1 つ使った");
            assertEquals(7, icons(doc, "items"), "板材の升がいっぱいなので、新しい升に入る");
            v.input().dispatch(HostInput.keyDown("e", "KeyE", 0));
            v.input().dispatch(HostInput.keyUp("e", "KeyE", 0));
            v.input().dispatch(HostInput.keyDown("3", "Digit3", 0));
            v.input().dispatch(HostInput.keyUp("3", "Digit3", 0));
            step(v, time, 2);
            v.post(w -> g.stand(4.5, Terrain.VILLAGE, 7.5, 0, -1.1)).join();
            step(v, time, 2);
            press(v, MouseButton.RIGHT, true, W * 0.95, H * 0.3);
            press(v, MouseButton.RIGHT, false, W * 0.95, H * 0.3);
            step(v, time, 1);
            assertEquals("63", doc.getElementById("belt").getChildren().item(2).getTextContent(), "板材を 1 つ置いた");
        }
    }

    private static long icons(Document doc, String grid) { return doc.getElementById(grid).querySelectorAll("img").getLength(); }

    private static void step(View v, double[] time, int frames) {
        for (int i = 0; i < frames; i++) v.stepLogic(time[0] += 1000.0 / 60);
    }

    private static void press(View v, MouseButton button, boolean down, double x, double y) {
        v.input().dispatch(HostInput.pointerMove(x, y));
        v.input().dispatch(HostInput.pointerButton(button, down));
    }

    @Test
    void whereAndWhenChunksAreBuiltDoesNotChangeTheWorld() throws Exception {
        int[] here = world(Runnable::run, () -> { });
        ArrayDeque<Runnable> late = new ArrayDeque<>();
        assertArrayEquals(here, world(late::add, () -> { // 1 段に 1 つだけ、後に頼んだ方から動く
            if (!late.isEmpty()) late.pollLast().run();
        }), "遅れて、順番も替わって組んだ世界");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            assertArrayEquals(here, world(pool, () -> { }), "3 本のスレッドで組んだ世界");
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    /** 歩きながら、組んでいる途中の塊も変えた世界の絵。 */
    private static int[] world(Executor builders, Runnable step) throws Exception {
        try (View v = view()) {
            Scene[] scene = new Scene[1];
            Chunks[] made = new Chunks[1];
            v.post(w -> {
                var api = v.extensions().require(Scene3D.class);
                Scene s = scene[0] = api.createScene();
                var window = api.viewport("world").orElseThrow();
                window.setScene(s);
                var eye = s.createPerspectiveCamera(70, 0.1, 400);
                eye.setPosition(24, 62, 44);
                eye.lookAt(24, 32, 4);
                window.setCamera(eye);
                s.add(s.createAmbientLight(0xFFFFFF, 1));
                TextureAtlas atlas = Tiles.atlas();
                var tiles = atlas.createTexture(s).withFilter(TextureFilter.NEAREST);
                made[0] = new Chunks(s, atlas, s.createMaterial().setAlphaTest(0.5).setMap(tiles),
                        s.createMaterial().setTransparent(true).setOpacity(0.6).setMap(tiles), 2, builders, 4, t -> v.post(x -> t.run()));
            }).join();
            Chunks chunks = made[0];
            for (int i = 0; i < 40; i++) {
                int n = i;
                v.post(w -> {
                    chunks.frame(n * 1.2, 0);
                    for (int k = 0; k < 3; k++) chunks.set(15 + n % 4, Terrain.height(15 + n % 4, k) + n / 8, k - 1, n % 5 == 4 ? Block.AIR : 1 + (n + k) % 8);
                }).join();
                step.run();
                v.stepLogic(i * 16);
            }
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            int[] left = {1};
            while (left[0] > 0) {
                assertTrue(System.nanoTime() < until, "組み終わらない");
                step.run();
                v.post(w -> {
                    chunks.frame(39 * 1.2, 0);
                    left[0] = chunks.pending();
                }).join();
                Thread.onSpinWait();
            }
            v.post(w -> assertEquals(chunks.shapes(), scene[0].getStats().drawable(), "外した塊の形が残らない")).join();
            v.stepLogic(1000);
            assertTrue(v.render(v.frames().committed().orElseThrow(), 1000));
            return v.pixels();
        }
    }

    @Test
    void aResultThatArrivesAfterTheSceneIsGoneIsDropped() throws Exception {
        try (View v = view()) {
            ArrayDeque<Runnable> late = new ArrayDeque<>();
            VoxelGame[] made = new VoxelGame[1];
            v.post(w -> made[0] = VoxelGame.in(v, late::add, 4, 2)).join();
            assertFalse(late.isEmpty());
            v.post(w -> made[0].scene().dispose()).join();
            while (!late.isEmpty()) late.poll().run();
            v.stepLogic(16);
            assertEquals(0, made[0].commits());
        }
    }
}
