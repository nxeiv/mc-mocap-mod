package dev.thecottage.mocap.command;

import dev.thecottage.mocap.CottageMocapPlugin;
import dev.thecottage.mocap.playback.PlaybackService;
import dev.thecottage.mocap.recording.MocapRecording;
import dev.thecottage.mocap.recording.RecordingManager;
import dev.thecottage.mocap.scene.SceneData;
import dev.thecottage.mocap.scene.SceneEntry;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public final class MocapCommand implements BasicCommand {
    private final CottageMocapPlugin plugin;

    public MocapCommand(CottageMocapPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        handle(source.getSender(), args);
    }

    private void handle(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "record" -> record(sender, args);
            case "list" -> listRecordings(sender);
            case "delete" -> deleteRecording(sender, args);
            case "play" -> play(sender, args);
            case "stop" -> stop(sender, args);
            case "actors" -> actors(sender);
            case "scene" -> scene(sender, args);
            default -> {
                sender.sendMessage("§cUnknown subcommand. Use §f/mocap help§c.");
            }
        }
    }

    private void record(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.record")) {
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cRecording commands must be run by a player.");
            return;
        }
        if (args.length < 2) {
            sender.sendMessage("§eUse: /mocap record <start|stop|save|cancel>");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> plugin.recordings().start(player);
            case "stop" -> plugin.recordings().stop(player);
            case "save" -> {
                if (args.length != 3) {
                    player.sendMessage("§eUse: /mocap record save <name>");
                    return;
                }
                try {
                    plugin.recordings().savePending(player, args[2]);
                } catch (IOException exception) {
                    player.sendMessage("§cCould not save recording: " + exception.getMessage());
                }
            }
            case "cancel" -> {
                plugin.recordings().cancel(player);
                player.sendMessage("§eYour active or unsaved recording was discarded.");
            }
            default -> player.sendMessage("§eUse: /mocap record <start|stop|save|cancel>");
        }
    }

    private void listRecordings(CommandSender sender) {
        if (!allowed(sender, "cottage.mocap.use")) {
            return;
        }
        List<String> names = plugin.recordings().list();
        if (names.isEmpty()) {
            sender.sendMessage("§7No recordings saved yet. Use §f/mocap record start§7 to make one.");
            return;
        }
        sender.sendMessage("§8[§aMocap§8] §fSaved recordings §7(" + names.size() + "):");
        names.forEach(name -> sender.sendMessage(" §a• §f" + name));
    }

    private void deleteRecording(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.manage")) {
            return;
        }
        if (args.length != 2) {
            sender.sendMessage("§eUse: /mocap delete <recording>");
            return;
        }
        if (plugin.recordings().delete(args[1])) {
            sender.sendMessage("§aDeleted recording §f" + args[1] + "§a.");
        } else {
            sender.sendMessage("§cRecording not found or could not be deleted.");
        }
    }

    private void play(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.play")) return;
        if (args.length < 2 || args.length > 6) {
            sender.sendMessage("§eUse: /mocap play <recording> [as <skin>] [loop [count]]");
            sender.sendMessage("§7Examples: /mocap play idle loop | /mocap play walk as FlameFrags loop 5");
            return;
        }
        Optional<MocapRecording> optional = plugin.recordings().load(args[1]);
        if (optional.isEmpty()) {
            sender.sendMessage("§cRecording not found. Use §f/mocap list§c.");
            return;
        }
        String skin = optional.get().authorName();
        int repeatCount = 1;
        boolean sawLoop = false;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("as") && i + 1 < args.length && !sawLoop) {
                skin = args[++i];
            } else if (args[i].equalsIgnoreCase("loop") && !sawLoop) {
                sawLoop = true;
                repeatCount = 0;
                if (i + 1 < args.length) {
                    try {
                        repeatCount = Integer.parseInt(args[i + 1]);
                        i++;
                        if (repeatCount < 1 || repeatCount > 10000) {
                            sender.sendMessage("§cLoop count must be between 1 and 10000, or omit it for infinite looping.");
                            return;
                        }
                    } catch (NumberFormatException ignored) {
                        // A non-number is rejected by the extra-argument check below.
                    }
                }
            } else {
                sender.sendMessage("§eUse: /mocap play <recording> [as <skin>] [loop [count]]");
                return;
            }
        }
        if (!PlaybackService.isValidPlayerName(skin)) {
            sender.sendMessage("§cSkin source must be a valid Minecraft username (3–16 letters, numbers, or underscores).");
            return;
        }
        UUID ownerId = sender instanceof Player player ? player.getUniqueId() : UUID.randomUUID();
        boolean started = plugin.playback().play(ownerId, optional.get(), skin, 0, 0, 0, 0, repeatCount);
        if (started) {
            sender.sendMessage(sawLoop
                    ? (repeatCount == 0 ? "§aLooping §f" + optional.get().name() + " §aindefinitely as §f" + skin + "§a."
                    : "§aPlaying §f" + optional.get().name() + " §a" + repeatCount + " times as §f" + skin + "§a.")
                    : "§aPlaying §f" + optional.get().name() + " §aas §f" + skin + "§a.");
        } else {
            sender.sendMessage("§cCould not start playback: the recording may be empty or the active actor limit has been reached.");
        }
    }

    private void stop(CommandSender sender, String[] args) {
        if (args.length == 2 && args[1].equalsIgnoreCase("all")) {
            if (!allowed(sender, "cottage.mocap.admin")) {
                return;
            }
            int count = plugin.playback().stopAll();
            sender.sendMessage("§aStopped " + count + " active actor(s) and cancelled queued scene starts.");
            return;
        }
        if (sender instanceof Player player) {
            int count = plugin.playback().stopOwnedBy(player.getUniqueId());
            sender.sendMessage("§aStopped your " + count + " active actor(s) and cancelled your queued scene starts.");
        } else {
            sender.sendMessage("§eFrom console, use §f/mocap stop all§e.");
        }
    }

    private void actors(CommandSender sender) {
        if (!allowed(sender, "cottage.mocap.use")) {
            return;
        }
        List<String> active = plugin.playback().describeActive();
        if (active.isEmpty()) {
            sender.sendMessage("§7No actors are playing right now.");
            return;
        }
        sender.sendMessage("§8[§aMocap§8] §fActive actors:");
        active.forEach(line -> sender.sendMessage(" §a• §f" + line));
    }

    private void scene(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§eUse: /mocap scene <create|list|add|remove|play|delete>");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                List<String> names = plugin.scenes().list();
                sender.sendMessage(names.isEmpty() ? "§7No scenes created yet." : "§fScenes: §a" + String.join("§7, §a", names));
            }
            case "create" -> {
                if (!allowed(sender, "cottage.mocap.manage")) return;
                if (args.length != 3) {
                    sender.sendMessage("§eUse: /mocap scene create <name>");
                    return;
                }
                try {
                    boolean created = plugin.scenes().create(args[2]);
                    sender.sendMessage(created ? "§aCreated scene §f" + args[2] + "§a." : "§cScene name is invalid or already exists.");
                } catch (IOException exception) {
                    sender.sendMessage("§cCould not create scene: " + exception.getMessage());
                }
            }
            case "add" -> addSceneEntry(sender, args);
            case "remove" -> removeSceneEntry(sender, args);
            case "play" -> playScene(sender, args);
            case "delete" -> {
                if (!allowed(sender, "cottage.mocap.manage")) return;
                if (args.length != 3) {
                    sender.sendMessage("§eUse: /mocap scene delete <scene>");
                    return;
                }
                sender.sendMessage(plugin.scenes().delete(args[2]) ? "§aScene deleted." : "§cScene not found.");
            }
            default -> sender.sendMessage("§cUnknown scene action. Use §f/mocap scene§c.");
        }
    }

    private void addSceneEntry(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.manage")) return;
        if (args.length < 4 || args.length > 9) {
            sender.sendMessage("§eUse: /mocap scene add <scene> <recording> [delay-seconds] [x] [y] [z] [skin]");
            return;
        }
        String sceneName = args[2];
        String recordingName = args[3];
        if (!plugin.recordings().exists(recordingName)) {
            sender.sendMessage("§cRecording not found: " + recordingName);
            return;
        }
        try {
            double delaySeconds = args.length >= 5 ? Double.parseDouble(args[4]) : 0.0;
            double x = args.length >= 6 ? Double.parseDouble(args[5]) : 0.0;
            double y = args.length >= 7 ? Double.parseDouble(args[6]) : 0.0;
            double z = args.length >= 8 ? Double.parseDouble(args[7]) : 0.0;
            String skin = args.length >= 9 ? args[8] : "";
            if (delaySeconds < 0 || delaySeconds > 3600) {
                sender.sendMessage("§cDelay must be between 0 and 3600 seconds.");
                return;
            }
            if (!skin.isBlank() && !PlaybackService.isValidPlayerName(skin)) {
                sender.sendMessage("§cSkin source must be a valid Minecraft username.");
                return;
            }
            SceneEntry entry = new SceneEntry(recordingName, Math.round(delaySeconds * 20.0), x, y, z, skin);
            if (plugin.scenes().add(sceneName, entry)) {
                sender.sendMessage("§aAdded §f" + recordingName + " §ato scene §f" + sceneName +
                        "§a (delay " + delaySeconds + "s, offset " + x + ", " + y + ", " + z + ").");
            } else {
                sender.sendMessage("§cScene not found: " + sceneName);
            }
        } catch (NumberFormatException exception) {
            sender.sendMessage("§cDelay and offsets must be valid numbers.");
        } catch (IOException exception) {
            sender.sendMessage("§cCould not update scene: " + exception.getMessage());
        }
    }

    private void removeSceneEntry(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.manage")) return;
        if (args.length != 4) {
            sender.sendMessage("§eUse: /mocap scene remove <scene> <entry-number>");
            return;
        }
        try {
            int index = Integer.parseInt(args[3]);
            boolean removed = plugin.scenes().remove(args[2], index);
            sender.sendMessage(removed ? "§aRemoved scene entry " + index + "." : "§cScene or entry not found.");
        } catch (NumberFormatException exception) {
            sender.sendMessage("§cEntry number must be a number.");
        } catch (IOException exception) {
            sender.sendMessage("§cCould not update scene: " + exception.getMessage());
        }
    }

    private void playScene(CommandSender sender, String[] args) {
        if (!allowed(sender, "cottage.mocap.play")) return;
        if (args.length < 3 || args.length > 5) {
            sender.sendMessage("§eUse: /mocap scene play <scene> [loop [count]]");
            return;
        }
        int repeatCount = 1;
        if (args.length >= 4) {
            if (!args[3].equalsIgnoreCase("loop")) {
                sender.sendMessage("§eUse: /mocap scene play <scene> [loop [count]]");
                return;
            }
            repeatCount = 0;
            if (args.length == 5) {
                try {
                    repeatCount = Integer.parseInt(args[4]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage("§cLoop count must be a number.");
                    return;
                }
                if (repeatCount < 1 || repeatCount > 10000) {
                    sender.sendMessage("§cLoop count must be between 1 and 10000.");
                    return;
                }
            }
        }
        Optional<SceneData> optional = plugin.scenes().load(args[2]);
        if (optional.isEmpty()) {
            sender.sendMessage("§cScene not found.");
            return;
        }
        SceneData scene = optional.get();
        UUID ownerId = sender instanceof Player player ? player.getUniqueId() : UUID.randomUUID();
        int scheduled = 0;
        for (SceneEntry entry : scene.entries()) {
            Optional<MocapRecording> recording = plugin.recordings().load(entry.recording());
            if (recording.isEmpty()) {
                sender.sendMessage("§cSkipped missing recording: " + entry.recording());
                continue;
            }
            String skin = entry.skinName() == null || entry.skinName().isBlank()
                    ? recording.get().authorName() : entry.skinName();
            if (plugin.playback().play(ownerId, recording.get(), skin,
                    entry.offsetX(), entry.offsetY(), entry.offsetZ(), entry.delayTicks(), repeatCount)) {
                scheduled++;
            }
        }
        sender.sendMessage("§aQueued " + scheduled + " actor(s) for scene §f" + scene.name()
                + (repeatCount == 0 ? " §awith infinite looping." : repeatCount > 1 ? " §a(" + repeatCount + " passes)." : "§a."));
    }

    private boolean allowed(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }
        sender.sendMessage("§cYou do not have permission to use this command.");
        return false;
    }

    private void help(CommandSender sender) {
        sender.sendMessage("§8§m--------------------------------");
        sender.sendMessage("§a§lCottageMocap §7— video recording tools");
        sender.sendMessage("§f/mocap record start §7Start recording your movement");
        sender.sendMessage("§f/mocap record stop §7Stop and prepare the recording");
        sender.sendMessage("§f/mocap record save <name> §7Save the last recording");
        sender.sendMessage("§f/mocap record cancel §7Discard an active/unsaved take");
        sender.sendMessage("§f/mocap list §7List saved recordings");
        sender.sendMessage("§f/mocap play <name> [as <player>] [loop [count]] §7Play once or loop");
        sender.sendMessage("§f/mocap stop [all] §7Stop your actors; admin can stop all");
        sender.sendMessage("§f/mocap actors §7List currently playing actors");
        sender.sendMessage("§f/mocap delete <name> §7Delete a recording");
        sender.sendMessage("§f/mocap scene create <name> §7Create a multi-actor scene");
        sender.sendMessage("§f/mocap scene add <scene> <recording> [delay] [x] [y] [z] [skin]");
        sender.sendMessage("§f/mocap scene play <scene> [loop [count]] §7Play or loop a whole scene");
        sender.sendMessage("§f/mocap scene remove <scene> <number> §7Remove a scene entry");
        sender.sendMessage("§f/mocap scene list/delete <name> §7Manage scenes");
        sender.sendMessage("§8§m--------------------------------");
    }

    @Override
    public List<String> suggest(CommandSourceStack source, String[] args) {
        return complete(source.getSender(), args);
    }

    private List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return filter(List.of("help", "record", "list", "play", "stop", "actors", "delete", "scene"), args[0]);
        }
        if (args[0].equalsIgnoreCase("record") && args.length == 2) {
            return filter(List.of("start", "stop", "save", "cancel"), args[1]);
        }
        if (args[0].equalsIgnoreCase("play")) {
            if (args.length == 2) return filter(plugin.recordings().list(), args[1]);
            if (args.length == 3) return filter(List.of("as"), args[2]);
        }
        if (args[0].equalsIgnoreCase("delete") && args.length == 2) {
            return filter(plugin.recordings().list(), args[1]);
        }
        if (args[0].equalsIgnoreCase("stop") && args.length == 2 && sender.hasPermission("cottage.mocap.admin")) {
            return filter(List.of("all"), args[1]);
        }
        if (args[0].equalsIgnoreCase("scene")) {
            if (args.length == 2) return filter(List.of("create", "list", "add", "remove", "play", "delete"), args[1]);
            if (args.length == 3 && List.of("remove", "play", "delete").contains(args[1].toLowerCase(Locale.ROOT))) {
                return filter(plugin.scenes().list(), args[2]);
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("create")) {
                return List.of("<scene-name>");
            }
            if (args.length == 3 && args[1].equalsIgnoreCase("add")) {
                return filter(plugin.scenes().list(), args[2]);
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("add")) {
                return filter(plugin.recordings().list(), args[3]);
            }
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String input) {
        String prefix = input.toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }
}
