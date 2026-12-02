// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.performanceguard.paper;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import xyz.gortex.gmcplugins.core.GCoreApi;
import xyz.gortex.gmcplugins.performanceguard.common.TickWindow;
import xyz.gortex.gmcplugins.performanceguard.common.ThrottlePolicy;

public final class PerformanceGuardPlugin extends JavaPlugin implements Listener {
    private enum Signal { REDSTONE, PISTON, MOB_SPAWN, TNT_PRIMED, EXPLOSION, INVENTORY_MOVE, BLOCKED_HOPPER }

    private final long[] current = new long[Signal.values().length];
    private final long[] last = new long[Signal.values().length];
    private Map<UUID, long[]> worldCurrent = new HashMap<>();
    private Map<UUID, long[]> worldLast = Collections.emptyMap();
    private Map<ChunkKey, long[]> chunkCurrent = new HashMap<>();
    private Map<ChunkKey, long[]> chunkLast = Collections.emptyMap();
    private int chunkLimit;
    private Set<UUID> chunkCurrentOverflow = new HashSet<>();
    private Set<UUID> chunkLastOverflow = Collections.emptySet();
    private TickWindow ticks;
    private BukkitTask task;
    private long previousTick;
    private boolean started;
    private double windowInterval;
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
        chunkLimit = getConfig().getInt("chunk-tracking-limit", 1024);
        if (!getConfig().isInt("chunk-tracking-limit") || chunkLimit < 0 || chunkLimit > 8192) {
            getLogger().severe("chunk-tracking-limit должен быть целым числом от 0 до 8192.");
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
        if (!started) {
            started = true;
            previousTick = now;
            Arrays.fill(current, 0);
            worldCurrent.clear();
            chunkCurrent.clear();
            chunkCurrentOverflow.clear();
            return;
        }
        ticks.record(now - previousTick);
        previousTick = now;
        if (++elapsedTicks == windowTicks) {
            System.arraycopy(current, 0, last, 0, last.length);
            Arrays.fill(current, 0);
            worldLast = worldCurrent;
            worldCurrent = new HashMap<>();
            chunkLast = chunkCurrent;
            chunkCurrent = new HashMap<>();
            chunkLastOverflow = chunkCurrentOverflow;
            chunkCurrentOverflow = new HashSet<>();
            windowInterval = ticks.millisecondsPerTickInterval().orElse(Double.NaN);
            complete = true;
            elapsedTicks = 0;
            if (throttle != null) {
                throttle.sample(windowInterval, getServer().getAverageTickTime());
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean inspect = args.length == 5 && "inspect".equalsIgnoreCase(args[0])
                && "chunk".equalsIgnoreCase(args[1]);
        if (!inspect && (args.length > 2 || (args.length > 0 && !args[0].equalsIgnoreCase("status")))) {
            return false;
        }
        World world = inspect ? getServer().getWorld(args[2])
                : args.length == 2 ? getServer().getWorld(args[1]) : null;
        if ((inspect || args.length == 2) && world == null) {
            sender.sendMessage(getConfig().getString("messages.world-unknown", "Мир не загружен."));
            return true;
        }
        long[] counts = world == null ? last : worldLast.get(world.getUID());
        if (inspect) {
            if (chunkLimit == 0) {
                sender.sendMessage(getConfig().getString("messages.chunk-disabled", "Учёт по чанкам отключён."));
                return true;
            }
            int x;
            int z;
            try {
                x = Integer.parseInt(args[3]);
                z = Integer.parseInt(args[4]);
            } catch (NumberFormatException invalid) {
                return false;
            }
            counts = chunkLast.get(new ChunkKey(world.getUID(), x, z));
            if (counts == null && chunkLastOverflow.contains(world.getUID())) {
                sender.sendMessage(getConfig().getString("messages.chunk-unknown",
                        "Для чанка нет данных: в этом окне исчерпан лимит учёта."));
                return true;
            }
            String header = getConfig().getString("messages.chunk-scope",
                    "Чанк {x}, {z} в мире {world}. TPS и MSPT общие для сервера.");
            sender.sendMessage(header.replace("{x}", Integer.toString(x)).replace("{z}", Integer.toString(z))
                    .replace("{world}", world.getName()));
        } else if (world != null) {
            String header = getConfig().getString("messages.world-scope", "Мир {world}. TPS и MSPT общие для сервера.");
            sender.sendMessage(header.replace("{world}", world.getName()));
        }
        if (ticks == null || !complete) {
            sender.sendMessage(getConfig().getString("messages.collecting", "Собираю данные первого окна."));
            return true;
        }
        String time = metric(windowInterval, 1);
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
                .replace("{redstone}", count(counts, Signal.REDSTONE)).replace("{pistons}", count(counts, Signal.PISTON))
                .replace("{spawns}", count(counts, Signal.MOB_SPAWN)).replace("{tnt}", count(counts, Signal.TNT_PRIMED))
                .replace("{explosions}", count(counts, Signal.EXPLOSION))
                .replace("{transfers}", count(counts, Signal.INVENTORY_MOVE))
                .replace("{blocked-hoppers}", count(counts, Signal.BLOCKED_HOPPER)));
        return true;
    }

    private static String metric(double value, int precision) {
        return !Double.isFinite(value) || value < 0 ? "—" : String.format(Locale.ROOT, "%." + precision + "f", value);
    }

    private static String count(long[] counts, Signal signal) {
        return Long.toString(counts == null ? 0 : counts[signal.ordinal()]);
    }

    private void record(Signal signal, Block block) {
        record(signal, block.getWorld(), block.getX(), block.getZ());
    }

    private void record(Signal signal, Location location) {
        if (location == null) {
            current[signal.ordinal()]++;
        } else {
            record(signal, location.getWorld(), location.getBlockX(), location.getBlockZ());
        }
    }

    private void record(Signal signal, World world, int x, int z) {
        current[signal.ordinal()]++;
        if (world != null) {
            UUID id = world.getUID();
            worldCurrent.computeIfAbsent(id, key -> new long[current.length])[signal.ordinal()]++;
            if (chunkLimit == 0) {
                return;
            }
            ChunkKey key = new ChunkKey(id, x >> 4, z >> 4);
            long[] counts = chunkCurrent.get(key);
            if (counts != null) {
                counts[signal.ordinal()]++;
            } else if (chunkCurrent.size() < chunkLimit) {
                counts = new long[current.length];
                counts[signal.ordinal()] = 1;
                chunkCurrent.put(key, counts);
            } else {
                chunkCurrentOverflow.add(id);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void redstone(BlockRedstoneEvent event) {
        if (event.getOldCurrent() != event.getNewCurrent()) {
            record(Signal.REDSTONE, event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pistons(BlockPistonExtendEvent event) { record(Signal.PISTON, event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pistons(BlockPistonRetractEvent event) { record(Signal.PISTON, event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void spawn(CreatureSpawnEvent event) { record(Signal.MOB_SPAWN, event.getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void spawn(EntitySpawnEvent event) {
        if (event.getEntity() instanceof TNTPrimed) {
            record(Signal.TNT_PRIMED, event.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void explode(EntityExplodeEvent event) { record(Signal.EXPLOSION, event.getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void explode(BlockExplodeEvent event) { record(Signal.EXPLOSION, event.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void transfer(InventoryMoveItemEvent event) {
        record(Signal.INVENTORY_MOVE, event.getInitiator().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void unload(WorldUnloadEvent event) {
        UUID world = event.getWorld().getUID();
        worldCurrent.remove(world);
        worldLast.remove(world);
        chunkCurrent.keySet().removeIf(key -> key.world.equals(world));
        chunkLast.keySet().removeIf(key -> key.world.equals(world));
        chunkCurrentOverflow.remove(world);
        chunkLastOverflow.remove(world);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void throttleHoppers(InventoryMoveItemEvent event) {
        if (throttle == null || !throttle.active() || event.getInitiator().getType() != InventoryType.HOPPER) {
            return;
        }
        Location location = event.getInitiator().getLocation();
        if (location != null && location.getWorld() != null && throttleWorlds.contains(location.getWorld().getName())) {
            record(Signal.BLOCKED_HOPPER, location);
            event.setCancelled(true);
        }
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
        }
    }

    private static final class ChunkKey {
        private final UUID world;
        private final int x;
        private final int z;

        private ChunkKey(UUID world, int x, int z) {
            this.world = world;
            this.x = x;
            this.z = z;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof ChunkKey)) {
                return false;
            }
            ChunkKey key = (ChunkKey) other;
            return x == key.x && z == key.z && world.equals(key.world);
        }

        @Override
        public int hashCode() {
            return (31 * world.hashCode() + x) * 31 + z;
        }
    }
}
