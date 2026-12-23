package me.kteq.hiddenarmor.manager;

import me.kteq.hiddenarmor.HiddenArmor;
import me.kteq.hiddenarmor.handler.ArmorUpdateHandler;
import me.kteq.hiddenarmor.handler.MessageHandler;
import me.kteq.hiddenarmor.util.ConfigHolder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class PlayerManager implements ConfigHolder {

    private final HiddenArmor plugin;

    private final ArmorUpdateHandler armorUpdater;
    private final MessageHandler messageHandler;

    // read from netty threads by the packet listeners
    private final Set<UUID> enabledPlayersUUID = ConcurrentHashMap.newKeySet();
    private final Map<Integer, Player> playersByEntityId = new ConcurrentHashMap<>();
    private final Map<UUID, Long> combatUntil = new ConcurrentHashMap<>();

    private File enabledPlayersFile;
    private volatile boolean dirty;
    private volatile boolean saving;
    private long version;
    private long writtenVersion;

    private boolean invisibleAlwaysHideGear;
    private long combatRevealMillis;
    private boolean allowedForAll;

    public PlayerManager(HiddenArmor plugin) {
        this.plugin = plugin;
        plugin.addConfigHolder(this);
        this.armorUpdater = plugin.getArmorUpdater();
        this.messageHandler = plugin.getMessageHandler();
        loadEnabledPlayers();
        Bukkit.getOnlinePlayers().forEach(this::track);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void togglePlayer(Player player, boolean inform) {
        if (isEnabled(player)) {
            disablePlayer(player, inform);
        } else {
            enablePlayer(player, inform);
        }
    }

    public void enablePlayer(Player player, boolean inform) {
        if (!enabledPlayersUUID.add(player.getUniqueId())) return;
        if (inform) {
            String message = isInCombat(player) ? "%armor-hidden-after-combat%" : "%armor-visibility%";
            messageHandler.sendActionBar(player, message, Map.of("visibility", "%visibility-hidden%"));
        }
        dirty = true;
        armorUpdater.updatePlayer(player);
    }

    public void disablePlayer(Player player, boolean inform) {
        if (!enabledPlayersUUID.remove(player.getUniqueId())) return;
        if (inform) {
            messageHandler.sendActionBar(player, "%armor-visibility%", Map.of("visibility", "%visibility-shown%"));
        }
        dirty = true;
        armorUpdater.updatePlayer(player);
    }

    /** A bought permission runs out, and without it the player could no longer switch their armour back on. */
    public void showIfNotAllowed(Player player) {
        if (!allowedForAll && !player.hasPermission("hiddenarmor.toggle")) {
            disablePlayer(player, false);
        }
    }

    public boolean isEnabled(Player player) {
        return enabledPlayersUUID.contains(player.getUniqueId());
    }

    public boolean isArmorVisible(Player player) {
        if (player.getGameMode() == GameMode.CREATIVE) return true;
        if (player.isInvisible()) return !invisibleAlwaysHideGear;
        if (isInCombat(player)) return true;
        return !isEnabled(player);
    }

    public boolean canHideArmor(Player player) {
        return invisibleAlwaysHideGear || isEnabled(player);
    }

    public boolean isInCombat(Player player) {
        return combatUntil.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    public Player getByEntityId(int entityId) {
        return playersByEntityId.get(entityId);
    }

    public void track(Player player) {
        playersByEntityId.put(player.getEntityId(), player);
    }

    public void untrack(Player player) {
        playersByEntityId.remove(player.getEntityId());
        combatUntil.remove(player.getUniqueId());
    }

    public void markCombat(Player player) {
        // tracked for everyone, so hiding armour mid-fight waits until the fight ends
        if (combatRevealMillis <= 0) return;
        boolean wasHidden = !isArmorVisible(player);
        combatUntil.put(player.getUniqueId(), System.currentTimeMillis() + combatRevealMillis);
        if (wasHidden) {
            messageHandler.sendActionBar(player, "%armor-revealed-combat%", Map.of());
            armorUpdater.updatePlayer(player);
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        combatUntil.entrySet().removeIf(entry -> {
            if (entry.getValue() > now) return false;
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && isEnabled(player)) armorUpdater.updatePlayer(player);
            return true;
        });
        if (dirty && !saving) {
            saving = true;
            dirty = false;
            List<String> players = enabledPlayers();
            long mine = ++version;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                write(players, mine);
                saving = false;
            });
        }
    }

    public void saveCurrentEnabledPlayers() {
        write(enabledPlayers(), ++version);
    }

    private List<String> enabledPlayers() {
        return enabledPlayersUUID.stream().map(UUID::toString).toList();
    }

    private synchronized void write(List<String> players, long mine) {
        if (mine < writtenVersion) return;
        YamlConfiguration config = new YamlConfiguration();
        config.set("enabled-players", players);
        try {
            config.save(enabledPlayersFile);
            writtenVersion = mine;
        } catch (IOException e) {
            dirty = true;
            plugin.getLogger().log(Level.WARNING, "Could not save enabled players", e);
        }
    }

    private void loadEnabledPlayers() {
        enabledPlayersFile = new File(plugin.getDataFolder(), "enabled-players.yml");
        if (!enabledPlayersFile.exists()) {
            plugin.saveResource("enabled-players.yml", false);
        }

        enabledPlayersUUID.addAll(YamlConfiguration.loadConfiguration(enabledPlayersFile).getStringList("enabled-players").stream()
                .map(UUID::fromString)
                .collect(Collectors.toSet()));
    }

    @Override
    public void loadConfig(FileConfiguration config) {
        this.invisibleAlwaysHideGear = config.getBoolean("invisibility-potion.always-hide-gear");
        this.allowedForAll = config.getBoolean("default-permissions.toggle");
        this.combatRevealMillis = config.getLong("combat-reveal-seconds", 10) * 1000L;
    }
}
