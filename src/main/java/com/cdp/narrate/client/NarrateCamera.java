package com.cdp.narrate.client;

import com.cdp.narrate.NarrateMod;
import com.cdp.narrate.NarrateNetwork.CameraCue;
import com.cdp.narrate.NarrateNetwork.Cue;
import com.cdp.narrate.NarrateNetwork.View;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = NarrateMod.ID, value = Dist.CLIENT)
public final class NarrateCamera {
    private static Mirror mirror;
    private static LuaAnimationStateMachine<?> animation;
    private static Object lastItem;
    private static ResourceLocation lastGun;
    private static long shotAt, reloadAt, raisedAt;
    private static boolean reloadTriggered;
    private static boolean shooting;
    private static UUID cueTarget;

    private NarrateCamera() {}

    public static LivingEntity gunCollisionActor(LivingEntity shooter) {
        // The render-only player occupies the watched player's space but is not in the level's entity list.
        return shooter instanceof Mirror hands ? hands.actor : shooter;
    }

    static void cue(CameraCue cue) {
        cueTarget = cue.player();
        if (cue.cue() == Cue.SHOOT) {
            shotAt = Util.getMillis();
            shooting = true;
        } else {
            reloadAt = Util.getMillis();
            reloadTriggered = false;
        }
    }

    static void clear() {
        releaseAnimation();
        mirror = null;
        lastItem = null;
        lastGun = null;
        shooting = reloadTriggered = false;
        shotAt = reloadAt = raisedAt = 0;
        cueTarget = null;
    }

    private static void releaseAnimation() {
        if (animation != null && animation.isInitialized()) animation.exit();
        animation = null;
    }

    static void tickAnimation() {
        if (animation == null) return;
        var actor = NarrateClient.target();
        if (actor != mirror.actor || !actor.isAlive() || actor.isSpectator() || actor.isSleeping()) {
            releaseAnimation();
            return;
        }
        View view = NarrateClient.frame().view();
        ItemStack held = view.held();
        if (!(IClientItemExtensions.of(held).getCustomRenderer() instanceof AnimateGeoItemRenderer<?, ?> renderer)
                || renderer.getStateMachine(held) != animation || !animation.isInitialized()) return;

        var client = Minecraft.getInstance();
        LocalPlayer viewer = client.player;
        if (viewer == null || client.isPaused()) return;
        mirror.sync(view);
        // TaCZ reads the local player for first-person animation inputs.
        client.player = mirror;
        try {
            animation.processContextIfExist(context -> {
                if (context instanceof GunAnimationStateContext gunContext) gunContext.setCurrentGunItem(held);
            });
            animation.trigger(actor.isSprinting() && !actor.isUsingItem() ? "run" : mirror.input.up ? "walk" : "idle");
        } finally {
            client.player = viewer;
        }
    }

    @SubscribeEvent
    public static void fov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) return;
        var frame = NarrateClient.frame();
        if (frame == null || frame.view() == null || NarrateClient.target() == null) return;
        View view = frame.view();
        var gun = IGun.getIGunOrNull(view.held());
        if (gun == null) return;
        float progress = aiming(view);
        double multiplier = Mth.lerp(progress, 1, 1 / Math.max(1, gun.getAimingZoom(view.held())));
        event.setFOV(Math.max(8, event.getFOV() * multiplier));
    }

    public static void renderHands(Camera camera, float partial) {
        var frame = NarrateClient.frame();
        if (frame == null || frame.view() == null || frame.free()) return;
        var client = Minecraft.getInstance();
        var actor = NarrateClient.target();
        if (actor == null || camera.getEntity() != actor || !actor.isAlive() || actor.isSpectator() || actor.isSleeping()
                || client.player == null || client.options.hideGui) return;

        View view = frame.view();
        if (mirror == null || mirror.actor != actor || mirror.level() != actor.level()) {
            mirror = new Mirror(client, actor);
            lastItem = null;
            lastGun = null;
            reloadTriggered = false;
        }
        ItemStack held = view.held();
        var gun = IGun.getIGunOrNull(held);
        ResourceLocation gunId = gun == null ? null : gun.getGunId(held);
        long now = Util.getMillis();
        boolean changed = held.getItem() != lastItem || !java.util.Objects.equals(gunId, lastGun);
        if (changed) {
            releaseAnimation();
            lastItem = held.getItem();
            lastGun = gunId;
            raisedAt = now;
            reloadTriggered = false;
        }
        if (!actor.getUUID().equals(cueTarget)) {
            shooting = false;
            shotAt = reloadAt = 0;
        }
        mirror.sync(view);
        var pose = new PoseStack();

        var dispatcher = client.getEntityRenderDispatcher();
        var buffers = client.renderBuffers().bufferSource();
        int light = dispatcher.getPackedLightCoords(actor, partial);
        LocalPlayer viewer = client.player;
        var lightTexture = client.gameRenderer.lightTexture();
        lightTexture.turnOnLightLayer();
        // TaCZ renderers read the local actor for skins and animation context. This substitution is render-scoped.
        client.player = mirror;
        try {
            HandView vanilla = (HandView) client.gameRenderer.itemInHandRenderer;
            if (gun == null || !renderGun(held, pose, buffers, light, partial, view, now)) {
                float walk = Mth.lerp(partial, actor.walkDistO, actor.walkDist);
                float movement = Math.min(1, Math.abs(actor.walkDist - actor.walkDistO) * 10);
                float sprint = actor.isSprinting() ? 1.65f : 1;
                float recoil = shotAt == 0 ? 0 : Math.max(0, 1 - (now - shotAt) / 155f);
                float equip = Math.max(0, 1 - (now - raisedAt) / 260f);
                pose.translate(Math.sin(walk * 6) * .013 * movement * sprint, -equip * equip * .15
                        - Math.abs(Math.cos(walk * 6)) * .019 * movement * sprint, recoil * .06);
                pose.mulPose(Axis.XP.rotationDegrees(-2.3f * recoil + (actor.isSprinting() ? 6 : 0)));
                pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(walk * 6) * movement * sprint * 1.8f));
                vanilla.narrate$drawHand(mirror, InteractionHand.MAIN_HAND, held, partial, actor.getAttackAnim(partial),
                        equip, pose, buffers, light);
                if (!view.offhand().isEmpty()) vanilla.narrate$drawHand(mirror, InteractionHand.OFF_HAND, view.offhand(), partial,
                        actor.swingingArm == InteractionHand.OFF_HAND ? actor.getAttackAnim(partial) : 0, 0, pose, buffers, light);
            }
            buffers.endBatch();
        } finally {
            client.player = viewer;
            lightTexture.turnOffLightLayer();
        }
    }

    private static float aiming(View view) {
        var old = NarrateClient.previous();
        float value = old != null && old.view() != null && old.view().target().equals(view.target())
                ? Mth.lerp(NarrateClient.interpolation(), old.view().aiming(), view.aiming()) : view.aiming();
        return Mth.clamp(value, 0, 1);
    }

    private static boolean renderGun(ItemStack held, PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,
                                     int light, float partial, View view, long now) {
        if (!(IClientItemExtensions.of(held).getCustomRenderer() instanceof AnimateGeoItemRenderer<?, ?> gunRenderer)) return false;
        var machine = gunRenderer.getStateMachine(held);
        if (animation != machine) {
            releaseAnimation();
            animation = machine;
            gunRenderer.tryInit(held, mirror, partial);
        } else if (gunRenderer.needReInit(held)) gunRenderer.tryInit(held, mirror, partial);
        if (shooting && now - shotAt < 220) gunRenderer.triggerAnimation(held, "shoot");
        shooting = false;
        if ((view.reloading() || reloadAt > 0 && now - reloadAt < 240) && !reloadTriggered) {
            gunRenderer.triggerAnimation(held, "reload");
            reloadTriggered = true;
        } else if (!view.reloading() && now - reloadAt >= 240 && reloadTriggered) {
            reloadTriggered = false;
        }
        var perspective = mirror.getMainArm() == HumanoidArm.LEFT
                ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        // renderFirstPerson advances the animation itself. Its jump sway divides by partial tick.
        gunRenderer.renderFirstPerson(mirror, held, perspective, pose, buffers, light, Math.max(partial, .0001f));
        return true;
    }

    private static final class Mirror extends LocalPlayer {
        private final AbstractClientPlayer actor;
        private int lastPoseTick = Integer.MIN_VALUE;

        Mirror(Minecraft client, AbstractClientPlayer actor) {
            super(client, client.level, client.getConnection(), client.player.getStats(), client.player.getRecipeBook(),
                    false, false);
            this.actor = actor;
            input = new Input();
        }

        void sync(View view) {
            getInventory().selected = 0;
            getInventory().setItem(0, view.held());
            getInventory().offhand.set(0, view.offhand());
            setPos(actor.getX(), actor.getY(), actor.getZ());
            // Entity interpolates the eye position from xo/yo/zo. TaCZ also reads xOld/yOld/zOld.
            xo = actor.xo;
            yo = actor.yo;
            zo = actor.zo;
            xOld = actor.xOld;
            yOld = actor.yOld;
            zOld = actor.zOld;
            if (lastPoseTick != actor.tickCount) {
                setXRot(actor.getViewXRot(1));
                setYRot(actor.getViewYRot(1));
                xRotO = actor.getViewXRot(0);
                yRotO = getYRot() + Mth.wrapDegrees(actor.getViewYRot(0) - getYRot());
                boolean consecutive = actor.tickCount == lastPoseTick + 1;
                xBobO = consecutive ? xBob : xRotO;
                yBobO = consecutive ? yRotO + Mth.wrapDegrees(yBob - yRotO) : yRotO;
                xBob = Mth.lerp(.25f, xBobO, getXRot());
                yBob = Mth.lerp(.25f, yBobO, getYRot());
                lastPoseTick = actor.tickCount;
            }
            setOnGround(actor.onGround());
            setPose(actor.getPose());
            setSprinting(actor.isSprinting());
            setShiftKeyDown(actor.isShiftKeyDown());
            walkDist = actor.walkDist;
            walkDistO = actor.walkDistO;
            input.up = Math.abs(actor.walkDist - actor.walkDistO) > .015f;
            if (actor.isUsingItem()) {
                if (!isUsingItem() || getUsedItemHand() != actor.getUsedItemHand()) startUsingItem(actor.getUsedItemHand());
            } else if (isUsingItem()) stopUsingItem();
            var operator = IClientPlayerGunOperator.fromLocalPlayer(this).getDataHolder();
            float aiming = aiming(view);
            operator.clientAimingProgress = aiming;
            operator.clientIsAiming = aiming > .5;
            operator.clientShootTimestamp = shotAt == 0 ? 0 : System.currentTimeMillis() - Math.max(0, Util.getMillis() - shotAt);
        }

        // Overrides the method TaCZ mixes into LocalPlayer. The broadcast has already interpolated ADS.
        public float getClientAimingProgress(float partial) {
            return IClientPlayerGunOperator.fromLocalPlayer(this).getDataHolder().clientAimingProgress;
        }

        @Override public float getViewXRot(float partial) { return Mth.lerp(partial, xRotO, getXRot()); }
        @Override public float getViewYRot(float partial) { return Mth.lerp(partial, yRotO, getYRot()); }
        @Override public ResourceLocation getSkinTextureLocation() { return actor.getSkinTextureLocation(); }
        @Override public String getModelName() { return actor.getModelName(); }
        @Override public HumanoidArm getMainArm() { return actor.getMainArm(); }
        @Override public boolean isModelPartShown(PlayerModelPart part) { return actor.isModelPartShown(part); }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
    }
}
