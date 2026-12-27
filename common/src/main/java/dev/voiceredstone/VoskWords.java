package dev.voiceredstone;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import org.vosk.Model;

final class VoskWords {

    static {
        Native.register(VoskWords.class, Platform.isWindows() ? "libvosk" : "vosk");
    }

    private VoskWords() {
    }

    static void load() {
    }

    static native int vosk_model_find_word(Model model, String word);
}
