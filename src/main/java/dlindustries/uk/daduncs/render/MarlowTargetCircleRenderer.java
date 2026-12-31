/*
 * This file is part of System Client (https://github.com/daduncs/system)
 * Website: https://download.daduncs.cloud/
 *
 * Copyright (c) 2024 - 2026 DLindustries and project contributors.
 *
 * System Client is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * System Client is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with System Client. If not, see <https://www.gnu.org/licenses/>.
 */

package dlindustries.uk.daduncs.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import dlindustries.uk.daduncs.event.events.GameRenderListener;
import dlindustries.uk.daduncs.gui.Theme;
import dlindustries.uk.daduncs.utils.RenderUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.function.Supplier;

public final class MarlowTargetCircleRenderer implements GameRenderListener {
    private static final int SEGMENTS = 96;
    private static final int TRAIL_STEPS = 6;
    private static final double TAU = Math.PI * 2.0;
    private static final double PERIOD_SECONDS = 2.8;
    private static final double TRAIL_SECONDS = 0.22;
    private static final double[] COS = new double[SEGMENTS + 1];
    private static final double[] SIN = new double[SEGMENTS + 1];

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double angle = TAU * i / SEGMENTS;
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
        }
    }

    private static RenderLayer layer;
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final Supplier<PlayerEntity> targetSupplier;
    private PlayerEntity animatedTarget;
    private int startTick;

    public MarlowTargetCircleRenderer(Supplier<PlayerEntity> targetSupplier) {
        this.targetSupplier = targetSupplier;
    }

    public void reset() {
        animatedTarget = null;
        startTick = 0;
    }

    @Override
    public void onGameRender(GameRenderEvent event) {
        PlayerEntity target = targetSupplier.get();
        if (target == null || mc.world == null || mc.player == null) {
            reset();
            return;
        }

        if (animatedTarget != target) {
            animatedTarget = target;
            startTick = target.age;
        }

        double seconds = Math.max(0.0, (target.age - startTick + event.delta) / 20.0);
        float fade = (float) Math.min(1.0, seconds / 0.25);
        fade = fade * fade * (3f - 2f * fade);
        if (fade <= 0.001f) return;

        Camera camera = mc.gameRenderer.getCamera();
        Vec3d relative = target.getLerpedPos(event.delta).subtract(camera.getCameraPos());
        float height = target.getHeight();
        float radius = target.getWidth() * 0.75f + 0.12f;
        float y = sweep(seconds, height);
        int accent = Theme.accent;
        int highlight = Theme.lerp(accent, Theme.text, 0.32f);
        float opacity = fade;

        float[] arc = new float[SEGMENTS + 1];
        double distance = Math.max(0.01, Math.hypot(relative.x, relative.z));
        for (int i = 0; i <= SEGMENTS; i++) {
            double facing = -(relative.x * COS[i] + relative.z * SIN[i]) / distance;
            float t = Math.clamp((float) (0.5 + 1.5 * facing), 0f, 1f);
            arc[i] = 0.20f + 0.80f * t * t * (3f - 2f * t);
        }
        MatrixStack matrices = event.matrices;

        matrices.push();
        try {
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180f));
            matrices.translate(relative.x, relative.y, relative.z);
            Matrix4f matrix = matrices.peek().getPositionMatrix();

            RenderUtils.drawLayer(layer(), buffer -> {

                for (int step = TRAIL_STEPS; step > 0; step--) {
                    float older = sweep(Math.max(0.0, seconds - TRAIL_SECONDS * step / TRAIL_STEPS), height);
                    float newer = sweep(Math.max(0.0, seconds - TRAIL_SECONDS * (step - 1) / TRAIL_STEPS), height);
                    float a0 = 1f - step / (float) TRAIL_STEPS;
                    float a1 = 1f - (step - 1) / (float) TRAIL_STEPS;
                    wall(buffer, matrix, arc, radius, older, newer,
                            Theme.fade(accent, opacity * 0.11f * a0 * a0),
                            Theme.fade(accent, opacity * 0.11f * a1 * a1));
                }

                int clear = Theme.fade(accent, 0f);
                int glow = Theme.fade(accent, opacity * 0.20f);
                annulus(buffer, matrix, arc, radius - 0.034f, radius - 0.010f, y, clear, glow);
                annulus(buffer, matrix, arc, radius + 0.010f, radius + 0.034f, y, glow, clear);
                wall(buffer, matrix, arc, radius, y - 0.030f, y, clear, glow);
                wall(buffer, matrix, arc, radius, y, y + 0.030f, glow, clear);

                for (int i = 0; i < SEGMENTS; i++) {
                    float shimmer = (float) Math.pow(0.5 + 0.5 * Math.cos(TAU * i / SEGMENTS - seconds * 1.7), 6.0);
                    int color = Theme.fade(Theme.lerp(accent, highlight, shimmer), opacity * (0.78f + 0.22f * shimmer));
                    quad(buffer, matrix, arc, radius - 0.010f, y, radius + 0.010f, y, i, color, color);
                    quad(buffer, matrix, arc, radius, y - 0.008f, radius, y + 0.008f, i, color, color);
                }
            });
        } finally {
            matrices.pop();
        }
    }

    private static float sweep(double seconds, float height) {

        return (float) (height * (0.06 + 0.88 * (0.5 - 0.5 * Math.cos(TAU * seconds / PERIOD_SECONDS))));
    }

    private static void annulus(VertexConsumer buffer, Matrix4f matrix, float[] arc, float inner, float outer,
                                float y, int innerColor, int outerColor) {
        for (int i = 0; i < SEGMENTS; i++) {
            quad(buffer, matrix, arc, inner, y, outer, y, i, innerColor, outerColor);
        }
    }

    private static void wall(VertexConsumer buffer, Matrix4f matrix, float[] arc, float radius,
                             float fromY, float toY, int fromColor, int toColor) {
        for (int i = 0; i < SEGMENTS; i++) {
            quad(buffer, matrix, arc, radius, fromY, radius, toY, i, fromColor, toColor);
        }
    }

    private static void quad(VertexConsumer buffer, Matrix4f matrix, float[] arc, float r0, float y0, float r1,
                             float y1, int segment, int color0, int color1) {
        vertex(buffer, matrix, r0, y0, segment, Theme.fade(color0, arc[segment]));
        vertex(buffer, matrix, r1, y1, segment, Theme.fade(color1, arc[segment]));
        vertex(buffer, matrix, r1, y1, segment + 1, Theme.fade(color1, arc[segment + 1]));
        vertex(buffer, matrix, r0, y0, segment + 1, Theme.fade(color0, arc[segment + 1]));
    }

    private static void vertex(VertexConsumer buffer, Matrix4f matrix, float radius, float y, int i, int color) {
        buffer.vertex(matrix, (float) COS[i] * radius, y, (float) SIN[i] * radius).color(color);
    }

    private static RenderLayer layer() {
        if (layer == null) {
            RenderPipeline pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.POSITION_COLOR_SNIPPET)
                    .withLocation(Identifier.of("system", "pipeline/marlow_target_circle"))
                    .withBlend(BlendFunction.TRANSLUCENT)
                    .withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
                    .withDepthWrite(false)
                    .withCull(false)
                    .build());
            layer = RenderLayer.of("system_marlow_target_circle", RenderSetup.builder(pipeline).build());
        }
        return layer;
    }
}
