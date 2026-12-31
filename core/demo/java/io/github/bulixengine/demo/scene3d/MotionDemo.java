package io.github.bulixengine.demo.scene3d;

import io.github.bulixengine.extension.scene3d.AnimationAction;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.BufferAttribute;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.KeyframeTrack;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SkinnedMesh;
import java.util.ArrayList;
import java.util.List;

/**
 * 骨と動きの見本（BX-213K）: コードで組み立てた、骨 4 本の先の細い草。ゆっくり揺れ、クリックすると大きくお辞儀する動きへ 0.4 秒で移り変わる
 * （もう 1 度で戻る）。glTF のモデルなら、骨と動きは {@code loadGltf} が読む。
 */
final class MotionDemo {
    private static final int BONES = 4, RINGS = 24, SIDES = 16;
    private static final double HEIGHT = 1.7, STEP = HEIGHT / BONES;

    private MotionDemo() {}

    /** 草を足して、その再生機を返す（毎フレーム {@link AnimationMixer#update} で進める）。 */
    static AnimationMixer build(Scene scene, double x, double y, double z) {
        Group plant = scene.createGroup();
        List<Group> bones = new ArrayList<>();
        for (int i = 0; i < BONES; i++) {
            Group bone = scene.createGroup();
            bone.setName("bone" + i);
            if (i > 0) bone.setPosition(0, STEP, 0);
            (i == 0 ? plant : bones.get(i - 1)).add(bone);
            bones.add(bone);
        }
        SkinnedMesh skin = scene.createSkinnedMesh(stem(scene), scene.createMaterial().setColor(0x4CC38A).setRoughness(0.45), scene.createSkeleton(bones));
        skin.setName("草");
        plant.add(skin);
        plant.setPosition(x, y, z);
        scene.add(plant);

        AnimationMixer mixer = scene.createAnimationMixer(plant);
        AnimationAction sway = mixer.clipAction(scene.createAnimationClip("揺れる", -1, bend(4, 0.12, 0.1))).play();
        AnimationAction bow = mixer.clipAction(scene.createAnimationClip("お辞儀", -1, bend(2, 0.45, 0)));
        boolean[] bowing = {false};
        skin.addEventListener("click", e -> {
            AnimationAction from = bowing[0] ? bow : sway, to = bowing[0] ? sway : bow;
            bowing[0] = !bowing[0];
            to.reset().play();
            from.crossFadeTo(to, 0.4);
        });
        return mixer;
    }

    /** 全ての骨を z と x のまわりに {@code seconds} 秒の周期で揺らす。 */
    private static List<KeyframeTrack> bend(double seconds, double z, double x) {
        int keys = 17;
        List<KeyframeTrack> tracks = new ArrayList<>();
        for (int b = 0; b < BONES; b++) {
            float[] times = new float[keys], turns = new float[keys * 4];
            for (int k = 0; k < keys; k++) {
                double phase = 2 * Math.PI * k / (keys - 1) - b * 0.5;
                double az = z * Math.sin(phase) / 2, ax = x * Math.cos(phase) / 2;
                times[k] = (float) (seconds * k / (keys - 1));
                turns[k * 4] = (float) (Math.sin(ax) * Math.cos(az));
                turns[k * 4 + 1] = (float) (-Math.sin(ax) * Math.sin(az));
                turns[k * 4 + 2] = (float) (Math.cos(ax) * Math.sin(az));
                turns[k * 4 + 3] = (float) (Math.cos(ax) * Math.cos(az));
            }
            tracks.add(new KeyframeTrack("bone" + b + ".quaternion", times, turns));
        }
        return tracks;
    }

    /** 先の細い茎。頂点は、近い 2 本の骨の間を滑らかに分け合う。 */
    private static BufferGeometry stem(Scene scene) {
        int n = (RINGS + 1) * (SIDES + 1);
        float[] at = new float[n * 3], bone = new float[n * 4], weight = new float[n * 4];
        for (int r = 0, v = 0; r <= RINGS; r++) {
            double t = r / (double) RINGS, radius = 0.2 * Math.sqrt(1 - t) + 0.02 * (1 - t), along = Math.max(0, t * BONES - 0.5);
            int low = Math.min(BONES - 1, (int) along), high = Math.min(BONES - 1, low + 1);
            for (int s = 0; s <= SIDES; s++, v++) {
                double a = s * 2 * Math.PI / SIDES;
                at[v * 3] = (float) (Math.sin(a) * radius);
                at[v * 3 + 1] = (float) (t * HEIGHT);
                at[v * 3 + 2] = (float) (Math.cos(a) * radius);
                bone[v * 4] = low;
                bone[v * 4 + 1] = high;
                weight[v * 4 + 1] = (float) (along - Math.floor(along));
                weight[v * 4] = 1 - weight[v * 4 + 1];
            }
        }
        int[] index = new int[RINGS * SIDES * 6];
        for (int r = 0, i = 0; r < RINGS; r++) {
            for (int s = 0; s < SIDES; s++) {
                int a = r * (SIDES + 1) + s, c = a + SIDES + 1;
                for (int v : new int[] {a, a + 1, c + 1, a, c + 1, c}) index[i++] = v;
            }
        }
        BufferGeometry g = scene.createBufferGeometry().setAttribute("position", new BufferAttribute(at, 3))
                .setAttribute("skinIndex", new BufferAttribute(bone, 4)).setAttribute("skinWeight", new BufferAttribute(weight, 4)).setIndex(index);
        g.update();
        return g;
    }
}
