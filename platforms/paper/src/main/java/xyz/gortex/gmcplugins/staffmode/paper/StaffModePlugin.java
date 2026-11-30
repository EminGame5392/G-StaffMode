// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.staffmode.paper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import xyz.gortex.gmcplugins.core.GCoreApi;
import xyz.gortex.gmcplugins.staffmode.common.SessionDuration;

public final class StaffModePlugin extends JavaPlugin implements Listener {
    private final Map<UUID, Session> sessions = new HashMap<>();
    private List<String> grants;
    private SessionDuration duration;
    private BukkitTask worker;

    @Override
    public void onEnable() {
        if (getServer().getServicesManager().load(GCoreApi.class) == null) {
            getLogger().severe("Сервис G-Core недоступен.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        try {
            if (!getConfig().isInt("session-seconds") || !getConfig().isList("permissions")) {
                throw new IllegalArgumentException("Проверьте session-seconds и permissions.");
            }
            duration = new SessionDuration(getConfig().getInt("session-seconds"));
            grants = getConfig().getStringList("permissions");
            if (!grants.stream().allMatch(node -> node.matches("[a-z0-9_-]+(\\.[a-z0-9_-]+)+")
                    && !node.startsWith("gstaffmode.")) || grants.size() > 64) {
                throw new IllegalArgumentException("Разрешено до 64 точных прав без wildcard и gstaffmode.*.");
            }
        } catch (IllegalArgumentException invalid) {
            getLogger().severe(invalid.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        worker = getServer().getScheduler().runTaskTimer(this, this::expire, 1, 1);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(message("player-only"));
            return true;
        }
        if (args.length != 1) {
            return false;
        }
        Player player = (Player) sender;
        UUID id = player.getUniqueId();
        if (args[0].equalsIgnoreCase("off")) {
            player.sendMessage(message(end(id, "command") ? "disabled" : "inactive"));
        } else if (args[0].equalsIgnoreCase("on")) {
            if (grants.isEmpty()) {
                player.sendMessage(message("unconfigured"));
            } else if (sessions.containsKey(id)) {
                player.sendMessage(message("active"));
            } else {
                PermissionAttachment attachment = player.addAttachment(this);
                try {
                    grants.forEach(node -> attachment.setPermission(node, true));
                } catch (RuntimeException failure) {
                    attachment.remove();
                    throw failure;
                }
                sessions.put(id, new Session(attachment, duration.deadline(System.nanoTime())));
                getLogger().info("Сессия открыта: " + id);
                player.sendMessage(message("enabled"));
            }
        } else {
            return false;
        }
        return true;
    }

    private void expire() {
        long now = System.nanoTime();
        List<UUID> expired = new ArrayList<>();
        sessions.forEach((id, session) -> {
            Player player = getServer().getPlayer(id);
            if (session.deadline - now <= 0 || player == null || !player.hasPermission("gstaffmode.activate")) {
                expired.add(id);
            }
        });
        for (UUID id : expired) {
            if (end(id, "expiry-or-permission")) {
                Player player = getServer().getPlayer(id);
                if (player != null) {
                    player.sendMessage(message("disabled"));
                }
            }
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        end(event.getPlayer().getUniqueId(), "quit");
    }

    @Override
    public void onDisable() {
        if (worker != null) {
            worker.cancel();
        }
        new ArrayList<>(sessions.keySet()).forEach(id -> end(id, "disable"));
    }

    private boolean end(UUID id, String reason) {
        Session session = sessions.remove(id);
        if (session == null) {
            return false;
        }
        session.attachment.remove();
        getLogger().info("Сессия закрыта: " + id + " (" + reason + ")");
        return true;
    }

    private String message(String key) {
        String value = getConfig().getString("messages." + key);
        return value == null ? key : value;
    }

    private static final class Session {
        private final PermissionAttachment attachment;
        private final long deadline;

        private Session(PermissionAttachment attachment, long deadline) {
            this.attachment = attachment;
            this.deadline = deadline;
        }
    }
}
