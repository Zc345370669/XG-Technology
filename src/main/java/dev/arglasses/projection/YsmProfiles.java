package dev.arglasses.projection;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import dev.arglasses.equipment.GlassesKind;

/** 配置文件 -> 稳定模型标识 -> 两个独立的款式校准。渲染仅按标识查找。 */
public final class YsmProfiles {
    public static final String DEFAULT = "";
    private static final String PREFIX = "ysm.fit.";
    private final Map<String, EnumMap<GlassesKind, YsmFit>> models = new HashMap<>();

    public static String modelKey(String model) {
        if (model == null || model.isBlank() || model.length() > 180) return DEFAULT;
        for (int i = 0; i < model.length(); i++) if (Character.isISOControl(model.charAt(i))) return DEFAULT;
        return model;
    }

    YsmFit find(String model, GlassesKind kind) {
        var entries = models.get(model);
        return entries == null ? null : entries.get(kind);
    }

    public void set(String model, GlassesKind kind, YsmFit fit) {
        if (fit != null) models.computeIfAbsent(modelKey(model), key -> new EnumMap<>(GlassesKind.class)).put(kind, fit);
        else {
            var entries = models.get(model);
            if (entries != null) {
                entries.remove(kind);
                if (entries.isEmpty()) models.remove(model);
            }
        }
    }

    void read(Properties data) {
        for (String name : data.stringPropertyNames()) {
            if (!name.startsWith(PREFIX)) continue;
            int split = name.lastIndexOf('.');
            if (split < PREFIX.length()) continue;
            try {
                String model = new String(Base64.getUrlDecoder().decode(name.substring(PREFIX.length(), split)),
                        StandardCharsets.UTF_8);
                if (!model.equals(modelKey(model))) continue;
                GlassesKind kind = GlassesKind.valueOf(name.substring(split + 1).toUpperCase(Locale.ROOT));
                set(model, kind, YsmFit.parse(data.getProperty(name)));
            } catch (IllegalArgumentException invalid) {
                // 单条损坏的档案不影响其它档案和旧版全局设置。
            }
        }
    }

    void write(Properties data) {
        models.forEach((model, entries) -> {
            String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(model.getBytes(StandardCharsets.UTF_8));
            entries.forEach((kind, fit) -> data.setProperty(PREFIX + encoded + "." +
                    kind.name().toLowerCase(Locale.ROOT), fit.encode()));
        });
    }
}
