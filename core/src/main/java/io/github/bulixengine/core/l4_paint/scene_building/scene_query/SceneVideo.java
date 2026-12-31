package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l1_base.media.MediaPlayback;

/**
 * シーンにある動画の命令 1 つ（{@link SceneMedia#videos}。BX-226）。
 *
 * @param src      中身の指定（命令の文字）
 * @param loop     繰り返すか（{@code media-loop}）
 * @param muted    消音か（{@code media-muted}）
 * @param playback 要素の再生の状態（{@code VideoContent#playback}。GIF の画像は null。BX-367B）
 */
public record SceneVideo(String src, boolean loop, boolean muted, MediaPlayback playback) {

    /** ホストの再生の鍵（{@link #playback} の参照。持たない GIF の画像は中身の指定。{@code ImageProvider.Web#retainMedia}）。 */
    public Object key() {
        return playback != null ? playback : src;
    }
}
