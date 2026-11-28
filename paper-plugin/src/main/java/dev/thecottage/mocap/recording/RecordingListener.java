package dev.thecottage.mocap.recording;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;

public final class RecordingListener implements Listener {
    private final RecordingManager recordings;

    public RecordingListener(RecordingManager recordings) {
        this.recordings = recordings;
    }

    @EventHandler
    public void onAnimation(PlayerAnimationEvent event) {
        recordings.markCue(event.getPlayer(), "swing");
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        recordings.markCue(event.getPlayer(), "interact:" + event.getAction().name().toLowerCase());
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        recordings.markCue(event.getPlayer(), "block_break");
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        recordings.markCue(event.getPlayer(), "block_place");
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent event) {
        recordings.markCue(event.getPlayer(), "consume");
    }
}
