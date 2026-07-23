package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.impl.MultiBooleanSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;

import java.util.Locale;

@ModuleAnnotation(name="AimBot", category=Category.MOVEMENT, description="Плавно наводит камеру на выбранные типы целей.")
public final class AimBot extends Module {
    public static final AimBot INSTANCE = new AimBot();

    private static final String TARGET_MOBS = "Мобы";
    private static final String TARGET_MONSTERS = "Монстры";
    private static final String TARGET_NPCS = "NPC";
    private static final String TARGET_NAKED_PLAYERS = "Игроки без брони";
    private static final String TARGET_ARMORED_PLAYERS = "Игроки в броне";

    private final NumberSetting smoothness = new NumberSetting(
            "Плавность", 8.0f, 1.0f, 30.0f, 1.0f,
            "Чем больше значение, тем плавнее наведение."
    );
    private final NumberSetting range = new NumberSetting("Дистанция", 12.0f, 1.0f, 32.0f, 0.5f);
    private final NumberSetting fieldOfView = new NumberSetting("Угол захвата", 360.0f, 10.0f, 360.0f, 5.0f);
    private final MultiBooleanSetting targets = new MultiBooleanSetting("Цели",
            MultiBooleanSetting.Value.of(TARGET_MOBS, true),
            MultiBooleanSetting.Value.of(TARGET_MONSTERS, true),
            MultiBooleanSetting.Value.of(TARGET_NPCS, false),
            MultiBooleanSetting.Value.of(TARGET_NAKED_PLAYERS, true),
            MultiBooleanSetting.Value.of(TARGET_ARMORED_PLAYERS, true)
    );

    private final MinecraftClient client = MinecraftClient.getInstance();
    private LivingEntity target;

    private AimBot() {
    }

    @Override
    public void onDisable() {
        target = null;
        super.onDisable();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (client.player == null || client.world == null || client.currentScreen != null) {
            target = null;
            return;
        }

        if (!isValidTarget(target)) target = findBestTarget();
        if (target == null) return;

        Rotation desired = rotationTo(target);
        float smoothing = Math.max(1.0f, smoothness.getCurrent());
        float yawDelta = MathHelper.wrapDegrees(desired.yaw - client.player.getYaw());
        float pitchDelta = desired.pitch - client.player.getPitch();
        float yaw = client.player.getYaw() + yawDelta / smoothing;
        float pitch = MathHelper.clamp(client.player.getPitch() + pitchDelta / smoothing, -90.0f, 90.0f);

        client.player.setYaw(yaw);
        client.player.setPitch(pitch);
        client.player.setHeadYaw(yaw);
    }

    private LivingEntity findBestTarget() {
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity entity : client.world.getEntities()) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;
            Rotation rotation = rotationTo(living);
            float yawDelta = Math.abs(MathHelper.wrapDegrees(rotation.yaw - client.player.getYaw()));
            float pitchDelta = Math.abs(rotation.pitch - client.player.getPitch());
            double score = Math.hypot(yawDelta, pitchDelta) + client.player.squaredDistanceTo(living) * 0.0025;
            if (score >= bestScore) continue;
            bestScore = score;
            best = living;
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || entity == client.player || !entity.isAlive() || entity.isRemoved() || entity.isSpectator()) return false;
        double maxRange = range.getCurrent();
        if (client.player.squaredDistanceTo(entity) > maxRange * maxRange) return false;
        if (!matchesSelectedType(entity) || !isVisible(entity)) return false;
        Rotation rotation = rotationTo(entity);
        float yawDelta = Math.abs(MathHelper.wrapDegrees(rotation.yaw - client.player.getYaw()));
        float pitchDelta = Math.abs(rotation.pitch - client.player.getPitch());
        return Math.hypot(yawDelta, pitchDelta) <= fieldOfView.getCurrent();
    }

    private boolean matchesSelectedType(LivingEntity entity) {
        if (entity instanceof PlayerEntity player) {
            if (isNpc(player)) return targets.isEnable(TARGET_NPCS);
            return hasArmor(player)
                    ? targets.isEnable(TARGET_ARMORED_PLAYERS)
                    : targets.isEnable(TARGET_NAKED_PLAYERS);
        }
        if (entity instanceof HostileEntity) return targets.isEnable(TARGET_MONSTERS);
        if (entity instanceof MobEntity) return targets.isEnable(TARGET_MOBS);
        return false;
    }

    private boolean isNpc(PlayerEntity player) {
        String name = player.getName().getString().toLowerCase(Locale.ROOT);
        if (name.contains("[npc]") || name.contains("[нпс]")) return true;
        if (client.getNetworkHandler() == null) return true;
        PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(player.getUuid());
        return entry == null;
    }

    private boolean hasArmor(PlayerEntity player) {
        for (ItemStack stack : player.getArmorItems()) {
            if (stack != null && !stack.isEmpty()) return true;
        }
        return false;
    }

    private boolean isVisible(LivingEntity entity) {
        Vec3d from = client.player.getEyePos();
        Vec3d to = aimPoint(entity);
        BlockHitResult hit = client.world.raycast(new RaycastContext(
                from, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, client.player
        ));
        return hit.getType() == HitResult.Type.MISS;
    }

    private Rotation rotationTo(LivingEntity entity) {
        Vec3d delta = aimPoint(entity).subtract(client.player.getEyePos());
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float)Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0f;
        float pitch = (float)-Math.toDegrees(Math.atan2(delta.y, horizontal));
        return new Rotation(yaw, pitch);
    }

    private Vec3d aimPoint(LivingEntity entity) {
        return new Vec3d(entity.getX(), entity.getEyeY() - 0.15, entity.getZ());
    }

    private record Rotation(float yaw, float pitch) {
    }
}
