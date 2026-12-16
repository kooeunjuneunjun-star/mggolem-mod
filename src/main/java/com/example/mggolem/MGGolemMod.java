package com.example.mggolem;

import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class MGGolemMod implements ModInitializer {
    // ===== 조절용 상수 =====
    public static final double RANGE = 24.0;      // 사거리 (블록)
    public static final float DAMAGE = 3.0f;      // 한 발 데미지 (하트 1.5칸)
    public static final int FIRE_INTERVAL = 2;    // 몇 틱마다 한 발 (2 = 초당 10발)
    public static final float MODEL_YAW_OFFSET = 0f; // 총이 반대로 보이면 180f 로 변경
    // =======================

    private static final String GUN_TAG = "mggun";
    private static final double GUN_HEIGHT = 1.45;
    private static final double GUN_FORWARD = 0.8;

    private static boolean enabled = true;

    private static class Armed {
        Entity display;
        float yaw;
        float pitch;
        int lastFire = -1000;
    }

    private final Map<ServerWorld, Map<UUID, Armed>> state = new HashMap<>();

    @Override
    public void onInitialize() {
        ServerTickEvents.END_WORLD_TICK.register(this::tickWorld);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(CommandManager.literal("mggolem")
                .requires(src -> src.hasPermissionLevel(2))
                .then(CommandManager.literal("on").executes(ctx -> {
                    enabled = true;
                    ctx.getSource().sendFeedback(() -> Text.literal("[철골렘 기관총] ON"), true);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(CommandManager.literal("off").executes(ctx -> {
                    enabled = false;
                    ctx.getSource().sendFeedback(() -> Text.literal("[철골렘 기관총] OFF"), true);
                    return Command.SINGLE_SUCCESS;
                }))));
    }

    private void tickWorld(ServerWorld world) {
        Map<UUID, Armed> armedMap = state.computeIfAbsent(world, w -> new HashMap<>());

        if (!enabled) {
            for (Armed a : armedMap.values()) if (a.display != null) a.display.discard();
            armedMap.clear();
            cleanupOrphans(world, new HashSet<>());
            return;
        }

        List<? extends IronGolemEntity> golems = world.getEntitiesByType(EntityType.IRON_GOLEM, g -> g.isAlive());
        Set<UUID> present = new HashSet<>();

        for (IronGolemEntity golem : golems) {
            present.add(golem.getUuid());
            Armed armed = armedMap.computeIfAbsent(golem.getUuid(), id -> new Armed());
            armed.yaw = armed.yaw == 0 && armed.display == null ? golem.getBodyYaw() : armed.yaw;

            ensureDisplay(world, golem, armed);

            VillagerEntity target = findTarget(world, golem);
            boolean firedNow = false;
            if (target != null && golem.age % FIRE_INTERVAL == 0) {
                firedNow = fire(world, golem, target, armed);
            }
            if (!firedNow && golem.age - armed.lastFire > 10) {
                // 사격 중이 아닐 땐 총이 몸 방향을 따라감
                armed.yaw = golem.getBodyYaw();
                armed.pitch = 0f;
            }
            updateDisplay(golem, armed);
        }

        // 사라진 골렘의 총 제거
        Iterator<Map.Entry<UUID, Armed>> it = armedMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Armed> e = it.next();
            if (!present.contains(e.getKey())) {
                if (e.getValue().display != null) e.getValue().display.discard();
                it.remove();
            }
        }

        if (world.getTime() % 40 == 0) {
            Set<UUID> live = new HashSet<>();
            for (Armed a : armedMap.values()) if (a.display != null) live.add(a.display.getUuid());
            cleanupOrphans(world, live);
        }
    }

    /** 저장된 월드에 남은 주인 없는 총 엔티티 정리 */
    private void cleanupOrphans(ServerWorld world, Set<UUID> live) {
        List<? extends Entity> displays = world.getEntitiesByType(EntityType.ITEM_DISPLAY,
            e -> e.getCommandTags().contains(GUN_TAG) && !live.contains(e.getUuid()));
        for (Entity e : displays) e.discard();
    }

    private void ensureDisplay(ServerWorld world, IronGolemEntity golem, Armed armed) {
        if (armed.display != null && !armed.display.isRemoved()) return;
        try {
            Entity display = EntityType.ITEM_DISPLAY.create(world, SpawnReason.COMMAND);
            if (display == null) return;
            NbtCompound nbt = StringNbtReader.parse(
                "{item:{id:\"minecraft:stick\",count:1,components:{\"minecraft:item_model\":\"mggolem:machine_gun\"}},teleport_duration:1}");
            display.readNbt(nbt);
            display.addCommandTag(GUN_TAG);
            display.setNoGravity(true);
            Vec3d p = gunPos(golem, armed.yaw);
            display.refreshPositionAndAngles(p.x, p.y, p.z, armed.yaw + MODEL_YAW_OFFSET, armed.pitch);
            world.spawnEntity(display);
            armed.display = display;
        } catch (Exception ex) {
            // 총 모델 생성 실패 시에도 사격 자체는 동작
            armed.display = null;
        }
    }

    private void updateDisplay(IronGolemEntity golem, Armed armed) {
        if (armed.display == null || armed.display.isRemoved()) return;
        Vec3d p = gunPos(golem, armed.yaw);
        armed.display.refreshPositionAndAngles(p.x, p.y, p.z, armed.yaw + MODEL_YAW_OFFSET, armed.pitch);
    }

    private Vec3d gunPos(IronGolemEntity golem, float yaw) {
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        return golem.getPos().add(fx * GUN_FORWARD, GUN_HEIGHT, fz * GUN_FORWARD);
    }

    private VillagerEntity findTarget(ServerWorld world, IronGolemEntity golem) {
        List<VillagerEntity> villagers = world.getEntitiesByClass(
            VillagerEntity.class, golem.getBoundingBox().expand(RANGE), v -> v.isAlive());
        VillagerEntity target = null;
        double best = RANGE * RANGE;
        for (VillagerEntity v : villagers) {
            double d = golem.squaredDistanceTo(v);
            if (d <= best) {
                best = d;
                target = v;
            }
        }
        return target;
    }

    private boolean fire(ServerWorld world, IronGolemEntity golem, VillagerEntity target, Armed armed) {
        Vec3d end = target.getPos().add(0, target.getHeight() * 0.6, 0);
        Vec3d base = golem.getPos().add(0, GUN_HEIGHT, 0);
        Vec3d delta = end.subtract(base);
        double horiz = Math.sqrt(delta.x * delta.x + delta.z * delta.z);

        float yaw = (float) (MathHelper.atan2(-delta.x, delta.z) * 180.0 / Math.PI);
        float pitch = (float) (-(MathHelper.atan2(delta.y, horiz) * 180.0 / Math.PI));

        // 골렘 몸/머리를 주민 쪽으로 돌림
        golem.setYaw(yaw);
        golem.setBodyYaw(yaw);
        golem.setHeadYaw(yaw);
        golem.setPitch(pitch);
        armed.yaw = yaw;
        armed.pitch = pitch;

        Vec3d dir = delta.normalize();
        Vec3d start = gunPos(golem, yaw).add(dir.multiply(0.9));

        // 벽에 막히면 발사 안 함
        RaycastContext ctx = new RaycastContext(start, end,
            RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, golem);
        if (world.raycast(ctx).getType() != HitResult.Type.MISS) return false;

        armed.lastFire = golem.age;

        // 총알 궤적
        Vec3d seg = end.subtract(start);
        double len = seg.length();
        Vec3d step = seg.normalize().multiply(0.75);
        Vec3d p = start;
        for (double t = 0; t < len; t += 0.75) {
            world.spawnParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            p = p.add(step);
        }
        // 총구 연기
        world.spawnParticles(ParticleTypes.SMOKE, start.x, start.y, start.z, 3, 0.05, 0.05, 0.05, 0.01);

        world.playSound(null, golem.getX(), golem.getY(), golem.getZ(),
            SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, SoundCategory.HOSTILE, 0.8f, 1.7f);
        world.playSound(null, golem.getX(), golem.getY(), golem.getZ(),
            SoundEvents.ENTITY_ARROW_SHOOT, SoundCategory.HOSTILE, 0.6f, 2.0f);

        target.damage(world, world.getDamageSources().mobAttack(golem), DAMAGE);
        return true;
    }
}
