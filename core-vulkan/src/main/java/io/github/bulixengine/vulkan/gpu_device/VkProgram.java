package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putFloat;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.RecordView;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.VertexAttr;
import io.github.bulixengine.spi.gpu.description.VertexFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * シェーダーと頂点の並びの組 1 つの、モジュール・記述子の並び・パイプライン（BX-403 で {@link VkPipelines} から分けた）。同じ {@code VkDevice} の上の
 * 装置が一緒に使う。使う装置を数え、最後の 1 つを（自分の提出が全て終わった後に）閉じた装置が、自分の関数の表で壊す（作った装置とその文脈は先に
 * 閉じていてよい）。どのスレッドの装置からでも使える。
 *
 * <p>パイプラインは、描き方と描画先の形式ごとに、最初に使うときに組み立てる。組み立てに渡したレンダーパスは、その後は読まれない
 * （形式の合うレンダーパスの中ならどれでも使え、組み立てた装置が先に壊してよい）。</p>
 */
final class VkProgram {
    final ShaderProgram shader;
    final VertexLayout layout;
    final long setLayout, pipelineLayout;
    private final long vertModule, fragModule;
    private final OwnedResources names = new OwnedResources();
    /** 壊すのに使う文脈（作る間は作った文脈、その後は最後に閉じた装置の文脈）。 */
    private VkContext by;
    private int users = 1;
    /** 組み立てたパイプラインと、その描き方と形式（{@link #state}）。数は少ない（描き方と形式の組）ので線形に探す。 */
    private long[] states = new long[4], pipelines = new long[4];
    private int built;

    VkProgram(VkContext ctx, VkStack stack, ShaderProgram shader, VertexLayout layout) {
        this.shader = shader;
        this.layout = layout;
        this.by = ctx;
        try (VkStack s = stack.push()) {
            boolean hasUbo = shader.uniformBlockBytes() > 0;
            int nt = shader.samplers().size();
            int nBindings = (hasUbo ? 1 : 0) + nt + shader.records().size();
            MemorySegment bindings = s.calloc(VkDescriptorSetLayoutBinding.SIZEOF, nBindings);
            int bi = 0;
            int both = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
            if (hasUbo) layoutBinding(bindings, bi++, 0, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC, both);
            for (int i = 0; i < nt; i++) {
                layoutBinding(bindings, bi++, shader.firstTextureUnit() + i, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, VK_SHADER_STAGE_FRAGMENT_BIT);
            }
            for (RecordView rv : shader.records()) layoutBinding(bindings, bi++, rv.unit(), VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER, both);

            MemorySegment dslCi = s.calloc(VkDescriptorSetLayoutCreateInfo.SIZEOF);
            putInt(dslCi, VkDescriptorSetLayoutCreateInfo.sType, VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO);
            putInt(dslCi, VkDescriptorSetLayoutCreateInfo.bindingCount, nBindings);
            putPtr(dslCi, VkDescriptorSetLayoutCreateInfo.pBindings, bindings);
            long dsl = this.setLayout = VkNames.create(stack, names, "vkCreateDescriptorSetLayout", p -> ctx.vk.vkCreateDescriptorSetLayout(ctx.device, dslCi.address(), 0L, p),
                    h -> by.vk.vkDestroyDescriptorSetLayout(by.device, h, 0L));

            MemorySegment plCi = s.calloc(VkPipelineLayoutCreateInfo.SIZEOF);
            putInt(plCi, VkPipelineLayoutCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO);
            putInt(plCi, VkPipelineLayoutCreateInfo.setLayoutCount, 1);
            putPtr(plCi, VkPipelineLayoutCreateInfo.pSetLayouts, s.longs(dsl));
            this.pipelineLayout = VkNames.create(stack, names, "vkCreatePipelineLayout", p -> ctx.vk.vkCreatePipelineLayout(ctx.device, plCi.address(), 0L, p),
                    h -> by.vk.vkDestroyPipelineLayout(by.device, h, 0L));

            this.vertModule = module(ctx, stack, "vert");
            this.fragModule = module(ctx, stack, "frag");
        } catch (RuntimeException | Error e) {
            names.closeAfter(e); // 4 つそろわなければ残さない
            throw e;
        }
    }

    private static void layoutBinding(MemorySegment bindings, int i, int binding, int type, int stages) {
        long at = i * VkDescriptorSetLayoutBinding.SIZEOF;
        putInt(bindings, at + VkDescriptorSetLayoutBinding.binding, binding);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorType, type);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorCount, 1);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.stageFlags, stages);
    }

    private long module(VkContext ctx, VkStack stack, String stage) {
        byte[] bytes = shader.spirv(stage);
        try (Arena a = Arena.ofConfined(); VkStack s = stack.push()) {
            MemorySegment code = a.allocate(bytes.length, 4);
            MemorySegment.copy(bytes, 0, code, JAVA_BYTE, 0, bytes.length);
            MemorySegment ci = s.calloc(VkShaderModuleCreateInfo.SIZEOF);
            putInt(ci, VkShaderModuleCreateInfo.sType, VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO);
            putLong(ci, VkShaderModuleCreateInfo.codeSize, bytes.length);
            putPtr(ci, VkShaderModuleCreateInfo.pCode, code);
            return VkNames.create(stack, names, "vkCreateShaderModule", p -> ctx.vk.vkCreateShaderModule(ctx.device, ci.address(), 0L, p),
                    h -> by.vk.vkDestroyShaderModule(by.device, h, 0L));
        }
    }

    /** 使う装置を 1 つ増やす。 */
    synchronized void share() {
        if (users == 0) throw new IllegalStateException("壊したプログラム");
        users++;
    }

    /** 使い終えた（文脈 {@code ctx} の装置の提出は、もう全て終わっている）。最後の 1 つなら壊す。 */
    synchronized void release(VkContext ctx) {
        if (--users > 0) return;
        by = ctx;
        names.close();
    }

    /** 描き方と描画先の形式を 1 つの数に詰める（形式は core の番号なので 20 ビットに収まる）。 */
    private static long state(PipelineDesc desc, int colorFormat, int depthFormat, int samples, boolean biased) {
        long k = desc.blend().ordinal();
        k = k << 4 | (desc.depthCompare() == null ? 0 : 1 + desc.depthCompare().ordinal());
        k = k << 2 | (desc.depthWrite() ? 2 : 0) | (desc.colorWrite() ? 1 : 0);
        k = k << 2 | desc.cullMode().ordinal();
        k = k << 5 | samples;
        k = k << 1 | (biased ? 1 : 0);
        return (k << 20 | colorFormat) << 20 | depthFormat;
    }

    /** 組み立ててあるパイプライン（無ければ 0。{@link #build} で組み立てる）。描く命令ごとに引く。 */
    synchronized long pipeline(PipelineDesc desc, int colorFormat, int depthFormat, int samples, boolean biased) {
        long k = state(desc, colorFormat, depthFormat, samples, biased);
        for (int i = 0; i < built; i++) if (states[i] == k) return pipelines[i];
        return 0L;
    }

    /** パイプラインを組み立てる（{@code renderPass} は形式の合うレンダーパス）。別の装置が先に組み立てていれば、それを返す。 */
    synchronized long build(VkContext ctx, VkStack stack, PipelineDesc desc, int colorFormat, int depthFormat, int samples, boolean biased, long renderPass) {
        long found = pipeline(desc, colorFormat, depthFormat, samples, biased);
        if (found != 0L) return found;
        try (VkStack s = stack.push()) {
            MemorySegment main = s.utf8("main");
            MemorySegment stages = s.calloc(VkPipelineShaderStageCreateInfo.SIZEOF, 2);
            stage(stages, 0, VK_SHADER_STAGE_VERTEX_BIT, vertModule, main);
            stage(stages, VkPipelineShaderStageCreateInfo.SIZEOF, VK_SHADER_STAGE_FRAGMENT_BIT, fragModule, main);

            // シェーダーが宣言した入力だけを渡す
            VertexAttr[] attrs = Arrays.stream(layout.attrs()).filter(a -> Pattern.compile("\\bin \\w+ " + a.name() + ";").matcher(shader.vertexBody()).find()).toArray(VertexAttr[]::new);
            MemorySegment vertexInput = s.calloc(VkPipelineVertexInputStateCreateInfo.SIZEOF);
            putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO);
            if (attrs.length > 0) {
                MemorySegment binding = s.calloc(VkVertexInputBindingDescription.SIZEOF);
                putInt(binding, VkVertexInputBindingDescription.stride, layout.strideBytes());
                putInt(binding, VkVertexInputBindingDescription.inputRate, VK_VERTEX_INPUT_RATE_VERTEX);
                MemorySegment attrDescs = s.calloc(VkVertexInputAttributeDescription.SIZEOF, attrs.length);
                for (int i = 0; i < attrs.length; i++) {
                    long at = i * VkVertexInputAttributeDescription.SIZEOF;
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.location, attrs[i].location());
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.format, vertexAttrFormat(attrs[i]));
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.offset, attrs[i].offsetBytes());
                }
                putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.vertexBindingDescriptionCount, 1);
                putPtr(vertexInput, VkPipelineVertexInputStateCreateInfo.pVertexBindingDescriptions, binding);
                putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.vertexAttributeDescriptionCount, attrs.length);
                putPtr(vertexInput, VkPipelineVertexInputStateCreateInfo.pVertexAttributeDescriptions, attrDescs);
            }

            MemorySegment inputAsm = s.calloc(VkPipelineInputAssemblyStateCreateInfo.SIZEOF);
            putInt(inputAsm, VkPipelineInputAssemblyStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO);
            putInt(inputAsm, VkPipelineInputAssemblyStateCreateInfo.topology,
                    attrs.length == 0 ? VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP : VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST);

            MemorySegment viewportState = s.calloc(VkPipelineViewportStateCreateInfo.SIZEOF);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.viewportCount, 1);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.scissorCount, 1);

            MemorySegment raster = s.calloc(VkPipelineRasterizationStateCreateInfo.SIZEOF);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.polygonMode, VK_POLYGON_MODE_FILL);
            putFloat(raster, VkPipelineRasterizationStateCreateInfo.lineWidth, 1.0f);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.cullMode,
                    desc.cullMode() == CullMode.BACK ? VK_CULL_MODE_BACK_BIT : VK_CULL_MODE_NONE);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.frontFace, VK_FRONT_FACE_COUNTER_CLOCKWISE);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.depthBiasEnable, biased ? VK_TRUE : VK_FALSE);

            MemorySegment msaa = s.calloc(VkPipelineMultisampleStateCreateInfo.SIZEOF);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.rasterizationSamples, VkPipelines.sampleCountFlag(samples));

            MemorySegment depth = s.calloc(VkPipelineDepthStencilStateCreateInfo.SIZEOF);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthTestEnable, desc.depthCompare() != null && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthWriteEnable, desc.depthWrite() && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthCompareOp,
                    VK_COMPARE_OP_NEVER + (desc.depthCompare() == null ? 0 : desc.depthCompare().ordinal())); // 並びは同じ

            MemorySegment blendAtt = s.calloc(VkPipelineColorBlendAttachmentState.SIZEOF);
            BlendOp blend = desc.blend();
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorWriteMask, !desc.colorWrite() ? 0
                    : VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.blendEnable, blend != BlendOp.NONE ? VK_TRUE : VK_FALSE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcColorBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_DST_COLOR : VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstColorBlendFactor, blend == BlendOp.ADDITIVE ? VK_BLEND_FACTOR_ONE : VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorBlendOp, VK_BLEND_OP_ADD);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcAlphaBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_ZERO : VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstAlphaBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_ONE : VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.alphaBlendOp, VK_BLEND_OP_ADD);
            MemorySegment colorBlend = s.calloc(VkPipelineColorBlendStateCreateInfo.SIZEOF);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.attachmentCount, 1);
            putPtr(colorBlend, VkPipelineColorBlendStateCreateInfo.pAttachments, blendAtt);

            MemorySegment dynamicState = s.calloc(VkPipelineDynamicStateCreateInfo.SIZEOF);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.dynamicStateCount, biased ? 3 : 2);
            putPtr(dynamicState, VkPipelineDynamicStateCreateInfo.pDynamicStates,
                    s.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_DEPTH_BIAS));

            MemorySegment gp = s.calloc(VkGraphicsPipelineCreateInfo.SIZEOF);
            putInt(gp, VkGraphicsPipelineCreateInfo.sType, VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO);
            putInt(gp, VkGraphicsPipelineCreateInfo.stageCount, 2);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pStages, stages);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pVertexInputState, vertexInput);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pInputAssemblyState, inputAsm);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pViewportState, viewportState);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pRasterizationState, raster);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pMultisampleState, msaa);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pDepthStencilState, depth);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pColorBlendState, colorBlend);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pDynamicState, dynamicState);
            putLong(gp, VkGraphicsPipelineCreateInfo.layout, pipelineLayout);
            putLong(gp, VkGraphicsPipelineCreateInfo.renderPass, renderPass);
            long pl = VkNames.create(stack, names, "vkCreateGraphicsPipelines", p -> ctx.vk.vkCreateGraphicsPipelines(ctx.device, 0L, 1, gp.address(), 0L, p),
                    h -> by.vk.vkDestroyPipeline(by.device, h, 0L));
            if (built == states.length) {
                states = Arrays.copyOf(states, 2 * built);
                pipelines = Arrays.copyOf(pipelines, 2 * built);
            }
            states[built] = state(desc, colorFormat, depthFormat, samples, biased);
            pipelines[built++] = pl;
            return pl;
        }
    }

    private static void stage(MemorySegment stages, long at, int stage, long module, MemorySegment name) {
        putInt(stages, at + VkPipelineShaderStageCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
        putInt(stages, at + VkPipelineShaderStageCreateInfo.stage, stage);
        putLong(stages, at + VkPipelineShaderStageCreateInfo.module, module);
        putPtr(stages, at + VkPipelineShaderStageCreateInfo.pName, name);
    }

    private static int vertexAttrFormat(VertexAttr attr) {
        if (attr.format() == VertexFormat.UNORM8) return attr.components() == 2 ? VK_FORMAT_R8G8_UNORM : VK_FORMAT_R8G8B8A8_UNORM;
        if (attr.format() == VertexFormat.UNORM16) return attr.components() == 2 ? VK_FORMAT_R16G16_UNORM : VK_FORMAT_R16G16B16A16_UNORM;
        return switch (attr.components()) {
            case 1 -> VK_FORMAT_R32_SFLOAT;
            case 2 -> VK_FORMAT_R32G32_SFLOAT;
            case 3 -> VK_FORMAT_R32G32B32_SFLOAT;
            case 4 -> VK_FORMAT_R32G32B32A32_SFLOAT;
            default -> throw new IllegalArgumentException("components: " + attr.components());
        };
    }
}
