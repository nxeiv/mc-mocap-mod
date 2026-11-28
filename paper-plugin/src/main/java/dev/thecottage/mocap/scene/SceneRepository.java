package dev.thecottage.mocap.scene;

import dev.thecottage.mocap.CottageMocapPlugin;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public final class SceneRepository {
    private final File directory;

    public SceneRepository(CottageMocapPlugin plugin) {
        String folder = plugin.getConfig().getString("storage.scenes-folder", "scenes");
        this.directory = new File(plugin.getDataFolder(), folder);
        if (!directory.exists()) {
            directory.mkdirs();
        }
    }

    public boolean create(String name) throws IOException {
        if (!safe(name) || file(name).exists()) {
            return false;
        }
        save(new SceneData(name, new ArrayList<>()));
        return true;
    }

    public Optional<SceneData> load(String name) {
        if (!safe(name) || !file(name).isFile()) {
            return Optional.empty();
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file(name));
        int count = yaml.getInt("entry-count", 0);
        List<SceneEntry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String path = "entries." + i;
            String recording = yaml.getString(path + ".recording");
            if (recording == null || recording.isBlank()) {
                continue;
            }
            entries.add(new SceneEntry(
                    recording,
                    yaml.getLong(path + ".delay-ticks", 0L),
                    yaml.getDouble(path + ".offset-x", 0.0),
                    yaml.getDouble(path + ".offset-y", 0.0),
                    yaml.getDouble(path + ".offset-z", 0.0),
                    yaml.getString(path + ".skin", "")
            ));
        }
        return Optional.of(new SceneData(name, List.copyOf(entries)));
    }

    public void save(SceneData scene) throws IOException {
        if (!safe(scene.name())) {
            throw new IOException("Invalid scene name.");
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("name", scene.name());
        yaml.set("entry-count", scene.entries().size());
        for (int i = 0; i < scene.entries().size(); i++) {
            SceneEntry entry = scene.entries().get(i);
            String path = "entries." + i;
            yaml.set(path + ".recording", entry.recording());
            yaml.set(path + ".delay-ticks", entry.delayTicks());
            yaml.set(path + ".offset-x", entry.offsetX());
            yaml.set(path + ".offset-y", entry.offsetY());
            yaml.set(path + ".offset-z", entry.offsetZ());
            yaml.set(path + ".skin", entry.skinName());
        }
        yaml.save(file(scene.name()));
    }

    public boolean add(String sceneName, SceneEntry entry) throws IOException {
        Optional<SceneData> optional = load(sceneName);
        if (optional.isEmpty()) {
            return false;
        }
        List<SceneEntry> entries = new ArrayList<>(optional.get().entries());
        entries.add(entry);
        save(new SceneData(sceneName, List.copyOf(entries)));
        return true;
    }

    public boolean remove(String sceneName, int oneBasedIndex) throws IOException {
        Optional<SceneData> optional = load(sceneName);
        if (optional.isEmpty() || oneBasedIndex < 1 || oneBasedIndex > optional.get().entries().size()) {
            return false;
        }
        List<SceneEntry> entries = new ArrayList<>(optional.get().entries());
        entries.remove(oneBasedIndex - 1);
        save(new SceneData(sceneName, List.copyOf(entries)));
        return true;
    }

    public boolean delete(String name) {
        return safe(name) && file(name).isFile() && file(name).delete();
    }

    public List<String> list() {
        File[] files = directory.listFiles((dir, fileName) -> fileName.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (File file : files) {
            names.add(file.getName().substring(0, file.getName().length() - 4));
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private File file(String name) {
        return new File(directory, name.toLowerCase(Locale.ROOT) + ".yml");
    }

    private boolean safe(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,32}");
    }
}
