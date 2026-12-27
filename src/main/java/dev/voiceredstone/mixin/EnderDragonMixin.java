package dev.voiceredstone.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voiceredstone.SensorKeywords;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EnderDragon.class)
abstract class EnderDragonMixin {

    @WrapOperation(method = "checkWalls", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean voiceredstone$unbreakable(ServerLevel level, BlockPos pos, boolean moved, Operation<Boolean> original) {
        return !SensorKeywords.isUnbreakable(level, pos, level.getBlockState(pos)) && original.call(level, pos, moved);
    }
}
