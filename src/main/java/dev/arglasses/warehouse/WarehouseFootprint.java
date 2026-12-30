package dev.arglasses.warehouse;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 以玩家与物理容器为隔离单元。重绑同一位置或使用双箱另一端不能绕过隔离。 */
final class WarehouseFootprint {
    private final Set<String> keys = new HashSet<>();

    boolean empty() { return keys.isEmpty(); }
    Set<String> keys() { return Set.copyOf(keys); }
    void addAll(WarehouseFootprint other) { keys.addAll(other.keys); }

    boolean player(UUID actor) { return keys.contains("player " + actor); }

    boolean intersects(String location) {
        var probe = new WarehouseFootprint();
        return !probe.add(location) || probe.keys.stream().anyMatch(keys::contains);
    }

    boolean add(String location) {
        String[] fields = location.split(" ");
        try {
            if (fields[0].equals("player") && fields.length == 2 || fields[0].equals("menu") && fields.length == 3) {
                keys.add("player " + UUID.fromString(fields[1]));
                return true;
            }
            if (!fields[0].equals("binding") || fields.length != 5) return false;
            String[] fingerprint = fields[4].split("\\|",-1);
            if (fingerprint.length != 3 && fingerprint.length != 4) return false;
            var dimension = net.minecraft.resources.ResourceLocation.tryParse(fields[2]);
            if (dimension == null) return false;
            keys.add("position " + dimension + " " + Long.parseLong(fields[3]));
            keys.add("identity " + UUID.fromString(fingerprint[1]));
            if (fingerprint.length == 4) {
                keys.add("position " + dimension + " " + Long.parseLong(fingerprint[2]));
                keys.add("identity " + UUID.fromString(fingerprint[3]));
            }
            return true;
        } catch (IllegalArgumentException invalid) { return false; }
    }

    void readKey(String key) {
        String[] fields = key.split(" ");
        if (fields.length == 2 && (fields[0].equals("player") || fields[0].equals("identity"))) {
            keys.add(fields[0]+" "+UUID.fromString(fields[1]));
        } else if (fields.length == 3 && fields[0].equals("position")
                && net.minecraft.resources.ResourceLocation.tryParse(fields[1]) != null) {
            keys.add("position "+fields[1]+" "+Long.parseLong(fields[2]));
        } else throw new IllegalArgumentException("Invalid warehouse isolation key");
    }
}
