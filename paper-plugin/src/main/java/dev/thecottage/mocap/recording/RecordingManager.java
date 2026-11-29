package dev.thecottage.mocap.recording;

import dev.thecottage.mocap.CottageMocapPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

public final class RecordingManager {
    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private final CottageMocapPlugin plugin;
    private final File directory;
    private final Map<UUID, ActiveSession> active = new HashMap<>();
    private static final int RECORDING_CACHE_LIMIT = 32;
    private final Map<String, MocapRecording> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, MocapRecording> eldest) {
            return size() > RECORDING_CACHE_LIMIT;
        }
    };
    private final Map<UUID, MocapRecording> pending = new HashMap<>();

    public RecordingManager(CottageMocapPlugin plugin) {
        this.plugin = plugin;
        String folder = plugin.getConfig().getString("storage.recordings-folder", "recordings");
        this.directory = new File(plugin.getDataFolder(), folder);
        if (!directory.exists() && !directory.mkdirs()) {
            plugin.getLogger().severe("Could not create recordings folder: " + directory.getAbsolutePath());
        }
    }

    public static boolean isSafeName(String name) {
        return name != null && SAFE_NAME.matcher(name).matches();
    }

    public boolean isRecording(UUID playerId) {
        return active.containsKey(playerId);
    }

    public void start(Player player) {
        UUID id = player.getUniqueId();
        if (active.containsKey(id)) {
            player.sendMessage("§cYou are already recording. Use §f/mocap record stop§c first.");
            return;
        }

        ActiveSession session = new ActiveSession(player, player.getWorld());
        active.put(id, session);
        player.sendMessage("§8[§aMocap§8] §aRecording started. Perform your scene, then use §f/mocap record stop§a.");
        session.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> sample(id, session), 0L,
                Math.max(1L, plugin.getConfig().getLong("recording.sample-interval-ticks", 1L)));
    }

    private void sample(UUID playerId, ActiveSession session) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null || !player.isOnline()) {
            finish(playerId, session, false);
            return;
        }
        if (!player.getWorld().equals(session.world)) {
            finish(playerId, session, false);
            player.sendMessage("§cRecording stopped because you changed worlds.");
            return;
        }

        long maxSeconds = plugin.getConfig().getLong("recording.max-duration-seconds", 600L);
        if (maxSeconds > 0 && session.frames.size() >= maxSeconds * 20L) {
            finish(playerId, session, true);
            player.sendMessage("§eRecording reached the configured time limit and was stopped.");
            return;
        }

        List<String> cues = new ArrayList<>(session.pendingCues);
        session.pendingCues.clear();
        session.frames.add(FrameData.capture(player, session.frames.size(), cues));
    }

    public void markCue(Player player, String cue) {
        ActiveSession session = active.get(player.getUniqueId());
        if (session != null) {
            session.pendingCues.add(cue);
        }
    }

    public Optional<MocapRecording> stop(Player player) {
        ActiveSession session = active.get(player.getUniqueId());
        if (session == null) {
            player.sendMessage("§cYou are not recording right now.");
            return Optional.empty();
        }
        finish(player.getUniqueId(), session, true);
        MocapRecording recording = pending.get(player.getUniqueId());
        if (recording == null) {
            player.sendMessage("§cThe recording was empty.");
            return Optional.empty();
        }
        player.sendMessage("§aRecording stopped: §f" + recording.durationTicks() + " frames §7(" +
                String.format(Locale.ROOT, "%.1f", recording.durationTicks() / 20.0) + " seconds).");
        player.sendMessage("§7Save it with §f/mocap record save <name>§7.");
        return Optional.of(recording);
    }

    private void finish(UUID playerId, ActiveSession session, boolean keepPending) {
        if (session.task != null) {
            session.task.cancel();
        }
        active.remove(playerId);
        if (keepPending && !session.frames.isEmpty()) {
            pending.put(playerId, new MocapRecording(
                    "",
                    session.playerName,
                    playerId.toString(),
                    session.world.getName(),
                    Instant.now(),
                    List.copyOf(session.frames)
            ));
        }
    }

    public void cancel(Player player) {
        ActiveSession session = active.remove(player.getUniqueId());
        if (session != null && session.task != null) {
            session.task.cancel();
        }
        pending.remove(player.getUniqueId());
    }

    public boolean savePending(Player player, String name) throws IOException {
        if (!isSafeName(name)) {
            player.sendMessage("§cUse a name with 1–32 letters, numbers, underscores, or hyphens.");
            return false;
        }
        MocapRecording recording = pending.get(player.getUniqueId());
        if (recording == null) {
            player.sendMessage("§cThere is no stopped recording waiting to be saved.");
            return false;
        }
        save(new MocapRecording(name, recording.authorName(), recording.authorUuid(),
                recording.worldName(), recording.createdAt(), recording.frames()));
        pending.remove(player.getUniqueId());
        player.sendMessage("§aSaved recording §f" + name + "§a. Play it with §f/mocap play " + name + "§a.");
        return true;
    }

    public void save(MocapRecording recording) throws IOException {
        if (!isSafeName(recording.name())) {
            throw new IOException("Invalid recording name.");
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("meta.name", recording.name());
        yaml.set("meta.author", recording.authorName());
        yaml.set("meta.author-uuid", recording.authorUuid());
        yaml.set("meta.world", recording.worldName());
        yaml.set("meta.created-at", recording.createdAt().toString());
        yaml.set("meta.frame-count", recording.frames().size());

        for (int i = 0; i < recording.frames().size(); i++) {
            FrameData frame = recording.frames().get(i);
            String path = "frames." + i;
            yaml.set(path + ".tick", frame.tick());
            yaml.set(path + ".x", frame.x());
            yaml.set(path + ".y", frame.y());
            yaml.set(path + ".z", frame.z());
            yaml.set(path + ".yaw", frame.yaw());
            yaml.set(path + ".pitch", frame.pitch());
            yaml.set(path + ".sneaking", frame.sneaking());
            yaml.set(path + ".sprinting", frame.sprinting());
            yaml.set(path + ".swimming", frame.swimming());
            yaml.set(path + ".gliding", frame.gliding());
            yaml.set(path + ".on-ground", frame.onGround());
            yaml.set(path + ".cues", frame.cuesOrEmpty());
            yaml.set(path + ".equipment.main-hand", frame.mainHand());
            yaml.set(path + ".equipment.off-hand", frame.offHand());
            yaml.set(path + ".equipment.helmet", frame.helmet());
            yaml.set(path + ".equipment.chestplate", frame.chestplate());
            yaml.set(path + ".equipment.leggings", frame.leggings());
            yaml.set(path + ".equipment.boots", frame.boots());
        }
        yaml.save(fileFor(recording.name()));
        cache.put(recording.name().toLowerCase(Locale.ROOT), recording);
    }

    public Optional<MocapRecording> load(String name) {
        if (!isSafeName(name)) {
            return Optional.empty();
        }
        String cacheKey = name.toLowerCase(Locale.ROOT);
        MocapRecording cached = cache.get(cacheKey);
        if (cached != null) return Optional.of(cached);
        File file = fileFor(name);
        if (!file.isFile()) {
            return Optional.empty();
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String author = yaml.getString("meta.author", "Unknown");
        String authorUuid = yaml.getString("meta.author-uuid", "");
        String world = yaml.getString("meta.world", "");
        Instant created;
        try {
            created = Instant.parse(yaml.getString("meta.created-at", Instant.EPOCH.toString()));
        } catch (Exception ignored) {
            created = Instant.EPOCH;
        }

        int count = Math.max(0, yaml.getInt("meta.frame-count", 0));
        List<FrameData> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String path = "frames." + i;
            if (!yaml.contains(path + ".x")) {
                continue;
            }
            List<String> cues = yaml.getStringList(path + ".cues");
            String equipment = path + ".equipment.";
            frames.add(new FrameData(
                    yaml.getInt(path + ".tick", i),
                    yaml.getDouble(path + ".x"),
                    yaml.getDouble(path + ".y"),
                    yaml.getDouble(path + ".z"),
                    (float) yaml.getDouble(path + ".yaw"),
                    (float) yaml.getDouble(path + ".pitch"),
                    yaml.getBoolean(path + ".sneaking"),
                    yaml.getBoolean(path + ".sprinting"),
                    yaml.getBoolean(path + ".swimming"),
                    yaml.getBoolean(path + ".gliding"),
                    yaml.getBoolean(path + ".on-ground"),
                    List.copyOf(cues),
                    item(yaml, equipment + "main-hand"),
                    item(yaml, equipment + "off-hand"),
                    item(yaml, equipment + "helmet"),
                    item(yaml, equipment + "chestplate"),
                    item(yaml, equipment + "leggings"),
                    item(yaml, equipment + "boots")
            ));
        }
        MocapRecording recording = new MocapRecording(name, author, authorUuid, world, created, List.copyOf(frames));
        cache.put(cacheKey, recording);
        return Optional.of(recording);
    }

    private ItemStack item(YamlConfiguration yaml, String path) {
        ItemStack item = yaml.getItemStack(path);
        return item == null ? new ItemStack(Material.AIR) : item.clone();
    }

    public List<String> list() {
        File[] files = directory.listFiles((dir, fileName) -> fileName.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (File file : files) {
            String fileName = file.getName();
            names.add(fileName.substring(0, fileName.length() - 4));
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    public boolean delete(String name) {
        if (!isSafeName(name)) return false;
        boolean deleted = fileFor(name).isFile() && fileFor(name).delete();
        if (deleted) cache.remove(name.toLowerCase(Locale.ROOT));
        return deleted;
    }

    public boolean exists(String name) {
        return isSafeName(name) && fileFor(name).isFile();
    }

    public void shutdown() {
        for (Map.Entry<UUID, ActiveSession> entry : new HashMap<>(active).entrySet()) {
            finish(entry.getKey(), entry.getValue(), false);
        }
        pending.clear();
    }

    private File fileFor(String name) {
        return new File(directory, name.toLowerCase(Locale.ROOT) + ".yml");
    }

    private static final class ActiveSession {
        private final World world;
        private final String playerName;
        private final List<FrameData> frames = new ArrayList<>();
        private final Set<String> pendingCues = new LinkedHashSet<>();
        private final Player player;
        private BukkitTask task;

        private ActiveSession(Player player, World world) {
            this.player = player;
            this.world = world;
            this.playerName = player.getName();
        }
    }
}
