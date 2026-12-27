package dev.voiceredstone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class SensorKeywords {

    static final int MAX_STRENGTH = 15;
    static final int MAX_LENGTH = 64;
    static final int MAX_KEYWORDS = 32;
    static final int MAX_LISTENED = 64;
    private static final String KEYWORDS = "keywords";
    private static final String UNBREAKABLE = "unbreakable";
    private static final String LEGACY_ID = "opensesame";
    private static final CompoundTag HAS_KEYWORDS = probe(VoiceRedstone.MOD_ID, KEYWORDS, new CompoundTag());
    private static final CompoundTag IS_UNBREAKABLE = probe(VoiceRedstone.MOD_ID, UNBREAKABLE, ByteTag.valueOf(true));
    private static final CompoundTag HAD_KEYWORDS = probe(LEGACY_ID, KEYWORDS, new CompoundTag());
    private static final CompoundTag WAS_UNBREAKABLE = probe(LEGACY_ID, UNBREAKABLE, ByteTag.valueOf(true));

    private SensorKeywords() {
    }

    record Bound(SculkSensorBlockEntity sensor, Map<String, Integer> keywords) {
    }

    public static boolean isBound(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof SculkSensorBlockEntity sensor && (matches(sensor, HAS_KEYWORDS) || matches(sensor, HAD_KEYWORDS));
    }

    private static CompoundTag probe(String id, String key, Tag value) {
        CompoundTag ours = new CompoundTag();
        ours.put(key, value);
        CompoundTag tag = new CompoundTag();
        tag.put(id, ours);
        return tag;
    }

    private static boolean matches(BlockEntity sensor, CompoundTag probe) {
        CustomData data = sensor.components().get(DataComponents.CUSTOM_DATA);
        return data != null && data.matchedBy(probe);
    }

    static Map<String, Integer> get(BlockEntity sensor) {
        Map<String, Integer> keywords = new TreeMap<>();
        CompoundTag stored = keywordsTag(customTag(sensor));
        for (String key : stored.keySet()) {
            String keyword = VoiceRedstoneConfig.normalize(key);
            if (keywords.size() >= MAX_KEYWORDS)
                break;
            if (!keyword.isEmpty() && keyword.length() <= 4 * MAX_LENGTH)
                keywords.put(keyword, Math.clamp(stored.getIntOr(key, MAX_STRENGTH), 1, MAX_STRENGTH));
        }
        return keywords;
    }

    static void add(SculkSensorBlockEntity sensor, String keyword, int strength) {
        CompoundTag tag = customTag(sensor);
        CompoundTag ours = tag.getCompoundOrEmpty(VoiceRedstone.MOD_ID);
        CompoundTag keywords = keywordsTag(tag);
        keywords.keySet().removeIf(key -> sameIgnoringSpaces(key, keyword));
        keywords.putInt(keyword, strength);
        ours.put(KEYWORDS, keywords);
        tag.put(VoiceRedstone.MOD_ID, ours);
        store(sensor, tag);
    }

    static boolean remove(SculkSensorBlockEntity sensor, String keyword) {
        CompoundTag tag = customTag(sensor);
        CompoundTag keywords = keywordsTag(tag);
        String stored = keywords.keySet().stream()
                .filter(key -> sameIgnoringSpaces(key, keyword)).findFirst().orElse(null);
        if (stored == null)
            return false;
        keywords.remove(stored);
        if (keywords.isEmpty())
            removeOurs(tag, KEYWORDS);
        store(sensor, tag);
        return true;
    }

    static boolean clear(SculkSensorBlockEntity sensor) {
        if (get(sensor).isEmpty())
            return false;
        CompoundTag tag = customTag(sensor);
        removeOurs(tag, KEYWORDS);
        store(sensor, tag);
        return true;
    }

    public static void stripUnlessAdmin(ServerLevel level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof SculkSensorBlockEntity sensor)
                || player instanceof ServerPlayer serverPlayer && VoiceRedstoneCommand.isAdmin(serverPlayer))
            return;
        CompoundTag tag = customTag(sensor);
        if (tag.contains(VoiceRedstone.MOD_ID)) {
            tag.remove(VoiceRedstone.MOD_ID);
            store(sensor, tag);
        }
    }

    public static boolean isUnbreakable(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof SculkSensorBlock && level.getBlockEntity(pos) instanceof SculkSensorBlockEntity
                sensor && (matches(sensor, IS_UNBREAKABLE) || matches(sensor, WAS_UNBREAKABLE));
    }

    static void setUnbreakable(SculkSensorBlockEntity sensor, boolean unbreakable) {
        CompoundTag tag = customTag(sensor);
        if (unbreakable) {
            CompoundTag ours = tag.getCompoundOrEmpty(VoiceRedstone.MOD_ID);
            ours.putBoolean(UNBREAKABLE, true);
            tag.put(VoiceRedstone.MOD_ID, ours);
        } else
            removeOurs(tag, UNBREAKABLE);
        store(sensor, tag);
    }

    private static void removeOurs(CompoundTag customTag, String key) {
        CompoundTag ours = customTag.getCompoundOrEmpty(VoiceRedstone.MOD_ID);
        ours.remove(key);
        if (ours.isEmpty())
            customTag.remove(VoiceRedstone.MOD_ID);
    }

    static boolean sameIgnoringSpaces(String storedKey, String keyword) {
        return VoiceRedstoneConfig.normalize(storedKey).replace(" ", "").equals(keyword.replace(" ", ""));
    }

    private static CompoundTag keywordsTag(CompoundTag customTag) {
        return customTag.getCompoundOrEmpty(VoiceRedstone.MOD_ID).getCompoundOrEmpty(KEYWORDS);
    }

    private static CompoundTag customTag(BlockEntity sensor) {
        CustomData data = sensor.components().get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        if (tag.contains(LEGACY_ID)) {
            CompoundTag legacy = tag.getCompoundOrEmpty(LEGACY_ID);
            tag.remove(LEGACY_ID);
            if (!tag.contains(VoiceRedstone.MOD_ID))
                tag.put(VoiceRedstone.MOD_ID, legacy);
        }
        return tag;
    }

    private static void store(BlockEntity sensor, CompoundTag tag) {
        sensor.setComponents(DataComponentMap.builder()
                .addAll(sensor.components())
                .set(DataComponents.CUSTOM_DATA, tag.isEmpty() ? null : CustomData.of(tag))
                .build());
        sensor.setChanged();
    }

    static List<Bound> near(ServerLevel level, Vec3 center, int radius) {
        List<Bound> found = new ArrayList<>();
        int minX = Mth.floor(center.x - radius) >> 4;
        int maxX = Mth.floor(center.x + radius) >> 4;
        int minZ = Mth.floor(center.z - radius) >> 4;
        int maxZ = Mth.floor(center.z + radius) >> 4;
        double radiusSqr = (double) radius * radius;
        for (int chunkX = minX; chunkX <= maxX; chunkX++) {
            for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null)
                    continue;
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    if (blockEntity instanceof SculkSensorBlockEntity sensor && !sensor.isRemoved()
                            && sensor.getBlockPos().distToCenterSqr(center) <= radiusSqr && (matches(sensor, HAS_KEYWORDS) || matches(sensor, HAD_KEYWORDS))) {
                        Map<String, Integer> keywords = get(sensor);
                        if (!keywords.isEmpty())
                            found.add(new Bound(sensor, keywords));
                    }
                }
            }
        }
        return found;
    }

    static Set<String> keywordsNear(ServerPlayer player) {
        Set<String> keywords = new HashSet<>();
        List<Bound> bounds = near(player.level(), player.position(), 16);
        bounds.sort(Comparator.comparingDouble(bound -> bound.sensor().getBlockPos().distToCenterSqr(player.position())));
        for (Bound bound : bounds) {
            for (String keyword : bound.keywords().keySet()) {
                if (keywords.size() >= MAX_LISTENED)
                    return keywords;
                keywords.add(keyword);
            }
        }
        return keywords;
    }

    private static boolean muffled(ServerLevel level, Vec3 mouth, BlockPos sensor) {
        Vec3 from = Vec3.atCenterOf(BlockPos.containing(mouth));
        Vec3 to = Vec3.atCenterOf(sensor);
        for (Direction direction : Direction.values()) {
            ClipBlockStateContext line = new ClipBlockStateContext(from.relative(direction, 1.0E-5), to,
                    state -> state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS));
            if (level.isBlockInLine(line).getType() != HitResult.Type.BLOCK)
                return false;
        }
        return true;
    }

    static void trigger(ServerPlayer player, String text, double db, VoiceManager manager) {
        ServerLevel level = player.level();
        int voiceRadius = VoiceRedstone.radius(db);
        for (Bound bound : near(level, player.position(), voiceRadius)) {
            Set<String> heard = new PhraseMatcher(bound.keywords().keySet()).match(text);
            String said = null;
            int strength = 0;
            for (Map.Entry<String, Integer> entry : bound.keywords().entrySet()) {
                if (heard.contains(entry.getKey()) && entry.getValue() > strength) {
                    said = entry.getKey();
                    strength = entry.getValue();
                }
            }
            if (said == null)
                continue;
            SculkSensorBlockEntity sensor = bound.sensor();
            BlockPos pos = sensor.getBlockPos();
            BlockState state = sensor.getBlockState();
            if (!(state.getBlock() instanceof SculkSensorBlock block))
                continue;
            int listenerRadius = sensor.getVibrationUser().getListenerRadius();
            float distance = (float) Math.sqrt(pos.distToCenterSqr(player.position()));
            if (distance > listenerRadius || !SculkSensorBlock.canActivate(state)
                    || muffled(level, player.getEyePosition(), pos))
                continue;
            sensor.setLastVibrationFrequency(strength);
            block.activate(player, level, pos, state, strength, strength);
            manager.debug("Keyword \"{}\" from {} ({} dB, reach {}, {} blocks) fired sensor at {} with strength {}",
                    said, player.getName().getString(), Math.round(db), voiceRadius, Math.round(distance),
                    pos.toShortString(), strength);
        }
    }
}
