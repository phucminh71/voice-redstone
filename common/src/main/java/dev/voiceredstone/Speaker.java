package dev.voiceredstone;

import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import dev.voiceredstone.audio.Resampler48To16;

import java.util.Set;
import java.util.UUID;

final class Speaker {

    final UUID uuid;
    volatile Set<String> nearKeywords = Set.of();

    private final Resampler48To16 resampler = new Resampler48To16();
    private OpusDecoder decoder;
    private Utterance utterance;
    private Set<String> listening = Set.of();
    private int hangover;
    private long retryMillis;
    private long startedMillis;
    private long lastPacketMillis;
    private boolean closed;

    Speaker(UUID uuid) {
        this.uuid = uuid;
    }

    synchronized short[] decode(VoicechatApi api, byte[] opus) {
        if (closed)
            return null;
        if (decoder == null)
            decoder = api.createDecoder();
        lastPacketMillis = System.currentTimeMillis();
        return decoder.decode(opus);
    }

    synchronized void feed(short[] pcm48, double db, VoiceManager manager) {
        if (closed)
            return;
        if (db >= -60.0)
            hangover = 40;
        else if (hangover > 0)
            hangover--;
        if (hangover == 0) {
            endUtterance();
            return;
        }
        SpeechEngine engine = manager.engine();
        if (engine == null)
            return;
        Set<String> keywords = nearKeywords;
        if (keywords.isEmpty()) {
            if (utterance != null) {
                utterance.finish();
                utterance = null;
            }
            return;
        }
        if (utterance != null && lastPacketMillis - startedMillis > 10_000L && engine.contended()) {
            utterance.finish();
            utterance = null;
            retryMillis = lastPacketMillis + 5000L;
            manager.debug("Pausing recognition for {} so others get a turn", uuid);
        }
        if ((utterance == null || !listening.containsAll(keywords)) && lastPacketMillis >= retryMillis) {
            Utterance next = engine.tryStart(PhraseMatcher.grammarJson(keywords),
                    (json, peakDb) -> manager.onRecognized(uuid, json, peakDb));
            if (next == null) {
                retryMillis = lastPacketMillis + 1000L;
                manager.debug("All recognizers busy, skipping {}", uuid);
            } else {
                if (utterance != null)
                    utterance.finish();
                utterance = next;
                listening = keywords;
                startedMillis = lastPacketMillis;
                resampler.reset();
                manager.debug("Recognition started for {}", uuid);
            }
        }
        if (utterance != null)
            utterance.accept(resampler.process(pcm48), db);
    }

    synchronized void endUtterance() {
        hangover = 0;
        retryMillis = 0;
        if (utterance != null) {
            utterance.finish();
            utterance = null;
        }
    }

    synchronized void endIfStale(long nowMillis) {
        if ((utterance != null || retryMillis != 0) && nowMillis - lastPacketMillis > 1000L)
            endUtterance();
    }

    synchronized void close() {
        endUtterance();
        closed = true;
        if (decoder != null) {
            decoder.close();
            decoder = null;
        }
    }
}
