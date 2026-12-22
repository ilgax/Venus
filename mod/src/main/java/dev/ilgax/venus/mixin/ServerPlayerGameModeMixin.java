package dev.ilgax.venus.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.ilgax.venus.platform.FabricEventHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Reports blocks players break, once nothing can refuse it any more. Whether this call removed the block
 * doesn't tell: breaking the upper half of a door takes the lower half first, and the upper one with it.
 */
@Mixin(ServerPlayerGameMode.class)
public class ServerPlayerGameModeMixin {
    @Shadow
    protected ServerLevel level;

    @Shadow
    @Final
    protected ServerPlayer player;

    @Inject(
            method = "destroyBlock",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;preventsBlockDrops()Z"
            )
    )
    private void venus$broken(BlockPos pos, CallbackInfoReturnable<Boolean> cir, @Local Block block) {
        FabricEventHooks.onBlockBroken(this.player, this.level, pos, block);
    }
}
