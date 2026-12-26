package io.github.sumomonight.vce.block.entity;

import net.minecraft.server.level.ServerLevel;

/**
 * BlockEntityTicker を公開せずに {@link VceTickManager} から 1 gameTick に 1 回だけ
 * サーバー側処理を受け取るためのマーカーインターフェース。
 */
public interface VceTickable {
    void vceServerTick(ServerLevel level);
}
