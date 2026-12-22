package com.despertadorflash;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.LinkedHashMap;

/** One PCM stream followed by its raw YAMNet windows. Never use the expected label as an input. */
public final class QuickReplay {
    public static void main(String[] args) throws Exception {
        var reader = new BufferedReader(new InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            var samples = ByteBuffer.wrap(Base64.getDecoder().decode(line)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            var peaks = new ArrayList<Long>();
            var checks = new EnumMap<SoundCheck.Target,SoundCheck>(SoundCheck.Target.class);
            for (var target : SoundCheck.Target.values()) checks.put(target, new SoundCheck(target));
            var block = new float[SoundAudioCapturePolicy.BLOCK_SAMPLES];
            for (long at = 0; samples.remaining() >= block.length; at += SoundAudioCapturePolicy.blockDurationMs()) {
                samples.get(block);
                int offset = SoundPeak.offsetMs(block);
                if (offset >= 0) peaks.add(at + offset);
            }
            while (!(line = reader.readLine()).isEmpty()) {
                String[] fields = line.split("\t");
                long at = Long.parseLong(fields[0]);
                var raw = new LinkedHashMap<String,Float>();
                for (int i = 1; i < fields.length; i += 2) raw.put(fields[i], Float.parseFloat(fields[i+1]));
                if (raw.size() != 521) throw new IllegalArgumentException("Missing YAMNet scores");
                boolean onset = peaks.stream().anyMatch(peak -> SoundPeak.inside(at, peak));
                for (var check : checks.values()) check.observe(raw, at, onset);
            }
            var accepted = new ArrayList<String>();
            for (var entry : checks.entrySet()) if (entry.getValue().matched()) accepted.add(entry.getKey().name());
            System.out.println(String.join(",", accepted));
        }
    }
}
