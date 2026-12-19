package io.github.bulixengine.host;

import org.jetbrains.annotations.ApiStatus;

/**
 * ビューの外の入力（ホストが描くテクスチャ・ホストが決める固有の大きさ）が変わったことの知らせ（{@link View#invalidate}）。どのスレッドから
 * でもよく、入れた順に論理の側で動く。他のビュー・前の文書の世代・文書から外した要素のハンドルは何もしない。
 */
@ApiStatus.AvailableSince("1.0")
@ApiStatus.NonExtendable
public interface Invalidation {

    /** 要素の見た目だけが変わった（大きさは同じ）。次のフレームで、組み直さずに描き直す。 */
    void paint(ElementHandle element);

    /** 要素の固有の大きさが変わりうる。次のフレームで、その要素の箱を作り直して配置を解き直す（変更台帳に入る）。 */
    void layout(ElementHandle element);
}
