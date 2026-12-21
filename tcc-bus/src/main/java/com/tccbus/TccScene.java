package com.tccbus;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

import java.util.function.Supplier;

/**
 * 3D-сцена: бусик ТЦК подъезжает к месту убийства, из него выходит боец,
 * хватает «жертву», ведёт к бусику, грузит и бусик уезжает.
 * Все сущности клиентские (видны только тебе), сервер ничего не знает.
 */
final class TccScene {
    static final int ID_BASE = 1_500_000_000;
    private static int idCounter = 0;

    private static final double OFFSET = 3.4;     // насколько в стороне от жертвы стоит бусик
    private static final double RUN = 24.0;       // откуда приезжает / куда уезжает
    private static final float VAN_SCALE = 4.5f;  // длина бусика в блоках

    // Тайминг (в «тиках сцены», 20 = 1 сек при скорости 100%)
    private static final float T_ARRIVE = 45, T_SOLDIER = 48, T_WALK_OUT = 58, T_GRAB = 82,
            T_DRAG = 94, T_DOOR = 118, T_PUSH = 130, T_ENTER = 142, T_LEAVE = 148, T_END = 198,
            T_VICTIM = 10;

    private final ClientLevel level;
    private final Supplier<Entity> victimMaker;
    private final float groundY;
    private final Vec3 victimPos, d, C, D0, u, w;

    private Entity van, soldierA, soldierB, victim;
    private boolean soldierTried, victimTried, loaded;
    private float clock;

    TccScene(ClientLevel level, Vec3 victimPos, Vec3 forward, Supplier<Entity> victimMaker) {
        this.level = level;
        this.victimPos = victimPos;
        this.victimMaker = victimMaker;
        this.groundY = (float) victimPos.y;

        Vec3 f = new Vec3(forward.x, 0, forward.z);
        if (f.lengthSqr() < 1.0E-4) f = new Vec3(0, 0, 1);
        f = f.normalize();
        this.d = f.scale(-1);                       // бусик едет навстречу взгляду игрока
        Vec3 n = new Vec3(-d.z, 0, d.x);            // поперёк пути, в сторону жертвы
        this.C = new Vec3(victimPos.x, 0, victimPos.z).subtract(n.scale(OFFSET));
        this.D0 = C.add(n.scale(1.9));              // «дверь» бусика
        Vec3 toVictim = new Vec3(victimPos.x - D0.x, 0, victimPos.z - D0.z);
        this.u = toVictim.lengthSqr() < 1.0E-4 ? n : toVictim.normalize();
        this.w = new Vec3(-u.z, 0, u.x);             // «в бок» от линии бусик → жертва
    }

    /** Создаёт бусик. false, если не вышло — тогда сцену не запускаем. */
    boolean start() {
        van = makeVan();
        if (van == null) return false;
        place(van, vanPos(0), vanYaw(), false);
        add(van);
        return true;
    }

    /** Один тик сцены. false — сцена закончилась. */
    boolean tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) return false;
        TccConfig cfg = TccConfig.get();
        clock += cfg.speed / 100f;
        float t = clock;

        place(van, vanPos(t), vanYaw(), false);

        // жертва появляется чуть позже, когда оригинал уже исчез
        if (!victimTried && !loaded && t >= T_VICTIM) {
            victimTried = true;
            victim = victimMaker.get();
            if (victim != null) {
                place(victim, new Vec3(victimPos.x, groundY, victimPos.z), yawOf(D0.subtract(victimPos)), false);
                add(victim);
            }
        }

        // двое бойцов выходят из бусика
        if (!soldierTried && !loaded && t >= T_SOLDIER) {
            soldierTried = true;
            soldierA = makeSoldier("tccbus:soldier1");
            soldierB = makeSoldier("tccbus:soldier2");
            if (soldierA != null) { place(soldierA, flat(D0.add(w.scale(0.6))), yawOf(u), false); add(soldierA); }
            if (soldierB != null) { place(soldierB, flat(D0.subtract(w.scale(0.6))), yawOf(u), false); add(soldierB); }
        }

        if (soldierTried && !loaded) {
            Vec3 pa, pb, pv = null;
            float yaw = yawOf(u);
            boolean moving = true;
            Vec3 aStart = D0.add(w.scale(0.6)), bStart = D0.subtract(w.scale(0.6));
            Vec3 aGrab = victimPos.add(w.scale(0.85)), bGrab = victimPos.subtract(w.scale(0.85));
            boolean victimGone = false;

            if (t < T_WALK_OUT) {                       // вышли и стоят
                pa = aStart; pb = bStart; moving = false;
            } else if (t < T_GRAB) {                    // идут к жертве
                float x = (t - T_WALK_OUT) / (T_GRAB - T_WALK_OUT);
                pa = aStart.lerp(aGrab, x); pb = bStart.lerp(bGrab, x);
            } else if (t < T_DRAG) {                    // хватают под руки
                pa = aGrab; pb = bGrab; moving = false;
            } else if (t < T_DOOR) {                    // ведут к бусику
                float x = (t - T_DRAG) / (T_DOOR - T_DRAG);
                pv = victimPos.lerp(D0, x);
                pa = pv.add(w.scale(0.85)); pb = pv.subtract(w.scale(0.85));
                yaw = yawOf(u.scale(-1));
            } else if (t < T_PUSH) {                    // заталкивают внутрь
                float x = (t - T_DOOR) / (T_PUSH - T_DOOR);
                pv = D0.lerp(C, x);
                pa = pv.add(u.scale(0.9)); pb = D0.subtract(w.scale(0.85));
                yaw = yawOf(u.scale(-1));
                if (x > 0.999f) victimGone = true;
            } else {                                    // сами садятся
                float x = Math.min(1f, (t - T_PUSH) / (T_ENTER - T_PUSH));
                Vec3 aEnd = D0.add(u.scale(0.9)), bEnd = D0.subtract(w.scale(0.85));
                pa = aEnd.lerp(C, x); pb = bEnd.lerp(C, x);
                yaw = yawOf(u.scale(-1));
                victimGone = true;
            }

            place(soldierA, flat(pa), yaw, moving);
            place(soldierB, flat(pb), yaw, moving);
            if (victim != null) {
                if (victimGone) { remove(victim); victim = null; }
                else if (pv != null) place(victim, flat(pv), yaw, true);
            }

            if (t >= T_ENTER) {
                loaded = true;
                remove(soldierA); remove(soldierB); remove(victim);
                soldierA = null; soldierB = null; victim = null;
                if (cfg.sound) {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.IRON_DOOR_CLOSE, 0.7f));
                }
            }
        }

        if (t >= T_END) {
            remove(van);
            remove(soldierA);
            remove(soldierB);
            remove(victim);
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ положения

    private Vec3 vanPos(float t) {
        if (t < T_ARRIVE) {
            float x = t / T_ARRIVE;
            float e = 1f - (1f - x) * (1f - x);
            return C.subtract(d.scale(RUN * (1f - e)));
        }
        if (t < T_LEAVE) return C;
        float s = Math.min(1f, (t - T_LEAVE) / (T_END - T_LEAVE));
        return C.add(d.scale(RUN * s * s));
    }

    private float vanYaw() {
        return yawOf(d) + 180f + (TccConfig.get().flipVan ? 180f : 0f);
    }

    private Vec3 flat(Vec3 p) {
        return new Vec3(p.x, groundY, p.z);
    }

    private static float yawOf(Vec3 v) {
        return (float) (Mth.atan2(-v.x, v.z) * 57.29577951308232);
    }

    // ------------------------------------------------------------------ сущности

    private void place(Entity e, Vec3 p, float yaw, boolean moving) {
        if (e == null) return;
        double y = (e == van) ? groundY + VAN_SCALE * 0.5 : p.y;
        e.setPos(p.x, y, p.z);
        e.setYRot(yaw);
        e.yRotO = yaw;
        e.setXRot(0);
        if (e instanceof LivingEntity le) {
            le.setYHeadRot(yaw);
            le.yHeadRotO = yaw;
            le.yBodyRot = yaw;
            le.yBodyRotO = yaw;
            if (moving) le.walkAnimation.update(0.8f, 0.4f, 1.0f);
        }
    }

    private void add(Entity e) {
        e.setId(ID_BASE + (idCounter++));
        level.addEntity(e);
    }

    private void remove(Entity e) {
        if (e != null) level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
    }

    /** Боец ТЦК: манекен с нашим скином и подписью «ТЦК» (по-украински). */
    private Entity makeSoldier(String skin) {
        try {
            Entity e = EntityType.MANNEQUIN.create(level, EntitySpawnReason.LOAD);
            if (e == null) return null;

            CompoundTag profile = new CompoundTag();
            profile.putString("texture", skin);
            profile.putString("model", "wide");

            CompoundTag name = new CompoundTag();
            name.putString("text", "ТЦК");
            name.putString("color", "green");

            CompoundTag tag = new CompoundTag();
            tag.putString("id", "minecraft:mannequin");
            tag.put("profile", profile);
            tag.put("CustomName", name);
            tag.putBoolean("CustomNameVisible", true);
            tag.putBoolean("hide_description", true);
            tag.putBoolean("immovable", true);
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(0)); pos.add(DoubleTag.valueOf(0)); pos.add(DoubleTag.valueOf(0));
            tag.put("Pos", pos);
            ListTag motion = new ListTag();
            motion.add(DoubleTag.valueOf(0)); motion.add(DoubleTag.valueOf(0)); motion.add(DoubleTag.valueOf(0));
            tag.put("Motion", motion);
            tag.put("Rotation", floats(0f, 0f));

            e.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
            return e;
        } catch (Throwable ex) {
            return null;
        }
    }

    /** Бусик — это клиентский item_display с нашей моделью tccbus:van. */
    private Entity makeVan() {
        try {
            Entity e = EntityType.ITEM_DISPLAY.create(level, EntitySpawnReason.LOAD);
            if (e == null) return null;

            CompoundTag item = new CompoundTag();
            item.putString("id", "minecraft:stick");
            item.putInt("count", 1);
            CompoundTag comps = new CompoundTag();
            comps.putString("minecraft:item_model", "tccbus:van");
            item.put("components", comps);

            CompoundTag tr = new CompoundTag();
            tr.put("translation", floats(0f, 0f, 0f));
            tr.put("left_rotation", floats(0f, 0f, 0f, 1f));
            tr.put("scale", floats(VAN_SCALE, VAN_SCALE, VAN_SCALE));
            tr.put("right_rotation", floats(0f, 0f, 0f, 1f));

            CompoundTag tag = new CompoundTag();
            tag.putString("id", "minecraft:item_display");
            tag.put("item", item);
            tag.putString("item_display", "none");
            tag.putString("billboard", "fixed");
            tag.put("transformation", tr);
            tag.putFloat("view_range", 3.0f);
            tag.putFloat("width", 6.0f);
            tag.putFloat("height", 6.0f);
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(0)); pos.add(DoubleTag.valueOf(0)); pos.add(DoubleTag.valueOf(0));
            tag.put("Pos", pos);
            ListTag motion = new ListTag();
            motion.add(DoubleTag.valueOf(0)); motion.add(DoubleTag.valueOf(0)); motion.add(DoubleTag.valueOf(0));
            tag.put("Motion", motion);
            tag.put("Rotation", floats(0f, 0f));

            e.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
            return e;
        } catch (Throwable ex) {
            return null;
        }
    }

    private static ListTag floats(float... v) {
        ListTag l = new ListTag();
        for (float x : v) l.add(FloatTag.valueOf(x));
        return l;
    }

    static Supplier<Entity> zombieMaker(ClientLevel level) {
        return () -> EntityType.ZOMBIE.create(level, EntitySpawnReason.LOAD);
    }
}
