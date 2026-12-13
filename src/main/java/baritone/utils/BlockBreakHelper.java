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

package baritone.utils;

import baritone.api.BaritoneAPI;
import baritone.api.utils.IPlayerContext;
import baritone.utils.accessor.IPlayerControllerMP;
import baritone.utils.human.Humanizer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * @author Brady
 * @since 8/25/2018
 */
public final class BlockBreakHelper {
    // base ticks between block breaks caused by tick logic
    private static final int BASE_BREAK_DELAY = 1;

    private final IPlayerContext ctx;
    private boolean wasHitting;
    private int breakDelayTimer = 0;

    // --- humanization state (all inert while humanMineEnabled is off) ---
    private BlockPos breakingBlock;
    private int humanReactionTicks = 0; // gaussian "noticed the block" delay before the first hit
    private int humanGapTicks = 0;      // pause after a block broke, before the next one may be hit
    private int humanMissTicks = 0;     // missed click: the arm swings, no damage

    BlockBreakHelper(IPlayerContext ctx) {
        this.ctx = ctx;
    }

    public void stopBreakingBlock() {
        // The player controller will never be null, but the player can
        if (ctx.player() != null && wasHitting) {
            ctx.playerController().setHittingBlock(false);
            ctx.playerController().resetBlockRemoving();
            wasHitting = false;
        }
        this.resetHumanState();
    }

    private void resetHumanState() {
        this.breakingBlock = null;
        this.humanReactionTicks = 0;
        this.humanGapTicks = 0;
        this.humanMissTicks = 0;
    }

    public void tick(boolean isLeftClick) {
        if (breakDelayTimer > 0) {
            breakDelayTimer--;
            return;
        }
        if (this.humanGapTicks > 0) {
            this.humanGapTicks--;
            return;
        }
        HitResult trace = ctx.objectMouseOver();
        boolean isBlockTrace = trace != null && trace.getType() == HitResult.Type.BLOCK;

        if (isLeftClick && isBlockTrace) {
            BlockPos pos = ((BlockHitResult) trace).getBlockPos();
            if (!pos.equals(this.breakingBlock)) {
                // a (new) block is being targeted: a human needs a gaussian reaction time
                // before the first swing
                this.breakingBlock = pos;
                this.humanReactionTicks = Humanizer.get().sampleReactionTicks();
            }
            if (this.humanReactionTicks > 0) {
                this.humanReactionTicks--;
                // make sure no stale break state from a previously targeted block carries over
                ctx.playerController().setHittingBlock(false);
                return;
            }
            ctx.playerController().setHittingBlock(wasHitting);
            if (this.humanMissTicks > 0) {
                this.humanMissTicks--;
                // the arm still swings — a fumbled hit, no damage this tick.
                // keep the original isHittingBlock=false end-of-tick invariant
                ctx.player().swing(InteractionHand.MAIN_HAND);
                ctx.playerController().setHittingBlock(false);
                return;
            }
            if (ctx.playerController().hasBrokenBlock()) {
                ctx.playerController().syncHeldItem();
                ctx.playerController().clickBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection());
                ctx.player().swing(InteractionHand.MAIN_HAND);
            } else {
                if (ctx.playerController().onPlayerDamageBlock(((BlockHitResult) trace).getBlockPos(), ((BlockHitResult) trace).getDirection())) {
                    ctx.player().swing(InteractionHand.MAIN_HAND);
                }
                if (ctx.playerController().hasBrokenBlock()) { // block broken this tick
                    // break delay timer only applies for multi-tick block breaks like vanilla
                    breakDelayTimer = BaritoneAPI.getSettings().blockBreakSpeed.value - BASE_BREAK_DELAY;
                    // must reset controller's destroy delay to prevent the client from delaying itself unnecessarily
                    ((IPlayerControllerMP) ctx.minecraft().gameMode).setDestroyDelay(0);
                    this.humanGapTicks = Humanizer.get().sampleGapTicks();
                } else {
                    // mid-break: occasionally fumble a hit (miss chance scales with fatigue)
                    this.humanMissTicks = Humanizer.get().sampleMissTicks();
                }
            }
            // if true, we're breaking a block. if false, we broke the block this tick
            wasHitting = !ctx.playerController().hasBrokenBlock();
            // this value will be reset by the MC client handling mouse keys
            // since we're not spoofing the click keybind to the client, the client will stop the break if isDestroyingBlock is true
            // we store and restore this value on the next tick to determine if we're breaking a block
            ctx.playerController().setHittingBlock(false);
        } else {
            wasHitting = false;
            // crosshair left (or click released): fresh reaction time for the next block
            this.breakingBlock = null;
            this.humanReactionTicks = 0;
            this.humanMissTicks = 0;
        }
    }
}
