package dev.potacro.sowing;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.loader.api.FabricLoader;

public final class SowingConfig {
    static final int MIN_WIDTH = 1;
    static final int MAX_WIDTH = 6;
    static final int MIN_RANGE = 3;
    static final int MAX_RANGE = 10;

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("sowing.properties");

    public static volatile boolean enabled;
    public static volatile boolean sweep;
    public static volatile int width;
    public static volatile boolean refill;
    public static volatile boolean showBoxes;
    public static volatile boolean showCount;
    public static volatile int range;
    public static volatile boolean sell;
    public static volatile String sellCommand;

    static {
        reset();
    }

    private SowingConfig() {
    }

    static void reset() {
        apply(new Properties());
    }

    static void load() {
        CompletableFuture.runAsync(() -> {
            if (!Files.exists(FILE)) {
                return;
            }
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(FILE)) {
                properties.load(reader);
            } catch (IOException | IllegalArgumentException e) {
                return;
            }
            apply(properties);
        });
    }

    private static void apply(Properties properties) {
        enabled = Boolean.parseBoolean(properties.getProperty("enabled", "true"));
        sweep = Boolean.parseBoolean(properties.getProperty("sweep", "true"));
        width = number(properties, "width", 4, MIN_WIDTH, MAX_WIDTH);
        refill = Boolean.parseBoolean(properties.getProperty("refill", "true"));
        showBoxes = Boolean.parseBoolean(properties.getProperty("showBoxes", "true"));
        showCount = Boolean.parseBoolean(properties.getProperty("showCount", "true"));
        range = number(properties, "range", 6, MIN_RANGE, MAX_RANGE);
        sell = Boolean.parseBoolean(properties.getProperty("sell", "true"));
        sellCommand = properties.getProperty("sellCommand", "/sellall POTATO");
    }

    private static int number(Properties properties, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(properties.getProperty(key, "").trim())));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static void save() {
        Properties properties = new Properties();
        properties.setProperty("enabled", Boolean.toString(enabled));
        properties.setProperty("sweep", Boolean.toString(sweep));
        properties.setProperty("width", Integer.toString(width));
        properties.setProperty("refill", Boolean.toString(refill));
        properties.setProperty("showBoxes", Boolean.toString(showBoxes));
        properties.setProperty("showCount", Boolean.toString(showCount));
        properties.setProperty("range", Integer.toString(range));
        properties.setProperty("sell", Boolean.toString(sell));
        properties.setProperty("sellCommand", sellCommand);
        CompletableFuture.runAsync(() -> {
            try (Writer writer = Files.newBufferedWriter(FILE)) {
                properties.store(writer, "Sowing");
            } catch (IOException ignored) {
            }
        });
    }
}
