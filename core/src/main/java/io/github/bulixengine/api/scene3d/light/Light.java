package io.github.bulixengine.api.scene3d.light;

import io.github.bulixengine.api.scene3d.Object3D;
import org.jetbrains.annotations.ApiStatus;

/**
 * ライト。ライトが 1 つも無い場面だけ、既定のライトで照らす。指向性のライトは最初の 1 灯だけが、ポイントとスポットは
 * 合わせて 8 灯までが効く（作った順）。環境光は全て足し合わせる。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Light extends Object3D {

    /** 色（{@code 0xRRGGBB}）。 */
    int getColor();

    void setColor(int rgb);

    double getIntensity();

    void setIntensity(double intensity);
}
