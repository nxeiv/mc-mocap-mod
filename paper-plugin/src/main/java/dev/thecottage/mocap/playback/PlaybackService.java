package dev.thecottage.mocap.playback;

import de.oliver.fancynpcs.api.FancyNpcsPlugin;
import de.oliver.fancynpcs.api.Npc;
import de.oliver.fancynpcs.api.NpcData;
import de.oliver.fancynpcs.api.utils.NpcEquipmentSlot;
import dev.thecottage.mocap.CottageMocapPlugin;
import dev.thecottage.mocap.recording.FrameData;
import dev.thecottage.mocap.recording.MocapRecording;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

public final class PlaybackService {
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

    private final CottageMocapPlugin plugin;
    private final Map<String, ActivePlayback> active = new HashMap<>();
    private final Map<UUID, List<BukkitTask>> pendingStarts = new HashMap<>();

    public PlaybackService(CottageMocapPlugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isValidPlayerName(String name) {
        return name != null && PLAYER_NAME.matcher(name).matches();
    }

    public boolean play(UUID ownerId, MocapRecording recording, String skinName,
                        double offsetX, double offsetY, double offsetZ, long delayTicks) {
        if (recording.frames().isEmpty()) {
            return false;
        }
        String resolvedSkin = skinName == null || skinName.isBlank() ? recording.authorName() : skinName;
        if (!isValidPlayerName(resolvedSkin)) {
            return false;
        }
        Runnable start = () -> startNow(ownerId, recording, resolvedSkin, offsetX, offsetY, offsetZ);
        long elapsedMillis = System.currentTimeMillis() - plugin.enabledAtMillis();
        long startupDelayTicks = Math.max(0L, (10_000L - elapsedMillis + 49L) / 50L);
        long effectiveDelayTicks = Math.max(delayTicks, startupDelayTicks);
        if (effectiveDelayTicks <= 0) {
            start.run();
        } else {
            final BukkitTask[] holder = new BukkitTask[1];
            holder[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                List<BukkitTask> tasks = pendingStarts.get(ownerId);
                if (tasks != null) {
                    tasks.remove(holder[0]);
                    if (tasks.isEmpty()) {
                        pendingStarts.remove(ownerId);
                    }
                }
                start.run();
            }, effectiveDelayTicks);
            pendingStarts.computeIfAbsent(ownerId, ignored -> new ArrayList<>()).add(holder[0]);
        }
        return true;
    }

    private void startNow(UUID ownerId, MocapRecording recording, String skinName,
                          double offsetX, double offsetY, double offsetZ) {
        World world = Bukkit.getWorld(recording.worldName());
        if (world == null) {
            plugin.getLogger().warning("Cannot play recording '" + recording.name() +
                    "': world '" + recording.worldName() + "' is not loaded.");
            return;
        }

        FrameData first = recording.frames().get(0);
        Location spawnLocation = location(world, first, offsetX, offsetY, offsetZ);
        String npcName = "cm_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        try {
            NpcData data = new NpcData(npcName, ownerId, spawnLocation);
            data.setSkin(skinName);
            data.setDisplayName("<white>" + skinName + "</white>");
            data.setShowInTab(plugin.getConfig().getBoolean("playback.show-in-tab", false));
            data.setTurnToPlayer(false);
            data.setCollidable(false);
            data.setEquipment(equipment(first));

            Npc npc = FancyNpcsPlugin.get().getNpcAdapter().apply(data);
            npc.setSaveToFile(false);
            FancyNpcsPlugin.get().getNpcManager().registerNpc(npc);
            npc.create();
            npc.spawnForAll();

            ActivePlayback playback = new ActivePlayback(ownerId, recording.name(), skinName, npc, offsetX, offsetY, offsetZ);
            active.put(npcName, playback);
            playback.task = new BukkitRunnable() {
                private int frameIndex = 1;
                private Map<NpcEquipmentSlot, ItemStack> lastEquipment = equipment(first);

                @Override
                public void run() {
                    if (frameIndex >= recording.frames().size()) {
                        stop(npcName);
                        return;
                    }
                    FrameData frame = recording.frames().get(frameIndex++);
                    Location next = location(world, frame, offsetX, offsetY, offsetZ);
                    npc.getData().setLocation(next);

                    Map<NpcEquipmentSlot, ItemStack> currentEquipment = equipment(frame);
                    boolean equipmentChanged = !currentEquipment.equals(lastEquipment);
                    if (equipmentChanged) {
                        npc.getData().setEquipment(currentEquipment);
                        lastEquipment = currentEquipment;
                    }

                    npc.moveForAll(frame.cuesOrEmpty().contains("swing"));
                    if (equipmentChanged) {
                        npc.updateForAll();
                    }
                }
            }.runTaskTimer(plugin, 1L, 1L);
        } catch (Exception exception) {
            plugin.getLogger().severe("Could not spawn playback actor for '" + recording.name() +
                    "': " + exception.getMessage());
        }
    }

    private Location location(World world, FrameData frame, double offsetX, double offsetY, double offsetZ) {
        return new Location(world, frame.x() + offsetX, frame.y() + offsetY, frame.z() + offsetZ,
                frame.yaw(), frame.pitch());
    }

    private Map<NpcEquipmentSlot, ItemStack> equipment(FrameData frame) {
        Map<NpcEquipmentSlot, ItemStack> equipment = new EnumMap<>(NpcEquipmentSlot.class);
        equipment.put(NpcEquipmentSlot.MAINHAND, safeItem(frame.mainHand()));
        equipment.put(NpcEquipmentSlot.OFFHAND, safeItem(frame.offHand()));
        equipment.put(NpcEquipmentSlot.HEAD, safeItem(frame.helmet()));
        equipment.put(NpcEquipmentSlot.CHEST, safeItem(frame.chestplate()));
        equipment.put(NpcEquipmentSlot.LEGS, safeItem(frame.leggings()));
        equipment.put(NpcEquipmentSlot.FEET, safeItem(frame.boots()));
        return equipment;
    }

    private ItemStack safeItem(ItemStack item) {
        return item == null ? new ItemStack(Material.AIR) : item.clone();
    }

    public boolean stop(String npcName) {
        ActivePlayback playback = active.remove(npcName);
        if (playback == null) {
            return false;
        }
        if (playback.task != null) {
            playback.task.cancel();
        }
        try {
            playback.npc.removeForAll();
            FancyNpcsPlugin.get().getNpcManager().removeNpc(playback.npc);
        } catch (Exception exception) {
            plugin.getLogger().warning("Could not fully remove playback actor " + npcName + ": " + exception.getMessage());
        }
        return true;
    }

    public int stopOwnedBy(UUID ownerId) {
        List<BukkitTask> pending = pendingStarts.remove(ownerId);
        if (pending != null) {
            pending.forEach(BukkitTask::cancel);
        }
        List<String> toStop = active.entrySet().stream()
                .filter(entry -> entry.getValue().ownerId.equals(ownerId))
                .map(Map.Entry::getKey)
                .toList();
        toStop.forEach(this::stop);
        return toStop.size();
    }

    public int stopAll() {
        pendingStarts.values().forEach(tasks -> tasks.forEach(BukkitTask::cancel));
        pendingStarts.clear();
        List<String> names = new ArrayList<>(active.keySet());
        names.forEach(this::stop);
        return names.size();
    }

    public List<String> describeActive() {
        List<String> descriptions = new ArrayList<>();
        for (Map.Entry<String, ActivePlayback> entry : active.entrySet()) {
            ActivePlayback playback = entry.getValue();
            descriptions.add(playback.skinName + " §7(" + playback.recordingName + ") §8id=" + entry.getKey());
        }
        descriptions.sort(String.CASE_INSENSITIVE_ORDER);
        return descriptions;
    }

    private static final class ActivePlayback {
        private final UUID ownerId;
        private final String recordingName;
        private final String skinName;
        private final Npc npc;
        private final double offsetX;
        private final double offsetY;
        private final double offsetZ;
        private BukkitTask task;

        private ActivePlayback(UUID ownerId, String recordingName, String skinName, Npc npc,
                               double offsetX, double offsetY, double offsetZ) {
            this.ownerId = ownerId;
            this.recordingName = recordingName;
            this.skinName = skinName;
            this.npc = npc;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
        }
    }
}
