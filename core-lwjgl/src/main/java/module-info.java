/**
 * LWJGL 版の GL の口と GLFW の窓（{@code bulix-lwjgl}。MOD と Java 21 の利用者向け）。GPU と窓の系をサービスで出すだけで、
 * パッケージは export しない（計画書 PUBLIC_API_DESIGN の M6f-7H-4）。
 */
module io.github.bulixengine.lwjgl {
    requires io.github.bulixengine.core;
    requires io.github.bulixengine.gl;
    requires org.lwjgl;
    requires org.lwjgl.glfw;
    requires org.lwjgl.opengl;

    provides io.github.bulixengine.platform.gpu.GpuBackendProvider with io.github.bulixengine.lwjgl.LwjglGlBackendProvider;
    provides io.github.bulixengine.platform.window.WindowSystem with io.github.bulixengine.lwjgl.GlfwWindowSystem;
}
