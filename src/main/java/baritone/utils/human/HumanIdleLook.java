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
import baritone.api.utils.IPlayerContext;
import baritone.api.utils.Rotation;

/**
 * The "idle look": a slow, small camera wander for moments where the bot is pathing but has no
 * aim target (e.g. during a fall or while a path is being calculated). A human doesn't stare at
 * the last crosshair position while falling — they glance around.
 *
 * <p>Implementation: a mean-reverting random walk around the rotation the camera had when the
 * wander started, clamped to a small amplitude. Purely visual: it never touches the movement
 * input, and it is always active only while no aim target exists, so it cannot fight a real aim
 * or the user's own mouse during manual play.</p>
 */
public final class HumanIdleLook {

    /** Random-walk step per tick (yaw degrees) */
    private static final double STEP_YAW = 0.4;
    /** Random-walk step per tick (pitch degrees) — people look around sideways more than up/down */
    private static final double STEP_PITCH = 0.25;
    /** Mean-reversion strength per tick */
    private static final double PULL = 0.02;

    private final HumanRandom random;

    private boolean armed;
    private boolean active;

    private double baseYaw;
    private double basePitch;
    private double offYaw;
    private double offPitch;

    public HumanIdleLook(HumanRandom random) {
        this.random = random;
    }

    /**
     * Called when a real aim target arrives (or the world changes): the wander stops immediately.
     */
    public void onTargetArrived() {
        this.armed = false;
        this.active = false;
        this.offYaw = 0;
        this.offPitch = 0;
    }

    /**
     * Advances the wander by one tick and, when active, applies it to the camera.
     *
     * @param ctx the player context
     * @return true when a camera rotation was actually applied this tick
     */
    public boolean tick(IPlayerContext ctx) {
        if (!Baritone.settings().humanRotationEnabled.value || !Baritone.settings().humanIdleLookEnabled.value) {
            this.active = false;
            this.armed = false;
            return false;
        }
        if (ctx.player() == null || ctx.player().isFallFlying()) {
            return false; // the elytra owns the camera
        }
        if (!this.armed) {
            this.armed = true;
            this.baseYaw = ctx.playerRotations().getYaw();
            this.basePitch = ctx.playerRotations().getPitch();
            this.active = true;
            return false;
        }
        double amplitude = Baritone.settings().humanIdleLookAmplitude.value;
        this.offYaw += (this.random.nextDouble() - 0.5) * STEP_YAW - this.offYaw * PULL;
        this.offPitch += (this.random.nextDouble() - 0.5) * STEP_PITCH - this.offPitch * PULL;
        this.offYaw = clamp(this.offYaw, amplitude);
        this.offPitch = clamp(this.offPitch, amplitude * 0.6);
        ctx.player().setYRot((float) (this.baseYaw + this.offYaw));
        ctx.player().setXRot(Rotation.clampPitch((float) (this.basePitch + this.offPitch)));
        return true;
    }

    private static double clamp(double v, double max) {
        if (v > max) {
            return max;
        }
        return Math.max(v, -max);
    }
}
