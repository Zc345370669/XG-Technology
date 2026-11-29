package dev.arglasses.compat;

import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.ui.ClientEvents;

public final class CustomHudOwnership {
    private CustomHudOwnership() {}

    public static boolean owner(Feature feature) { return ClientEvents.preferAr(feature) || ClientEvents.personalFeature(feature) && ClientEvents.personalHudHidden(); }

    public static boolean vital(String part) {
        return switch (part) {
            case "fps_health" -> owner(Feature.HEALTH);
            case "fps_armor", "fps_defense" -> owner(Feature.ARMOR);
            case "fps_food" -> owner(Feature.FOOD);
            case "fps_xp" -> owner(Feature.XP);
            case "fps_air" -> owner(Feature.AIR);
            default -> false;
        };
    }
}
