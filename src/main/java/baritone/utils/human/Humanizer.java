/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.utils.human;

import baritone.Baritone;
import net.minecraft.world.entity.player.Player;

/**
 * Glue between the humanization features and the rest of Baritone.
 *
 * <p>It owns the shared {@link HumanRandom} instance (fatigue + all random draws), the delayed
 * tool-switch timer, and a few convenience samplers that read the {@code human*} settings so the
 * hook points (BlockBreakHelper, MovementHelper, MineProcess...) stay small.</p>
 *
 * <p>Ticked once per game tick from {@code InputOverrideHandler#onTick}.</p>
 */
public final class Humanizer {

    private static final Humanizer INSTANCE = new Humanizer();

    private final HumanRandom random = new HumanRandom();

    /** Slot waiting to be selected, or -1 when nothing is pending */
    private int pendingSlot = -1;
    /** Ticks remaining before the pending slot is applied */
    private int pendingSlotTicks = 0;
    /** Player whose inventory the pending slot belongs to */
    private Player pendingPlayer;

    private Humanizer() {}

    public static Humanizer get() {
        return INSTANCE;
    }

    /** @return the shared random source (fatigue, gaussian, log-normal, ...) */
    public HumanRandom random() {
        return this.random;
    }

    /**
     * Advances shared state by one game tick: drifts the fatigue factor and applies the pending
     * tool switch when its timer elapses.
     */
    public void onTick() {
        this.random.tick();
        if (this.pendingSlotTicks > 0) {
            this.pendingSlotTicks--;
            if (this.pendingSlotTicks == 0 && this.pendingSlot >= 0) {
                int slot = this.pendingSlot;
                Player player = this.pendingPlayer;
                this.pendingSlot = -1;
                this.pendingPlayer = null;
                applySlot(player, slot);
            }
        }
    }

    /**
     * Requests a hotbar selection, delayed by 0 to {@code humanToolSwitchDelay} extra ticks
     * (gated by the movement/inventory humanization master switch). A human doesn't flip the
     * scroll wheel in the exact same tick they start swinging.
     *
     * <p>Later requests win: a new request before the timer elapses replaces the pending one.</p>
     *
     * @param player the local player (its inventory gets the slot)
     * @param slot   the slot to select
     */
    public void queueSlotChange(Player player, int slot) {
        int maxDelay = Baritone.settings().humanToolSwitchDelay.value;
        if (!Baritone.settings().humanMovementEnabled.value || maxDelay <= 0 || player == null) {
            applySlot(player, slot);
            return;
        }
        this.pendingSlot = slot;
        this.pendingPlayer = player;
        this.pendingSlotTicks = (int) Math.round(this.random.uniform(0, maxDelay + 0.99));
    }

    private static void applySlot(Player player, int slot) {
        try {
            if (player != null && slot != player.getInventory().getSelectedSlot()) {
                player.getInventory().setSelectedSlot(slot);
            }
        } catch (Exception ignored) {
            // never let a cosmetic delay break real pathing
        }
    }

    /** Hard cap (ticks) on the reaction delay: a gaussian tail times fatigue must never hold the bot */
    private static final int MAX_REACTION_TICKS = 8;
    /** Hard cap (ticks) on the gap delay between two broken blocks */
    private static final int MAX_GAP_TICKS = 6;

    /**
     * Gaussian reaction delay (ticks) before starting to hit a new block, scaled by fatigue.
     * Humans need a few ticks to notice a block and start swinging. Capped at
     * {@value #MAX_REACTION_TICKS} ticks so the tail of the distribution can never stall the bot.
     */
    public int sampleReactionTicks() {
        if (!Baritone.settings().humanMineEnabled.value) {
            return 0;
        }
        double mean = Baritone.settings().humanMineReactionMean.value;
        double std = Baritone.settings().humanMineReactionStdDev.value;
        return (int) Math.min(MAX_REACTION_TICKS, Math.max(0, Math.round(this.random.gaussian(mean * this.random.fatigue(), std))));
    }

    /**
     * Log-normal pause (ticks) after a block has broken, before the next one may be hit.
     * Mostly short, occasionally longer. Capped at {@value #MAX_GAP_TICKS} ticks.
     */
    public int sampleGapTicks() {
        if (!Baritone.settings().humanMineEnabled.value) {
            return 0;
        }
        double mean = Baritone.settings().humanMineGapMean.value;
        double sigma = Math.max(0.1, Math.min(1.5, Baritone.settings().humanMineGapStdDev.value));
        return (int) Math.min(MAX_GAP_TICKS, Math.max(0, Math.round(this.random.logNormal(mean * this.random.fatigue(), sigma))));
    }

    /**
     * Short summary of the internal state, used by the stall detector log lines so a stuck bot
     * can be diagnosed from the latest log.
     */
    public String stateSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("fatigue=").append(String.format(java.util.Locale.ROOT, "%.2f", this.random.fatigue()));
        if (this.pendingSlotTicks > 0 && this.pendingSlot >= 0) {
            sb.append(" toolSwitch=").append(this.pendingSlotTicks).append("t->slot").append(this.pendingSlot);
        }
        return sb.toString();
    }

    /**
     * @return whether the next damage tick should be a "missed click" (the arm swings, but no
     *         damage is dealt), and for how many ticks (1 to {@code humanMineMissTicks}).
     */
    public int sampleMissTicks() {
        if (!Baritone.settings().humanMineEnabled.value) {
            return 0;
        }
        double chance = Baritone.settings().humanMineMissChance.value;
        if (this.random.chance(chance)) {
            int max = Math.max(1, Baritone.settings().humanMineMissTicks.value);
            return (int) Math.ceil(this.random.uniform(1, max));
        }
        return 0;
    }

    /**
     * Rolls the "mine a slightly farther ore first" variation for {@code MineProcess}.
     *
     * @return {@code true} when the process should skip its closest target for this round
     */
    public boolean rollOrderVariation() {
        return Baritone.settings().humanMineEnabled.value
                && this.random.chance(Baritone.settings().humanMineOrderVariationChance.value);
    }

    /**
     * Rolls a 1-tick delay of the jump input (only meaningful for flat, edge-free walking).
     */
    public boolean rollJumpTimingDelay() {
        return Baritone.settings().humanMovementEnabled.value
                && this.random.chance(Baritone.settings().humanJumpTimingChance.value);
    }

    /**
     * Rolls a 1-tick delay of sprint start (the player walks one tick before sprinting).
     */
    public boolean rollSprintDelay() {
        return Baritone.settings().humanMovementEnabled.value
                && this.random.chance(Baritone.settings().humanSprintDelayChance.value);
    }

    /**
     * Rolls a 1-tick hesitation between two flat movements.
     */
    public boolean rollMicroPause() {
        return Baritone.settings().humanMovementEnabled.value
                && this.random.chance(Baritone.settings().humanMicroPauseChance.value);
    }
}
