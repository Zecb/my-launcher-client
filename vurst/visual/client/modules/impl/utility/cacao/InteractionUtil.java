package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

public final class InteractionUtil {
    private InteractionUtil() {}

    public static boolean face(MinecraftClient client, Vec3d target, float maxYawStep, float maxPitchStep) {
        if (client.player == null) return false;
        Vec3d delta = target.subtract(client.player.getEyePos());
        double horizontal = Math.max(1.0E-7, Math.hypot(delta.x, delta.z));
        // atan2 is used in world X/Z space; wrapDegrees prevents the long 359-degree turn.
        float wantedYaw = (float) MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0);
        float wantedPitch = (float) MathHelper.wrapDegrees(-Math.toDegrees(Math.atan2(delta.y, horizontal)));
        float yawDelta = MathHelper.wrapDegrees(wantedYaw - client.player.getYaw());
        float pitchDelta = MathHelper.wrapDegrees(wantedPitch - client.player.getPitch());
        client.player.setYaw(client.player.getYaw() + MathHelper.clamp(yawDelta, -maxYawStep, maxYawStep));
        client.player.setPitch(MathHelper.clamp(client.player.getPitch()
            + MathHelper.clamp(pitchDelta, -maxPitchStep, maxPitchStep), -90.0f, 90.0f));
        return Math.abs(yawDelta) <= 4.0f && Math.abs(pitchDelta) <= 4.0f;
    }

    public static boolean canReach(MinecraftClient client, BlockPos pos) {
        if (client.player == null) return false;
        double reach = Math.min(5.0, client.player.getBlockInteractionRange());
        return client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) <= reach * reach;
    }

    public static BlockHitResult visibleHit(MinecraftClient client, BlockPos pos) {
        return visibleHit(client, pos, Vec3d.ofCenter(pos));
    }

    public static BlockHitResult visibleHit(MinecraftClient client, BlockPos pos, Vec3d target) {
        if (client.player == null || client.world == null) return null;
        Vec3d from = client.player.getEyePos();
        HitResult hit = client.world.raycast(new RaycastContext(from, target,
            RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, (Entity) client.player));
        return hit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(pos) ? blockHit : null;
    }
}
