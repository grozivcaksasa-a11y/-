package dev.chestbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Random;

/**
 * KillAura для Fabric 1.21.4: плавная ротация с учётом GCD, опциональный silent-режим,
 * проверка дистанции/видимости, авто-оружие и контроль критов/спринта.
 */
public final class KillAura {
    public static volatile LivingEntity current;
    public static volatile float serverYaw;
    public static volatile boolean hasServerRotation;
    private static final BypassCombatController BYPASS = new BypassCombatController();

    private static final Random RND = new Random();

    private static LivingEntity target;
    private static boolean hitThisJump;
    private static int switchDelay;
    private static int attackCooldownTicks;
    private static int silentRestoreTicks;
    private static double lastY;
    private static int airTicks;
    private static float aimJitterYaw;
    private static float aimJitterPitch;
    private static int jitterTimer;

    private KillAura() {}

    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!ChestBotConfig.aura || p == null || mc.world == null || mc.interactionManager == null
                || mc.getNetworkHandler() == null || mc.currentScreen != null || ChestBotClient.running
                || !p.isAlive() || p.isUsingItem() || p.isSpectator()) {
            if (silentRestoreTicks > 0 && mc.getNetworkHandler() != null && p != null) {
                mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                        p.getYaw(), p.getPitch(), p.isOnGround(), p.horizontalCollision));
            }
            silentRestoreTicks = 0;
            hasServerRotation = false;
            BYPASS.reset();
            target = null;
            current = null;
            dev.chestbot.hud.HudManager.getInstance().targetHud.setExternalTarget(null);
            return;
        }

        if (silentRestoreTicks > 0 && --silentRestoreTicks == 0) {
            hasServerRotation = false;
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    p.getYaw(), p.getPitch(), p.isOnGround(), p.horizontalCollision));
        }

        double dy = p.getY() - lastY;
        lastY = p.getY();
        if (p.isOnGround()) {
            hitThisJump = false;
            airTicks = 0;
        } else {
            airTicks++;
        }
        boolean descending = !p.isOnGround() && airTicks >= 2 && dy < -0.035 && p.getVelocity().y < -0.035;

        if (switchDelay > 0) switchDelay--;
        if (attackCooldownTicks > 0) attackCooldownTicks--;
        updateAimJitter();

        Vec3d eye = p.getEyePos();
        double reach = ChestBotConfig.auraRange / 10.0;

        LivingEntity prevTarget = target;
        target = pickTarget(mc, p, eye, reach);
        current = target;
        dev.chestbot.hud.HudManager.getInstance().targetHud.setExternalTarget(target);
        if (target == null) {
            BYPASS.reset();
            return;
        }
        BYPASS.onTickMovement(p, target, ChestBotConfig.auraAirStuck);
        if (prevTarget != null && prevTarget != target && silentRestoreTicks > 0) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    p.getYaw(), p.getPitch(), p.isOnGround(), p.horizontalCollision));
            silentRestoreTicks = 0;
        }

        Box box = hitbox(target);
        Vec3d aim = aimPoint(eye, box);

        if (!ChestBotConfig.auraHvh) {
            smoothRotate(mc, p, aim);
        }

        // бьём только в пределах реальной досягаемости (строгий режим: 3.0 блока, как в ванильной игре)
        double hitReach = ChestBotConfig.auraStrict ? Math.min(reach, 3.0) : reach;
        if (distance(eye, box) > hitReach) return;
        if (!ChestBotConfig.auraWalls && !visible(mc, p, eye, aim)) return;
        if (!ChestBotConfig.auraHvh && !crosshairOn(p, eye, box, hitReach)) return;

        if (ChestBotConfig.auraWeapon && !ensureWeapon(p)) return;
        if (switchDelay > 0 || attackCooldownTicks > 0) return;

        float chargeJitter = (RND.nextFloat() - 0.5f) * 0.03f;
        float need = Math.min(1.0f, Math.max(0.75f, ChestBotConfig.auraCharge / 100f + chargeJitter));
        float progress = p.getAttackCooldownProgress(0.35f + RND.nextFloat() * 0.3f);

        boolean crits = ChestBotConfig.auraCrits && ChestBotClient.canCritAtAll(p) && !p.isInsideWaterOrBubbleColumn();
        if (crits) {
            if (p.isOnGround()) {
                if (ChestBotConfig.critJump && progress >= need - 0.35f && !mc.options.jumpKey.isPressed()) {
                    p.jump();
                }
                return;
            }
            if (hitThisJump || !descending) return;
            if (progress < need) return;
        } else {
            if (progress < need) return;
        }

        attack(mc, p, aim, crits);
    }

    private static void updateAimJitter() {
        if (--jitterTimer <= 0) {
            jitterTimer = 3 + RND.nextInt(5);
            aimJitterYaw = (RND.nextFloat() - 0.5f) * 1.4f;
            aimJitterPitch = (RND.nextFloat() - 0.5f) * 1.0f;
        }
    }

    private static void attack(MinecraftClient mc, ClientPlayerEntity p, Vec3d aim, boolean crit) {
        ClientPlayNetworkHandler net = mc.getNetworkHandler();
        boolean sprintReset = false;
        boolean packetSprint = ChestBotConfig.auraPacketSprint;
        if (packetSprint) {
            BYPASS.preAttack(mc, p);
        } else if (crit && p.isSprinting()) {
            sprintReset = true;
            net.sendPacket(new ClientCommandC2SPacket(p, ClientCommandC2SPacket.Mode.STOP_SPRINTING));
            p.setSprinting(false);
        }

        if (ChestBotConfig.auraHvh) {
            float[] r = rotationTo(p.getEyePos(), aim);
            net.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(r[0], r[1], p.isOnGround(), p.horizontalCollision));
            silentRestoreTicks = 1;
            serverYaw = r[0];
            hasServerRotation = true;
        }

        mc.interactionManager.attackEntity(p, target);
        p.swingHand(Hand.MAIN_HAND);

        if (packetSprint) {
            BYPASS.postAttack(mc, p);
        } else if (sprintReset && mc.options.sprintKey.isPressed()) {
            net.sendPacket(new ClientCommandC2SPacket(p, ClientCommandC2SPacket.Mode.START_SPRINTING));
            p.setSprinting(true);
        }

        hitThisJump = true;
        attackCooldownTicks = 1 + RND.nextInt(2);
    }

    // ---------- наводка ----------

    private static Vec3d aimPoint(Vec3d eye, Box b) {
        double h = b.maxY - b.minY;
        double yFrac = 0.45 + RND.nextDouble() * 0.35;
        return new Vec3d(
                (b.minX + b.maxX) * 0.5 + (RND.nextDouble() - 0.5) * (b.maxX - b.minX) * 0.25,
                MathHelper.clamp(eye.y, b.minY + 0.3 * h, b.minY + 0.85 * h) * 0.5 + (b.minY + h * yFrac) * 0.5,
                (b.minZ + b.maxZ) * 0.5 + (RND.nextDouble() - 0.5) * (b.maxZ - b.minZ) * 0.25
        );
    }

    private static float[] rotationTo(Vec3d eye, Vec3d to) {
        double dx = to.x - eye.x, dy = to.y - eye.y, dz = to.z - eye.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(dy, horiz)), -90f, 90f);
        return new float[]{yaw, pitch};
    }

    private static void smoothRotate(MinecraftClient mc, ClientPlayerEntity p, Vec3d aim) {
        float[] r = rotationTo(p.getEyePos(), aim);
        float desiredYaw = r[0] + aimJitterYaw * 0.35f;
        float desiredPitch = MathHelper.clamp(r[1] + aimJitterPitch * 0.35f, -90f, 90f);

        float dYaw = MathHelper.wrapDegrees(desiredYaw - p.getYaw());
        float dPitch = desiredPitch - p.getPitch();

        float maxStep = Math.max(2f, ChestBotConfig.auraSpeed * (0.75f + RND.nextFloat() * 0.45f));
        float factor = 0.45f + RND.nextFloat() * 0.2f;
        float mYaw = MathHelper.clamp(dYaw * factor, -maxStep, maxStep);
        float mPitch = MathHelper.clamp(dPitch * factor, -maxStep * 0.75f, maxStep * 0.75f);

        double s = mc.options.getMouseSensitivity().getValue() * 0.6 + 0.2;
        float gcd = (float) (s * s * s * 8.0 * 0.15);
        if (gcd > 0.0001f) {
            mYaw = Math.round(mYaw / gcd) * gcd;
            mPitch = Math.round(mPitch / gcd) * gcd;
        }

        p.setYaw(p.getYaw() + mYaw);
        p.setPitch(MathHelper.clamp(p.getPitch() + mPitch, -90f, 90f));
    }

    private static boolean crosshairOn(ClientPlayerEntity p, Vec3d eye, Box box, double reach) {
        if (box.contains(eye)) return true;
        Vec3d end = eye.add(p.getRotationVec(1.0f).multiply(reach));
        return box.raycast(eye, end).isPresent();
    }

    private static boolean visible(MinecraftClient mc, ClientPlayerEntity p, Vec3d eye, Vec3d to) {
        return mc.world.raycast(new RaycastContext(eye, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, p)).getType() == HitResult.Type.MISS;
    }

    // ---------- оружие ----------

    private static boolean isWeapon(ItemStack st) {
        return st.isIn(ItemTags.SWORDS) || st.isIn(ItemTags.AXES) || st.isOf(Items.MACE) || st.isOf(Items.TRIDENT);
    }

    private static boolean ensureWeapon(ClientPlayerEntity p) {
        if (isWeapon(p.getMainHandStack())) return true;
        int slot = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (st.isIn(ItemTags.SWORDS)) {
                slot = i;
                break;
            }
            if (slot == -1 && isWeapon(st)) slot = i;
        }
        if (slot < 0) return true;
        p.getInventory().selectedSlot = slot;
        switchDelay = 2;
        return false;
    }

    // ---------- цели ----------

    private static LivingEntity pickTarget(MinecraftClient mc, ClientPlayerEntity p, Vec3d eye, double reach) {
        if (target != null && valid(p, target, eye, reach + 0.75)) return target;
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !valid(p, le, eye, reach + 0.75)) continue;
            double score = switch (ChestBotConfig.auraMode) {
                case 1 -> le.getHealth() + le.getAbsorptionAmount();
                case 2 -> angleTo(p, eye, hitbox(le));
                default -> distance(eye, hitbox(le));
            };
            if (score < bestScore) {
                bestScore = score;
                best = le;
            }
        }
        return best;
    }

    private static boolean valid(ClientPlayerEntity p, LivingEntity le, Vec3d eye, double limit) {
        if (le == p || !le.isAlive() || le.isRemoved() || le.getHealth() <= 0) return false;
        if (le instanceof PlayerEntity pe) {
            if (!ChestBotConfig.auraPlayers || pe.isSpectator() || pe.isCreative()) return false;
            if (ChestBotConfig.isFriend(pe.getName().getString()) || p.isTeammate(pe)) return false;
            if (!ChestBotConfig.auraInvis && pe.isInvisible()) return false;
        } else if (le instanceof Monster) {
            if (!ChestBotConfig.auraMobs) return false;
        } else {
            return false;
        }
        Box box = hitbox(le);
        if (distance(eye, box) > limit) return false;
        if (!ChestBotConfig.auraHvh && ChestBotConfig.auraFov < 360 && angleTo(p, eye, box) > ChestBotConfig.auraFov / 2.0) {
            return false;
        }
        return true;
    }

    private static Box hitbox(Entity e) {
        return e.getBoundingBox().expand(e.getTargetingMargin());
    }

    private static double distance(Vec3d eye, Box b) {
        double x = MathHelper.clamp(eye.x, b.minX, b.maxX);
        double y = MathHelper.clamp(eye.y, b.minY, b.maxY);
        double z = MathHelper.clamp(eye.z, b.minZ, b.maxZ);
        return eye.distanceTo(new Vec3d(x, y, z));
    }

    private static double angleTo(ClientPlayerEntity p, Vec3d eye, Box b) {
        Vec3d dir = b.getCenter().subtract(eye);
        if (dir.lengthSquared() < 1.0e-6) return 0;
        double dot = Math.clamp(p.getRotationVec(1.0f).dotProduct(dir.normalize()), -1.0, 1.0);
        return Math.toDegrees(Math.acos(dot));
    }
}
