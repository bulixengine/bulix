/**
 * LWJGL 版の GL の口と GLFW の窓（{@code bulix-lwjgl}。MOD と Java 21 の利用者向け）。GPU と窓の系をサービスで出すだけで、
 * パッケージは export しない（計画書 PUBLIC_API_DESIGN の M6f-7H-4）。
 *
 * <p>LWJGL は実行時に任意（{@code requires static}。M6f-7H-5）。LWJGL の無い層（Minecraft の専用サーバー。MOD は 1 つの JAR に
 * このモジュールを内包し、NeoForge はサーバーでも層に載せる）でも解決でき、そこでは GPU と窓の系が「使えない」と答える。LWJGL が
 * 解決されていれば（クラスパス、Minecraft のクライアント、利用者が {@code requires org.lwjgl.glfw} などで根に足したモジュールパス）
 * 読める。モジュールパスの利用者は LWJGL を自分で解決する（{@code requires} か {@code --add-modules}）。</p>
 */
module io.github.bulixengine.lwjgl {
    requires io.github.bulixengine.core;
    requires io.github.bulixengine.gl;
    requires static org.lwjgl;
    requires static org.lwjgl.glfw;
    requires static org.lwjgl.opengl;

    provides io.github.bulixengine.platform.gpu.GpuBackendProvider with io.github.bulixengine.lwjgl.LwjglGlBackendProvider;
    provides io.github.bulixengine.platform.window.WindowSystem with io.github.bulixengine.lwjgl.GlfwWindowSystem;
}
