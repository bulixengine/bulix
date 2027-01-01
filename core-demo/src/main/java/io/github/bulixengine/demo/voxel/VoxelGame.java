package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.event.WheelEvent;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.scene3d.Mesh;
import io.github.bulixengine.api.scene3d.Panel3D;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.Scene3D;
import io.github.bulixengine.api.scene3d.TextureAtlas;
import io.github.bulixengine.api.scene3d.Viewport3D;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.material.TextureFilter;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * ブロックの世界で遊ぶ小さなゲーム（BX-213L の目標の場面）: 歩くと塊が足され、ブロックを掘って集め、置き、作る。上に HTML の HUD・持ち物・メニューを
 * 重ね、世界の中に HTML の看板を立てる。公開 API だけで書いてあり、同じソースをエンジンの窓・計測器・Minecraft の中の画面で動かす。
 *
 * <p>論理の側で作って使う。塊の形だけを {@code builders} で組む（{@link Chunks}）。</p>
 */
public final class VoxelGame {
    /** 看板の立つ所と、看板を読む所までの距離（{@link VoxelReplay} と同じ）。 */
    private static final double SIGN_X = -4.5, SIGN_Z = 2.5, SIGN_FAR = 2.4;
    private static final double SPAWN_X = 0.5, SPAWN_Z = 11.5, EAT = 0.9, AGAIN = 0.22, DOUBLE_TAP = 300;

    private final Document doc;
    private final boolean world;
    private final Viewport3D window;
    private final Scene scene;
    private final PerspectiveCamera eye;
    private final Chunks chunks;
    private final Sky sky;
    private final Herd herd;
    private final Effects effects;
    private final Hand hand;
    private final Bag bag;
    private final Player player;
    private final Set<String> held = new HashSet<>();
    private double last = Double.NaN, now;
    private Player.Target target, digging;
    private double dug, chipped, placeAfter, eaten, lit = 1, named, struck, tapped, shift;
    private boolean left, right, dashing, settled;
    /** 自分から捕捉を解いた知らせを待っている。 */
    private boolean released;
    private String whereText = "", loadText = "";
    private int health = -1, food = -1;

    /**
     * @param builders 塊の形を組む実行器（呼び手のスレッドでもよい）
     * @param logic    仕事を論理の側へ戻す口（{@code task -> view.post(w -> task.run())}）
     * @param perFrame 1 フレームに組み始める塊の数
     * @param radius   塊を足す半径（塊の数）。負なら世界を作らず映さない（3D の費用を比べる相手。頁・操作・HUD は同じ）
     */
    public VoxelGame(Document doc, Scene3D scene3d, Executor builders, Consumer<Runnable> logic, int perFrame, int radius) {
        this.doc = doc;
        this.window = scene3d.viewport("world").orElseThrow();
        this.scene = scene3d.createScene();
        this.world = radius >= 0;
        if (world) window.setScene(scene);
        eye = scene.createPerspectiveCamera(Player.SIGHT, 0.05, 1200);
        if (world) window.setCamera(eye);
        sky = new Sky(scene, Math.max(1, radius) * 16);

        TextureAtlas atlas = Tiles.atlas();
        var tiles = atlas.createTexture(scene).withFilter(TextureFilter.NEAREST);
        Material ground = scene.createMaterial().setRoughness(1).setAlphaTest(0.5).setMap(tiles);
        Material water = scene.createMaterial().setRoughness(0.35).setTransparent(true).setOpacity(0.72).setDoubleSided(true).setMap(tiles);
        Material hurt = scene.createMaterial().setRoughness(1).setColor(0xFF7070).setMap(tiles);
        chunks = new Chunks(scene, atlas, ground, water, radius, builders, perFrame, logic);
        player = new Player(chunks);
        player.stand(SPAWN_X, Terrain.VILLAGE, SPAWN_Z, 0, -0.08);
        Models models = new Models(scene, atlas);
        herd = new Herd(models, ground, hurt, chunks);
        effects = new Effects(models, ground, chunks);
        hand = new Hand(models, ground);
        bag = new Bag(doc);
        buildSign(models, ground);
        wire();
        bars();
        chunks.frame(player.body.x, player.body.z);
        scene.setAnimationLoop(this::frame);
    }

    /** 公開のビュー（{@code OfficialExtensions.scene3d()} を入れたもの）の今の文書に作る（論理の側から）。 */
    public static VoxelGame in(View view, Executor builders, int perFrame, int radius) {
        return new VoxelGame(view.window().getDocument(), view.extensions().require(Scene3D.class), builders, task -> view.post(w -> task.run()), perFrame, radius);
    }

    public Scene scene() { return scene; }

    public Viewport3D window() { return window; }

    /** まだ組み終えていない塊の数・形へ取り込んだ回数・今ある塊の数。 */
    public int pendingChunks() { return chunks.pending(); }

    public int commits() { return chunks.commits(); }

    public int chunks() { return chunks.count(); }

    /** 視点の位置（{@code x, y, z}）。 */
    public double[] position() { return new double[] {player.body.x, player.eyeY(), player.body.z}; }

    /** ワールドの座標のブロックの種類（0 は空気）。 */
    public int block(int x, int y, int z) { return chunks.block(x, y, z); }

    /** 見ているブロック（{@code x, y, z}。届かなければ null）。 */
    public int[] target() { return target == null ? null : new int[] {target.x(), target.y(), target.z()}; }

    /** 撮影のために、時刻（時）を進める。 */
    void hour(double hour) { shift = Sky.until(now + shift, hour); }

    /** 撮影のために、立つ所（足もと）と向きを決める。 */
    void stand(double x, double y, double z, double yaw, double pitch) { player.stand(x, y, z, yaw, pitch); }

    private void buildSign(Models models, Material wood) {
        Panel3D panel = scene.createPanel();
        panel.setPixelsPerUnit(90);
        panel.setPosition(SIGN_X, Terrain.VILLAGE + Player.EYE, SIGN_Z);
        panel.getElement().setAttribute("class", "sign");
        panel.getElement().setInnerHTML("<b>村の看板</b><input id='signName' value=''><button id='signGo'>名前を付ける</button><span id='signSaid'>名前を入れてください</span>");
        scene.add(panel);
        var post = models.box(-0.08, 0, -0.08, 0.08, 2.6, 0.08, Tiles.id("log"));
        var board = models.box(-1.36, 0.76, -0.04, 1.36, 2.48, 0, Tiles.id("plank"));
        for (Mesh m : new Mesh[] {models.mesh(post, wood, SIGN_X - 1.42, Terrain.VILLAGE, SIGN_Z), models.mesh(post, wood, SIGN_X + 1.42, Terrain.VILLAGE, SIGN_Z),
                models.mesh(board, wood, SIGN_X, Terrain.VILLAGE, SIGN_Z - 0.01)}) scene.add(m);
        doc.getElementById("signGo").addEventListener("click", e -> doc.getElementById("signSaid")
                .setTextContent("ようこそ " + ((HTMLInputElement) doc.getElementById("signName")).getValue()));
    }

    // ------------------------------------------------------------------ 操作

    private boolean playing() { return doc.getPointerLockElement() == window.getElement(); }

    /** 持ち物・メニュー・倒れた画面を開く（空なら閉じて操作へ戻る）。 */
    private void open(String overlay) {
        bag.close();
        for (String id : new String[] {"bag", "menu", "dead"}) doc.getElementById(id).getClassList().toggle("open", id.equals(overlay));
        if (overlay.isEmpty()) window.getElement().requestPointerLock();
        else release();
    }

    /** 自分から操作をやめる（メニューは開かない）。 */
    private void release() {
        if (!playing()) return;
        released = true;
        doc.exitPointerLock();
    }

    private boolean isOpen(String overlay) { return doc.getElementById(overlay).getClassList().contains("open"); }

    private void wire() {
        Element view = window.getElement();
        view.addEventListener("mousedown", e -> {
            if (!playing()) return;
            int button = ((MouseEvent) e).getButton();
            if (button == 0) {
                left = true;
                strike();
            } else if (button == 2) {
                right = true;
                placeAfter = 0;
                use();
            } else if (button == 1 && target != null) {
                bag.pick(chunks.block(target.x(), target.y(), target.z()));
                name();
            }
        });
        view.addEventListener("click", e -> {
            if (!playing() && doc.getElementById("signName") != doc.getActiveElement()) open("");
        });
        view.addEventListener("mousemove", e -> {
            if (playing()) player.turn(((MouseEvent) e).getMovementX(), ((MouseEvent) e).getMovementY());
        });
        view.addEventListener("wheel", e -> {
            if (playing()) choose(bag.slot() + (((WheelEvent) e).getDeltaY() > 0 ? 1 : -1));
        });
        doc.addEventListener("mouseup", e -> {
            if (((MouseEvent) e).getButton() == 0) left = false;
            else if (((MouseEvent) e).getButton() == 2) right = false;
        });
        doc.addEventListener("pointerlockchange", e -> {
            held.clear();
            left = right = dashing = false;
            if (!playing() && !released) open("menu"); // Escape は捕捉を解くだけで頁へは届かない
            released = false;
            doc.getElementById("help").setAttribute("style", "display:none"); // 初めの 1 度だけ出す
        });
        doc.addEventListener("keydown", e -> {
            if (!(doc.getActiveElement() instanceof HTMLInputElement)) key(((KeyboardEvent) e).getCode(), ((KeyboardEvent) e).isRepeat());
        });
        doc.addEventListener("keyup", e -> {
            String code = ((KeyboardEvent) e).getCode();
            held.remove(code);
            if (code.equals("KeyW")) dashing = false;
        });
        doc.getElementById("resume").addEventListener("click", e -> open(""));
        doc.getElementById("home").addEventListener("click", e -> visitSign());
        doc.getElementById("again").addEventListener("click", e -> {
            player.health = player.food = Player.FULL;
            player.stand(SPAWN_X, Terrain.VILLAGE, SPAWN_Z, 0, -0.08);
            open("");
        });
        doc.getElementById("shadow").addEventListener("click", e -> {
            sky.sun.setCastShadow(!sky.sun.isCastShadow());
            doc.getElementById("shadow").setTextContent(sky.sun.isCastShadow() ? "影: オン" : "影: オフ");
        });
        doc.getElementById("jump").addEventListener("click", e -> {
            player.autoJump = !player.autoJump;
            doc.getElementById("jump").setTextContent(player.autoJump ? "自動ジャンプ: オン" : "自動ジャンプ: オフ");
        });
    }

    private void key(String code, boolean repeat) {
        if (isOpen("dead")) return;
        if (code.equals("KeyE")) open(isOpen("bag") ? "" : "bag");
        else if (code.equals("KeyH")) visitSign();
        else if (code.equals("Escape")) open(isOpen("menu") || isOpen("bag") ? "" : "menu");
        else if (code.startsWith("Digit") && code.charAt(5) > '0') choose(code.charAt(5) - '1');
        else if (playing()) {
            held.add(code);
            if (code.equals("ControlLeft")) dashing = true;
            if (code.equals("KeyW") && !repeat) { // 続けて 2 度押すと走る
                if (now * 1000 - tapped < DOUBLE_TAP) dashing = true;
                tapped = now * 1000;
            }
            if (code.equals("KeyQ") && bag.hand() != Block.AIR) {
                double[] d = player.direction();
                effects.drop(bag.hand(), player.body.x, player.body.y + 1.4, player.body.z, d[0] * 6, d[1] * 6 + 1.5, d[2] * 6);
                bag.use();
            }
        }
    }

    private void choose(int slot) {
        bag.select(slot);
        name();
    }

    /** 持ち替えた物の名前を、少しの間だけ出す。 */
    private void name() {
        Element label = doc.getElementById("name");
        label.setTextContent(bag.hand() == Block.AIR ? "" : Block.of(bag.hand()).name());
        label.getClassList().add("on");
        named = now + 1.6;
    }

    /** 看板の前に立ち、HTML を触れるようにする。 */
    private void visitSign() {
        player.stand(SIGN_X, Terrain.VILLAGE, SIGN_Z + SIGN_FAR, 0, 0);
        for (String id : new String[] {"bag", "menu"}) doc.getElementById(id).getClassList().remove("open");
        bag.close();
        release();
        chunks.frame(player.body.x, player.body.z);
    }

    // ------------------------------------------------------------------ 掘る・置く・使う

    /** 左を押した瞬間: 手を振り、ブロックより手前に動物がいれば叩く。 */
    private void strike() {
        hand.swing();
        if (herd.strike(player.body.x, player.eyeY(), player.body.z, player.direction(), blockFar(), true, effects) < 0) return;
        left = false;
        struck = now;
    }

    private double blockFar() {
        return target == null ? 4 : Math.min(4, Math.hypot(Math.hypot(target.x() + 0.5 - player.body.x, target.z() + 0.5 - player.body.z), target.y() + 0.5 - player.eyeY()));
    }

    /** 左を押し続けている間、見ているブロックを掘る。 */
    private void dig(double dt) {
        if (!left || target == null) {
            digging = null;
            dug = 0;
            return;
        }
        if (!target.same(digging)) dug = 0;
        digging = target;
        int kind = chunks.block(target.x(), target.y(), target.z());
        double hard = Block.of(kind).hardness();
        hand.swing();
        if (hard < 0) return;
        dug += dt / hard;
        if (now > chipped) {
            chipped = now + 0.1;
            effects.chip(target, kind);
        }
        if (dug < 1) return;
        dug = 0;
        breakBlock(target.x(), target.y(), target.z());
    }

    private void breakBlock(int x, int y, int z) {
        int kind = chunks.block(x, y, z), above = chunks.block(x, y + 1, z);
        boolean flooded = chunks.block(x + 1, y, z) == Block.WATER || chunks.block(x - 1, y, z) == Block.WATER || chunks.block(x, y, z + 1) == Block.WATER
                || chunks.block(x, y, z - 1) == Block.WATER || above == Block.WATER;
        chunks.set(x, y, z, flooded ? Block.WATER : Block.AIR);
        effects.burst(x, y, z, kind, 26);
        effects.spill(Block.of(kind).drop(), x, y, z);
        Block.Shape shape = Block.of(above).shape();
        if (shape == Block.Shape.CROSS || shape == Block.Shape.STICK || above == Block.CACTUS) breakBlock(x, y + 1, z); // 支えを失う
    }

    /** 右: TNT に火をつける・食べ始める・置く。 */
    private void use() {
        int kind = bag.hand();
        if (target != null && chunks.block(target.x(), target.y(), target.z()) == Block.TNT && !held.contains("ShiftLeft")) {
            effects.ignite(target.x(), target.y(), target.z(), now, 2.2);
            hand.swing();
            right = false;
        } else if (target != null && Block.placeable(kind)) {
            place(kind);
        }
    }

    private void place(int kind) {
        boolean instead = Block.replaceable(chunks.block(target.x(), target.y(), target.z()));
        int x = target.x() + (instead ? 0 : target.nx()), y = target.y() + (instead ? 0 : target.ny()), z = target.z() + (instead ? 0 : target.nz());
        Block.Shape shape = Block.of(kind).shape();
        boolean needsFloor = shape == Block.Shape.CROSS || shape == Block.Shape.STICK;
        if (y < 0 || y >= Terrain.HEIGHT || !Block.replaceable(chunks.block(x, y, z)) || Block.solid(kind) && player.body.overlaps(x, y, z)
                || needsFloor && !Block.solid(chunks.block(x, y - 1, z))) return;
        chunks.set(x, y, z, kind);
        bag.use();
        hand.swing();
        placeAfter = now + AGAIN;
    }

    /** 右を押し続けている間: 続けて置く・食べる。 */
    private void keepUsing(double dt) {
        boolean eating = right && bag.hand() == Block.MEAT && player.food < Player.FULL;
        eaten = eating ? eaten + dt : 0;
        if (eating) hand.swing();
        if (eaten > EAT) {
            eaten = 0;
            bag.use();
            player.food = Math.min(Player.FULL, player.food + 6);
        }
        if (right && placeAfter > 0 && now >= placeAfter) use();
    }

    // ------------------------------------------------------------------ フレーム

    private void frame(double time) {
        if (Double.isNaN(last)) last = time;
        double dt = Math.min(0.1, (time - last) / 1000);
        last = time;
        now += dt;
        if (!isOpen("menu") && !isOpen("dead")) play(dt);
        double[] d = player.direction();
        double x = player.body.x + Math.cos(player.yaw) * player.sway(), y = player.eyeY(), z = player.body.z - Math.sin(player.yaw) * player.sway();
        eye.setPosition(x, y, z);
        eye.lookAt(x + d[0], y + d[1], z + d[2]);
        if (eye.getFov() != player.sight) eye.setFov(player.sight);
        boolean under = chunks.block((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)) == Block.WATER;
        if (world) sky.frame(now + shift, x, y, z, under);
        int roof = roof();
        chunks.below(roof > 3);
        chunks.frame(player.body.x, player.body.z);
        lit += ((roof > 0 ? 0.45 : 1) - lit) * Math.min(1, 5 * dt);
        hand.frame(dt, player, bag.hand(), x, y, z, lit);
        hud(under);
    }

    private void play(double dt) {
        if (world) {
            int hurt = player.step(dt, held, dashing);
            if (hurt > 0) flash();
            herd.frame(now, dt, player.body, !settled);
            settled |= now > 3;
            effects.frame(now, dt, player, kind -> bag.add(kind, 1), n -> {
                player.health = Math.max(0, player.health - (int) n);
                flash();
            });
        } else { // 世界の無い比較用: 当たりの無い歩き
            double go = held.contains("KeyW") ? 5 * dt : 0;
            player.body.x -= Math.sin(player.yaw) * go;
            player.body.z -= Math.cos(player.yaw) * go;
        }
        if (player.body.y < -20) player.health = 0;
        target = playing() ? player.look() : null;
        dig(dt);
        keepUsing(dt);
        effects.aim(target, dug);
        if (player.health == 0) open("dead");
    }

    /** 真上の不透明なブロックの数。 */
    private int roof() {
        int n = 0;
        int x = (int) Math.floor(player.body.x), z = (int) Math.floor(player.body.z);
        for (int y = (int) player.eyeY() + 1; y < Terrain.HEIGHT; y++) if (Block.opaque(chunks.block(x, y, z))) n++;
        return n;
    }

    private void flash() {
        struck = now;
        doc.getElementById("ouch").getClassList().add("on");
    }

    // ------------------------------------------------------------------ HUD（変わったときだけ書く）

    private void hud(boolean under) {
        if (health != player.health || food != player.food) bars();
        var name = doc.getElementById("name").getClassList();
        if (now > named && name.contains("on")) name.remove("on");
        var ouch = doc.getElementById("ouch").getClassList();
        if (now > struck + 0.15 && ouch.contains("on")) ouch.remove("on");
        var wet = doc.getElementById("wet").getClassList();
        if (under != wet.contains("on")) wet.toggle("on", under);
        String at = "XYZ: " + Math.round(player.body.x * 10) / 10.0 + " / " + Math.round(player.body.y * 10) / 10.0 + " / " + Math.round(player.body.z * 10) / 10.0;
        if (!at.equals(whereText)) doc.getElementById("where").setTextContent(whereText = at);
        String load = "時刻 " + Sky.watch(now + shift) + "　塊 " + chunks.count() + "（組み立て中 " + chunks.pending() + "）";
        if (!load.equals(loadText)) doc.getElementById("load").setTextContent(loadText = load);
    }

    private void bars() {
        for (int bar = 0; bar < 2; bar++) {
            boolean heart = bar == 0;
            int before = heart ? health : food, value = heart ? player.health : player.food;
            Element row = doc.getElementById(heart ? "hearts" : "food");
            for (int i = 0; before < 0 && i < 10; i++) row.appendChild(doc.createElement("img"));
            for (int i = 0; i < 10; i++) {
                int fill = Math.clamp(value - i * 2, 0, 2);
                if (before >= 0 && fill == Math.clamp(before - i * 2, 0, 2)) continue;
                row.getChildren().item(heart ? i : 9 - i).setAttribute("src", Tiles.mark(heart, fill));
            }
        }
        health = player.health;
        food = player.food;
    }
}
