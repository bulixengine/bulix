package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import java.util.List;

/** 読み込んだモデルの根のノードが持つ、アニメーションの列（{@link NodePart}）。 */
public record ClipsPart(List<MotionClip> clips) implements NodePart {
    public ClipsPart {
        clips = List.copyOf(clips);
    }
}
