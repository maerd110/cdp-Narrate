package com.cdp.narrate.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraftforge.client.ForgeHooksClient;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

final class MapLayer {
    private static TextureTarget target;
    private static final float[] BACKGROUND = {25 / 255f, 36 / 255f, 45 / 255f, 1};

    private MapLayer() {}

    static void release() {
        if (target == null) return;
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int released = target.frameBufferId;
        target.destroyBuffers();
        target = null;
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read == released ? 0 : read);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw == released ? 0 : draw);
    }

    static void draw(GuiGraphics g, TacticalMap.Layout map, float hudScale, Runnable content) {
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        float[] color = RenderSystem.getShaderColor().clone();
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        int srcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int[] mask = new int[4];
        GL11.glGetIntegerv(GL11.GL_COLOR_WRITEMASK, mask);
        try {
            g.flush();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            renderToTexture(g, map, hudScale, content);
            composite(g, map.left(), map.top(), map.width(), map.height());
        } finally {
            RenderSystem.colorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShader(() -> shader);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            if (blend) RenderSystem.enableBlend();
            else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
        }
    }

    private static void renderToTexture(GuiGraphics g, TacticalMap.Layout map, float hudScale, Runnable content) {
        var window = Minecraft.getInstance().getWindow();
        int pixels = Math.max(1, (int) Math.ceil(map.width() * hudScale * window.getGuiScale()));
        int drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int[] viewport = new int[4], scissor = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        boolean clipped = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        if (clipped) GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        int x = map.left(), y = map.top(), w = map.width(), h = map.height();
        g.pose().pushPose();
        try {
            RenderSystem.disableScissor();
            if (target == null || target.width != pixels) {
                float[] clear = new float[4];
                GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clear);
                if (target == null) target = new TextureTarget(pixels, pixels, false, Minecraft.ON_OSX);
                else target.resize(pixels, pixels, Minecraft.ON_OSX);
                RenderSystem.clearColor(clear[0], clear[1], clear[2], clear[3]);
            }
            target.bindWrite(true);
            GL30.glClearBufferfv(GL11.GL_COLOR, 0, BACKGROUND);
            RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(x, x + w, y + h, y, 1000, ForgeHooksClient.getGuiFarPlane()),
                    VertexSorting.ORTHOGRAPHIC_Z);
            g.pose().setIdentity();
            content.run();
            g.flush();
            // GUI text and translucent shapes may write their own alpha. The final panel is one opaque image.
            RenderSystem.colorMask(false, false, false, true);
            GL30.glClearBufferfv(GL11.GL_COLOR, 0, BACKGROUND);
        } finally {
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.disableScissor();
            g.pose().popPose();
            RenderSystem.setProjectionMatrix(projection, sorting);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            if (clipped) RenderSystem.enableScissor(scissor[0], scissor[1], scissor[2], scissor[3]);
        }
    }

    static void clip(GuiGraphics g, TacticalMap.Layout map, int left, int top, int side) {
        g.flush();
        float scale = (float) target.width / map.width();
        int size = Math.max(1, Math.round(side * scale));
        RenderSystem.enableScissor(Math.round((left - map.left()) * scale),
                Math.round((map.top() + map.height() - top - side) * scale), size, size);
    }

    static void endClip(GuiGraphics g) {
        g.flush();
        RenderSystem.disableScissor();
    }

    private static void composite(GuiGraphics g, int x, int y, int w, int h) {
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA,
                GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, target.getColorTextureId());
        RenderSystem.setShaderColor(1, 1, 1, .90f);
        var pose = g.pose().last().pose();
        var b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.vertex(pose, x, y + h, 0).uv(0, 0).endVertex();
        b.vertex(pose, x + w, y + h, 0).uv(1, 0).endVertex();
        b.vertex(pose, x + w, y, 0).uv(1, 1).endVertex();
        b.vertex(pose, x, y, 0).uv(0, 1).endVertex();
        BufferUploader.drawWithShader(b.end());
    }
}
