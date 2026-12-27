package dev.voiceredstone;

import eu.pb4.polymer.rsm.api.RegistrySyncUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.gamerules.GameRule;

import java.nio.file.Path;
import java.util.function.Predicate;

public final class VoiceRedstoneFabric implements ModInitializer, Platform {

    private static GameRule<Boolean> playersEditKeywords;

    @Override
    public void onInitialize() {
        Path configDir = FabricLoader.getInstance().getConfigDir();
        VoiceRedstone.moveLegacyFolder(configDir.resolve("opensesame"), configDir.resolve(VoiceRedstone.MOD_ID));
        Path configFile = configDir.resolve(VoiceRedstone.MOD_ID).resolve("config.json");

        playersEditKeywords = GameRuleBuilder.forBoolean(true)
                .buildAndRegister(Identifier.fromNamespaceAndPath(VoiceRedstone.MOD_ID, "players_edit_keywords"));
        RegistrySyncUtils.setServerEntry(BuiltInRegistries.GAME_RULE, playersEditKeywords);

        VoiceRedstone.init(this, configFile);

        ServerLifecycleEvents.SERVER_STARTED.register(VoiceRedstone::start);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                VoiceRedstoneCommand.register(dispatcher));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> VoiceRedstone.stop());
        ServerTickEvents.END_SERVER_TICK.register(server -> VoiceRedstone.tick());

        Identifier menuPhase = Identifier.fromNamespaceAndPath(VoiceRedstone.MOD_ID, "keyword_menu");
        UseBlockCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, menuPhase);
        UseBlockCallback.EVENT.register(menuPhase, (player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || player.isSpectator()
                    || !(level.getBlockEntity(hit.getBlockPos()) instanceof SculkSensorBlockEntity sensor)) {
                return InteractionResult.PASS;
            }
            if (hand == InteractionHand.OFF_HAND && player.getMainHandItem().is(Items.ECHO_SHARD)) {
                serverPlayer.containerMenu.sendAllDataToRemote();
                return InteractionResult.FAIL;
            }
            if (!player.getItemInHand(hand).is(Items.ECHO_SHARD))
                return InteractionResult.PASS;
            KeywordMenu.open(serverPlayer, sensor, null);
            return InteractionResult.SUCCESS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (hand != InteractionHand.OFF_HAND || !(player instanceof ServerPlayer serverPlayer)
                    || !player.getMainHandItem().is(Items.ECHO_SHARD)
                    || !(player.pick(player.blockInteractionRange(), 1.0f, false) instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK
                    || !(level.getBlockEntity(hit.getBlockPos()) instanceof SculkSensorBlockEntity)) {
                return InteractionResult.PASS;
            }
            serverPlayer.containerMenu.sendAllDataToRemote();
            return InteractionResult.FAIL;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (level instanceof ServerLevel serverLevel && SensorKeywords.isUnbreakable(serverLevel, pos, state)) {
                Compat.overlay(player, Component.literal("This sculk sensor is unbreakable"));
                return false;
            }
            return true;
        });
    }

    @Override
    public Path gameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public boolean isAdmin(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    @Override
    public boolean canEdit(CommandSourceStack source) {
        return isAdmin(source) || (source.isPlayer() && source.getLevel().getGameRules().get(playersEditKeywords));
    }

    @Override
    public Predicate<CommandSourceStack> commandRequirement(Predicate<CommandSourceStack> check) {
        return FabricCompat.requirement(check);
    }
}
