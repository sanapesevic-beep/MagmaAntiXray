package ru.magmaworld.antixray;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class MagmaAntiXray extends JavaPlugin implements Listener {

    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Set<UUID> alertsDisabled = new HashSet<>();
    private final Set<Location> trapOres = new HashSet<>();
    private final Map<UUID, List<Long>> diamondHistory = new HashMap<>();

    private static final Set<Material> TRACKED_ORES = EnumSet.of(
            Material.DIAMOND_ORE,
            Material.DEEPSLATE_DIAMOND_ORE,
            Material.ANCIENT_DEBRIS,
            Material.EMERALD_ORE,
            Material.DEEPSLATE_EMERALD_ORE
    );

    private static final BlockFace[] FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST,
            BlockFace.WEST, BlockFace.UP, BlockFace.DOWN
    };

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("MagmaAntiXray для 1.21.4 успешно запущен!");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("magmaantixray.bypass")) return;

        Block block = event.getBlock();
        Location loc = block.getLocation();
        Material type = block.getType();

        // 1. Проверка на сломанную руду-ловушку (отменяем дроп алмазов)
        if (trapOres.remove(loc)) {
            event.setDropItems(false);
            event.setExpToDrop(0);
            sendStaffAlert(player, "<red><bold>ПОПАЛСЯ НА ЛОВУШКУ!</bold></red> <gray>Добыта фейковая руда на Y=" + loc.getBlockY());
            return;
        }

        // 2. Подсчёт скорости добычи редких руд
        if (TRACKED_ORES.contains(type)) {
            long now = System.currentTimeMillis();
            List<Long> timestamps = diamondHistory.computeIfAbsent(player.getUniqueId(), k -> new ArrayList<>());
            timestamps.add(now);
            timestamps.removeIf(time -> now - time > 5 * 60 * 1000L);

            if (timestamps.size() >= 12) {
                sendStaffAlert(player, "<yellow>Подозрительная активность:</yellow> <white>" + timestamps.size()
                        + " редких руд за 5 мин.</white> <gray>(Y=" + loc.getBlockY() + ")");
                timestamps.clear();
            }
        }

        // 3. Шанс (4%) создать руду-ловушку в закрытом камне рядом
        if ((type == Material.STONE || type == Material.DEEPSLATE) && loc.getBlockY() < 16) {
            if (ThreadLocalRandom.current().nextInt(100) < 4) {
                spawnTrapOre(block);
            }
        }
    }

    private void spawnTrapOre(Block origin) {
        BlockFace dir = FACES[ThreadLocalRandom.current().nextInt(4)];
        Block candidate = origin.getRelative(dir, 3);

        if (candidate.getType() != Material.STONE && candidate.getType() != Material.DEEPSLATE) return;

        for (BlockFace face : FACES) {
            if (!candidate.getRelative(face).getType().isOccluding()) {
                return;
            }
        }

        Material fakeOre = (candidate.getType() == Material.DEEPSLATE)
                ? Material.DEEPSLATE_DIAMOND_ORE
                : Material.DIAMOND_ORE;

        candidate.setType(fakeOre, false);
        Location trapLoc = candidate.getLocation();
        trapOres.add(trapLoc);

        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (trapOres.remove(trapLoc) && trapLoc.getBlock().getType() == fakeOre) {
                trapLoc.getBlock().setType(
                        trapLoc.getBlockY() < 0 ? Material.DEEPSLATE : Material.STONE,
                        false
                );
            }
        }, 20L * 120);
    }

    private void sendStaffAlert(Player suspect, String reason) {
        Component message = mm.deserialize(
                "<gradient:#9D00FF:#FF2A1F><bold>[AntiXray]</bold></gradient> "
                + "<white>" + suspect.getName() + "</white> <dark_gray>»</dark_gray> " + reason
                + " <aqua>[ТП]</aqua>"
        ).hoverEvent(HoverEvent.showText(mm.deserialize("<gray>Нажмите, чтобы телепортироваться к игроку")))
         .clickEvent(ClickEvent.runCommand("/tp " + suspect.getName()));

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("magmaantixray.alerts") && !alertsDisabled.contains(online.getUniqueId())) {
                online.sendMessage(message);
            }
        }
        getLogger().warning("[AntiXray] " + suspect.getName() + " -> " + reason.replaceAll("<[^>]*>", ""));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;

        if (alertsDisabled.contains(player.getUniqueId())) {
            alertsDisabled.remove(player.getUniqueId());
            player.sendMessage(mm.deserialize("<gradient:#9D00FF:#FF2A1F>[AntiXray]</gradient> <green>Уведомления включены."));
        } else {
            alertsDisabled.add(player.getUniqueId());
            player.sendMessage(mm.deserialize("<gradient:#9D00FF:#FF2A1F>[AntiXray]</gradient> <red>Уведомления выключены."));
        }
        return true;
    }
}
