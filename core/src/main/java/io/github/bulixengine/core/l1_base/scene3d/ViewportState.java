package io.github.bulixengine.core.l1_base.scene3d;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraOrbit;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ToneMap3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ViewLook;

/**
 * 世界 {@link Scene3DWorld} を映す窓 1 つの状態: 映す世界、カメラ、仕上げの値、ドラッグでカメラを回す操作。寿命は世界と別で、同じ世界を何枚の
 * 窓で映してもよい。GPU にも文書にも依らない（窓の要素との対応は持ち主が持ち、番号だけを {@link #connect} で受け取る）。
 *
 * <p>窓の値の変更は、写しの後の最初の 1 回だけを {@link #onChange} の口へ知らせる（世界の変更は世界が知らせる）。</p>
 */
public final class ViewportState {
    private long id;
    private boolean panels = true;
    private Runnable onChange = () -> { };
    private Scene3DWorld world;
    /** カメラのノードを選ぶまでの、この窓のカメラと、その写し（変わったら null）。 */
    private final CameraSpec camera = new CameraSpec(this::cameraChanged);
    private CameraSpec cameraPart;
    /** 写すカメラのノードと、その世代（無ければ {@link Scene3DArena#NULL_NODE}）。 */
    private int cameraNode = Scene3DArena.NULL_NODE, cameraGeneration;
    private ViewLook look = ViewLook.DEFAULT;
    private boolean orbitControls;
    /** 今の押下でカメラを回すのに引いた長さ（CSS px）。 */
    private double dragged;

    private ViewportSnapshot snapshot;
    /** 直近の写しの後に、窓の値が変わったか。 */
    private boolean changed = true;

    /** 要素につながっていない窓。 */
    public ViewportState() { this(0); }

    public ViewportState(long id) {
        this.id = id;
        camera.lookAt(0, 0, 5, 0, 0, 0, 0, 1, 0);
    }

    /** 窓の番号（要素につながっていなければ 0）。 */
    public long id() { return id; }

    /** 窓の要素が文書につながった（番号 {@code id}）・外れた（0）。{@code panels} は世界の中の板を映すか（板の中の窓は映さない）。 */
    public void connect(long id, boolean panels) {
        if (this.id == id && this.panels == panels) return;
        this.id = id;
        this.panels = panels;
        snapshot = null;
        touch();
    }

    /** 写しを取った後の最初の変更を {@code action} へ知らせる。 */
    public void onChange(Runnable action) { this.onChange = action; }

    private void touch() {
        if (changed) return;
        changed = true;
        onChange.run();
    }

    private void cameraChanged() {
        cameraPart = null;
        touch();
    }

    // ------------------------------------------------------------------ 映す世界とカメラ

    /** 映している世界（選んでいない・終わった世界なら null）。 */
    public Scene3DWorld world() { return world == null || world.isClosed() ? null : world; }

    /** 世界 {@code next}（null なら何も映さない）を映す。別の世界に替えると、カメラは窓のカメラへ戻る。 */
    public ViewportState show(Scene3DWorld next) {
        if (next == world) return this;
        world = next;
        snapshot = null; // 前の世界の形と画像を、窓が持ち続けない
        cameraNode = Scene3DArena.NULL_NODE;
        touch();
        return this;
    }

    /** カメラのノードを選ぶまで使う、この窓のカメラ。 */
    public CameraSpec camera() { return camera; }

    /** 映している世界のカメラのノード {@code node} で写す（{@link Scene3DArena#NULL_NODE} なら窓のカメラへ戻す）。 */
    public void useCamera(int node) {
        if (node != Scene3DArena.NULL_NODE) {
            if (world() == null || !(world.arena().part(node) instanceof NodePart.Camera)) throw new IllegalArgumentException("not a camera: " + node);
            cameraGeneration = world.arena().generation(node);
        }
        cameraNode = node;
        touch();
    }

    /** 写しているカメラのノード（窓のカメラなら {@link Scene3DArena#NULL_NODE}。消えたノードは窓のカメラへ戻る）。 */
    public int cameraInUse() {
        if (cameraNode == Scene3DArena.NULL_NODE || world() == null) return Scene3DArena.NULL_NODE;
        Scene3DArena a = world.arena();
        return a.isAlive(cameraNode) && a.generation(cameraNode) == cameraGeneration ? cameraNode : Scene3DArena.NULL_NODE;
    }

    /** 写しているカメラを、その注視点のまわりで回す（ラジアン。{@link CameraOrbit#orbit}）。 */
    public void orbit(float dYaw, float dPitch) {
        int node = cameraInUse();
        if (node == Scene3DArena.NULL_NODE) CameraOrbit.orbit(camera, dYaw, dPitch);
        else world.orbit(node, dYaw, dPitch);
    }

    /** 写しているカメラの注視点との距離（正投影なら縦に入る長さ）を {@code factor} 倍にする。 */
    public void zoom(float factor) {
        int node = cameraInUse();
        if (node == Scene3DArena.NULL_NODE) CameraOrbit.zoom(camera, factor);
        else world.zoom(node, factor);
    }

    // ------------------------------------------------------------------ 仕上げ

    public ViewLook look() { return look; }

    private ViewportState look(ViewLook next) {
        if (next.equals(look)) return this;
        look = next;
        touch();
        return this;
    }

    public ViewportState msaaSamples(int samples) { return look(look.withMsaa(Math.max(0, samples))); }

    /**
     * ブルーム: {@code threshold}（線形の明るさの最大成分）を超えた分を {@code sigmaPx}（画素）の広がりでぼかして {@code intensity} 倍で足す。
     * 発光（{@code MaterialDesc#emissiveStrength()}）や鏡面のハイライトが 1 を超えて光る。
     */
    public ViewportState bloom(boolean enabled, float threshold, float intensity, float sigmaPx) {
        return look(look.withBloom(enabled, Math.max(0f, threshold), Math.max(0f, intensity), Math.max(0.5f, sigmaPx)));
    }

    public ViewportState bloom(boolean enabled) { return bloom(enabled, look.bloomThreshold(), look.bloomIntensity(), look.bloomSigma()); }

    /** トーンマップ（null ならブルームのある窓だけ ACES）と、その前に掛ける倍率。 */
    public ViewportState toneMap(ToneMap3D map, float exposure) { return look(look.withToneMap(map, exposure)); }

    // ------------------------------------------------------------------ 操作

    /** ドラッグでカメラを回し、ホイールでズームするか（見た目は変えない）。 */
    public boolean orbitControls() { return orbitControls; }

    public ViewportState orbitControls(boolean enabled) {
        this.orbitControls = enabled;
        return this;
    }

    /** カメラを回すドラッグの始まり・終わり（入力の振り分けが呼ぶ）。 */
    public void resetDrag() { dragged = 0; }

    /** ドラッグが {@code (dx, dy)} CSS px 進んだ。 */
    public void dragBy(double dx, double dy) { dragged += Math.abs(dx) + Math.abs(dy); }

    /** 今の押下がカメラを回すドラッグになったか（離したときの {@code click} を物へのクリックとみなさない）。 */
    public boolean draggedCamera() { return dragged > 4; }

    // ------------------------------------------------------------------ 写し

    /** 今の不変の写し（映す世界が無ければ null）。世界も窓も変わっていなければ前と同じ実体を返す。 */
    public ViewportSnapshot snapshot() {
        Scene3DWorld w = world();
        boolean stale = changed;
        changed = false;
        if (w == null) return snapshot = null;
        Scene3DSnapshot now = w.snapshot();
        if (!stale && snapshot != null && snapshot.world() == now) return snapshot;
        int node = cameraInUse();
        CameraSpec c;
        if (node != Scene3DArena.NULL_NODE) {
            c = w.cameraAt(node);
        } else {
            cameraNode = node; // 消えたカメラを覚えておかない
            if (cameraPart == null) {
                cameraPart = new CameraSpec();
                cameraPart.copyFrom(camera);
            }
            c = cameraPart;
        }
        return snapshot = new ViewportSnapshot(id, now, c, look, panels);
    }
}
