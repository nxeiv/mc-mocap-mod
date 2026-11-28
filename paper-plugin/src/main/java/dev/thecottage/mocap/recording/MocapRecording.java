package dev.thecottage.mocap.recording;

import java.time.Instant;
import java.util.List;

public record MocapRecording(
        String name,
        String authorName,
        String authorUuid,
        String worldName,
        Instant createdAt,
        List<FrameData> frames
) {
    public int durationTicks() {
        return frames == null ? 0 : frames.size();
    }
}
