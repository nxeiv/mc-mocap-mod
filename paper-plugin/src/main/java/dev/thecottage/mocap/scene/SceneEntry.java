package dev.thecottage.mocap.scene;

public record SceneEntry(
        String recording,
        long delayTicks,
        double offsetX,
        double offsetY,
        double offsetZ,
        String skinName
) {
}
