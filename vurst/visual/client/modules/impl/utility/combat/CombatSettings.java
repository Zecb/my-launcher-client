package vurst.visual.client.modules.impl.utility.combat;

import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.ModeSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;

import java.util.List;

/** All user-facing Combat settings. Values are read every tick, so config changes apply immediately. */
public final class CombatSettings {
    public static final String SNAP = "Мгновенный";
    public static final String LEGIT = "Легитный";
    public static final String SMOOTH = "Плавный";
    public static final String NONE = "Без ротации";

    public static final String NEAREST = "Ближайшая";
    public static final String LOWEST_HEALTH = "Минимум здоровья";
    public static final String LOWEST_ARMOR = "Минимум брони";
    public static final String SCREEN_CENTER = "Центр экрана";
    public static final String CURRENT_TARGET = "Текущая цель";

    public static final String AIM_HEAD = "Голова";
    public static final String AIM_BODY = "Корпус";
    public static final String AIM_NEAREST = "Ближайшая точка";
    public static final String AIM_RANDOM = "Случайная точка";
    public static final String AIM_AUTO = "Автовыбор видимой";

    public final NumberSetting attackRange = new NumberSetting(
            "Дистанция атаки", 3.2f, 1.0f, 6.0f, 0.1f,
            "Максимальная дистанция до ближайшей части хитбокса цели."
    );

    public final BooleanSetting attackArmored = new BooleanSetting("Атаковать игроков в броне", true);
    public final BooleanSetting attackUnarmored = new BooleanSetting("Атаковать игроков без брони", true);
    public final BooleanSetting attackInvisible = new BooleanSetting("Атаковать невидимых", false);
    public final BooleanSetting attackVisible = new BooleanSetting("Атаковать видимых", true);
    public final BooleanSetting attackNaked = new BooleanSetting("Атаковать полностью голых", true);
    public final BooleanSetting attackEquipped = new BooleanSetting("Атаковать экипированных", true);
    public final BooleanSetting attackFriends = new BooleanSetting("Атаковать друзей", false);
    public final BooleanSetting ignoreFriends = new BooleanSetting("Игнорировать друзей", true);
    public final BooleanSetting livingAttackableOnly = new BooleanSetting(
            "Только живые и доступные",
            "Мёртвые, исчезнувшие и spectator-цели всегда считаются недоступными.",
            true
    );

    public final ModeSetting targetPriority = new ModeSetting(
            "Приоритет цели", NEAREST, LOWEST_HEALTH, LOWEST_ARMOR, SCREEN_CENTER, CURRENT_TARGET
    );
    public final BooleanSetting targetLock = new BooleanSetting("Удержание цели", true);
    public final NumberSetting switchDelay = new NumberSetting("Задержка смены цели", 300.0f, 0.0f, 2_000.0f, 25.0f);
    public final NumberSetting maxTargets = new NumberSetting("Максимум целей", 1.0f, 1.0f, 10.0f, 1.0f);

    public final BooleanSetting criticalsOnly = new BooleanSetting("Только критические удары", false);
    public final NumberSetting attackDelay = new NumberSetting("Задержка атаки", 0.0f, 0.0f, 1_000.0f, 25.0f);
    public final BooleanSetting sprintReset = new BooleanSetting(
            "Легитный сброс спринта",
            "После удара прекращает спринт на один тик и не запускает его автоматически.",
            true
    );
    public final BooleanSetting throughWalls = new BooleanSetting("Сквозь стены", false);
    public final BooleanSetting pauseWhileUsingItem = new BooleanSetting("Пауза при использовании предмета", true);
    public final BooleanSetting pauseInMenu = new BooleanSetting("Пауза в меню", true);
    public final BooleanSetting weaponOnly = new BooleanSetting("Только с оружием", true);
    public final BooleanSetting disableOnDeath = new BooleanSetting("Отключать после смерти", true);

    public final ModeSetting rotationMode = new ModeSetting("Режим ротации", LEGIT, SMOOTH, SNAP, NONE);
    public final ModeSetting aimPoint = new ModeSetting(
            "Точка наведения", AIM_AUTO, AIM_BODY, AIM_HEAD, AIM_NEAREST, AIM_RANDOM
    );
    public final NumberSetting horizontalSpeed = new NumberSetting(
            "Горизонтальная скорость", 18.0f, 1.0f, 90.0f, 1.0f,
            () -> rotationMode.is(LEGIT)
    );
    public final NumberSetting verticalSpeed = new NumberSetting(
            "Вертикальная скорость", 12.0f, 1.0f, 90.0f, 1.0f,
            () -> rotationMode.is(LEGIT)
    );
    public final NumberSetting smoothSpeed = new NumberSetting(
            "Скорость плавного режима", 36.0f, 2.0f, 120.0f, 1.0f,
            () -> rotationMode.is(SMOOTH)
    );
    public final NumberSetting smoothing = new NumberSetting(
            "Сглаживание", 5.0f, 1.0f, 20.0f, 0.5f,
            () -> rotationMode.is(LEGIT) || rotationMode.is(SMOOTH)
    );
    public final NumberSetting maxAnglePerUpdate = new NumberSetting(
            "Максимальный угол за обновление", 30.0f, 1.0f, 90.0f, 1.0f,
            () -> rotationMode.is(LEGIT) || rotationMode.is(SMOOTH)
    );
    public final NumberSetting hitboxAimArea = new NumberSetting(
            "Область наведения по хитбоксу", 80.0f, 20.0f, 100.0f, 5.0f,
            "Процент внутренней области хитбокса, допустимой для наведения."
    );
    public final NumberSetting randomAimOffset = new NumberSetting(
            "Случайное смещение наведения", 0.04f, 0.0f, 0.25f, 0.01f,
            "Небольшое стабильное смещение внутри хитбокса."
    );

    private final List<Setting> all = List.of(
            attackRange,
            attackArmored, attackUnarmored, attackInvisible, attackVisible,
            attackNaked, attackEquipped, attackFriends, ignoreFriends, livingAttackableOnly,
            targetPriority, targetLock, switchDelay, maxTargets,
            criticalsOnly, attackDelay, sprintReset, throughWalls,
            pauseWhileUsingItem, pauseInMenu, weaponOnly, disableOnDeath,
            rotationMode, aimPoint,
            horizontalSpeed, verticalSpeed, smoothSpeed, smoothing, maxAnglePerUpdate,
            hitboxAimArea, randomAimOffset
    );

    public List<Setting> all() {
        return all;
    }

    public int maxTargets() {
        return Math.max(1, Math.round(maxTargets.getCurrent()));
    }

    public long switchDelayMillis() {
        return Math.max(0L, Math.round(switchDelay.getCurrent()));
    }

    public long attackDelayMillis() {
        return Math.max(0L, Math.round(attackDelay.getCurrent()));
    }
}
