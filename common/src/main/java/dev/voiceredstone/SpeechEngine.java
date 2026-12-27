package dev.voiceredstone;

import com.sun.jna.Function;
import com.sun.jna.Platform;
import com.sun.jna.WString;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.ObjDoubleConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class SpeechEngine {

    static final float SAMPLE_RATE = 16000f;

    private final Model model;
    private final Semaphore slots;
    private final ExecutorService executor;
    private boolean modelClosed;
    private volatile long lastDeniedMillis;
    private final Map<String, String> spoken = new ConcurrentHashMap<>();

    private SpeechEngine(Model model, int maxRecognizers, int threads) {
        this.model = model;
        this.slots = new Semaphore(maxRecognizers);
        AtomicInteger counter = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(threads, runnable -> {
            Thread thread = new Thread(runnable, "VoiceRedstone-Recognizer-" + counter.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
    }

    static SpeechEngine load(VoiceRedstoneConfig config, Path gameDir, Consumer<String> announce) {
        Path dir;
        try {
            Path root = Path.of(config.modelPath);
            if (!root.isAbsolute())
                root = gameDir.resolve(root);
            dir = root.resolve(config.language).normalize();
        } catch (InvalidPathException e) {
            VoiceRedstone.LOGGER.warn("Bad model path: {}", e.getMessage());
            return null;
        }
        boolean downloaded = false;
        if (!Files.isDirectory(dir) && config.downloadModel && config.language.equals("en-us")) {
            try {
                downloadModel(dir);
                downloaded = true;
            } catch (IOException | RuntimeException e) {
                VoiceRedstone.LOGGER.warn("Model download failed: {}", e.toString());
                announce.accept("Voice Redstone: model download failed, keywords off");
            }
        }
        if (!Files.isDirectory(dir)) {
            VoiceRedstone.LOGGER.warn("No Vosk model at {}, keywords off", dir);
            return null;
        }
        try {
            LibVosk.setLogLevel(config.debug ? LogLevel.INFO : LogLevel.WARNINGS);
            String path = VoiceRedstoneConfig.relativeTo(Path.of("").toAbsolutePath(), dir).toString();
            if (Platform.isWindows() && !ascii(path))
                path = shortPath(dir.toAbsolutePath().toString());
            if (Platform.isWindows() && !ascii(path))
                VoiceRedstone.LOGGER.warn("Vosk cannot open {}, use a modelPath with only English letters", path);
            Model model = new Model(path);
            VoiceRedstone.LOGGER.info("Loaded Vosk model from {}", dir);
            if (downloaded)
                announce.accept("Voice Redstone: speech model ready");
            return new SpeechEngine(model, config.maxRecognizers, config.recognizerThreads);
        } catch (IOException e) {
            VoiceRedstone.LOGGER.warn("Could not load Vosk model: {}", e.getMessage());
        } catch (LinkageError e) {
            VoiceRedstone.LOGGER.warn("Vosk does not run on this system: {}", e.toString());
        }
        if (downloaded)
            announce.accept("Voice Redstone: speech model failed to load, keywords off");
        return null;
    }

    private static boolean ascii(String text) {
        return StandardCharsets.US_ASCII.newEncoder().canEncode(text);
    }

    private static String shortPath(String path) {
        char[] buffer = new char[4096];
        int length = Function.getFunction("kernel32", "GetShortPathNameW", Function.ALT_CONVENTION)
                .invokeInt(new Object[] {new WString(path), buffer, buffer.length});
        return length > 0 && length < buffer.length ? new String(buffer, 0, length) : path;
    }

    static void loadNatives() {
        String encoding = System.getProperty("jna.encoding");
        System.setProperty("jna.encoding", "UTF-8");
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            try {
                VoskWords.load();
            } catch (LinkageError e) {
                VoiceRedstone.LOGGER.warn("Keywords cannot be checked against the model: {}", e.toString());
            }
        } catch (LinkageError e) {
            VoiceRedstone.LOGGER.warn("Vosk does not run on this system: {}", e.toString());
        } finally {
            if (encoding == null)
                System.clearProperty("jna.encoding");
            else
                System.setProperty("jna.encoding", encoding);
        }
    }

    Utterance tryStart(String grammar, ObjDoubleConsumer<String> onResult) {
        if (!slots.tryAcquire()) {
            lastDeniedMillis = System.currentTimeMillis();
            return null;
        }
        return new Utterance(this, grammar, onResult);
    }

    Recognizer newRecognizer(String grammar) {
        return new Recognizer(model, SAMPLE_RATE, grammar);
    }

    synchronized boolean knows(String word) {
        if (modelClosed)
            return true;
        try {
            return VoskWords.vosk_model_find_word(model, word) >= 0;
        } catch (LinkageError e) {
            return true;
        }
    }

    boolean contended() {
        return System.currentTimeMillis() - lastDeniedMillis < 2000L;
    }

    String spoken(String keyword) {
        if (spoken.size() > 4096)
            spoken.clear();
        return spoken.computeIfAbsent(keyword, key -> respellPhrase(key, this::knows));
    }

    void releaseSlot() {
        slots.release();
    }

    ExecutorService executor() {
        return executor;
    }

    void close() {
        executor.shutdown();
        try {
            if (executor.awaitTermination(3, TimeUnit.SECONDS)) {
                synchronized (this) {
                    modelClosed = true;
                    model.close();
                }
            } else
                VoiceRedstone.LOGGER.warn("Recognizer threads still busy, not freeing model");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip";
    private static final String MODEL_SHA256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498";


    static void downloadModel(Path dir) throws IOException {
        Path parent = dir.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Path zip = Files.createTempFile(parent, "vosk-model", ".zip");
        Path unpacked = Files.createTempDirectory(parent, "vosk-model");
        try {
            VoiceRedstone.LOGGER.info("Downloading speech model from {}", MODEL_URL);
            HttpURLConnection connection = (HttpURLConnection) URI.create(MODEL_URL).toURL().openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            if (connection.getResponseCode() != 200) {
                connection.disconnect();
                throw new IOException("HTTP " + connection.getResponseCode());
            }
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(connection.getInputStream(), sha); OutputStream out = Files.newOutputStream(zip)) {
                in.transferTo(out);
            }
            String actual = HexFormat.of().formatHex(sha.digest());
            if (!actual.equals(MODEL_SHA256))
                throw new IOException("downloaded file is corrupt (SHA-256 " + actual + ")");
            unzip(zip, unpacked);
            Files.move(unpacked, dir, StandardCopyOption.ATOMIC_MOVE);
            VoiceRedstone.LOGGER.info("Speech model saved to {}", dir);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(zip);
            deleteTree(unpacked);
        }
    }

    private static void unzip(Path zip, Path target) throws IOException {
        Path root = target.normalize();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                String name = entry.getName();
                int slash = name.indexOf('/');
                if (slash < 0 || slash == name.length() - 1)
                    continue;
                Path out = root.resolve(name.substring(slash + 1)).normalize();
                if (!out.startsWith(root))
                    throw new IOException("bad zip entry " + name);
                if (entry.isDirectory())
                    Files.createDirectories(out);
                else {
                    Files.createDirectories(out.getParent());
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir))
            return;
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList())
                Files.deleteIfExists(path);
        }
    }

    static String respellPhrase(String phrase, Predicate<String> knows) {
        StringJoiner words = new StringJoiner(" ");
        for (String word : phrase.split(" ")) {
            String known = respell(word, knows);
            words.add(known == null ? word : known);
        }
        return words.toString();
    }

    static String respell(String word, Predicate<String> knows) {
        if (knows.test(word))
            return word;
        int length = word.length();
        int[] best = new int[length + 1];
        int[] from = new int[length + 1];
        Arrays.fill(best, Integer.MAX_VALUE);
        best[0] = 0;
        for (int end = 1; end <= length; end++) {
            for (int start = 0; start < end; start++) {
                if (best[start] != Integer.MAX_VALUE && best[start] + 1 < best[end]
                        && (end - start >= 2 || isCjk(word.charAt(start)))
                        && knows.test(word.substring(start, end))) {
                    best[end] = best[start] + 1;
                    from[end] = start;
                }
            }
        }
        if (best[length] == Integer.MAX_VALUE)
            return null;
        StringBuilder pieces = new StringBuilder();
        for (int end = length; end > 0; end = from[end])
            pieces.insert(0, (end == length ? "" : " ")).insert(0, word.substring(from[end], end));
        return pieces.toString();
    }

    private static boolean isCjk(char c) {
        Character.UnicodeScript script = Character.UnicodeScript.of(c);
        return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA || script == Character.UnicodeScript.HANGUL;
    }
}
