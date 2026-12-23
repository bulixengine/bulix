package io.github.bulixengine.core.scene3d;

import java.util.Arrays;

/**
 * 1 つの {@code <scene-3d>} 要素の 3D の世界（GPU に依らない）。文書のタグ・Java の API・glTF はどれもここへ書く。
 *
 * <p>見た目に効く変更は全て {@link #touch} を通り、直近の写しを捨てて、写しの後の最初の 1 回だけを {@link #onChange} の口へ知らせる
 * （ビューは変更台帳へ「この世界が変わった」と書く）。変更の回数は数えない。</p>
 */
public final class Scene3DWorld {
    private static final NodeChunk[] NO_NODES = {};

    private final long worldId;
    private Runnable onChange = () -> { };
    private final Scene3DArena arena = new Scene3DArena(this::touch);
    private final GeometryPool geometry = new GeometryPool(this::touch);
    private final MaterialPool materials = new MaterialPool(this::touch);
    private final CameraSpec camera = new CameraSpec(this::cameraChanged);
    private final LightDesc light = new LightDesc(this::lightChanged);
    private final PanelNodes panels = new PanelNodes(this);
    private final SkinnedNodes skinned = new SkinnedNodes();
    private SceneLook look = SceneLook.DEFAULT;
    private boolean orbitControls;
    private boolean closed;

    /** 今の押下でカメラを回すのに引いた長さ（CSS px）。 */
    private double dragged;

    /** 文書のカメラの代わりに写すカメラのノードと、その世代（無ければ {@link Scene3DArena#NULL_NODE}）。 */
    private int cameraNode = Scene3DArena.NULL_NODE;
    private int cameraGeneration;
    /** ライトのノードと、その世代（足した順。消えたものは次に写すときに詰める）。 */
    private int[] lightNodes = new int[8], lightGenerations = new int[8];
    private int lightCount;

    /** 直近の写し（変わったら null）と、次の写しへ共有できる部分。 */
    private Scene3DSnapshot snapshot;
    private NodeChunk[] nodeChunks = NO_NODES;
    private CameraSpec cameraPart;
    private LightDesc lightPart;

    public Scene3DWorld() {
        this(0L);
    }

    public Scene3DWorld(long worldId) {
        this.worldId = worldId;
    }

    public long worldId() { return worldId; }
    public Scene3DArena arena() { return arena; }
    public GeometryPool geometry() { return geometry; }
    public MaterialPool materials() { return materials; }
    /** 文書の部分木を貼った板。 */
    public PanelNodes panels() { return panels; }
    /** 文書のカメラ（{@code <camera-3d>}。{@link #useCamera} で選んだカメラのノードがあれば写さない）。 */
    public CameraSpec camera() { return camera; }
    /** 文書のライト（{@code <light-3d>}。1 つも無ければ既定のライト）。ライトのノードは、写すときにこの後ろへ足す。 */
    public LightDesc light() { return light; }

    // ------------------------------------------------------------------ 変更の知らせ

    /** 写しを取った後の最初の変更を {@code action} へ知らせる（ビューが変更台帳へ書く）。 */
    public void onChange(Runnable action) { this.onChange = action; }

    private void touch() {
        if (snapshot == null) return; // 前の写しの後の変更は、もう知らせた
        snapshot = null;
        onChange.run();
    }

    private void cameraChanged() {
        cameraPart = null;
        touch();
    }

    private void lightChanged() {
        lightPart = null;
        touch();
    }

    /** 要素が文書から外れた・文書を捨てた: この世界はもう描かれない。 */
    public void close() {
        closed = true;
        onChange = () -> { };
    }

    public boolean isClosed() { return closed; }

    private Object facade;

    /** この世界を利用者へ見せる取っ手（公開の {@code Scene} の実体。まだ作っていなければ null。寿命を世界とそろえるためにここで持つ）。 */
    public Object facade() { return facade; }

    public void facade(Object facade) { this.facade = facade; }

    // ------------------------------------------------------------------ 設定

    /** 写し方（背景・ブルーム・霧・トーンマップほか）。 */
    public SceneLook look() { return look; }

    private Scene3DWorld look(SceneLook next) {
        if (next.equals(look)) return this;
        look = next;
        touch();
        return this;
    }

    public Scene3DWorld clearColorArgb(int argb) { return look(look.withClearColor(argb)); }

    /**
     * ブルーム: {@code threshold}（線形の明るさの最大成分）を超えた分を {@code sigmaPx}（画素）の広がりでぼかして {@code intensity} 倍で足す。
     * 発光（{@link MaterialDesc#emissiveStrength()}）や鏡面のハイライトが 1 を超えて光る。
     */
    public Scene3DWorld bloom(boolean enabled, float threshold, float intensity, float sigmaPx) {
        return look(look.withBloom(enabled, Math.max(0f, threshold), Math.max(0f, intensity), Math.max(0.5f, sigmaPx)));
    }

    public Scene3DWorld bloom(boolean enabled) {
        return bloom(enabled, look.bloomThreshold(), look.bloomIntensity(), look.bloomSigma());
    }

    /** 霧: 視点からの距離 {@code near} から {@code far} へ向けて、物の色を {@code rgb} へ寄せる（背景には掛けない）。 */
    public Scene3DWorld fog(int rgb, float near, float far) { return look(look.withFog(true, rgb & 0xFFFFFF, near, far)); }

    public Scene3DWorld clearFog() { return look(look.withFog(false, 0, 0f, 1f)); }

    /** トーンマップ（null ならブルームのある場面だけ ACES）と、その前に掛ける倍率。 */
    public Scene3DWorld toneMap(ToneMap3D map, float exposure) { return look(look.withToneMap(map, exposure)); }

    /** 頂点のブロックの光が 1 の所に届く光（線形）。 */
    public Scene3DWorld blockLight(float r, float g, float b) { return look(look.withBlockLight(r, g, b)); }

    public Scene3DWorld msaaSamples(int samples) { return look(look.withMsaa(Math.max(0, samples))); }

    /** ドラッグでカメラを回し、ホイールでズームするか（{@code <scene-3d data-orbit>} と同じ。見た目は変えない）。 */
    public boolean orbitControls() { return orbitControls; }

    public Scene3DWorld orbitControls(boolean enabled) {
        this.orbitControls = enabled;
        return this;
    }

    /** カメラを回すドラッグの始まり・終わり（入力の振り分けが呼ぶ）。 */
    public void resetDrag() { dragged = 0; }

    /** ドラッグが {@code (dx, dy)} CSS px 進んだ。 */
    public void dragBy(double dx, double dy) { dragged += Math.abs(dx) + Math.abs(dy); }

    /** 今の押下がカメラを回すドラッグになったか（離したときの {@code click} を物へのクリックとみなさない）。 */
    public boolean draggedCamera() { return dragged > 4; }

    /** 形を捨てる。使っているノードは形の無いノードになる。 */
    public void disposeGeometry(int meshId) {
        for (int id = 0, n = arena.highWater(); id < n; id++) if (arena.isAlive(id) && arena.meshId(id) == meshId) arena.setMesh(id, -1);
        geometry.dispose(meshId);
    }

    /** 材質を捨てる。使っているノードは既定の材質（白）になる。 */
    public void disposeMaterial(int materialId) {
        for (int id = 0, n = arena.highWater(); id < n; id++) if (arena.isAlive(id) && arena.materialId(id) == materialId) arena.setMaterial(id, 0);
        materials.dispose(materialId);
    }

    // ------------------------------------------------------------------ カメラとライトのノード

    /** ノード {@code id} をカメラ・ライト・骨で動く物・モデルの根にする（設定を替えるのも同じ口）。 */
    public void setPart(int id, NodePart part) {
        boolean known = arena.part(id) instanceof NodePart.Light, skin = arena.part(id) instanceof SkinPart;
        arena.setPart(id, part);
        if (part instanceof NodePart.Light) {
            if (!known) {
                if (lightCount == lightNodes.length) {
                    lightNodes = Arrays.copyOf(lightNodes, lightCount * 2);
                    lightGenerations = Arrays.copyOf(lightGenerations, lightCount * 2);
                }
                lightNodes[lightCount] = id;
                lightGenerations[lightCount++] = arena.generation(id);
            }
            lightChanged();
        } else if (part instanceof NodePart.Camera) {
            cameraChanged();
        } else if (part instanceof SkinPart) {
            if (!skin) skinned.add(arena, id);
            arena.setMesh(id, arena.meshId(id)); // 箱を解き直す
        }
    }

    /** 場面をカメラのノード {@code id} で写す（{@link Scene3DArena#NULL_NODE} なら文書のカメラへ戻す）。 */
    public void useCamera(int id) {
        if (id != Scene3DArena.NULL_NODE && !(arena.part(id) instanceof NodePart.Camera)) throw new IllegalArgumentException("not a camera: " + id);
        cameraNode = id;
        cameraGeneration = id == Scene3DArena.NULL_NODE ? 0 : arena.generation(id);
        cameraChanged();
    }

    /** 写しているカメラのノード（文書のカメラなら {@link Scene3DArena#NULL_NODE}。消えたノードは文書のカメラへ戻る）。 */
    public int cameraInUse() {
        return cameraNode != Scene3DArena.NULL_NODE && arena.isAlive(cameraNode) && arena.generation(cameraNode) == cameraGeneration
                ? cameraNode : Scene3DArena.NULL_NODE;
    }

    /** 写しているカメラを、その注視点のまわりで回す（ラジアン。{@link CameraOrbit#orbit}）。 */
    public void orbit(float dYaw, float dPitch) {
        int node = cameraInUse();
        if (node == Scene3DArena.NULL_NODE) CameraOrbit.orbit(camera, dYaw, dPitch);
        else orbit(node, dYaw, dPitch);
    }

    /** 写しているカメラの注視点との距離（正投影なら縦に入る長さ）を {@code factor} 倍にする。 */
    public void zoom(float factor) {
        int node = cameraInUse();
        if (node == Scene3DArena.NULL_NODE) CameraOrbit.zoom(camera, factor);
        else zoom(node, factor);
    }

    /** カメラのノード {@code id} を、その注視点のまわりで回す。 */
    public void orbit(int id, float dYaw, float dPitch) {
        CameraSpec c = aimed(id);
        CameraOrbit.orbit(c, dYaw, dPitch);
        aim(id, c);
    }

    /** カメラのノード {@code id} を、その注視点へ寄せる・離す。 */
    public void zoom(int id, float factor) {
        NodePart.Camera p = (NodePart.Camera) arena.part(id);
        if (p.orthographic()) {
            if (!(factor > 0f) || Float.isInfinite(factor)) return;
            setPart(id, new NodePart.Camera(true, p.fovYRadians(), Math.max(1e-6f, p.height() * factor), p.near(), p.far(),
                    p.targetX(), p.targetY(), p.targetZ()));
            return;
        }
        CameraSpec c = aimed(id);
        CameraOrbit.zoom(c, factor);
        aim(id, c);
    }

    private CameraSpec aimed(int id) {
        solve();
        NodePart.Camera p = (NodePart.Camera) arena.part(id);
        int m = id * Scene3DArena.MAT_STRIDE;
        CameraSpec c = new CameraSpec();
        c.lookAt(arena.worldMat().get(m + 12), arena.worldMat().get(m + 13), arena.worldMat().get(m + 14),
                p.targetX(), p.targetY(), p.targetZ(), 0f, 1f, 0f);
        return c;
    }

    private void aim(int id, CameraSpec c) {
        NodeAim.moveTo(arena, id, c.eyeX(), c.eyeY(), c.eyeZ());
        NodeAim.lookAt(arena, id, c.eyeX(), c.eyeY(), c.eyeZ(), c.targetX(), c.targetY(), c.targetZ(), true);
    }

    /** 変わったノードの変形を今解く（ワールドの行列を読む前に呼ぶ）。 */
    public void solve() {
        if (geometry.anyRewritten()) {
            arena.queueRewritten(geometry);
            geometry.settle();
        }
        Transform3DSystem.update(arena, geometry);
        skinned.refresh(arena, geometry);
    }

    // ------------------------------------------------------------------ 写し

    /**
     * 今のワールドの不変の写し（論理の側で変形を解いて作り、描画の側はこれだけを読む）。変わっていなければ前と同じ実体を返すので、
     * フレームの値は参照で比べられる。変わった部分（ノードの塊・カメラ・ライト・材質・ジオメトリ）だけを作り直す。
     */
    public Scene3DSnapshot snapshot() {
        if (snapshot == null) {
            solve();
            boolean moved = foldNodes();
            int node = cameraInUse();
            if (cameraPart == null || (moved && cameraNode != Scene3DArena.NULL_NODE)) cameraPart = resolveCamera(node);
            if (lightPart == null || (moved && lightCount > 0)) lightPart = resolveLights();
            snapshot = new Scene3DSnapshot(this, cameraPart, lightPart, nodeChunks);
        }
        return snapshot;
    }

    /** 変わった塊を作り直す。解き直したノードがあったか。描ける物の無い塊どうしは変わっていないとみなす（列の実体を保つ）。 */
    private boolean foldNodes() {
        int n = Scene3DArena.chunks(arena.highWater());
        NodeChunk[] now = nodeChunks;
        boolean moved = false;
        for (int c = 0; c < n; c++) {
            if (!arena.takeStale(c)) continue;
            moved = true;
            NodeChunk was = c < now.length ? now[c] : NodeChunk.EMPTY, next = NodeChunk.of(arena, geometry, c);
            if (next == NodeChunk.EMPTY && was == NodeChunk.EMPTY) continue;
            if (now == nodeChunks) {
                now = Arrays.copyOf(nodeChunks, n);
                for (int k = nodeChunks.length; k < n; k++) now[k] = NodeChunk.EMPTY;
            }
            now[c] = next;
        }
        nodeChunks = now;
        return moved;
    }

    private CameraSpec resolveCamera(int node) {
        CameraSpec c = new CameraSpec();
        if (node == Scene3DArena.NULL_NODE) {
            cameraNode = node; // 消えたカメラを覚えておかない
            c.copyFrom(camera);
            return c;
        }
        NodePart.Camera p = (NodePart.Camera) arena.part(node);
        int m = node * Scene3DArena.MAT_STRIDE;
        var w = arena.worldMat();
        float x = w.get(m + 12), y = w.get(m + 13), z = w.get(m + 14);
        c.lookAt(x, y, z, x - w.get(m + 8), y - w.get(m + 9), z - w.get(m + 10), w.get(m + 4), w.get(m + 5), w.get(m + 6));
        if (p.orthographic()) c.setOrthographic(p.height(), 1f, p.near(), p.far());
        else c.setPerspective(p.fovYRadians(), 1f, p.near(), p.far());
        return c;
    }

    /**
     * 文書のライトの後ろへ、絵に出るライトのノードを足した組。ノードが 1 つでも絵に出れば既定のライトは使わない。主ライト（指向性）は最初の
     * 1 灯だけで、環境光は足し合わせ、ポイントとスポットは {@link LightDesc#MAX_EXTRA} 灯まで（描画器のシェーダの上限）。
     */
    private LightDesc resolveLights() {
        LightDesc out = light.copy();
        boolean cleared = !light.isDefault(), main = cleared && light.intensity() > 0f;
        int kept = 0;
        for (int i = 0; i < lightCount; i++) {
            int id = lightNodes[i];
            if (!arena.isAlive(id) || arena.generation(id) != lightGenerations[i]) continue;
            lightNodes[kept] = id;
            lightGenerations[kept++] = lightGenerations[i];
            if (!arena.isShown(id) || !(arena.part(id) instanceof NodePart.Light l)) continue;
            if (!cleared) {
                out.setColor(0f, 0f, 0f, 0f);
                out.setAmbient(0f, 0f, 0f);
                cleared = true;
            }
            int m = id * Scene3DArena.MAT_STRIDE;
            var w = arena.worldMat();
            float x = w.get(m + 12), y = w.get(m + 13), z = w.get(m + 14), dx = -w.get(m + 8), dy = -w.get(m + 9), dz = -w.get(m + 10);
            switch (l.kind()) {
                case AMBIENT -> out.setAmbient(out.ambientR() + l.r() * l.intensity(), out.ambientG() + l.g() * l.intensity(),
                        out.ambientB() + l.b() * l.intensity());
                case POINT -> out.addPoint(x, y, z, l.r(), l.g(), l.b(), l.intensity(), l.range());
                case SPOT -> out.addSpot(x, y, z, dx, dy, dz, l.r(), l.g(), l.b(), l.intensity(), l.range(), l.innerDegrees(), l.outerDegrees());
                case DIRECTIONAL -> {
                    if (main) continue;
                    main = true;
                    out.setDirection(dx, dy, dz);
                    out.setColor(l.r(), l.g(), l.b(), l.intensity());
                    out.setShadow(l.castShadow(), l.shadowDistance());
                }
            }
        }
        lightCount = kept;
        return out;
    }
}
