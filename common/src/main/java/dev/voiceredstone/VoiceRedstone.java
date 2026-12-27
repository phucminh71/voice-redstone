package dev.voiceredstone;

import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class VoiceRedstone {

    public static final String MOD_ID = "voiceredstone";
    public static final Logger LOGGER = LoggerFactory.getLogger("VoiceRedstone");

    public static final int[] RADII = {2, 4, 8, 16};

    private static Platform platform;
    private static Path configFile;
    private static volatile VoiceRedstoneConfig config;
    private static volatile VoiceManager voice;

    private VoiceRedstone() {
    }

    public static void init(Platform platform, Path configFile) {
        VoiceRedstone.platform = platform;
        VoiceRedstone.configFile = configFile;
        config = VoiceRedstoneConfig.load(configFile);
        SpeechEngine.loadNatives();
    }

    public static void moveLegacyFolder(Path legacy, Path current) {
        try {
            if (!Files.isDirectory(legacy))
                return;
            if (Files.isDirectory(current)) {
                try (var entries = Files.list(current)) {
                    if (entries.findAny().isPresent())
                        return;
                }
                Files.delete(current);
            }
            Files.move(legacy, current);
            LOGGER.info("Moved {} to {}", legacy, current);
        } catch (IOException e) {
            LOGGER.warn("Could not move {} to {}: {}", legacy, current, e.getMessage());
        }
    }

    public static void start(MinecraftServer server) {
        VoiceManager manager = new VoiceManager(server, config);
        voice = manager;
        manager.loadSpeechAsync();
    }

    public static void tick() {
        VoiceManager manager = voice;
        if (manager != null)
            manager.tick();
    }

    public static void stop() {
        VoiceManager manager = voice;
        voice = null;
        if (manager != null)
            manager.shutdown();
    }

    static void applyConfig(MinecraftServer server, VoiceRedstoneConfig next) {
        config = next;
        VoiceManager old = voice;
        start(server);
        if (old != null) {
            Thread stopper = new Thread(old::shutdown, "VoiceRedstone-Shutdown");
            stopper.setDaemon(true);
            stopper.start();
        }
    }

    static Path configFile() {
        return configFile;
    }

    public static int rangeStep(double db, double fullRangeDb) {
        int stepsDown = (int) Math.ceil((fullRangeDb - db) / 6.0);
        return Math.max(0, RADII.length - 1 - Math.max(0, stepsDown));
    }

    public static int radius(double db) {
        return RADII[rangeStep(db, config.fullRangeDb)];
    }

    public static VoiceRedstoneConfig config() {
        return config;
    }

    static VoiceManager voice() {
        return voice;
    }

    static Platform platform() {
        return platform;
    }
}
