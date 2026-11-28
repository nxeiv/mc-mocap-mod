package dev.thecottage.mocap;

import dev.thecottage.mocap.command.MocapCommand;
import dev.thecottage.mocap.playback.PlaybackService;
import dev.thecottage.mocap.recording.RecordingListener;
import dev.thecottage.mocap.recording.RecordingManager;
import dev.thecottage.mocap.scene.SceneRepository;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

import java.util.List;

public final class CottageMocapPlugin extends JavaPlugin {
    private RecordingManager recordings;
    private PlaybackService playback;
    private SceneRepository scenes;
    private long enabledAtMillis;

    @Override
    public void onEnable() {
        enabledAtMillis = System.currentTimeMillis();
        saveDefaultConfig();

        if (Bukkit.getPluginManager().getPlugin("FancyNpcs") == null) {
            getLogger().severe("FancyNpcs is required. Install a Paper 26.3-compatible FancyNpcs release.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        this.recordings = new RecordingManager(this);
        this.playback = new PlaybackService(this);
        this.scenes = new SceneRepository(this);

        getServer().getPluginManager().registerEvents(new RecordingListener(recordings), this);

        registerPermissions();
        registerCommand("mocap", "Record, replay, and manage cinematic performances",
                List.of("cottage-mocap", "cmocap"), new MocapCommand(this));

        getLogger().info("CottageMocap enabled. Recordings are sampled at " +
                getConfig().getInt("recording.sample-interval-ticks", 1) + " tick(s).");
    }

    @Override
    public void onDisable() {
        if (recordings != null) {
            recordings.shutdown();
        }
        if (playback != null) {
            playback.stopAll();
        }
    }

    private void registerPermissions() {
        for (String node : List.of(
                "cottage.mocap.use",
                "cottage.mocap.record",
                "cottage.mocap.play",
                "cottage.mocap.manage",
                "cottage.mocap.admin"
        )) {
            if (getServer().getPluginManager().getPermission(node) == null) {
                getServer().getPluginManager().addPermission(new Permission(node, PermissionDefault.OP));
            }
        }
    }

    public long enabledAtMillis() {
        return enabledAtMillis;
    }

    public RecordingManager recordings() {
        return recordings;
    }

    public PlaybackService playback() {
        return playback;
    }

    public SceneRepository scenes() {
        return scenes;
    }
}
