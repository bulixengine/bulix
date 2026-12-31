package io.github.bulixengine.core.l2_document.dom.element_definitions;

import java.util.Map;

/**
 * ホストが持ち込む置換要素（{@code <mc-fluid>} など）の採寸と描画入力を、エンジン本体のタグ名の直書きなしに
 * 差し込む窓口。{@code HostServices#withReplacedElement} か拡張の {@code ElementSpec#image}（BX-363A）で文脈に登録し、要素の定義（{@link ElementDefinition#host}）になる。
 *
 * <p>描画の分岐（画像として描くか、シーンとして描くか）は {@link #kind()} で決まり、ホスト固有の部分は
 * 画像の参照先の解決（{@link #resolveSrc}）と、場面の固有の大きさ（{@link #sceneSize}）と中身（{@link #drawer}）に限る。
 */
public interface CustomElementPainter {

    /** 置換要素の性質（採寸・描画の経路を決める）。 */
    ReplacedKind kind();

    /**
     * 画像として描くときの参照先を決める。{@code src} は {@code src} スタイル／属性から求めた既定値。
     * 返す文字列がそのままホストの画像解決器へ渡る。
     */
    default String resolveSrc(Map<String, String> attrs, String src) {
        return src;
    }

    /**
     * {@link ReplacedKind#SCENE} の固有の大きさ（箱を作るときに属性から 1 度だけ求める。属性が変われば求め直す。BX-363C）。
     *
     * @param attributes 要素の属性（名前は小文字。変更不可）
     */
    default HostSize sceneSize(Map<String, String> attributes) {
        return HostSize.DEFAULT;
    }

    /**
     * {@link ReplacedKind#SCENE} の要素 1 つの中身を描画の側で用意する描き手を、新しく作る（要素が 1 つ持つ。{@code HtmlElement#hostDrawer}。描く口は
     * 描画の層の {@code SceneDrawer}。無ければ null: 固有の大きさだけの要素・エンジンの 3D の世界。BX-363C・BX-382）。
     */
    default HostDrawer drawer() {
        return null;
    }
}
