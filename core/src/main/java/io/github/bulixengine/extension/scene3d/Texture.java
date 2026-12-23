package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 材質に貼る画像（{@link Scene#createTexture}。中身は変えられない）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Texture {

    int getWidth();

    int getHeight();
}
