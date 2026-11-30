// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.performanceguard.paper;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.Set;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import xyz.gortex.gmcplugins.core.GCoreApi;
import xyz.gortex.gmcplugins.performanceguard.common.TickWindow;
import xyz.gortex.gmcplugins.performanceguard.common.ThrottlePolicy;

public final class PerformanceGuardPlugin extends JavaPlugin implements Listener {
    private enum Signal { REDSTONE, PISTON, MOB_SPAWN, EXPLOSION, INVENTORY_MOVE }

    private final long[] current = new long[Signal.values().length];
    private final long[] last = new long[Signal.values().length];
    private TickWindow ticks;
    private BukkitTask task;
    private long previousTick;
    private int elapsedTicks;
    private int windowTicks;
    private boolean complete;
    private ThrottlePolicy throttle;
    private Set<String> throttleWorlds;

    @Override
    public void onEnable() {
        if (getServer().getServicesManager().load(GCoreApi.class) == null) {
            getLogger().severe("Сервис G-Core недоступен.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        windowTicks = getConfig().getInt("window-ticks");
        if (!getConfig().isInt("window-ticks") || windowTicks < 20 || windowTicks > 1200) {
            getLogger().severe("window-ticks должен быть целым числом от 20 до 1200.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        ticks = new TickWindow(windowTicks);
        if (getConfig().getBoolean("hopper-throttle.enabled")) {
            throttleWorlds = new HashSet<>(getConfig().getStringList("hopper-throttle.worlds"));
            try {
                if (throttleWorlds.isEmpty()) {
                    throw new IllegalArgumentException("Для ограничения укажите миры в hopper-throttle.worlds.");
                }
                throttle = new ThrottlePolicy(getConfig().getDouble("hopper-throttle.enter-ms"),
                        getConfig().getDouble("hopper-throttle.release-ms"));
            } catch (IllegalArgumentException invalid) {
                getLogger().severe(invalid.getMessage());
                getServer().getPluginManager().disablePlugin(this);
                return;
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        task = getServer().getScheduler().runTaskTimer(this, this::sample, 1, 1);
    }

    private void sample() {
        long now = System.nanoTime();
        if (elapsedTicks != 0 || complete) {
            ticks.record(now - previousTick);
        }
        previousTick = now;
        if (++elapsedTicks == windowTicks) {
            System.arraycopy(current, 0, last, 0, last.length);
            Arrays.fill(current, 0);
            complete = true;
            elapsedTicks = 0;
            if (throttle != null) {
                throttle.sample(ticks.millisecondsPerTickInterval().orElse(Double.NaN));
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 0 && !(args.length == 1 && args[0].equalsIgnoreCase("status"))) {
            return false;
        }
        if (ticks == null || !complete) {
            sender.sendMessage(getConfig().getString("messages.collecting", "Собираю данные первого окна."));
            return true;
        }
        OptionalDouble interval = ticks.millisecondsPerTickInterval();
        String time = interval.isPresent() ? String.format(Locale.ROOT, "%.1f", interval.getAsDouble()) : "—";
        String template = getConfig().getString("messages.status");
        if (template == null) {
            template = "{mode} · TPS {tps} · MSPT {mspt} · {interval} мс между тиками.";
        }
        double[] tps = getServer().getTPS();
        String tpsValue = metric(tps.length == 0 ? Double.NaN : tps[0], 2);
        String msptValue = metric(getServer().getAverageTickTime(), 1);
        String mode = throttle != null && throttle.active() ? "ограничение воронок" : "наблюдение";
        sender.sendMessage(template.replace("{mode}", mode).replace("{interval}", time)
                .replace("{tps}", tpsValue).replace("{mspt}", msptValue)
                .replace("{ticks}", Integer.toString(windowTicks))
                .replace("{redstone}", count(Signal.REDSTONE)).replace("{pistons}", count(Signal.PISTON))
                .replace("{spawns}", count(Signal.MOB_SPAWN)).replace("{explosions}", count(Signal.EXPLOSION))
                .replace("{transfers}", count(Signal.INVENTORY_MOVE)));
        return true;
    }

    private static String metric(double value, int precision) {
        return !Double.isFinite(value) || value < 0 ? "—" : String.format(Locale.ROOT, "%." + precision + "f", value);
    }

    private String count(Signal signal) { return Long.toString(last[signal.ordinal()]); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void redstone(BlockRedstoneEvent event) {
        if (event.getOldCurrent() != event.getNewCurrent()) {
            current[Signal.REDSTONE.ordinal()]++;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pistons(BlockPistonExtendEvent event) { current[Signal.PISTON.ordinal()]++; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pistons(BlockPistonRetractEvent event) { current[Signal.PISTON.ordinal()]++; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void spawn(CreatureSpawnEvent event) { current[Signal.MOB_SPAWN.ordinal()]++; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void explode(EntityExplodeEvent event) { current[Signal.EXPLOSION.ordinal()]++; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void transfer(InventoryMoveItemEvent event) { current[Signal.INVENTORY_MOVE.ordinal()]++; }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void throttleHoppers(InventoryMoveItemEvent event) {
        if (throttle == null || !throttle.active() || event.getInitiator().getType() != InventoryType.HOPPER) {
            return;
        }
        org.bukkit.Location location = event.getInitiator().getLocation();
        if (location != null && location.getWorld() != null && throttleWorlds.contains(location.getWorld().getName())) {
            event.setCancelled(true);
        }
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
        }
    }
}
