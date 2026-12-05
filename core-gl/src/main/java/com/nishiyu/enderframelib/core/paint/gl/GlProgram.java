package com.nishiyu.enderframelib.core.paint.gl;

import static com.nishiyu.enderframelib.core.paint.gl.Gl.*;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPipeline;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.PipelineDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.VertexAttr;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.Glsl;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderProgram;

/**
 * {@link GlDevice} のパイプライン（計画書 §3.8 M6c ③ で {@link GlDevice} から分けた）: 共通のシェーダーを GLSL 1.50 にして
 * コンパイル・リンクしたプログラムと、定数の塊（{@code PassParams}）の UBO、サンプラーの位置を持つ。
 */
final class GlProgram implements GpuPipeline {
    private final GlApi gl;
    final PipelineDesc desc;
    final ShaderProgram shader;
    final int program;
    final int ubo;
    final int uboBlockBytes;
    final int[] samplerLocs, recordLocs;
    boolean samplersSet;
    int samplerSets;

    GlProgram(GlApi gl, PipelineDesc desc, ShaderProgram shader) {
        this.gl = gl;
        this.desc = desc;
        this.shader = shader;
        int vs = compile(gl, GL_VERTEX_SHADER, Glsl.gl150(shader.vertexBody()), shader.id());
        int fs = compile(gl, GL_FRAGMENT_SHADER, Glsl.gl150(shader.fragmentBody()), shader.id());
        int p = gl.glCreateProgram();
        gl.glAttachShader(p, vs);
        gl.glAttachShader(p, fs);
        for (VertexAttr attr : desc.vertexLayout().attrs()) {
            gl.glBindAttribLocation(p, attr.location(), attr.name());
        }
        gl.glLinkProgram(p);
        gl.glDeleteShader(vs);
        gl.glDeleteShader(fs);
        if (gl.glGetProgrami(p, GL_LINK_STATUS) == 0) {
            String log = gl.glGetProgramInfoLog(p);
            gl.glDeleteProgram(p);
            throw new IllegalStateException("シェーダーのリンクに失敗（" + shader.id() + "）: " + log);
        }
        this.program = p;
        int blockBytes = shader.uniformBlockBytes();
        if (blockBytes > 0) {
            int blockIdx = gl.glGetUniformBlockIndex(p, "PassParams");
            if (blockIdx != GL_INVALID_INDEX) gl.glUniformBlockBinding(p, blockIdx, 0);
            this.ubo = gl.glGenBuffers();
            this.uboBlockBytes = blockBytes;
        } else {
            this.ubo = 0;
            this.uboBlockBytes = 0;
        }
        this.samplerLocs = new int[shader.samplers().size()];
        for (int i = 0; i < samplerLocs.length; i++) samplerLocs[i] = gl.glGetUniformLocation(p, shader.samplers().get(i));
        this.recordLocs = new int[shader.records().size()];
        for (int i = 0; i < recordLocs.length; i++) recordLocs[i] = gl.glGetUniformLocation(p, shader.records().get(i).sampler());
    }

    private static int compile(GlApi gl, int type, String src, String id) {
        int sh = gl.glCreateShader(type);
        gl.glShaderSource(sh, src);
        gl.glCompileShader(sh);
        if (gl.glGetShaderi(sh, GL_COMPILE_STATUS) == 0) {
            String log = gl.glGetShaderInfoLog(sh);
            gl.glDeleteShader(sh);
            throw new IllegalStateException("シェーダーのコンパイルに失敗（" + id + "）: " + log);
        }
        return sh;
    }

    @Override public PipelineDesc desc() { return desc; }

    @Override
    public void close() {
        if (ubo != 0) gl.glDeleteBuffers(ubo);
        gl.glDeleteProgram(program);
    }
}
