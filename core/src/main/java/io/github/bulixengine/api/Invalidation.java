package io.github.bulixengine.api;

import io.github.bulixengine.api.frame.ElementHandle;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューの外の入力（ホストが描くテクスチャ・ホストが決める固有の大きさ）が変わったことの知らせ（{@link View#invalidate}）。どのスレッドから
 * でもよく、論理の側が次に動く初めに読む（同じ要素への同じ知らせは 1 つにまとめる。呼んだスレッドは、ほかのスレッドの仕事を引き受けない）。他のビュー・前の文書の世代・文書から外した要素のハンドルは何もしない。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Invalidation {

    /** 要素の見た目だけが変わった（大きさは同じ）。次のフレームで、組み直さずに描き直す。 */
    void paint(ElementHandle element);

    /** 要素の固有の大きさが変わりうる。次のフレームで、その要素の箱を作り直して配置を解き直す（変更台帳に入る）。 */
    void layout(ElementHandle element);

    /**
     * ホストが渡した書体の中身を差し替えた（同じ名前のまま字形や幅が変わる。例: ゲームの資源の切り替え。BX-365B）。次のフレームで全ての文字を
     * 測り直して組み直し、ビューと追加の出力の全てが全面を描き直す。{@code @font-face} の読み込みと OS の書体はエンジンが自分で知るので要らない。
     * どのスレッドから呼んでもよい。
     */
    @org.jetbrains.annotations.ApiStatus.AvailableSince("2.0")
    void fonts();

    /**
     * ホストの画像の出所（{@code View.Builder#images}・拡張のスキーム {@code ExtensionResources#register}）の答えが変わった（非同期の取得が
     * 届いた・中身を差し替えた。BX-366）。次のフレームで、画像を引く要素（{@code <img>}・ポスターの {@code <video>}・背景とマスクの画像）の
     * 固有の大きさを引き直して組み直し、描き直す。文字は測り直さない。どのスレッドから呼んでもよく、閉じたビューでは何もしない。
     */
    @org.jetbrains.annotations.ApiStatus.AvailableSince("2.0")
    void images();
}
