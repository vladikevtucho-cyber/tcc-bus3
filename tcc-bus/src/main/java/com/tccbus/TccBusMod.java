package com.tccbus;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.RemotePlayer;
import com.mojang.authlib.GameProfile;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Клиентский мем-мод: когда ТЫ убиваешь моба/игрока, приезжает бусик ТЦК и пакует.
 */
public class TccBusMod implements ClientModInitializer {

    /** Сколько тиков после удара убийство ещё засчитывается (5 сек). */
    private static final long KILL_WINDOW = 100;

    private static TccScene scene;
    private static final Map<Integer, Long> lastHit = new HashMap<>();
    private static final Set<Integer> handled = new HashSet<>();
    private static ClientLevel lastLevel;

    @Override
    public void onInitializeClient() {
        TccConfig.load();

        // запоминаем, кого бьёт именно локальный игрок
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            Minecraft mc = Minecraft.getInstance();
            if (player == mc.player && mc.level != null) {
                lastHit.put(entity.getId(), mc.level.getGameTime());
            }
            return InteractionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(TccBusMod::tick);

        // Кнопка в меню «Настройки»
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof OptionsScreen) {
                Screens.getButtons(screen).add(
                        Button.builder(Component.literal("ТЦК Бусик..."),
                                        b -> client.setScreen(new TccConfigScreen(screen)))
                                .bounds(6, 6, 110, 20).build());
            }
        });
    }

    private static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        Player me = mc.player;
        if (level == null || me == null) {
            scene = null;
            lastHit.clear();
            handled.clear();
            lastLevel = null;
            return;
        }
        if (level != lastLevel) {
            lastLevel = level;
            scene = null;
            lastHit.clear();
            handled.clear();
        }

        if (scene != null && !scene.tick()) scene = null;

        TccConfig cfg = TccConfig.get();
        long now = level.getGameTime();

        // ищем убитого нами; сцену запускаем ПОСЛЕ цикла (нельзя менять список сущностей во время обхода)
        LivingEntity killed = null;
        for (Entity e : level.entitiesForRendering()) {
            if (!(e instanceof LivingEntity le) || le == me) continue;
            if (le.getId() >= TccScene.ID_BASE) continue;        // наши сценические сущности
            if (!le.isDeadOrDying()) continue;
            if (!handled.add(le.getId())) continue;              // эту смерть уже разбирали
            Long hit = lastHit.get(le.getId());
            if (hit == null || now - hit > KILL_WINDOW) continue; // убили не мы
            boolean isPlayer = le instanceof Player;
            if (isPlayer ? !cfg.target.players() : !cfg.target.mobs()) continue;
            if (killed == null) killed = le;
        }
        if (handled.size() > 2048) handled.clear();
        if (lastHit.size() > 2048) lastHit.clear();

        if (killed != null && cfg.enabled && scene == null) {
            startFor(level, me, killed);
        }
    }

    private static void startFor(ClientLevel level, Player me, LivingEntity killed) {
        Supplier<Entity> maker;
        if (killed instanceof AbstractClientPlayer p) {
            GameProfile profile = p.getGameProfile();
            maker = () -> new RemotePlayer(level, profile);
        } else {
            EntityType<?> type = killed.getType();
            maker = () -> type.create(level, EntitySpawnReason.LOAD);
        }
        Vec3 forward = killed.position().subtract(me.position());
        TccScene s = new TccScene(level, killed.position(), forward, maker);
        if (s.start()) scene = s;
    }

    /** Запуск вручную (кнопка «Проверить» в настройках): зомби в 6 блоках перед тобой. */
    public static void startTest() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player me = mc.player;
        if (level == null || me == null) return;
        Vec3 look = me.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-4) flat = new Vec3(0, 0, 1);
        flat = flat.normalize();
        Vec3 p = me.position().add(flat.scale(6));
        TccScene s = new TccScene(level, p, flat, TccScene.zombieMaker(level));
        if (s.start()) scene = s;
    }
}
