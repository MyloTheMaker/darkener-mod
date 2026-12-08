package dev.darkener;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * The Roaring Knight role (operator-granted, separate from Darkeners).
 * Abilities follow the Deltarune Knight: levitation, a sword, knife bullets,
 * palm beams that drag things in, a screen-filling "Roaring" attack, and a fast flying form.
 * Like the Knight, it DOWNs players instead of killing them.
 */
public final class Knight {
    private static final int SLASH = 0, KNIVES = 1, PULL = 2, ROAR = 3, DASH = 4;
    private static final Map<UUID, long[]> COOLDOWNS = new HashMap<>();

    private Knight() {}

    public static void forget(UUID id) { COOLDOWNS.remove(id); }

    private static boolean ready(ServerPlayerEntity p, int ability, int cooldownTicks) {
        long now = p.getServer().getTicks();
        long[] cd = COOLDOWNS.computeIfAbsent(p.getUuid(), k -> new long[5]);
        if (now < cd[ability]) return false;
        cd[ability] = now + cooldownTicks;
        return true;
    }

    private static boolean isKnight(Entity e) {
        if (!(e instanceof ServerPlayerEntity sp)) return false;
        DarkenerData.Profile pr = DarkenerData.get(sp.getServer()).profiles.get(sp.getUuid());
        return pr != null && pr.knight;
    }

    private static boolean valid(ServerPlayerEntity knight, Entity e) {
        return e instanceof LivingEntity && e != knight && !e.isSpectator() && !isKnight(e);
    }

    /** Damage that DOWNs players (leaves them at half a heart, weakened) instead of killing them. */
    private static void strike(ServerPlayerEntity knight, LivingEntity target, float amount) {
        DamageSource src = knight.getDamageSources().playerAttack(knight);
        if (target instanceof ServerPlayerEntity pt) {
            if (pt.getHealth() - amount <= 1.0f) {
                amount = Math.max(0f, pt.getHealth() - 1.0f);
                pt.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 100, 2));
                pt.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 100, 1));
                pt.sendMessage(Text.literal("You were DOWNed."), true);
            }
            if (amount <= 0f) return;
        }
        target.damage(src, amount);
    }

    private static void push(Entity e, Vec3d velocity) {
        e.setVelocity(velocity);
        e.velocityModified = true;
        if (e instanceof ServerPlayerEntity sp) sp.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(sp));
    }

    // ---------------------------------------------------------------- abilities

    public static String slash(ServerPlayerEntity p) {
        if (!ready(p, SLASH, 20)) return "Not ready yet.";
        ServerWorld w = p.getServerWorld();
        Vec3d look = p.getRotationVec(1.0f);
        List<LivingEntity> targets = w.getEntitiesByClass(LivingEntity.class, p.getBoundingBox().expand(4.5), e -> valid(p, e));
        for (LivingEntity e : targets) {
            Vec3d to = e.getPos().subtract(p.getPos());
            Vec3d flat = new Vec3d(to.x, 0, to.z);
            if (flat.lengthSquared() < 1.0e-4 || flat.normalize().dotProduct(new Vec3d(look.x, 0, look.z).normalize()) < 0.2) continue;
            strike(p, e, 10.0f);
            e.takeKnockback(0.9, -look.x, -look.z);
        }
        Vec3d at = p.getEyePos().add(look.multiply(2.0));
        w.spawnParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.0f, 0.7f);
        return "Slash!";
    }

    public static String knives(ServerPlayerEntity p) {
        if (!ready(p, KNIVES, 40)) return "Not ready yet.";
        ServerWorld w = p.getServerWorld();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0f);
        for (int i = -3; i <= 3; i++) {
            Vec3d dir = look.rotateY((float) Math.toRadians(i * 6.0));
            Vec3d end = eye.add(dir.multiply(24));
            var block = w.raycast(new RaycastContext(eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
            if (block.getType() != HitResult.Type.MISS) end = block.getPos();
            EntityHitResult hit = ProjectileUtil.raycast(p, eye, end, new Box(eye, end).expand(1.0),
                e -> valid(p, e) && e.canHit(), eye.squaredDistanceTo(end));
            if (hit != null) {
                end = hit.getPos();
                if (hit.getEntity() instanceof LivingEntity le) strike(p, le, 5.0f);
            }
            double len = eye.distanceTo(end);
            Vec3d step = end.subtract(eye).normalize();
            for (double d = 1.0; d < len; d += 1.0) {
                Vec3d pt = eye.add(step.multiply(d));
                w.spawnParticles(ParticleTypes.CRIT, pt.x, pt.y, pt.z, 1, 0, 0, 0, 0);
            }
        }
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ARROW_SHOOT, SoundCategory.PLAYERS, 1.0f, 1.6f);
        return "Knives!";
    }

    public static String pull(ServerPlayerEntity p) {
        if (!ready(p, PULL, 60)) return "Not ready yet.";
        ServerWorld w = p.getServerWorld();
        Vec3d eye = p.getEyePos();
        Vec3d look = p.getRotationVec(1.0f);
        int n = 0;
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, p.getBoundingBox().expand(16), x -> valid(p, x))) {
            Vec3d center = e.getPos().add(0, e.getHeight() / 2, 0);
            Vec3d to = center.subtract(eye);
            if (to.length() > 16 || to.normalize().dotProduct(look) < 0.85) continue;
            push(e, eye.subtract(center).normalize().multiply(1.4));
            n++;
        }
        for (double d = 1.0; d < 16; d += 1.0) {
            Vec3d pt = eye.add(look.multiply(d));
            w.spawnParticles(ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 1, 0.1, 0.1, 0.1, 0.0);
        }
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_ENDERMAN_STARE, SoundCategory.PLAYERS, 0.8f, 0.6f);
        return n == 0 ? "The beam found nothing." : "Pulled " + n + " in.";
    }

    public static String roar(ServerPlayerEntity p) {
        if (!ready(p, ROAR, 400)) return "Not ready yet.";
        ServerWorld w = p.getServerWorld();
        for (LivingEntity e : w.getEntitiesByClass(LivingEntity.class, p.getBoundingBox().expand(14), x -> valid(p, x))) {
            strike(p, e, 8.0f);
            e.takeKnockback(1.6, p.getX() - e.getX(), p.getZ() - e.getZ());
            e.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 100, 0));
            e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 40, 1));
        }
        for (int r = 2; r <= 14; r += 4) {
            w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX() + r, p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
            w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX() - r, p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
            w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1, p.getZ() + r, 1, 0, 0, 0, 0);
            w.spawnParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1, p.getZ() - r, 1, 0, 0, 0, 0);
        }
        w.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 2.0f, 0.5f);
        return "ROARING!";
    }

    public static String dash(ServerPlayerEntity p) {
        if (!ready(p, DASH, 40)) return "Not ready yet.";
        Vec3d look = p.getRotationVec(1.0f);
        push(p, new Vec3d(look.x * 2.0, look.y * 1.2 + 0.2, look.z * 2.0));
        p.fallDistance = 0;
        p.getServerWorld().spawnParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 1, p.getZ(), 12, 0.3, 0.4, 0.3, 0.05);
        return "Dash!";
    }

    // ------------------------------------------------------------- flight / tick

    public static void setFlight(ServerPlayerEntity p, boolean on) {
        p.getAbilities().allowFlying = on || p.isCreative() || p.isSpectator();
        if (!p.getAbilities().allowFlying) p.getAbilities().flying = false;
        p.sendAbilitiesUpdate();
    }

    public static void tick(ServerPlayerEntity p, DarkenerData.Profile pr) {
        if (pr.fly && !p.getAbilities().allowFlying) setFlight(p, true);
        if (p.age % 10 == 0 && !p.isSpectator()) {
            p.getServerWorld().spawnParticles(ParticleTypes.SMOKE, p.getX(), p.getY() + 1.0, p.getZ(), 3, 0.3, 0.5, 0.3, 0.01);
        }
    }
}
