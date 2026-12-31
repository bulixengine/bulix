package io.github.bulixengine.core.l1_base.scene3d.gltf_loading;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import io.github.bulixengine.core.l1_base.scene3d.gltf_loading.GltfBinaryLoader.GltfException;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionCurve;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionPath;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionTrack;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** glTF のスキン（{@code skins}）と節の動き（{@code animations}）を読む（{@link GltfBinaryLoader} の部品。世界には触れない）。 */
final class GltfMotion {
    private GltfMotion() {}

    /** スキン 1 つ: 骨になる節の番号と、骨ごとの {@code inverseBindMatrices}（列優先 4×4 を続けて）。 */
    record Skin(int[] joints, float[] inverse) { }

    /** @param placed 場面に置く節（置かない節を骨にするスキンは断る） */
    static List<Skin> skins(GltfBuffers c, boolean[] placed) {
        JsonArray in = GltfBuffers.arr(c.root, "skins");
        List<Skin> out = new ArrayList<>();
        if (in == null) return out;
        for (JsonElement e : in) {
            JsonObject o = e.getAsJsonObject();
            JsonArray js = GltfBuffers.arr(o, "joints");
            if (js == null || js.isEmpty() || js.size() > SkinRange.MAX_JOINTS) throw new GltfException("skin.joints is missing, empty or too long");
            int[] joints = new int[js.size()];
            for (int i = 0; i < joints.length; i++) {
                joints[i] = js.get(i).getAsInt();
                GltfBuffers.check(joints[i], placed.length, "skin joint");
                if (!placed[joints[i]]) throw new GltfException("skin joint " + joints[i] + " is not in the scene");
            }
            float[] inverse;
            if (o.has("inverseBindMatrices")) {
                inverse = c.floats(o.get("inverseBindMatrices").getAsInt(), 16);
                if (inverse.length < joints.length * 16) throw new GltfException("inverseBindMatrices is shorter than joints");
                inverse = java.util.Arrays.copyOf(inverse, joints.length * 16);
            } else {
                inverse = new float[joints.length * 16];
                for (int i = 0; i < inverse.length; i++) inverse[i] = i % 16 % 5 == 0 ? 1f : 0f;
            }
            out.add(new Skin(joints, inverse));
        }
        return out;
    }

    /**
     * 節の動き。{@link MotionTrack} は節を名前で指すので、動かす節の名前が無い・先に同じ名前の節があるなら、ほかと重ならない名前を {@code names} へ
     * 付ける。場面に置かない節の動きと、形のモーフの動き（{@code weights}）は読まない。
     */
    static List<MotionClip> clips(GltfBuffers c, String[] names, boolean[] placed) {
        JsonArray in = GltfBuffers.arr(c.root, "animations");
        List<MotionClip> out = new ArrayList<>();
        if (in == null) return out;
        Map<String, Integer> uses = new HashMap<>();
        for (String n : names) if (n != null) uses.merge(n, 1, Integer::sum);
        Set<Integer> named = new HashSet<>();
        for (JsonElement e : in) {
            JsonObject o = e.getAsJsonObject();
            JsonArray samplers = GltfBuffers.arr(o, "samplers"), channels = GltfBuffers.arr(o, "channels");
            if (samplers == null || channels == null) throw new GltfException("animation has no samplers or channels");
            List<MotionTrack> tracks = new ArrayList<>();
            for (JsonElement ce : channels) {
                JsonObject channel = ce.getAsJsonObject(), target = GltfBuffers.obj(channel, "target");
                if (target == null) throw new GltfException("animation channel has no target");
                String to = GltfBuffers.str(target, "path");
                MotionPath path = switch (to == null ? "" : to) {
                    case "translation" -> MotionPath.POSITION;
                    case "rotation" -> MotionPath.ROTATION;
                    case "scale" -> MotionPath.SCALE;
                    case "weights" -> null;
                    default -> throw new GltfException("unknown animation path " + to);
                };
                if (path == null || !target.has("node")) continue;
                int node = target.get("node").getAsInt();
                GltfBuffers.check(node, names.length, "animation node");
                if (!placed[node]) continue;
                if (named.add(node)) name(node, names, uses);
                int si = channel.get("sampler").getAsInt();
                GltfBuffers.check(si, samplers.size(), "animation sampler");
                tracks.add(track(c, names[node], path, samplers.get(si).getAsJsonObject()));
            }
            String name = GltfBuffers.str(o, "name");
            out.add(new MotionClip(name == null ? "" : name, -1, tracks));
        }
        return out;
    }

    private static void name(int node, String[] names, Map<String, Integer> uses) {
        String was = names[node];
        if (was != null && !was.isEmpty() && uses.get(was) == 1) return;
        String base = was == null || was.isEmpty() ? "node" : was, made;
        int k = node;
        do made = base + "_" + k++; while (uses.containsKey(made));
        if (was != null) uses.merge(was, -1, Integer::sum);
        uses.put(made, 1);
        names[node] = made;
    }

    private static MotionTrack track(GltfBuffers c, String node, MotionPath path, JsonObject sampler) {
        String mode = GltfBuffers.str(sampler, "interpolation");
        MotionCurve curve = switch (mode == null ? "LINEAR" : mode) {
            case "LINEAR" -> MotionCurve.LINEAR;
            case "STEP" -> MotionCurve.STEP;
            case "CUBICSPLINE" -> MotionCurve.CUBIC;
            default -> throw new GltfException("unknown interpolation " + mode);
        };
        try {
            return new MotionTrack(node, path, c.floats(sampler.get("input").getAsInt(), 1), c.floats(sampler.get("output").getAsInt(), path.size), curve);
        } catch (GltfException e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new GltfException("animation: " + e.getMessage());
        }
    }
}
