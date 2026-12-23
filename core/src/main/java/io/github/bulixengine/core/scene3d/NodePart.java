package io.github.bulixengine.core.scene3d;

/**
 * ノードがカメラ・ライトとして持つ設定（{@link Scene3DArena#part}。ふつうのノードは持たない）。位置と向きはノードの姿勢が決める:
 * どちらもノードの -Z の向きを見る・照らす（glTF のカメラと {@code KHR_lights_punctual} と同じ）。不変で、変えるときは値ごと差し替える。
 */
public sealed interface NodePart permits NodePart.Camera, NodePart.Light, PanelPart {

    /**
     * カメラ。{@code orthographic} なら {@code height}（縦に入るワールドの長さ）、そうでなければ {@code fovYRadians}（縦の画角）で写す。
     * {@code (targetX, targetY, targetZ)} は回す・寄せる操作（{@link Scene3DWorld#orbit}）の中心のワールド座標。
     */
    record Camera(boolean orthographic, float fovYRadians, float height, float near, float far,
                  float targetX, float targetY, float targetZ) implements NodePart {
    }

    /** ライト。{@code (r, g, b)} は線形の色、{@code range} は光が 0 になる距離、{@code innerDegrees}・{@code outerDegrees} は光が弱まり始める・無くなる半角（スポットだけ）。 */
    record Light(LightKind kind, float r, float g, float b, float intensity, float range, float innerDegrees, float outerDegrees)
            implements NodePart {
    }

    /** ライトの種類。 */
    enum LightKind { DIRECTIONAL, AMBIENT, POINT, SPOT }
}
