package io.github.bulixengine.spi.element;

import org.jetbrains.annotations.ApiStatus;

/**
 * 独自の置換要素の中身を描画の側で用意する描き手（{@link ElementSpec#renderer}）。定義ごとに 1 つで、その定義の全ての要素を描く
 * （要素は {@link HostDrawSlot#element} で分ける）。
 *
 * <p>エンジンは要素を描くフレームごとに描画の側のスレッドで呼ぶ（論理の側のスレッドではない。DOM・{@code view.post} の値を読まない）。
 * 重い中身は {@link HostDrawSlot#version} が同じ間は覚えたものを返す。例外を投げたら、そのフレームは中身を描かずに次の要素へ進む。</p>
 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface ElementRenderer {

    /** 要素の中身（何も描かなければ null。背景と枠は CSS のとおりエンジンが描く）。 */
    HostDrawing draw(HostDrawSlot slot);
}
