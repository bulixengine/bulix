package io.github.bulixengine.demo.scene3d;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.scene3d_api.SceneService;
import io.github.bulixengine.demo.DemoLaunch;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.ToneMapping;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.web.Document;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * インタラクティブな 3D のデモ（公開 API {@link Scene3D} の使い方の見本。利用者は {@code view.extensions()} から引く）。世界は Java で作り、HTML の
 * {@code <viewport-3d>} に映す。世界 3 つと窓 4 枚:
 * ①粗さ × 金属度の GGX PBR の球の格子 ②コードで組み立てた glTF（.gltf の埋め込み）の回転する角錐と、小さな球・床・骨で揺れる草（{@link MotionDemo}）。影つき
 * ③叩くと壊れるブロックの地形（{@link ChunkDemo}）と、その中に置いた HTML の看板・歩く視点（{@link WalkDemo}）。真上から映す 2 枚目の窓も同じ世界なので、壊したブロックはどちらからも消える。どれもドラッグで回転・ホイールでズーム、物体にマウスを乗せると光り、クリックで選択できる。
 * 窓では GL、{@code --png} ではソフトウェアの 3D ラスタライザで描かれる（同じシーンモデル。影は GPU で描くときだけ出る）。
 *
 * <pre>
 * ./gradlew :core-desktop:runScene3d                                          可変ウィンドウで表示（最大化・マウスリサイズ可）
 * ./gradlew :core-desktop:runScene3d --args="false"                           固定ウィンドウで表示
 * ./gradlew :core-desktop:runScene3d --args="1280 800 true"                   幅・高さ・可変ウィンドウを指定
 * ./gradlew :core-desktop:runScene3d --args="--png scene3d.png --after 1500"  窓なしで PNG
 * </pre>
 */
public final class Scene3DApp {
    private Scene3DApp() {}

    public static void main(String[] args) throws Exception {
        DemoLaunch.open("core-demo/src/main/resources/scene3d/scene3d.html", 1100, 600, args, Scene3DApp::wire);
    }

    static void wire(StandaloneHost view) {
        Document doc = view.document();
        Scene3D scene3d = new SceneService(view.ui(), what -> { });
        Viewport3D gridView = scene3d.viewport("grid").orElseThrow(), modelView = scene3d.viewport("model").orElseThrow();
        Scene grid = scene3d.createScene(), model = scene3d.createScene(), land = scene3d.createScene();
        gridView.setScene(grid);
        modelView.setScene(model);
        buildGrid(grid, gridView, doc);
        Object3D pyramid = buildModel(model, modelView, doc);
        AnimationMixer plant = MotionDemo.build(model, 1.9, -0.7, -1.2);
        Viewport3D chunk = scene3d.viewport("chunk").orElseThrow(), map = scene3d.viewport("map").orElseThrow();
        chunk.setScene(land);
        map.setScene(land); // 同じ世界を 2 枚の窓で映す
        ChunkDemo.build(land, chunk, map);
        WalkDemo.build(land, doc, chunk);
        glow(gridView, modelView, true);

        boolean[] on = {true, true}; // 回転・ブルーム
        doc.getElementById("bloom").addEventListener("click", e -> {
            glow(gridView, modelView, on[1] = !on[1]);
            doc.getElementById("bloomState").setTextContent(on[1] ? "Bloom ON" : "Bloom OFF");
        });
        doc.getElementById("spin").addEventListener("click", e -> {
            on[0] = !on[0];
            doc.getElementById("state").setTextContent(on[0] ? "回転中" : "停止中");
        });
        // 角度は経過時間の積算で進める（時刻から計算すると、止めて再開したときに止まっていた時間ぶん角度が飛ぶ）
        double[] last = {Double.NaN};
        model.setAnimationLoop(time -> {
            double dt = Double.isNaN(last[0]) ? 0 : (time - last[0]) / 1000;
            last[0] = time;
            if (on[0]) {
                pyramid.rotateY(dt * 0.9);
                plant.update(dt);
            }
        });
    }

    private static void glow(Viewport3D grid, Viewport3D model, boolean on) {
        if (on) {
            grid.setBloom(1.0, 0.7, 12);
            model.setBloom(0.9, 0.9, 14);
        } else {
            grid.clearBloom();
            model.clearBloom();
        }
    }

    /** 背景・カメラ・平行な光・環境光。 */
    private static void stage(Scene scene, Viewport3D view, double fov, double y, double z, double lookY, int sun, double strength, double dx, double dy, double dz, int sky) {
        scene.setBackground(0xFF141B34);
        view.setToneMapping(ToneMapping.ACES);
        view.setOrbitControls(true);
        PerspectiveCamera camera = scene.createPerspectiveCamera(fov, 0.1, 100);
        camera.setPosition(0, y, z);
        camera.lookAt(0, lookY, 0);
        view.setCamera(camera);
        DirectionalLight light = scene.createDirectionalLight(sun, strength);
        light.setDirection(dx, dy, dz);
        light.setCastShadow(true);
        scene.add(light);
        scene.add(scene.createAmbientLight(sky, 1));
    }

    /** 4 × 5 の球。行 = 金属度（1 → 0）、列 = 粗さ（0.15 → 0.95）。乗せるとふくらみ、クリックで選ぶ。 */
    private static void buildGrid(Scene scene, Viewport3D view, Document doc) {
        stage(scene, view, 32, 1.2, 9, 0, 0xFFF7EB, 1.1, -0.4, -0.6, -1, 0x575C70);
        BufferGeometry sphere = scene.createSphereGeometry(0.42, 48, 32);
        int rows = 4, cols = 5;
        int[] base = {0xE8B04A, 0xB8C4D0, 0xD2503C, 0x4B8FE0};
        Mesh[] selected = {null};
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                double metal = 1.0 - r / (double) (rows - 1), rough = 0.15 + 0.8 * c / (cols - 1);
                Mesh ball = scene.createMesh(sphere, scene.createMaterial().setColor(base[r]).setMetalness(metal).setRoughness(rough));
                ball.setName(String.format("金属度 %.2f・粗さ %.2f", metal, rough));
                ball.setPosition((c - (cols - 1) / 2.0) * 1.25, ((rows - 1) / 2.0 - r) * 1.2, 0);
                ball.addEventListener("pointerenter", e -> ball.setScale(1.12));
                ball.addEventListener("pointerleave", e -> ball.setScale(1));
                ball.addEventListener("click", e -> {
                    if (selected[0] != null) selected[0].getMaterial().setEmissiveIntensity(0);
                    selected[0] = ball;
                    ball.getMaterial().setEmissive(0x60A0FF).setEmissiveIntensity(0.6);
                    doc.getElementById("gridPicked").setTextContent(ball.getName());
                });
                scene.add(ball);
            }
        }
    }

    /** 埋め込み .gltf（角錐）を読み、まわりに小さな球と床を置く。回す物を返す。クリックは場面で 1 度に受ける。 */
    private static Object3D buildModel(Scene scene, Viewport3D view, Document doc) {
        stage(scene, view, 38, 1.4, 5.2, 0.5, 0xFFFAF2, 1.6, -0.9, -0.9, -0.1, 0x2E3342);
        Object3D pyramid = scene.loadGltf(pyramidGltf());
        pyramid.setRotation(0.25, 0, 0);
        scene.add(pyramid);

        // 小さな球は発光するランプ（強さ 3 = HDR で 1 を超えるので、ブルームで光って見える）
        BufferGeometry ball = scene.createSphereGeometry(0.16, 24, 16);
        Material lampLook = scene.createMaterial().setColor(0x302010).setRoughness(0.5).setEmissive(0xFFC060).setEmissiveIntensity(3);
        for (int i = 0; i < 6; i++) {
            double ang = i * Math.PI / 3;
            Mesh lamp = scene.createMesh(ball, lampLook);
            lamp.setName("ランプ " + (i + 1));
            lamp.setPosition(Math.cos(ang) * 1.7, -0.55, Math.sin(ang) * 1.7);
            scene.add(lamp);
        }
        Mesh floor = scene.createMesh(scene.createPlaneGeometry(6, 6), scene.createMaterial().setColor(0x2A3355).setRoughness(0.8));
        floor.setName("床");
        floor.setPosition(0, -0.7, 0);
        scene.add(floor);
        scene.addEventListener("click", e -> {
            String name = e.getTarget().getName();
            if (!name.equals("床")) doc.getElementById("picked").setTextContent(name.isEmpty() ? "角錐" : name);
        });
        return pyramid;
    }

    /** 4 面の角錐（面ごとに頂点を持つ・底面なし）を data: URI で埋め込んだ .gltf。面ごとに材質を変える。 */
    private static byte[] pyramidGltf() {
        float h = 1.4f, s = 1.1f;
        float[][] corner = {{-s, -0.7f, -s}, {s, -0.7f, -s}, {s, -0.7f, s}, {-s, -0.7f, s}};
        float[] apex = {0, h - 0.7f, 0};
        ByteBuffer b = ByteBuffer.allocate(4 * 3 * 3 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 4; i++) {
            float[] p = corner[i], q = corner[(i + 1) % 4];
            // 三角形は頂点の並びが (頂点, 次の角, 今の角)。向きは doubleSided で面倒を見る
            for (float v : apex) b.putFloat(v);
            for (float v : q) b.putFloat(v);
            for (float v : p) b.putFloat(v);
        }
        String uri = "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(b.array());
        String[] colors = {"[0.9,0.25,0.2,1]", "[0.2,0.7,0.9,1]", "[0.95,0.8,0.2,1]", "[0.4,0.85,0.4,1]"};
        StringBuilder prims = new StringBuilder(), mats = new StringBuilder(), views = new StringBuilder(), accs = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) {
                prims.append(',');
                mats.append(',');
                views.append(',');
                accs.append(',');
            }
            views.append("{\"buffer\":0,\"byteOffset\":").append(i * 36).append(",\"byteLength\":36}");
            accs.append("{\"bufferView\":").append(i).append(",\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}");
            prims.append("{\"attributes\":{\"POSITION\":").append(i).append("},\"material\":").append(i).append('}');
            mats.append("{\"pbrMetallicRoughness\":{\"baseColorFactor\":").append(colors[i])
                    .append(",\"metallicFactor\":0.1,\"roughnessFactor\":0.35},\"doubleSided\":true}");
        }
        String json = "{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"byteLength\":144,\"uri\":\"" + uri + "\"}],"
                + "\"bufferViews\":[" + views + "],\"accessors\":[" + accs + "],\"materials\":[" + mats + "],"
                + "\"meshes\":[{\"primitives\":[" + prims + "]}],\"nodes\":[{\"mesh\":0}],\"scenes\":[{\"nodes\":[0]}]}";
        return json.getBytes(StandardCharsets.UTF_8);
    }
}
