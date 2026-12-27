package dev.voiceredstone.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voiceredstone.SensorKeywords;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {

    @WrapOperation(method = "calculateExplodedPositions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/ExplosionDamageCalculator;shouldBlockExplode(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;F)Z"))
    private boolean voiceredstone$unbreakable(ExplosionDamageCalculator calculator, Explosion explosion, BlockGetter getter,
                                           BlockPos pos, BlockState state, float power, Operation<Boolean> original) {
        return original.call(calculator, explosion, getter, pos, state, power)
                && !(getter instanceof ServerLevel level && SensorKeywords.isUnbreakable(level, pos, state));
    }
}
