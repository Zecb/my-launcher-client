package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.impl.utility.combat.AimMath;
import vurst.visual.client.modules.impl.utility.combat.AimPointCalculator;
import vurst.visual.client.modules.impl.utility.combat.AttackDelayController;
import vurst.visual.client.modules.impl.utility.combat.CombatAttackController;
import vurst.visual.client.modules.impl.utility.combat.CombatSettings;
import vurst.visual.client.modules.impl.utility.combat.CombatTargetFilter;
import vurst.visual.client.modules.impl.utility.combat.CombatTargetScanner;
import vurst.visual.client.modules.impl.utility.combat.CriticalHitChecker;
import vurst.visual.client.modules.impl.utility.combat.HitboxTargeting;
import vurst.visual.client.modules.impl.utility.combat.RotationController;
import vurst.visual.client.modules.impl.utility.combat.RotationSession;
import vurst.visual.client.modules.impl.utility.combat.SprintResetController;
import vurst.visual.client.modules.impl.utility.combat.TargetPrioritizer;
import vurst.visual.client.modules.impl.utility.combat.TargetSelector;
import vurst.visual.client.modules.impl.utility.combat.VisibilityChecker;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@ModuleAnnotation(
        name = "Combat",
        category = Category.MOVEMENT,
        description = "Автоматически выбирает доступного игрока, наводится и атакует с игровым кулдауном."
)
public final class Combat extends Module {
    public static final Combat INSTANCE = new Combat();

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final CombatSettings settings = new CombatSettings();
    private final VisibilityChecker visibility = new VisibilityChecker(client);
    private final CombatTargetScanner scanner = new CombatTargetScanner(client);
    private final CombatTargetFilter filter = new CombatTargetFilter(client, settings, visibility);
    private final TargetPrioritizer prioritizer = new TargetPrioritizer(client, settings);
    private final TargetSelector selector = new TargetSelector();
    private final AimPointCalculator aimPoints = new AimPointCalculator(client, settings, visibility);
    private final HitboxTargeting hitboxTargeting = new HitboxTargeting(client, visibility);
    private final RotationController rotations = new RotationController();
    private final SprintResetController sprintReset = new SprintResetController();
    private final CombatAttackController attacks = new CombatAttackController(
            client, settings, new CriticalHitChecker(), new AttackDelayController()
    );

    private ClientWorld lastWorld;

    private Combat() {
    }

    @Override
    public List<Setting> getSettings() {
        return settings.all();
    }

    @Override
    public void onEnable() {
        resetRuntime();
        lastWorld = client.world;
        super.onEnable();
    }

    @Override
    public void onDisable() {
        resetRuntime();
        lastWorld = null;
        super.onDisable();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!isEnabled()) return;
        if (client.player == null || client.world == null || client.interactionManager == null) {
            resetRuntime();
            lastWorld = null;
            return;
        }

        if (client.world != lastWorld) {
            resetRuntime();
            lastWorld = client.world;
        }

        if (!client.player.isAlive()) {
            resetRuntime();
            if (settings.disableOnDeath.isEnabled()) toggle();
            return;
        }

        if (settings.pauseInMenu.isEnabled() && client.currentScreen != null) {
            rotations.release();
            sprintReset.reset();
            return;
        }

        sprintReset.tick(client.player, settings.sprintReset.isEnabled());

        long now = System.currentTimeMillis();
        List<PlayerEntity> valid = filter.filter(scanner.scanPlayers());
        if (valid.isEmpty()) {
            selector.select(List.of(), settings, now);
            rotations.release();
            return;
        }

        List<PlayerEntity> ranked = prioritizer.sort(valid, selector.current());
        PlayerEntity target;
        if (settings.rotationMode.is(CombatSettings.NONE)) {
            PlayerEntity aimed = hitboxTargeting.findAimedPlayer(
                    valid,
                    attacks.effectiveAttackRange(),
                    settings.throughWalls.isEnabled()
            );
            target = selector.selectAimed(aimed, valid, settings, now);
        } else {
            target = selectFromProcessingPool(ranked, valid, now);
        }

        if (target == null) {
            rotations.release();
            return;
        }

        Optional<Vec3d> point = aimPoints.calculate(target, now);
        if (point.isEmpty()) {
            selector.reject(target);
            rotations.release();
            return;
        }

        AimMath.AimRotation desired = AimMath.rotationTo(
                client.player.getEyePos(), point.get(), client.player.getYaw()
        );
        boolean baseAttackReady = attacks.isReadyWithoutCritical(now);
        boolean criticalPreparationWindow = settings.criticalsOnly.isEnabled()
                && baseAttackReady
                && attacks.canPrepareCriticalHitIgnoringSprint();
        boolean criticalWindowWithoutSprint = criticalPreparationWindow
                && attacks.canCriticalHitIgnoringSprint();
        if (!sprintReset.prepareCriticalAttack(
                client.player,
                settings.sprintReset.isEnabled(),
                criticalPreparationWindow,
                criticalWindowWithoutSprint
        )) {
            rotations.release();
            return;
        }
        boolean readyForAttackWindow = attacks.isReady(now);

        try (RotationSession rotation = rotations.rotate(
                settings.rotationMode.get(), client.player, desired, settings, readyForAttackWindow
        )) {
            if (!rotation.isActive()) return;
            if (!visibility.isPointVisible(point.get(), settings.throughWalls.isEnabled())) return;

            boolean aimedAtTarget = hitboxTargeting.isAimedAt(
                    target,
                    attacks.effectiveAttackRange(),
                    settings.throughWalls.isEnabled(),
                    client.player.getYaw(),
                    client.player.getPitch()
            );
            if (attacks.attack(target, aimedAtTarget, now)) {
                sprintReset.afterSuccessfulAttack(client.player, settings.sprintReset.isEnabled());
            }
        }
    }

    public PlayerEntity getTarget() {
        return selector.current();
    }

    public void applySprintResetAtMovementTail(net.minecraft.client.network.ClientPlayerEntity player) {
        if (!isEnabled()) return;
        sprintReset.applyAtMovementTail(player, settings.sprintReset.isEnabled());
    }

    private PlayerEntity selectFromProcessingPool(
            List<PlayerEntity> ranked,
            List<PlayerEntity> allValid,
            long now
    ) {
        int limit = Math.min(settings.maxTargets(), ranked.size());
        List<PlayerEntity> pool = new ArrayList<>(ranked.subList(0, limit));

        // The retained target is carried beside the bounded alternative pool. This lets
        // Switch Delay compare it with the new best candidate instead of dropping it early.
        PlayerEntity current = selector.current();
        if (current != null && contains(allValid, current) && !contains(pool, current)) {
            pool.add(current);
        }
        return selector.select(pool, settings, now);
    }

    private boolean contains(List<PlayerEntity> players, PlayerEntity expected) {
        for (PlayerEntity player : players) {
            if (player.getUuid().equals(expected.getUuid())) return true;
        }
        return false;
    }

    private void resetRuntime() {
        selector.reset();
        rotations.release();
        attacks.reset();
        sprintReset.reset();
    }
}
