package io.github.sumomonight.vce.block.entity;

import com.mojang.logging.LogUtils;
import io.github.sumomonight.vce.VCEMain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * VCE の BlockEntity 専用のサーバーティック管理クラス。
 * <p>
 * BlockEntityTicker（{@code Block#getTicker}）を一切公開せず、
 * Forge の {@link TickEvent.LevelTickEvent}（Phase.END）から各 BlockEntity を
 * 1 gameTick に厳密に 1 回だけ実行する。
 * これにより、TIAB / ProjectE / ExtendedAE Plus / Insane AE2 Addons / Torcherino 等
 * あらゆる BlockEntity 加速系 mod から ticker の参照・呼び出し自体を完全に遮断する。
 */
@Mod.EventBusSubscriber(modid = VCEMain.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class VceTickManager {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ServerLevel, Set<VceTickable>> ACTIVE = new IdentityHashMap<>();

    private VceTickManager() {}

    public static void register(ServerLevel level, VceTickable tickable) {
        ACTIVE.computeIfAbsent(level, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(tickable);
    }

    public static void unregister(ServerLevel level, VceTickable tickable) {
        Set<VceTickable> set = ACTIVE.get(level);
        if (set != null) {
            set.remove(tickable);
            if (set.isEmpty()) {
                ACTIVE.remove(level);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel serverLevel)) {
            return;
        }
        Set<VceTickable> set = ACTIVE.get(serverLevel);
        if (set == null || set.isEmpty()) {
            return;
        }

        List<VceTickable> snapshot = new ArrayList<>(set);
        for (VceTickable entry : snapshot) {
            if (!(entry instanceof BlockEntity be)) {
                unregister(serverLevel, entry);
                continue;
            }
            if (be.isRemoved()) {
                unregister(serverLevel, entry);
                continue;
            }
            BlockPos pos = be.getBlockPos();
            if (!serverLevel.isLoaded(pos) || !serverLevel.shouldTickBlocksAt(pos)) {
                continue;
            }
            if (serverLevel.getBlockEntity(pos) != be) {
                unregister(serverLevel, entry);
                continue;
            }
            try {
                entry.vceServerTick(serverLevel);
            } catch (Throwable t) {
                LOGGER.error("VCE server tick failed for {} at {}", be.getClass().getSimpleName(), pos, t);
            }
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            ACTIVE.remove(serverLevel);
        }
    }
}
