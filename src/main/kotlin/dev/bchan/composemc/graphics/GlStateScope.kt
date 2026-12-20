package dev.bchan.composemc.graphics

import org.jetbrains.skia.DirectContext
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL14
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL21
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GL33

/**
 * Captures Minecraft GL state, normalizes pixel transfer for Skia, and restores it on every exit.
 */
object GlStateScope {
    /** Raw post-processing restores actual GL state to match Minecraft's cached bindings. */
    inline fun <T> preserving(textureUnits: Int? = null, block: () -> T): T {
        require(textureUnits == null || textureUnits > 0)
        val state = State.capture(textureUnits)
        return try { block() } finally { state.restore() }
    }

    inline fun <T> render(directContext: DirectContext, block: () -> T): T {
        val state = State.capture()
        return try {
            directContext.resetGLAll()
            state.prepareForSkia()
            block()
        } finally {
            state.restore()
            directContext.resetGLAll()
        }
    }

    @PublishedApi
    internal data class State(
        val framebuffer: Int,
        val readFramebuffer: Int,
        val viewport: IntArray,
        val program: Int,
        val vertexArray: Int,
        val activeTexture: Int,
        val textures2d: IntArray,
        val samplers: IntArray,
        val pixelPackBuffer: Int,
        val pixelUnpackBuffer: Int,
        val packState: IntArray,
        val unpackState: IntArray,
        val blend: Boolean,
        val blendState: IntArray,
        val depth: Boolean,
        val depthMask: Boolean,
        val scissor: Boolean,
        val scissorBox: IntArray,
        val cull: Boolean,
        val colorMask: BooleanArray,
        val depthFunction: Int,
        val frontFace: Int,
        val cullFace: Int,
        val stencil: Boolean,
        val polygonOffset: Boolean,
        val polygonOffsetFactor: Float,
        val polygonOffsetUnits: Float,
    ) {
        fun prepareForSkia() {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0)
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0)
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4)
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4)
            intArrayOf(
                    GL12.GL_PACK_ROW_LENGTH,
                    GL12.GL_PACK_SKIP_ROWS,
                    GL12.GL_PACK_SKIP_PIXELS,
                    GL12.GL_UNPACK_ROW_LENGTH,
                    GL12.GL_UNPACK_SKIP_ROWS,
                    GL12.GL_UNPACK_SKIP_PIXELS,
                )
                .forEach { GL11.glPixelStorei(it, 0) }
        }

        fun restore() {
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer)
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer)
            GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3])
            GL20.glUseProgram(program)
            GL30.glBindVertexArray(vertexArray)
            // Skia may touch several texture units while Minecraft caches bindings across passes.
            textures2d.forEachIndexed { unit, texture ->
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit)
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
                GL33.glBindSampler(unit, samplers[unit])
            }
            GL13.glActiveTexture(activeTexture)
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pixelPackBuffer)
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, pixelUnpackBuffer)
            restorePixelStore(packState, unpackState)
            GL20.glBlendEquationSeparate(blendState[0], blendState[1])
            GL14.glBlendFuncSeparate(blendState[2], blendState[3], blendState[4], blendState[5])
            GL11.glDepthMask(depthMask)
            GL11.glDepthFunc(depthFunction)
            GL11.glFrontFace(frontFace)
            GL11.glCullFace(cullFace)
            GL11.glPolygonOffset(polygonOffsetFactor, polygonOffsetUnits)
            GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3])
            GL11.glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3])
            setEnabled(GL11.GL_BLEND, blend)
            setEnabled(GL11.GL_DEPTH_TEST, depth)
            setEnabled(GL11.GL_SCISSOR_TEST, scissor)
            setEnabled(GL11.GL_CULL_FACE, cull)
            setEnabled(GL11.GL_STENCIL_TEST, stencil)
            setEnabled(GL11.GL_POLYGON_OFFSET_FILL, polygonOffset)
        }

        companion object {
            // Preserve the original descriptor used by callers and render-timing mixins.
            fun capture(): State = capture(null)

            fun capture(textureUnitCount: Int?): State {
                val viewport = IntArray(4)
                val scissor = IntArray(4)
                val mask = IntArray(4)
                GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport)
                GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor)
                GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, mask)
                val activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
                val maximumUnits = GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS)
                val textures = IntArray(textureUnitCount?.coerceAtMost(maximumUnits) ?: maximumUnits)
                val samplers = IntArray(textures.size)
                textures.indices.forEach { unit ->
                    GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit)
                    textures[unit] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
                    samplers[unit] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING)
                }
                GL13.glActiveTexture(activeTexture)
                return State(
                    GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING),
                    GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING),
                    viewport,
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING),
                    activeTexture,
                    textures,
                    samplers,
                    GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING),
                    GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING),
                    intArrayOf(
                        GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT),
                        GL11.glGetInteger(GL12.GL_PACK_ROW_LENGTH),
                        GL11.glGetInteger(GL12.GL_PACK_SKIP_ROWS),
                        GL11.glGetInteger(GL12.GL_PACK_SKIP_PIXELS),
                    ),
                    intArrayOf(
                        GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT),
                        GL11.glGetInteger(GL12.GL_UNPACK_ROW_LENGTH),
                        GL11.glGetInteger(GL12.GL_UNPACK_SKIP_ROWS),
                        GL11.glGetInteger(GL12.GL_UNPACK_SKIP_PIXELS),
                    ),
                    GL11.glIsEnabled(GL11.GL_BLEND),
                    intArrayOf(
                        GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                        GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                        GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                        GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                        GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                        GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    ),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),
                    scissor,
                    GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    BooleanArray(4) { mask[it] != 0 },
                    GL11.glGetInteger(GL11.GL_DEPTH_FUNC),
                    GL11.glGetInteger(GL11.GL_FRONT_FACE),
                    GL11.glGetInteger(GL11.GL_CULL_FACE_MODE),
                    GL11.glIsEnabled(GL11.GL_STENCIL_TEST),
                    GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL),
                    GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_FACTOR),
                    GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_UNITS),
                )
            }

            private fun restorePixelStore(pack: IntArray, unpack: IntArray) {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, pack[0])
                GL11.glPixelStorei(GL12.GL_PACK_ROW_LENGTH, pack[1])
                GL11.glPixelStorei(GL12.GL_PACK_SKIP_ROWS, pack[2])
                GL11.glPixelStorei(GL12.GL_PACK_SKIP_PIXELS, pack[3])
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, unpack[0])
                GL11.glPixelStorei(GL12.GL_UNPACK_ROW_LENGTH, unpack[1])
                GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_ROWS, unpack[2])
                GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_PIXELS, unpack[3])
            }

            private fun setEnabled(cap: Int, enabled: Boolean) =
                if (enabled) GL11.glEnable(cap) else GL11.glDisable(cap)
        }
    }
}
