package at.vystorm.insomnia.core;

import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.handoff.HandoffSection;
import Vystorm.vystorm_core.handoff.LoadSource;
import Vystorm.vystorm_core.handoff.PlayerHandoff;
import Vystorm.vystorm_core.handoff.SectionCodec;
import at.vystorm.insomnia.dream.DreamQuestStore;
import at.vystorm.insomnia.service.PersistenceService;
import at.vystorm.insomnia.storage.PlayerRecord;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Vystorm Core's player hand-off (capability {@code player-handoff}) for the MySQL storage: section {@code fatigue}
 * (fatigue, sleep debt, stimulants, rested bonus as {@link PlayerRecord#encode}) and section {@code dreamquest} (the
 * player's dream quest chapter). Only created when Core has the capability, so older Core never loads these types.
 */
public final class InsomniaHandoff implements PersistenceService.HandoffLink {
    private final PlayerHandoff handoff;
    private final HandoffSection<String> fatigue;
    private final HandoffSection<String> quest;

    /**
     * @param online the record of a loaded player ({@code null} = not loaded here, Core keeps the stored row)
     * @param quests the dream quest ledger (or {@code null} while dream quests are off)
     */
    public InsomniaHandoff(Plugin plugin, CoreBridge core, PersistenceService persistence, Function<UUID, PlayerRecord> online,
                           Supplier<DreamQuestStore> quests) {
        handoff = CoreApi.handoff();
        fatigue = handoff.register(plugin, "fatigue", 1, SectionCodec.text());
        fatigue.onLoad((player, text, source) -> {
            if (source == LoadSource.LOCAL) return;
            if (source == LoadSource.TAKEN_OVER)
                core.high("Player " + player.getName() + " taken over from a server that stopped answering; fatigue since its last save is lost");
            persistence.arrived(player.getUniqueId(), text == null ? null : PlayerRecord.decode(player.getUniqueId(), text));
        });
        fatigue.onSave(player -> {
            PlayerRecord record = online.apply(player.getUniqueId());
            return record == null ? null : record.encode();
        });
        quest = handoff.register(plugin, "dreamquest", 1, SectionCodec.text());
        quest.onLoad((player, text, source) -> {
            DreamQuestStore store = quests.get();
            if (source == LoadSource.LOCAL || text == null || store == null) return;
            store.adopt(player.getUniqueId(), DreamQuestStore.decode(text));
        });
        quest.onSave(player -> {
            DreamQuestStore store = quests.get();
            return store == null ? null : DreamQuestStore.encode(store.progress(player.getUniqueId()));
        });
    }

    @Override public boolean active() { return handoff.active(); }

    @Override
    public void dirty(UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) { fatigue.dirty(player); quest.dirty(player); }
    }

    /** First thing in onDisable: every online player's data to Core while the plugin still has it. */
    public void saveNow(Plugin plugin) {
        try { handoff.saveNow(plugin); } catch (RuntimeException ignored) { }
    }
}
