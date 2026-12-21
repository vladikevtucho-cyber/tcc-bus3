package com.tccbus;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** Настройки мода. Хранятся в config/tccbus.json */
public class TccConfig {

    /** Кого нужно убить, чтобы приехал бусик. */
    public enum Target {
        MOBS("Мобов"), PLAYERS("Игроков"), BOTH("Всех");

        public final String label;
        Target(String label) { this.label = label; }

        public Target next() { return values()[(ordinal() + 1) % values().length]; }
        public boolean mobs() { return this != PLAYERS; }
        public boolean players() { return this != MOBS; }
    }

    public boolean enabled = true;
    public boolean sound = true;
    public Target target = Target.BOTH;
    public int speed = 100;          // % скорости сцены (50..200)
    public boolean flipVan = false;  // развернуть бусик на 180°, если едет задом

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("tccbus.json");
    private static TccConfig instance;

    public static TccConfig get() {
        if (instance == null) load();
        return instance;
    }

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                instance = GSON.fromJson(Files.readString(FILE), TccConfig.class);
            }
        } catch (Exception ignored) { }
        if (instance == null) instance = new TccConfig();
        if (instance.target == null) instance.target = Target.BOTH;
        if (instance.speed < 50 || instance.speed > 200) instance.speed = 100;
    }

    public static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(get()));
        } catch (Exception ignored) { }
    }
}
