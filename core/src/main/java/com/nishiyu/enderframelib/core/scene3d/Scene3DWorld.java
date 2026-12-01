package com.nishiyu.enderframelib.core.scene3d;


/**
 * 1 つの {@code <scene-3d>} 要素に対応する GL 非依存 3D ワールド。
 */
public final class Scene3DWorld {
    private final long worldId;
    private final Scene3DArena arena = new Scene3DArena();
    private final GeometryPool geometry = new GeometryPool();
    private final MaterialPool materials = new MaterialPool();
    private final CameraSpec camera = new CameraSpec();
    private final LightDesc light = new LightDesc();
    private final Transform3DSystem transformSystem = new Transform3DSystem();
    private int clearColorArgb = 0x00000000;
    private int msaaSamples = 0;
    private long settings;
    private boolean bloom;
    private float bloomThreshold = 1f, bloomIntensity = 0.8f, bloomSigma = 12f;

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
    public CameraSpec camera() { return camera; }
    public LightDesc light() { return light; }
    public Transform3DSystem transformSystem() { return transformSystem; }

    public int clearColorArgb() { return clearColorArgb; }
    public Scene3DWorld clearColorArgb(int argb) { this.clearColorArgb = argb; settings++; return this; }

    /**
     * 見た目に効く変更の通し回数（ノード・カメラ・ライト・形・材質・背景色・MSAA の変更で増える。単調）。値が前回と同じなら、
     * 前回描いた絵から変わっていないので描き直さなくてよい（静止した 3D ビューポートの再描画を飛ばす）。
     */
    public long changeCount() {
        return arena.changeCount() + camera.changeCount() + light.changeCount() + geometry.version() + materials.count() + materials.edits() + settings;
    }

    /**
     * HDR Bloom。有効にすると HDR（浮動小数点）で描き、{@code threshold}（輝度の最大成分）を超えた分を {@code sigmaPx}（画素）の
     * 広がりでぼかして {@code intensity} 倍で足し、ACES で 8 bit にする。無効（既定）ならこれまでどおり 8 bit で直接描く。
     * 発光（{@link MaterialDesc#emissiveStrength()}）や鏡面のハイライトが 1 を超えて光る。
     */
    public Scene3DWorld bloom(boolean enabled, float threshold, float intensity, float sigmaPx) {
        this.bloom = enabled;
        this.bloomThreshold = Math.max(0f, threshold);
        this.bloomIntensity = Math.max(0f, intensity);
        this.bloomSigma = Math.max(0.5f, sigmaPx);
        settings++;
        return this;
    }

    public Scene3DWorld bloom(boolean enabled) {
        return bloom(enabled, bloomThreshold, bloomIntensity, bloomSigma);
    }

    public boolean bloomEnabled() { return bloom; }
    public float bloomThreshold() { return bloomThreshold; }
    public float bloomIntensity() { return bloomIntensity; }
    public float bloomSigma() { return bloomSigma; }

    private boolean orbitControls;

    /** ドラッグでカメラを回し、ホイールでズームするか（{@code <scene-3d data-orbit>} と同じ。見た目は変えないので変更通し回数は進めない）。 */
    public boolean orbitControls() { return orbitControls; }

    public Scene3DWorld orbitControls(boolean enabled) {
        this.orbitControls = enabled;
        return this;
    }

    public int msaaSamples() { return msaaSamples; }
    public Scene3DWorld msaaSamples(int samples) {
        this.msaaSamples = Math.max(0, samples);
        settings++;
        return this;
    }

    /** 直近の写しと、それを作ったときの変更の通し回数。 */
    private Scene3DSnapshot snapshot;
    private long snapshotAt = -1L;

    /**
     * 今のワールドの不変の写し（M4-5b。論理の側で変形を解いて作り、描画の側はこれだけを読む）。変わっていなければ前と同じ実体を返すので、
     * フレームの値は参照で比べられる。描画の側は呼ばない（論理の側のビューがフレームを組むときに呼ぶ）。
     */
    public Scene3DSnapshot snapshot() {
        long c = changeCount();
        if (snapshot == null || c != snapshotAt) {
            snapshot = Scene3DSnapshot.of(this);
            snapshotAt = c;
        }
        return snapshot;
    }
}
