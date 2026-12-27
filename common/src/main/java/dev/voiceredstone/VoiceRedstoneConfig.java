package dev.voiceredstone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Locale;

public final class VoiceRedstoneConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public double fullRangeDb = -20.0;

    static String defaultModelPath = "config/voiceredstone/models";

    public String modelPath = defaultModelPath;

    public String language = "en-us";

    public boolean downloadModel = true;

    public int maxRecognizers = 16;

    public int recognizerThreads = 2;

    public boolean debug = false;

    public static VoiceRedstoneConfig load(Path file) {
        VoiceRedstoneConfig config = read(file);
        if (config == null) {
            VoiceRedstone.LOGGER.error("Using default config");
            return new VoiceRedstoneConfig().validate();
        }
        return config;
    }

    static VoiceRedstoneConfig read(Path file) {
        VoiceRedstoneConfig config = null;
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                config = GSON.fromJson(reader, VoiceRedstoneConfig.class);
            } catch (IOException | JsonParseException e) {
                VoiceRedstone.LOGGER.error("Could not read {}: {}", file, e.getMessage());
                return null;
            }
        }
        if (config == null)
            config = new VoiceRedstoneConfig();
        config.validate();
        config.save(file);
        return config;
    }

    boolean save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
            return true;
        } catch (IOException e) {
            VoiceRedstone.LOGGER.error("Could not write {}: {}", file, e.getMessage());
            return false;
        }
    }

    VoiceRedstoneConfig validate() {
        fullRangeDb = Math.max(-127.0, Math.min(0.0, fullRangeDb));
        if (modelPath == null || modelPath.isBlank() || modelPath.equals("config/opensesame/models")
                || modelPath.equals("plugins/OpenSesame/models"))
            modelPath = defaultModelPath;
        if (language == null || language.isBlank())
            language = "en-us";
        maxRecognizers = Math.max(1, maxRecognizers);
        recognizerThreads = Math.max(1, Math.min(maxRecognizers, recognizerThreads));
        return this;
    }

    static Path relativeTo(Path base, Path path) {
        return path.isAbsolute() && path.getRoot().equals(base.getRoot()) ? base.relativize(path) : path;
    }

    public static String normalize(String text) {
        if (text == null)
            return "";
        return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{M}\\p{N}' ]", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }
}
