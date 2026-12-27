package dev.voiceredstone;

import com.mojang.brigadier.tree.LiteralCommandNode;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockReceiveGameEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Path;
import java.util.Optional;

public final class VoiceRedstonePaper extends JavaPlugin implements Platform, Listener {

    @Override
    public void onEnable() {
        VoiceRedstone.moveLegacyFolder(getDataFolder().toPath().resolveSibling("OpenSesame"), getDataFolder().toPath());
        Path models = getDataFolder().toPath().toAbsolutePath().resolve("models");
        VoiceRedstoneConfig.defaultModelPath =
                VoiceRedstoneConfig.relativeTo(gameDir(), models).toString().replace('\\', '/');
        VoiceRedstone.init(this, getDataFolder().toPath().resolve("config.json"));

        BukkitVoicechatService voicechat = getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (voicechat == null) {
            getSLF4JLogger().error("Simple Voice Chat missing, disabling");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        voicechat.registerPlugin(new VoiceRedstonePlugin());

        getServer().getPluginManager().registerEvents(this, this);
        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register(paperNode(VoiceRedstoneCommand.build().build())));

        MinecraftServer server = ((CraftServer) getServer()).getServer();
        getServer().getScheduler().runTask(this, () -> VoiceRedstone.start(server));
        getServer().getScheduler().runTaskTimer(this, VoiceRedstone::tick, 1, 1);
    }

    @Override
    public void onDisable() {
        VoiceRedstone.stop();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static LiteralCommandNode<io.papermc.paper.command.brigadier.CommandSourceStack> paperNode(
            LiteralCommandNode<CommandSourceStack> node) {
        return (LiteralCommandNode) node;
    }

    @Override
    public Path gameDir() {
        return Path.of("").toAbsolutePath();
    }

    @Override
    public boolean isAdmin(CommandSourceStack source) {
        return source.getBukkitSender().hasPermission("voiceredstone.admin");
    }

    @Override
    public boolean canEdit(CommandSourceStack source) {
        return source.getBukkitSender().hasPermission("voiceredstone.edit");
    }


    @EventHandler(ignoreCancelled = true)
    public void onReceiveGameEvent(BlockReceiveGameEvent event) {
        Block block = event.getBlock();
        if (SensorKeywords.isBound(level(block), pos(block)))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityStep(EntityInteractEvent event) {
        Block block = event.getBlock();
        if (SensorKeywords.isBound(level(block), pos(block)))
            event.setCancelled(true);
    }


    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() == Action.PHYSICAL && block != null && SensorKeywords.isBound(level(block), pos(block))) {
            event.setCancelled(true);
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null
                || event.useInteractedBlock() == Event.Result.DENY || event.getPlayer().getGameMode() == GameMode.SPECTATOR
                || !(level(block).getBlockEntity(pos(block)) instanceof SculkSensorBlockEntity sensor)) {
            return;
        }
        if (event.getHand() == EquipmentSlot.OFF_HAND
                && event.getPlayer().getInventory().getItemInMainHand().getType() == Material.ECHO_SHARD) {
            event.setCancelled(true);
            return;
        }
        if (event.getItem() == null || event.getItem().getType() != Material.ECHO_SHARD)
            return;
        event.setCancelled(true);
        KeywordMenu.open(((CraftPlayer) event.getPlayer()).getHandle(), sensor, null);
    }

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        if (!event.getIdentifier().namespace().equals(VoiceRedstone.MOD_ID)
                || !(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return;
        }
        BinaryTagHolder tag = event.getTag();
        if (tag == null)
            return;
        try {
            KeywordMenu.handle(((CraftPlayer) connection.getPlayer()).getHandle(),
                    Identifier.fromNamespaceAndPath(VoiceRedstone.MOD_ID, event.getIdentifier().value()),
                    Optional.of(TagParser.parseCompoundFully(tag.string())));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
        }
    }


    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (unbreakable(event.getBlock())) {
            event.setCancelled(true);
            Compat.overlay(((CraftPlayer) event.getPlayer()).getHandle(),
                    Component.literal("This sculk sensor is unbreakable"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.SCULK_SENSOR && block.getType() != Material.CALIBRATED_SCULK_SENSOR)
            return;
        net.minecraft.server.level.ServerPlayer player = ((CraftPlayer) event.getPlayer()).getHandle();
        getServer().getScheduler().runTask(this, () -> SensorKeywords.stripUnlessAdmin(level(block), pos(block), player));
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(VoiceRedstonePaper::unbreakable);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(VoiceRedstonePaper::unbreakable);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (unbreakable(event.getBlock()))
            event.setCancelled(true);
    }

    private static boolean unbreakable(Block block) {
        ServerLevel level = level(block);
        BlockPos pos = pos(block);
        return SensorKeywords.isUnbreakable(level, pos, level.getBlockState(pos));
    }

    private static ServerLevel level(Block block) {
        return ((CraftWorld) block.getWorld()).getHandle();
    }

    private static BlockPos pos(Block block) {
        return new BlockPos(block.getX(), block.getY(), block.getZ());
    }
}
