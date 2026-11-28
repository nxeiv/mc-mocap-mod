package dev.thecottage.mocap.recording;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public record FrameData(
        int tick,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        boolean sneaking,
        boolean sprinting,
        boolean swimming,
        boolean gliding,
        boolean onGround,
        List<String> cues,
        ItemStack mainHand,
        ItemStack offHand,
        ItemStack helmet,
        ItemStack chestplate,
        ItemStack leggings,
        ItemStack boots
) {
    public static FrameData capture(Player player, int tick, List<String> cues) {
        return new FrameData(
                tick,
                player.getLocation().getX(),
                player.getLocation().getY(),
                player.getLocation().getZ(),
                player.getLocation().getYaw(),
                player.getLocation().getPitch(),
                player.isSneaking(),
                player.isSprinting(),
                player.isSwimming(),
                player.isGliding(),
                player.isOnGround(),
                List.copyOf(cues),
                copy(player.getInventory().getItemInMainHand()),
                copy(player.getInventory().getItemInOffHand()),
                copy(player.getInventory().getHelmet()),
                copy(player.getInventory().getChestplate()),
                copy(player.getInventory().getLeggings()),
                copy(player.getInventory().getBoots())
        );
    }

    private static ItemStack copy(ItemStack item) {
        return item == null ? null : item.clone();
    }

    public List<String> cuesOrEmpty() {
        return cues == null ? new ArrayList<>() : cues;
    }
}
