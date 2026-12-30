package dev.arglasses.craft;

import com.mojang.serialization.Codec;
import dev.arglasses.ARGlasses;
import dev.arglasses.storage.BackpackMenu;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** 锁定编号属于原版和扩展仓的稳定槽号，扩容或缩容时同一编号仍代表同一格。 */
public final class CraftLocks {
    public static final int LIMIT = 144;
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ARGlasses.ID);
    private static final Codec<Set<Integer>> CODEC = Codec.intRange(9, 153).listOf(0, LIMIT).xmap(Set::copyOf, List::copyOf);
    private static final Supplier<AttachmentType<Set<Integer>>> DATA = ATTACHMENTS.register("holocraft_locks",
            () -> AttachmentType.<Set<Integer>>builder(() -> Set.of()).serialize(CODEC).copyOnDeath().build());

    private CraftLocks() {}
    public static Set<Integer> get(ServerPlayer player) { return player.getData(DATA); }

    static void set(ServerPlayer player, BackpackMenu menu, int signedSlot) {
        int slot = Math.abs(signedSlot);
        if (slot < 9 || slot == 45 || slot >= menu.firstGlassesSlot()) return;
        var prior = get(player);
        var next = new HashSet<>(prior);
        if (signedSlot > 0) next.add(slot);
        else next.remove(slot);
        if (!prior.equals(next)) player.setData(DATA, Set.copyOf(next));
    }
}
