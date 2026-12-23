package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * 窓 1 つが今の場面を描くときの量（{@link Viewport3D#getStats}。聞いたときに、描画器と同じ計画を立てて数える。影と仕上げは含まない）。
 *
 * @param drawn     カメラに写る物の数
 * @param culled    写らないので省く物の数
 * @param drawCalls 描画命令の数（形と材質の描き方が同じ物は 1 つにまとめる）
 * @param triangles 写る物の三角形の数の和
 */
@ApiStatus.AvailableSince("2.0")
public record ViewportStats(int drawn, int culled, int drawCalls, long triangles) {
}
