package dev.thecottage.mocap;

import dev.thecottage.mocap.command.MocapCommand;
import dev.thecottage.mocap.playback.PlaybackService;
import dev.thecottage.mocap.recording.RecordingListener;
import dev.thecottage.mocap.recording.RecordingManager;
import dev.thecottage.mocap.scene.SceneRepository;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class CottageMocapPlugin extends JavaPlugin {
    private RecordingManager recordings;
    private PlaybackService playback;
    private SceneRepository scenes;

    @Override
    public void onEnable() {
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

        MocapCommand command = new MocapCommand(this);
        if (getCommand("mocap") == null) {
            getLogger().severe("The /mocap command is missing from plugin.yml.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("mocap").setExecutor(command);
        getCommand("mocap").setTabCompleter(command);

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
