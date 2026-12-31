package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneMedia;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneVideo;

import java.util.HashSet;
import java.util.Set;

/**
 * ビューの描く側の、動画・GIF の再生の保持と音の送り（{@code StandaloneHost} の部品）。状態は持たず、再生はビューの画像の口
 * （{@link ImageProvider.Web}）が持つ。どちらも描画のスレッドで呼ぶ。
 */
public final class HostMedia {
    private HostMedia() {}

    /**
     * 組み直したシーンが使わなくなった動画・GIF の再生を閉じる（BX-351。文書の差し替え・要素の削除で復号器を放し、起こし続けない）。
     * 画面の外の要素の {@code muted} もここで知らせる（BX-368 の実機の操作）。再生を持っているときだけ、シーンの動画の命令を読む（費用はシーンが
     * 変わったときの層の数で、描くフレームごとではない）。
     */
    public static void retain(ImageProvider.Web web, RenderFrame f) {
        if (web == null || !web.holdsMedia()) return;
        Set<Object> keys = new HashSet<>(), muted = new HashSet<>(); // 要素の再生の状態の参照（GIF の画像は中身の指定。BX-367B）
        if (f.scene() != null) {
            for (SceneVideo v : SceneMedia.videos(f.scene().scene())) {
                keys.add(v.key());
                if (v.muted()) muted.add(v.key());
            }
        }
        web.retainMedia(keys, muted);
    }

    /**
     * 開いている再生の音を送る（描く拍ごと。箱が見えているか・この拍に描き直すかに依らない。頁を開いている間は画面の外の動画も鳴る。
     * Chrome と同じ。BX-368 の実機の操作）。費用は開いている再生の数。
     */
    public static void pump(ImageProvider.Web web) {
        if (web != null) web.pumpMedia();
    }
}
