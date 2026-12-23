package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * ライト。文書にも Java にもライトが 1 つも無い場面だけ、既定のライトで照らす。指向性のライトは最初の 1 灯だけが、ポイントとスポットは
 * 合わせて 8 灯までが効く（文書のライトが先、次に作った順）。環境光は全て足し合わせる。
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
