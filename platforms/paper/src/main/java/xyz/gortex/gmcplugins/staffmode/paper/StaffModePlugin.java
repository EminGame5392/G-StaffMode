// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.staffmode.paper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import xyz.gortex.gmcplugins.core.GCoreApi;
import xyz.gortex.gmcplugins.core.GCoreServiceKeys;
import xyz.gortex.gmcplugins.staffmode.common.SessionDuration;

public final class StaffModePlugin extends JavaPlugin implements Listener {
    private static final String ACTIVATE = "gstaffmode.activate";
    private static final int MAX_PENDING = 128;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Pending> pending = new HashMap<>();
    private List<String> grants;
    private SessionDuration duration;
    private int durationSeconds;
    private StaffReservationStore reservations;
    private BukkitTask worker;

    @Override
    public void onEnable() {
        GCoreApi core = getServer().getServicesManager().load(GCoreApi.class);
        if (core == null) {
            getLogger().severe("Сервис G-Core недоступен.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        try {
            if (!getConfig().isInt("session-seconds") || !getConfig().isList("permissions")) {
                throw new IllegalArgumentException("Проверьте session-seconds и permissions.");
            }
            durationSeconds = getConfig().getInt("session-seconds");
            duration = new SessionDuration(durationSeconds);
            List<?> configured = getConfig().getList("permissions");
            if (configured.size() > 64 || !configured.stream().allMatch(value -> value instanceof String
                    && ((String) value).matches("[a-z0-9_-]+(\\.[a-z0-9_-]+)+")
                    && !reserved((String) value))) {
                throw new IllegalArgumentException("Разрешено до 64 точных прав без wildcard и gstaffmode.*.");
            }
            grants = getConfig().getStringList("permissions");
            if (!getConfig().isBoolean("network.reservation-enabled") || !getConfig().isString("network.profile")) {
                throw new IllegalArgumentException("Проверьте network.reservation-enabled и network.profile.");
            }
            if (getConfig().getBoolean("network.reservation-enabled")) {
                reservations = new StaffReservationStore(core.services().find(GCoreServiceKeys.DATABASE)
                        .orElseThrow(() -> new IllegalArgumentException("G-Core не предоставляет SQL-хранилище.")),
                        getConfig().getString("network.profile"), getLogger());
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
        if (args.length == 2 && "force-stop".equalsIgnoreCase(args[0])) {
            if (!sender.hasPermission("gstaffmode.force-stop")) {
                sender.sendMessage(message("denied"));
                return true;
            }
            Player target = getServer().getPlayerExact(args[1]);
            if (target == null || !end(target.getUniqueId(), "force-stop")) {
                sender.sendMessage(message("target-inactive"));
            } else {
                target.sendMessage(message("disabled"));
                sender.sendMessage(message("forced").replace("{player}", target.getName()));
            }
            return true;
        }
        if (!sender.hasPermission(ACTIVATE)) {
            sender.sendMessage(message("denied"));
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(message("player-only"));
            return true;
        }
        if (args.length != 1) {
            return false;
        }
        Player player = (Player) sender;
        UUID id = player.getUniqueId();
        if (args[0].equalsIgnoreCase("status")) {
            Session session = sessions.get(id);
            long remaining = session == null ? 0 : session.deadline - System.nanoTime();
            if (session == null && pending.containsKey(id) && !pending.get(id).cancelled) {
                player.sendMessage(message("reservation-pending"));
            } else if (remaining <= 0) {
                end(id, "expiry");
                player.sendMessage(message("inactive"));
            } else {
                long seconds = TimeUnit.NANOSECONDS.toSeconds(remaining - 1) + 1;
                player.sendMessage(message("status").replace("{seconds}", Long.toString(seconds)));
            }
        } else if (args[0].equalsIgnoreCase("off")) {
            player.sendMessage(message(end(id, "command") ? "disabled" : "inactive"));
        } else if (args[0].equalsIgnoreCase("on")) {
            if (grants.isEmpty()) {
                player.sendMessage(message("unconfigured"));
            } else if (sessions.containsKey(id)) {
                player.sendMessage(message("active"));
            } else if (!permittedGrants()) {
                player.sendMessage(message("unsafe-permissions"));
            } else {
                start(player);
            }
        } else {
            return false;
        }
        return true;
    }

    private void start(Player player) {
        long deadline = duration.deadline(System.nanoTime());
        if (reservations == null) {
            attach(player, null, deadline);
            return;
        }
        UUID id = player.getUniqueId();
        if (pending.containsKey(id)) {
            player.sendMessage(message("reservation-pending"));
        } else if (pending.size() >= MAX_PENDING || !reservations.ready()) {
            player.sendMessage(message("reservation-unavailable"));
        } else {
            UUID token = UUID.randomUUID();
            CompletableFuture<Boolean> request = reservations.reserve(id, token, durationSeconds);
            pending.put(id, new Pending(player, token, deadline, request));
            player.sendMessage(message("reservation-pending"));
        }
    }

    private void attach(Player player, UUID token, long deadline) {
        PermissionAttachment attachment = player.addAttachment(this);
        try {
            grants.forEach(node -> attachment.setPermission(node, true));
        } catch (RuntimeException failure) {
            attachment.remove();
            throw failure;
        }
        sessions.put(player.getUniqueId(), new Session(attachment, deadline, token));
        getLogger().info("Сессия открыта: " + player.getUniqueId());
        player.sendMessage(message("enabled"));
    }

    private boolean permittedGrants() {
        Set<String> checked = new HashSet<>();
        Set<String> checking = new HashSet<>();
        for (String name : grants) {
            if (!permittedGrant(name, checking, checked)) {
                return false;
            }
        }
        return true;
    }

    private boolean permittedGrant(String node, Set<String> checking, Set<String> checked) {
        String name = node.toLowerCase(Locale.ROOT);
        if (checked.contains(name)) {
            return true;
        }
        if (reserved(name) || name.indexOf('*') >= 0 || checking.size() >= 32
                || checking.size() + checked.size() >= 4096 || !checking.add(name)) {
            return false;
        }
        Permission permission = getServer().getPluginManager().getPermission(name);
        if (permission != null) {
            for (String child : permission.getChildren().keySet()) {
                if (!permittedGrant(child, checking, checked)) {
                    return false;
                }
            }
        }
        checking.remove(name);
        checked.add(name);
        return true;
    }

    private static boolean reserved(String name) {
        return name.startsWith("gstaffmode.");
    }

    private void expire() {
        if (reservations != null) {
            reservations.ready();
        }
        long now = System.nanoTime();
        List<UUID> expired = new ArrayList<>();
        sessions.forEach((id, session) -> {
            Player player = getServer().getPlayer(id);
            if (session.deadline - now <= 0 || player == null || !player.hasPermission(ACTIVATE)) {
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
        completeReservations(now);
    }

    private void completeReservations(long now) {
        Iterator<Map.Entry<UUID, Pending>> iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Pending> entry = iterator.next();
            Pending request = entry.getValue();
            if (!request.result.isDone()) {
                continue;
            }
            iterator.remove();
            UUID id = entry.getKey();
            Player player = getServer().getPlayer(id);
            boolean eligible = !request.cancelled && request.player == player && player.isOnline()
                    && player.hasPermission(ACTIVATE) && request.deadline - now > 0;
            try {
                if (!request.result.join()) {
                    if (eligible) {
                        player.sendMessage(message("reservation-held"));
                    }
                    continue;
                }
                if (eligible && permittedGrants()) {
                    attach(player, request.token, request.deadline);
                } else {
                    reservations.release(id, request.token);
                    if (eligible) {
                        player.sendMessage(message("unsafe-permissions"));
                    }
                }
            } catch (RuntimeException failure) {
                if (!sessions.containsKey(id)) {
                    reservations.release(id, request.token);
                }
                if (eligible) {
                    player.sendMessage(message("reservation-unavailable"));
                }
                if (!(failure instanceof CompletionException)) {
                    getLogger().warning("Не удалось применить временные права G-StaffMode.");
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
        if (reservations != null) {
            List<CompletableFuture<Void>> cleanup = new ArrayList<>();
            pending.forEach((id, request) -> cleanup.add(request.result.handle((granted, failure) -> {
                if (Boolean.TRUE.equals(granted) || failure != null) {
                    reservations.release(id, request.token);
                }
                return null;
            })));
            pending.clear();
            reservations.close(cleanup.toArray(new CompletableFuture<?>[0]));
        }
    }

    private boolean end(UUID id, String reason) {
        Session session = sessions.remove(id);
        if (session == null) {
            Pending request = pending.get(id);
            if (request == null || request.cancelled) {
                return false;
            }
            request.cancelled = true;
            return true;
        }
        // The next node may claim this UUID as soon as the SQL deletion commits.
        session.attachment.remove();
        if (session.token != null) {
            reservations.release(id, session.token);
        }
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
        private final UUID token;

        private Session(PermissionAttachment attachment, long deadline, UUID token) {
            this.attachment = attachment;
            this.deadline = deadline;
            this.token = token;
        }
    }

    private static final class Pending {
        private final Player player;
        private final UUID token;
        private final long deadline;
        private final CompletableFuture<Boolean> result;
        private boolean cancelled;

        private Pending(Player player, UUID token, long deadline, CompletableFuture<Boolean> result) {
            this.player = player;
            this.token = token;
            this.deadline = deadline;
            this.result = result;
        }
    }
}
