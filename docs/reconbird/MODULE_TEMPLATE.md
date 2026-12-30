# 新增功能模块示例（示意代码，非已注册功能）

在 `com.arreconbird.module` 下新建合适的子包，例如 `example`。

```java
package com.arreconbird.module.example;

import com.arreconbird.entity.ReconBirdEntity;
import com.arreconbird.module.BirdModule;
import net.minecraft.nbt.CompoundTag;

/** 示例：每只机械鸟独立保存的计数器；不包含实际游戏功能。 */
public final class ExampleCounterModule implements BirdModule {
    private int counter;

    /** 模块 ID 同时作为 NBT 键，发布后不要随意修改。 */
    @Override public String id() { return "example_counter"; }

    /** 仅在服务端调用。 */
    @Override public void serverTick(ReconBirdEntity bird) { counter++; }

    @Override public void save(CompoundTag tag) { tag.putInt("Counter", counter); }

    @Override public void load(CompoundTag tag) {
        counter = tag.contains("Counter") ? tag.getInt("Counter") : 0;
    }
}
```

在 `ModuleRegistry.create()` 里添加 `manager.register(new ExampleCounterModule());`。

**示例仅供开发者复制和修改，不会自动编译或加入当前模组。**
