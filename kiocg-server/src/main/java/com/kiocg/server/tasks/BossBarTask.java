package com.kiocg.server.tasks;

import com.kiocg.bukkit.plugin.InternalPlugin;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public abstract class BossBarTask implements Runnable {
    private static final List<BossBarTask> TASKS = new ArrayList<>();

    private final Map<UUID, BossBar> bossbars = new HashMap<>();
    private BukkitTask task;

    protected BossBarTask() {
        TASKS.add(this);
    }

    abstract BossBar createBossBar();

    abstract void updateBossBar(BossBar bossbar, Player player);

    @Override
    public void run() {
        Iterator<Map.Entry<UUID, BossBar>> iter = bossbars.entrySet().iterator();
        while (iter.hasNext()) {
            Map.Entry<UUID, BossBar> entry = iter.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                iter.remove();
                continue;
            }
            updateBossBar(entry.getValue(), player);
        }
    }

    protected int getPeriod() {
        return 1;
    }

    public boolean addPlayer(Player player) {
        if (!this.hasPlayer(player.getUniqueId())) {
            ensureScheduled();
            BossBar bossbar = createBossBar();
            this.bossbars.put(player.getUniqueId(), bossbar);
            this.updateBossBar(bossbar, player);
            player.showBossBar(bossbar);
            return true;
        }
        return false;
    }

    public boolean removePlayer(Player player) {
        BossBar bossbar = this.bossbars.remove(player.getUniqueId());
        if (bossbar != null) {
            player.hideBossBar(bossbar);
            if (this.bossbars.isEmpty()) {
                this.task.cancel();
                this.task = null;
            }
            return true;
        }
        return false;
    }

    public boolean hasPlayer(UUID uuid) {
        return this.bossbars.containsKey(uuid);
    }

    public boolean togglePlayer(Player player) {
        if (addPlayer(player)) {
            return true;
        }
        removePlayer(player);
        return false;
    }

    public static void removeFromAll(Player player) {
        for (BossBarTask task : TASKS) {
            task.removePlayer(player);
        }
    }

    private void ensureScheduled() {
        if (this.task == null || this.task.isCancelled()) {
            this.task = Bukkit.getScheduler().runTaskTimer(InternalPlugin.getInstance(), this, getPeriod(), getPeriod());
        }
    }
}
