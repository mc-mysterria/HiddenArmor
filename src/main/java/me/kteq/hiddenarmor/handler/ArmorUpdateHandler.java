package me.kteq.hiddenarmor.handler;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import me.kteq.hiddenarmor.HiddenArmor;
import me.kteq.hiddenarmor.util.ItemUtil;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;

public class ArmorUpdateHandler {

    public ArmorUpdateHandler(HiddenArmor plugin) {
    }

    public void updatePlayer(Player player) {
        updateSelf(player);
        updateToOthers(player);
    }

    public void updateSelf(Player player) {
        sendSelf(player, false);
    }

    // Bypasses the placeholder listeners, so the client holds the real items before it gains creative authority over them.
    public void revealSelf(Player player) {
        sendSelf(player, true);
    }

    private void sendSelf(Player player, boolean silently) {
        PlayerInventory inv = player.getInventory();
        for (ItemUtil.ArmorSlot slot : ItemUtil.ArmorSlot.values()) {
            WrapperPlayServerSetSlot packet = new WrapperPlayServerSetSlot(
                    0, 0, slot.getSlotId(), SpigotConversionUtil.fromBukkitItemStack(ItemUtil.getArmor(slot, inv))
            );
            if (silently) {
                PacketEvents.getAPI().getPlayerManager().sendPacketSilently(player, packet);
            } else {
                PacketEvents.getAPI().getPlayerManager().sendPacket(player, packet);
            }
        }
    }

    public void updateToOthers(Player player) {
        if (player.getTrackedBy().isEmpty()) return;
        PlayerInventory inv = player.getInventory();

        // the server's own packet: encoded on the network threads, and it still passes EntityEquipmentPacketListener
        Map<EquipmentSlot, ItemStack> equipment = Map.of(
                EquipmentSlot.HEAD, ItemUtil.getArmor(ItemUtil.ArmorSlot.HELMET, inv),
                EquipmentSlot.CHEST, ItemUtil.getArmor(ItemUtil.ArmorSlot.CHEST, inv),
                EquipmentSlot.LEGS, ItemUtil.getArmor(ItemUtil.ArmorSlot.LEGS, inv),
                EquipmentSlot.FEET, ItemUtil.getArmor(ItemUtil.ArmorSlot.BOOTS, inv),
                EquipmentSlot.HAND, inv.getItemInMainHand(),
                EquipmentSlot.OFF_HAND, inv.getItemInOffHand()
        );
        for (Player viewer : player.getTrackedBy()) {
            viewer.sendEquipmentChange(player, equipment);
        }
    }
}
