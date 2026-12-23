package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * レイが物に当たった所。{@code distance} はレイの始点からの長さ、{@code (x, y, z)} は当たった点（どちらもワールドの座標）、{@code faceIndex} は
 * 当たった三角形の番号、{@code (baryU, baryV)} はその三角形の重心座標（頂点 1・頂点 2 の重み）。
 */
@ApiStatus.AvailableSince("2.0")
public record Intersection(Object3D object, double distance, double x, double y, double z, int faceIndex, double baryU, double baryV) {
}
