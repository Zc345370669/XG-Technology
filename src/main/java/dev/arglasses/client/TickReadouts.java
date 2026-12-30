package dev.arglasses.client;

import java.util.IdentityHashMap;
import java.util.function.Supplier;

/** 本地线程的只读采样缓存。玩家、世界或游戏刻改变时销毁整帧读数。 */
public final class TickReadouts<V> {
    private final IdentityHashMap<Object, V> values = new IdentityHashMap<>();
    private Object world, actor;
    private int tick;

    public V read(Object level, Object player, int currentTick, Object subject, Supplier<V> sample) {
        if (level != world || player != actor || currentTick != tick) {
            clear();
            world = level;
            actor = player;
            tick = currentTick;
        }
        if (values.containsKey(subject)) return values.get(subject);
        // 防止第三方扩展在同一刻传入大量临时物品对象。
        if (values.size() >= 16) values.clear();
        V value = sample.get();
        values.put(subject, value);
        return value;
    }

    public void clear() {
        values.clear();
        world = actor = null;
    }
}
