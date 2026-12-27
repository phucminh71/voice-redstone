package dev.voiceredstone;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundClearDialogPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CustomAll;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.NumberRangeInput;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

public final class KeywordMenu {

    private static final int WIDTH = 250;
    private static final int HALF_WIDTH = 150;

    private static final int MENU_TICKS = 6000;
    private static final int CLICKS_PER_SECOND = 20;
    private static final int MAX_TYPED = 1024;

    private static final Map<ServerPlayer, Opened> OPENED = new WeakHashMap<>();
    private static final Map<ServerPlayer, int[]> CLICKS = new WeakHashMap<>();

    private record Opened(GlobalPos pos, SculkSensorBlockEntity sensor, int tick) {
    }

    private KeywordMenu() {
    }

    static void open(ServerPlayer player, SculkSensorBlockEntity sensor, Component status) {
        OPENED.remove(player);
        if (!VoiceRedstoneCommand.canEdit(player)) {
            player.connection.send(ClientboundClearDialogPacket.INSTANCE);
            Compat.overlay(player, error("You cannot edit keywords"));
            return;
        }
        OPENED.put(player, new Opened(GlobalPos.of(player.level().dimension(), sensor.getBlockPos()), sensor,
                player.level().getServer().getTickCount()));
        Map<String, Integer> keywords = SensorKeywords.get(sensor);
        List<DialogBody> body = new ArrayList<>();
        if (status != null)
            body.add(new PlainMessage(status, WIDTH));
        body.add(header(sensor));
        if (keywords.isEmpty())
            body.add(new PlainMessage(hint("No keywords: reacts to every vibration"), WIDTH));
        Component title = Component.literal("Sculk sensor keywords");

        int columns = keywords.size() > 4 ? 2 : 1;
        int width = columns == 2 ? HALF_WIDTH : WIDTH;
        List<ActionButton> buttons = new ArrayList<>();
        keywords.forEach((keyword, strength) -> buttons.add(button(entry(keyword, strength),
                Component.literal("Click to edit. Fires at strength " + strength + " (redstone and comparator)"),
                "edit", sensor, keyword, width)));
        buttons.add(button(Component.literal("+ Add keyword"), Component.literal("The sensor then fires only when "
                        + "someone nearby says one of its keywords, at that keyword's strength (1-15). "
                        + "Spaces and capitals don't matter."), "edit", sensor, "", width));
        if (VoiceRedstoneCommand.isAdmin(player)) {
            boolean unbreakable = SensorKeywords.isUnbreakable(player.level(), sensor.getBlockPos(),
                    sensor.getBlockState());
            buttons.add(button(Component.literal("Unbreakable: " + (unbreakable ? "On" : "Off")),
                    Component.literal("Operators only. When on, no player, explosion or mob can break this sensor"),
                    "unbreakable", sensor, "", width));
        }
        ActionButton done = button("Done", "close", sensor, "", HALF_WIDTH);
        show(player, new MultiActionDialog(common(title, body, List.of(), DialogAction.NONE), buttons,
                Optional.of(done), columns));
    }

    private static DialogBody header(SculkSensorBlockEntity sensor) {
        boolean calibrated = sensor.getBlockState().is(Blocks.CALIBRATED_SCULK_SENSOR);
        String text = (calibrated ? "Calibrated sculk sensor" : "Sculk sensor")
                + " · hears " + sensor.getVibrationUser().getListenerRadius() + " blocks";
        return Compat.itemBody(calibrated ? Items.CALIBRATED_SCULK_SENSOR : Items.SCULK_SENSOR,
                Optional.of(new PlainMessage(Component.literal(text), WIDTH - 30)), false, true, 16, 16);
    }

    private static Component entry(String keyword, int strength) {
        return Component.literal(keyword).append(hint(" · " + strength));
    }

    private static void openEditor(ServerPlayer player, SculkSensorBlockEntity sensor, String old, String text,
                                   int strength, Component error) {
        List<DialogBody> body = new ArrayList<>();
        if (error != null)
            body.add(new PlainMessage(error, WIDTH));
        body.add(new PlainMessage(hint("Spaces and capitals don't matter."), WIDTH));
        String note = old.isEmpty() ? "" : VoiceRedstoneCommand.hearingNote(old).trim();
        if (!note.isEmpty())
            body.add(new PlainMessage(hint("\"" + old + "\" " + note), WIDTH));
        List<Input> inputs = List.of(
                new Input("keyword", new TextInput(WIDTH, Component.literal("Keyword"), true, text,
                        Math.max(SensorKeywords.MAX_LENGTH, text.length()), Optional.empty())),
                new Input("strength", new NumberRangeInput(WIDTH, Component.literal("Signal strength"),
                        "options.generic_value", new NumberRangeInput.RangeInfo(1, SensorKeywords.MAX_STRENGTH,
                        Optional.of((float) strength), Optional.of(1f)))));
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("Save", "save", sensor, old));
        if (!old.isEmpty())
            buttons.add(button("Remove", "remove", sensor, old));
        Component title = Component.literal(old.isEmpty() ? "Add keyword" : "Edit keyword");
        show(player, new MultiActionDialog(common(title, body, inputs, DialogAction.NONE), buttons,
                Optional.of(button("Back", "menu", sensor, old)), 2));
    }

    public static void handle(ServerPlayer player, Identifier id, Optional<Tag> payload) {
        if (!id.getNamespace().equals(VoiceRedstone.MOD_ID) || !(payload.orElse(null) instanceof CompoundTag tag))
            return;
        if (tooFast(player))
            return;
        BlockPos pos = new BlockPos(tag.getIntOr("x", 0), tag.getIntOr("y", 0), tag.getIntOr("z", 0));
        Opened opened = OPENED.get(player);
        String rawOld = tag.getStringOr("old", "");
        if (id.getPath().equals("close") || player.isSpectator() || !player.isWithinBlockInteractionRange(pos, 1.0)
                || opened == null || !opened.pos().equals(GlobalPos.of(player.level().dimension(), pos))
                || player.level().getBlockEntity(pos) != opened.sensor()
                || player.level().getServer().getTickCount() - opened.tick() > MENU_TICKS
                || rawOld.length() > MAX_TYPED) {
            OPENED.remove(player);
            player.connection.send(ClientboundClearDialogPacket.INSTANCE);
            return;
        }
        SculkSensorBlockEntity sensor = opened.sensor();
        String old = VoiceRedstoneConfig.normalize(rawOld);
        if (!VoiceRedstoneCommand.canEdit(player)) {
            open(player, sensor, error("You cannot edit keywords"));
            return;
        }
        if (!old.isEmpty() && !SensorKeywords.get(sensor).containsKey(old)) {
            open(player, sensor, error("That keyword is already gone"));
            return;
        }
        switch (id.getPath()) {
            case "menu" -> open(player, sensor, null);
            case "edit" -> openEditor(player, sensor, old, old,
                    SensorKeywords.get(sensor).getOrDefault(old, SensorKeywords.MAX_STRENGTH), null);
            case "save" -> save(player, sensor, old, tag);
            case "remove" -> confirmRemove(player, sensor, old);
            case "remove_confirmed" -> {
                if (SensorKeywords.remove(sensor, old))
                    log(player, sensor, "removed \"" + old + "\"");
                open(player, sensor, success("Removed \"" + old + "\""));
            }
            case "unbreakable" -> {
                if (!VoiceRedstoneCommand.isAdmin(player)) {
                    open(player, sensor, error("Only operators can make sensors unbreakable"));
                    return;
                }
                boolean unbreakable = !SensorKeywords.isUnbreakable(player.level(), pos, sensor.getBlockState());
                SensorKeywords.setUnbreakable(sensor, unbreakable);
                log(player, sensor, unbreakable ? "unbreakable" : "breakable");
                open(player, sensor, success(unbreakable ? "Now unbreakable" : "Can be broken again"));
            }
            default -> {
            }
        }
    }

    private static void save(ServerPlayer player, SculkSensorBlockEntity sensor, String old, CompoundTag tag) {
        String typed = tag.getStringOr("keyword", "");
        if (typed.length() > MAX_TYPED)
            typed = "";
        String keyword = VoiceRedstoneConfig.normalize(typed);
        int strength = Math.clamp(Math.round(tag.getFloatOr("strength", SensorKeywords.MAX_STRENGTH)),
                1, SensorKeywords.MAX_STRENGTH);
        String problem = keyword.isEmpty() ? "Keyword must contain letters or digits"
                : VoiceRedstoneCommand.problem(sensor, old, keyword);
        if (problem != null) {
            openEditor(player, sensor, old, typed, strength, error(problem));
            return;
        }
        if (!old.isEmpty() && !SensorKeywords.sameIgnoringSpaces(old, keyword))
            SensorKeywords.remove(sensor, old);
        SensorKeywords.add(sensor, keyword, strength);
        log(player, sensor, "\"" + keyword + "\" -> strength " + strength);
        open(player, sensor, success("Saved \"" + keyword + "\" · " + strength
                + VoiceRedstoneCommand.hearingNote(keyword)));
    }

    private static boolean tooFast(ServerPlayer player) {
        int second = player.level().getServer().getTickCount() / 20;
        int[] window = CLICKS.computeIfAbsent(player, key -> new int[2]);
        if (window[0] != second) {
            window[0] = second;
            window[1] = 0;
        }
        return ++window[1] > CLICKS_PER_SECOND;
    }

    private static void confirmRemove(ServerPlayer player, SculkSensorBlockEntity sensor, String old) {
        List<DialogBody> body = List.of(header(sensor));
        show(player, new ConfirmationDialog(
                common(Component.literal("Remove \"" + old + "\"?"), body, List.of(), DialogAction.NONE),
                button("Yes, remove", "remove_confirmed", sensor, old, HALF_WIDTH),
                button("No", "edit", sensor, old, HALF_WIDTH)));
    }

    private static CommonDialogData common(Component title, List<DialogBody> body, List<Input> inputs,
                                           DialogAction afterAction) {
        return new CommonDialogData(title, Optional.empty(), true, false, afterAction, body, inputs);
    }

    private static ActionButton button(String label, String action, SculkSensorBlockEntity sensor, String old) {
        return button(label, action, sensor, old, WIDTH);
    }

    private static ActionButton button(String label, String action, SculkSensorBlockEntity sensor, String old,
                                       int width) {
        return button(Component.literal(label), null, action, sensor, old, width);
    }

    private static ActionButton button(Component label, Component tooltip, String action,
                                       SculkSensorBlockEntity sensor, String old, int width) {
        CompoundTag tag = new CompoundTag();
        BlockPos pos = sensor.getBlockPos();
        tag.putInt("x", pos.getX());
        tag.putInt("y", pos.getY());
        tag.putInt("z", pos.getZ());
        tag.putString("old", old);
        return new ActionButton(new CommonButtonData(label, Optional.ofNullable(tooltip), width),
                Optional.of(new CustomAll(Identifier.fromNamespaceAndPath(VoiceRedstone.MOD_ID, action), Optional.of(tag))));
    }

    private static Component error(String text) {
        return Component.literal(text).withStyle(ChatFormatting.RED);
    }

    private static Component success(String text) {
        return Component.literal(text).withStyle(ChatFormatting.DARK_GREEN);
    }

    private static Component hint(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    private static void show(ServerPlayer player, Dialog dialog) {
        player.openDialog(Holder.direct(dialog));
    }

    private static void log(ServerPlayer player, SculkSensorBlockEntity sensor, String change) {
        VoiceRedstone.LOGGER.info("{} edited sensor at {}: {}", player.getName().getString(),
                sensor.getBlockPos().toShortString(), change);
    }
}
