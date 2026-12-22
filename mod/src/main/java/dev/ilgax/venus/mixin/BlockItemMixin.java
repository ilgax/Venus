package dev.ilgax.venus.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.ilgax.venus.platform.FabricEventHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reports blocks players place, once the placing can no longer fail. Doors and beds pass here once. */
@Mixin(BlockItem.class)
public class BlockItemMixin {
    @Inject(
            method = "place",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;gameEvent(Lnet/minecraft/core/Holder;"
                            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"
            )
    )
    private void venus$placed(
            BlockPlaceContext context,
            CallbackInfoReturnable<InteractionResult> cir,
            // The second one: what updatePlacementContext gave, which scaffolding moves.
            @Local(ordinal = 1) BlockPlaceContext placement
    ) {
        Level level = placement.getLevel();
        BlockPos pos = placement.getClickedPos();
        BlockState state = level.getBlockState(pos);
        FabricEventHooks.onBlockPlaced(
                placement.getPlayer(),
                level,
                pos,
                state.isAir() ? ((BlockItem) (Object) this).getBlock() : state.getBlock()
        );
    }
}
