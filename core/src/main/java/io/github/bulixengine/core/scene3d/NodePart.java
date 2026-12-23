package io.github.bulixengine.core.scene3d;

/**
 * ノードがカメラ・ライト・板・骨で動く物・モデルの根として持つ設定（{@link Scene3DArena#part}。ふつうのノードは持たない）。位置と向きはノードの姿勢が決める:
 * どちらもノードの -Z の向きを見る・照らす（glTF のカメラと {@code KHR_lights_punctual} と同じ）。不変で、変えるときは値ごと差し替える。
 */
public sealed interface NodePart permits NodePart.Camera, NodePart.Light, PanelPart, SkinPart, ClipsPart {

    /**
     * カメラ。{@code orthographic} なら {@code height}（縦に入るワールドの長さ）、そうでなければ {@code fovYRadians}（縦の画角）で写す。
     * {@code (targetX, targetY, targetZ)} は回す・寄せる操作（{@link Scene3DWorld#orbit}）の中心のワールド座標。
     */
    record Camera(boolean orthographic, float fovYRadians, float height, float near, float far,
                  float targetX, float targetY, float targetZ) implements NodePart {
    }

    /** ライト。{@code (r, g, b)} は線形の色、{@code range} は光が 0 になる距離、{@code innerDegrees}・{@code outerDegrees} は光が弱まり始める・無くなる半角（スポットだけ）。{@code castShadow}・{@code shadowDistance} は影を落とすかと、影を描く視点からの距離（指向性だけ）。 */
    record Light(LightKind kind, float r, float g, float b, float intensity, float range, float innerDegrees, float outerDegrees,
                 boolean castShadow, float shadowDistance) implements NodePart {
        /** 影を描く、視点からの距離の初めの値。 */
        public static final float SHADOW_DISTANCE = 100f;

        public Light(LightKind kind, float r, float g, float b, float intensity, float range, float innerDegrees, float outerDegrees) {
            this(kind, r, g, b, intensity, range, innerDegrees, outerDegrees, false, SHADOW_DISTANCE);
        }

        public Light withColor(float red, float green, float blue) {
            return new Light(kind, red, green, blue, intensity, range, innerDegrees, outerDegrees, castShadow, shadowDistance);
        }

        public Light withIntensity(float next) {
            return new Light(kind, r, g, b, next, range, innerDegrees, outerDegrees, castShadow, shadowDistance);
        }

        public Light withRange(float next) {
            return new Light(kind, r, g, b, intensity, next, innerDegrees, outerDegrees, castShadow, shadowDistance);
        }

        public Light withCone(float inner, float outer) {
            return new Light(kind, r, g, b, intensity, range, inner, outer, castShadow, shadowDistance);
        }

        public Light withShadow(boolean casts, float distance) {
            return new Light(kind, r, g, b, intensity, range, innerDegrees, outerDegrees, casts, distance);
        }
    }

    /** ライトの種類。 */
    enum LightKind { DIRECTIONAL, AMBIENT, POINT, SPOT }
}
