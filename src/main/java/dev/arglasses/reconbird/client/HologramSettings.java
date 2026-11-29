package dev.arglasses.reconbird.client;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

final class HologramSettings {
    enum Option {
        BRIGHTNESS("Brightness", .35, 1.3, .95), OPACITY("Surface opacity", .18, .9, .59),
        GRID("Grid brightness", .15, 1, .72), GLOW("Edge glow", 0, 1, .45),
        HEIGHT("Height scale", .5, 2.4, 1.55), DENSITY("Grid spacing", 4, 8, 6),
        SCAN("Scan strength", 0, 1, .62), MIN_ZOOM("Minimum zoom", .45, .95, .65),
        MAX_ZOOM("Maximum zoom", 1.3, 3.1, 2.5);

        final String label;
        final double min, max, initial;
        Option(String label, double min, double max, double initial) {
            this.label = label;
            this.min = min;
            this.max = max;
            this.initial = initial;
        }
        double limit(double value) {
            value = Double.isFinite(value) ? Math.max(min, Math.min(max, value)) : initial;
            return this == DENSITY ? Math.rint(value / 2) * 2 : value;
        }
    }
    private final Path path = Minecraft.getInstance().gameDirectory.toPath().resolve("config/arreconbird-hologram.properties");
    private final double[] values = new double[Option.values().length];

    HologramSettings() {
        reset();
        if (!Files.isRegularFile(path)) return;
        Properties properties = new Properties();
        try (var stream = Files.newInputStream(path)) {
            properties.load(stream);
            for (Option option : Option.values()) {
                try {
                    values[option.ordinal()] = option.limit(Double.parseDouble(properties.getProperty(option.name(),
                            Double.toString(option.initial))));
                } catch (NumberFormatException ignored) { /* retain default */ }
            }
        } catch (IOException | IllegalArgumentException error) {
            LogUtils.getLogger().warn("Could not read Recon Bird hologram settings", error);
        }
    }
    void reset() {
        for (Option option : Option.values()) values[option.ordinal()] = option.initial;
    }
    void save() {
        Properties properties = new Properties();
        for (Option option : Option.values()) properties.setProperty(option.name(), Double.toString(get(option)));
        try {
            Files.createDirectories(path.getParent());
            Path temporary = Files.createTempFile(path.getParent(), "arreconbird-hologram-", ".tmp");
            try {
                try (var stream = Files.newOutputStream(temporary)) { properties.store(stream, "AR Recon Bird"); }
                try {
                    Files.move(temporary, path, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            LogUtils.getLogger().warn("Could not save Recon Bird hologram settings", error);
        }
    }
    double get(Option option) { return values[option.ordinal()]; }
    AbstractSliderButton slider(Option option, int x, int y, int width) {
        return new AbstractSliderButton(x, y, width, 20, Component.empty(),
                (get(option) - option.min) / (option.max - option.min)) {
            { updateMessage(); }
            private double selected() { return option.limit(option.min + value * (option.max - option.min)); }
            @Override protected void updateMessage() {
                setMessage(Component.literal(option.label + "  " +
                        (option == Option.DENSITY ? (int) selected() + " blocks"
                                : String.format(Locale.ROOT, "%.2f", selected()))));
            }
            @Override protected void applyValue() { values[option.ordinal()] = selected(); }
        };
    }
}
