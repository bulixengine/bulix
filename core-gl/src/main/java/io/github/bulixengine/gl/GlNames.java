package io.github.bulixengine.gl;

import io.github.bulixengine.spi.lifetime.OwnedResources;

/** GL の名前を作り、その場で持ち主へ渡す（BX-389）: 名前を受け取ってから持ち主に載せるまでの間に、ほかの GL の呼び出しを挟まない。 */
final class GlNames {
    private GlNames() {}

    static int texture(GlApi gl, OwnedResources owner) {
        int id = gl.glGenTextures();
        owner.own(() -> gl.glDeleteTextures(id));
        return id;
    }

    static int renderbuffer(GlApi gl, OwnedResources owner) {
        int id = gl.glGenRenderbuffers();
        owner.own(() -> gl.glDeleteRenderbuffers(id));
        return id;
    }

    static int framebuffer(GlApi gl, OwnedResources owner) {
        int id = gl.glGenFramebuffers();
        owner.own(() -> gl.glDeleteFramebuffers(id));
        return id;
    }

    static int buffer(GlApi gl, OwnedResources owner) {
        int id = gl.glGenBuffers();
        owner.own(() -> gl.glDeleteBuffers(id));
        return id;
    }

    static int vertexArray(GlApi gl, OwnedResources owner) {
        int id = gl.glGenVertexArrays();
        owner.own(() -> gl.glDeleteVertexArrays(id));
        return id;
    }

    static int query(GlApi gl, OwnedResources owner) {
        int id = gl.glGenQueries();
        owner.own(() -> gl.glDeleteQueries(id));
        return id;
    }

    static int shader(GlApi gl, OwnedResources owner, int type) {
        int id = gl.glCreateShader(type);
        owner.own(() -> gl.glDeleteShader(id));
        return id;
    }

    static int program(GlApi gl, OwnedResources owner) {
        int id = gl.glCreateProgram();
        owner.own(() -> gl.glDeleteProgram(id));
        return id;
    }
}
