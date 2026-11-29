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
import java.util.Map;
import java.util.Iterator;
import java.util.UUID;
import java.util.Objects;
import java.util.regex.Pattern;

public final class PlaybackService {
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private final CottageMocapPlugin plugin;
    private final Map<String, ActivePlayback> active = new HashMap<>();
    private final Map<UUID, List<BukkitTask>> pendingStarts = new HashMap<>();
    private final BukkitTask ticker;

    public PlaybackService(CottageMocapPlugin plugin) {
        this.plugin = plugin;
        // One shared clock for every actor; avoids one Bukkit repeating task per NPC.
        this.ticker = new BukkitRunnable() {
            @Override public void run() { tickActors(); }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    public static boolean isValidPlayerName(String name) {
        return name != null && PLAYER_NAME.matcher(name).matches();
    }

    public boolean play(UUID ownerId, MocapRecording recording, String skinName,
                        double offsetX, double offsetY, double offsetZ, long delayTicks) {
        return play(ownerId, recording, skinName, offsetX, offsetY, offsetZ, delayTicks, 1);
    }

    /** repeatCount is total passes; 1 = once, 0 = repeat forever. */
    public boolean play(UUID ownerId, MocapRecording recording, String skinName,
                        double offsetX, double offsetY, double offsetZ, long delayTicks, int repeatCount) {
        if (recording == null || recording.frames() == null || recording.frames().isEmpty()
                || repeatCount < 0) return false;
        int actorLimit = plugin.getConfig().getInt("playback.max-active-actors", 64);
        int queuedStarts = pendingStarts.values().stream().mapToInt(List::size).sum();
        if (actorLimit > 0 && active.size() + queuedStarts >= actorLimit) return false;
        String resolvedSkin = skinName == null || skinName.isBlank() ? recording.authorName() : skinName;
        if (!isValidPlayerName(resolvedSkin)) return false;

        Runnable start = () -> startNow(ownerId, recording, resolvedSkin, offsetX, offsetY, offsetZ, repeatCount);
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
                    if (tasks.isEmpty()) pendingStarts.remove(ownerId);
                }
                start.run();
            }, effectiveDelayTicks);
            pendingStarts.computeIfAbsent(ownerId, ignored -> new ArrayList<>()).add(holder[0]);
        }
        return true;
    }

    private void startNow(UUID ownerId, MocapRecording recording, String skinName,
                          double offsetX, double offsetY, double offsetZ, int repeatCount) {
        World world = Bukkit.getWorld(recording.worldName());
        if (world == null) {
            plugin.getLogger().warning("Cannot play recording '" + recording.name()
                    + "': world '" + recording.worldName() + "' is not loaded.");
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
            active.put(npcName, new ActivePlayback(ownerId, recording, skinName, npc,
                    world, offsetX, offsetY, offsetZ, repeatCount));
        } catch (Exception exception) {
            plugin.getLogger().severe("Could not spawn playback actor for '" + recording.name()
                    + "': " + exception.getMessage());
        }
    }

    private void tickActors() {
        if (active.isEmpty()) return;
        Iterator<Map.Entry<String, ActivePlayback>> iterator = active.entrySet().iterator();
        while (iterator.hasNext()) {
            ActivePlayback actor = iterator.next().getValue();
            if (actor.frameIndex >= actor.recording.frames().size()) {
                actor.completedPasses++;
                if (actor.repeatCount != 0 && actor.completedPasses >= actor.repeatCount) {
                    iterator.remove();
                    removeNpc(actor);
                    continue;
                }
                actor.frameIndex = 0;
            }
            FrameData frame = actor.recording.frames().get(actor.frameIndex++);
            actor.npc.getData().setLocation(location(actor.world, frame,
                    actor.offsetX, actor.offsetY, actor.offsetZ));
            if (!sameEquipment(actor.lastEquipmentFrame, frame)) {
                actor.npc.getData().setEquipment(equipment(frame));
                actor.lastEquipmentFrame = frame;
                actor.npc.updateForAll();
            }
            actor.npc.moveForAll(frame.cuesOrEmpty().contains("swing"));
        }
    }

    private boolean sameEquipment(FrameData a, FrameData b) {
        return Objects.equals(a.mainHand(), b.mainHand()) && Objects.equals(a.offHand(), b.offHand())
                && Objects.equals(a.helmet(), b.helmet()) && Objects.equals(a.chestplate(), b.chestplate())
                && Objects.equals(a.leggings(), b.leggings()) && Objects.equals(a.boots(), b.boots());
    }

    private Location location(World world, FrameData frame, double x, double y, double z) {
        return new Location(world, frame.x() + x, frame.y() + y, frame.z() + z,
                frame.yaw(), frame.pitch());
    }

    private Map<NpcEquipmentSlot, ItemStack> equipment(FrameData frame) {
        Map<NpcEquipmentSlot, ItemStack> result = new EnumMap<>(NpcEquipmentSlot.class);
        result.put(NpcEquipmentSlot.MAINHAND, safeItem(frame.mainHand()));
        result.put(NpcEquipmentSlot.OFFHAND, safeItem(frame.offHand()));
        result.put(NpcEquipmentSlot.HEAD, safeItem(frame.helmet()));
        result.put(NpcEquipmentSlot.CHEST, safeItem(frame.chestplate()));
        result.put(NpcEquipmentSlot.LEGS, safeItem(frame.leggings()));
        result.put(NpcEquipmentSlot.FEET, safeItem(frame.boots()));
        return result;
    }

    private ItemStack safeItem(ItemStack item) {
        return item == null ? new ItemStack(Material.AIR) : item.clone();
    }

    public boolean stop(String npcName) {
        ActivePlayback playback = active.remove(npcName);
        if (playback == null) return false;
        removeNpc(playback);
        return true;
    }

    private void removeNpc(ActivePlayback playback) {
        try {
            playback.npc.removeForAll();
            FancyNpcsPlugin.get().getNpcManager().removeNpc(playback.npc);
        } catch (Exception exception) {
            plugin.getLogger().warning("Could not fully remove playback actor: " + exception.getMessage());
        }
    }

    public int stopOwnedBy(UUID ownerId) {
        List<BukkitTask> pending = pendingStarts.remove(ownerId);
        if (pending != null) pending.forEach(BukkitTask::cancel);
        List<String> ids = active.entrySet().stream()
                .filter(entry -> entry.getValue().ownerId.equals(ownerId))
                .map(Map.Entry::getKey).toList();
        ids.forEach(this::stop);
        return ids.size();
    }

    public int stopAll() {
        pendingStarts.values().forEach(tasks -> tasks.forEach(BukkitTask::cancel));
        pendingStarts.clear();
        List<String> ids = new ArrayList<>(active.keySet());
        ids.forEach(this::stop);
        return ids.size();
    }

    public List<String> describeActive() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, ActivePlayback> entry : active.entrySet()) {
            ActivePlayback actor = entry.getValue();
            String mode = actor.repeatCount == 0 ? "looping" :
                    actor.repeatCount == 1 ? "once" : "pass " + actor.completedPasses + "/" + actor.repeatCount;
            result.add(actor.skinName + " §7(" + actor.recording.name() + ", " + mode + ") §8id=" + entry.getKey());
        }
        result.sort(String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    private static final class ActivePlayback {
        private final UUID ownerId;
        private final MocapRecording recording;
        private final String skinName;
        private final Npc npc;
        private final World world;
        private final double offsetX, offsetY, offsetZ;
        private final int repeatCount;
        private int frameIndex = 1;
        private int completedPasses;
        private FrameData lastEquipmentFrame;
        private ActivePlayback(UUID ownerId, MocapRecording recording, String skinName, Npc npc,
                               World world, double offsetX, double offsetY, double offsetZ, int repeatCount) {
            this.ownerId = ownerId; this.recording = recording; this.skinName = skinName;
            this.npc = npc; this.world = world; this.offsetX = offsetX; this.offsetY = offsetY;
            this.offsetZ = offsetZ; this.repeatCount = repeatCount;
            this.lastEquipmentFrame = recording.frames().get(0);
        }
    }
}
