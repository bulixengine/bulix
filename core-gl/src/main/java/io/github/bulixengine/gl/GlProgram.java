package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.VertexAttr;
import io.github.bulixengine.platform.gpu.Glsl;
import io.github.bulixengine.platform.gpu.ShaderProgram;

/**
 * {@link GlDevice} のパイプライン（計画書 §3.8 M6c ③ で {@link GlDevice} から分けた）: 共通のシェーダーを GLSL 1.50 にして
 * コンパイル・リンクしたプログラムと、定数の塊（{@code PassParams}）の UBO、サンプラーの位置を持つ。GL の名前は {@link #names} が持ち、装置が
 * その持ち主になる（M6a-14）。
 */
final class GlProgram implements GpuPipeline {
    private final OwnedResources device;
    private final OwnedResources names = new OwnedResources();
    final PipelineDesc desc;
    final ShaderProgram shader;
    final int program;
    final int ubo;
    final int uboBlockBytes;
    final int[] samplerLocs, recordLocs;
    boolean samplersSet;
    int samplerSets;

    GlProgram(GlApi gl, OwnedResources device, PipelineDesc desc) {
        this.device = device;
        this.desc = desc;
        this.shader = desc.shader();
        this.samplerLocs = new int[shader.samplers().size()];
        this.recordLocs = new int[shader.records().size()];
        this.uboBlockBytes = Math.max(0, shader.uniformBlockBytes());
        try {
            OwnedResources shaders = names.own(new OwnedResources()); // リンクしたら要らない
            int vs = compile(gl, shaders, GL_VERTEX_SHADER, Glsl.gl150(shader.vertexBody()), shader.id());
            int fs = compile(gl, shaders, GL_FRAGMENT_SHADER, Glsl.gl150(shader.fragmentBody()), shader.id());
            int p = this.program = GlNames.program(gl, names);
            gl.glAttachShader(p, vs);
            gl.glAttachShader(p, fs);
            for (VertexAttr attr : desc.vertexLayout().attrs()) {
                gl.glBindAttribLocation(p, attr.location(), attr.name());
            }
            gl.glLinkProgram(p);
            names.release(shaders);
            if (gl.glGetProgrami(p, GL_LINK_STATUS) == 0) {
                throw new IllegalStateException("シェーダーのリンクに失敗（" + shader.id() + "）: " + gl.glGetProgramInfoLog(p));
            }
            if (uboBlockBytes > 0) {
                int blockIdx = gl.glGetUniformBlockIndex(p, "PassParams");
                if (blockIdx != GL_INVALID_INDEX) gl.glUniformBlockBinding(p, blockIdx, 0);
                this.ubo = GlNames.buffer(gl, names);
            } else {
                this.ubo = 0;
            }
            for (int i = 0; i < samplerLocs.length; i++) samplerLocs[i] = gl.glGetUniformLocation(p, shader.samplers().get(i));
            for (int i = 0; i < recordLocs.length; i++) recordLocs[i] = gl.glGetUniformLocation(p, shader.records().get(i).sampler());
            device.own(names);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }

    private static int compile(GlApi gl, OwnedResources shaders, int type, String src, String id) {
        int sh = GlNames.shader(gl, shaders, type);
        gl.glShaderSource(sh, src);
        gl.glCompileShader(sh);
        if (gl.glGetShaderi(sh, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("シェーダーのコンパイルに失敗（" + id + "）: " + gl.glGetShaderInfoLog(sh));
        }
        return sh;
    }

    @Override public PipelineDesc desc() { return desc; }

    @Override
    public void close() {
        device.release(names);
    }
}
