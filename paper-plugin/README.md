# CottageMocap

A Paper 26.3 server plugin for recording player performances and replaying them as skin-based player NPCs. Built for cinematic scenes and videos on The Cottage★.

## Requirements

- Paper 26.3
- Java 25
- FancyNpcs 2.12.1 or newer with Minecraft 26.3 support

CottageMocap uses the FancyNpcs API for player-style NPCs and their skins. Install FancyNpcs beside CottageMocap in the server's `plugins` folder. The plugin build does not bundle or repackage FancyNpcs.

## Build

From the repository root:

```powershell
.gradlew -p paper-plugin clean build
```

The plugin JAR is written to:

`paper-plugin/build/libs/CottageMocap-0.1.0-alpha.jar`

## Quick start

1. Install a Paper 26.3-compatible FancyNpcs release.
2. Put `CottageMocap-0.1.0-alpha.jar` in `plugins/`.
3. Restart the server.
4. In-game, record a take:

```text
/mocap record start
# perform the scene
/mocap record stop
/mocap record save backyard_intro
```

5. Replay it using your own recorded skin, or choose another player's skin:

```text
/mocap play backyard_intro
/mocap play backyard_intro as FlameFrags
```

The second example makes a player-style actor with the selected player's skin and visible name. It does not log in as that player, alter their account, or give the NPC their permissions.

## Commands

| Command | Purpose |
|---|---|
| `/mocap help` | Show the command guide |
| `/mocap record start` | Start recording the player using the command |
| `/mocap record stop` | Stop recording and hold it ready to save |
| `/mocap record save <name>` | Save the latest take |
| `/mocap record cancel` | Discard the active or unsaved take |
| `/mocap list` | List saved recordings |
| `/mocap play <name> [as <skin-player>]` | Replay a recording as a player skin |
| `/mocap stop` | Stop actors started by you |
| `/mocap stop all` | Stop every actor and queued scene (admin) |
| `/mocap actors` | List active playback actors |
| `/mocap delete <name>` | Delete a recording |
| `/mocap scene create <name>` | Create a multi-actor scene |
| `/mocap scene add <scene> <recording> [delay] [x] [y] [z] [skin]` | Add an actor, delay in seconds, offset, and optional skin |
| `/mocap scene play <scene>` | Play the scene |
| `/mocap scene remove <scene> <number>` | Remove a scene entry |
| `/mocap scene list` | List scenes |
| `/mocap scene delete <name>` | Delete a scene |

Example two-actor scene:

```text
/mocap scene create backyard_intro
/mocap scene add backyard_intro intro_mc 0 0 0 0 Oblimar
/mocap scene add backyard_intro flamefrags_take 3 4 0 0 FlameFrags
/mocap scene play backyard_intro
```

Recordings are sampled once per tick by default and stored as YAML under the plugin data folder.

## Current implementation scope

This first alpha records position, rotation, movement-state flags, equipment, and event cues for arm swings, interactions, block placement/breaking, and item consumption. Playback currently moves the player-style NPC, updates its equipment, and replays arm swings. The event cues are saved for later animation/action playback; block changes are deliberately not applied to the world.

Sneaking, sprinting, swimming, and gliding are captured in the recording data, but their visual playback is not wired into the NPC engine yet. Playback must be tested in-game on a staging Paper 26.3 server before using it in a live SMP.

## Data and permissions

Recording files are stored in `plugins/CottageMocap/recordings`; scenes are stored in `plugins/CottageMocap/scenes`.

All command permissions default to operators:
- `cottage.mocap.use`
- `cottage.mocap.record`
- `cottage.mocap.play`
- `cottage.mocap.manage`
- `cottage.mocap.admin`
