/**
 * 外部利用例（M6f-7H-6）: 公開物の POM と JAR だけで組み、同じ JAR をクラスパスとモジュールパスの両方で動かす。エンジンの公開の面
 * （{@code io.github.bulixengine.core} が一般に export するパッケージ）だけを使い、GPU と窓の実装はサービスで見つける。
 */
module example.consumer {
    requires io.github.bulixengine.core;

    uses io.github.bulixengine.platform.gpu.GpuBackendProvider;
    uses io.github.bulixengine.platform.window.WindowSystem;
}
