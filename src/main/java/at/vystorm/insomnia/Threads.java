package at.vystorm.insomnia;

import Vystorm.vystorm_core.schedule.TaskGroup;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Where work runs (Folia). On Paper everything stays on the main thread as before. On Folia each player's work runs
 * on the thread of the region he is in, and work about a place or an entity on the thread that owns it. Without
 * Core's tasks (tests) work runs right away; on Folia while stopping, work for another region is dropped.
 */
public final class Threads {
    private static volatile TaskGroup group;

    private Threads() {}

    /** Set by the start (and cleared when the plugin stops). */
    public static void use(TaskGroup tasks) { group = tasks; }

    /** Whether the server runs regions on their own threads (Folia). */
    public static boolean folia() { return TaskGroup.regionThreaded(); }

    /** Every online player, on Folia each on his own thread. */
    public static void eachPlayer(Consumer<Player> work) {
        if (!folia()) {
            for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) work.accept(player);
            return;
        }
        TaskGroup tasks = group;
        if (tasks == null) return; // stopping
        try { tasks.eachPlayer(work); } catch (RuntimeException stopping) { /* plugin is being disabled */ }
    }

    /** Work about an entity on its thread: right away when already there (always on Paper); false when it did not run. */
    public static boolean on(Entity entity, Runnable work) {
        if (!folia() || TaskGroup.owns(entity)) { work.run(); return true; }
        TaskGroup tasks = group;
        if (tasks == null) return false; // stopping: the entity of another region stays as it is
        try { return tasks.runFor(entity, work); } catch (RuntimeException stopping) { return false; }
    }

    /** Work for an entity one tick later on its thread (after the event that asked for it); right away without tasks (tests). */
    public static void next(Entity entity, Runnable work) {
        TaskGroup tasks = group;
        if (tasks == null) { if (!folia()) work.run(); return; }
        try { tasks.entity(entity, work); } catch (RuntimeException stopping) { /* plugin is being disabled */ }
    }

    /** Whether this thread may touch the entity: always on Paper, on Folia only the thread that owns it. */
    public static boolean owns(Entity entity) { return !folia() || TaskGroup.owns(entity); }

    /** Whether this thread may touch the place: always on Paper, on Folia only the thread of its region. */
    public static boolean owns(Location at) { return !folia() || TaskGroup.owns(at); }

    /** Work about a place on the thread that owns it (Folia), else right here. */
    public static void at(Location at, Runnable work) {
        TaskGroup tasks = group;
        if (owns(at)) { work.run(); return; }
        if (tasks == null) return;
        try { tasks.region(at, work); } catch (RuntimeException stopping) { /* plugin is being disabled */ }
    }
}
