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
import baritone.api.Settings;
import baritone.api.utils.Rotation;

/**
 * State machine that turns "snap the camera to the target" into a human-like head movement:
 *
 * <ul>
 *   <li>the look travels from the current rotation to the target over several ticks, with an
 *       ease-in/ease-out (cubic) profile and a variable speed (random per sweep, scaled by fatigue)</li>
 *   <li>with a small probability the sweep slightly <b>overshoots</b> the target and settles back
 *       (a short corrective phase), exactly like a real mouse sweep past the aim point</li>
 *   <li>independent per-tick <b>micro-noise</b> is added, so the look never sits perfectly still
 *       on target (the caller quantizes to mouse steps, which keeps the result realistic)</li>
 *   <li>for block interactions, the target itself is jittered once (random point of the face,
 *       not the exact center)</li>
 * </ul>
 *
 * <p>One instance is used per aim processor; forks (pathfinding simulation) get a fresh,
 * inactive instance, so simulated sweeps can never corrupt the real one.</p>
 */
public final class HumanAim {

    private static final double NEW_TARGET_EPSILON = 0.05;
    private static final int MAX_SWEEP_TICKS = 40;

    private final HumanRandom random;

    private boolean active;
    private boolean isInteract;

    private double startYaw;
    private double startPitch;
    private double targetYaw;
    private double targetPitch;
    private double overshootYaw;
    private double overshootPitch;

    private int ticksMain;
    private int ticksSettle;
    private int tickIndex;

    private double noiseYaw;
    private double noisePitch;

    /** Last target rotation registered; NaN until the first one (also used as the resting angle) */
    private double lastTargetYaw = Double.NaN;
    private double lastTargetPitch = Double.NaN;

    public HumanAim(HumanRandom random) {
        this.random = random;
    }

    /**
     * Registers the target rotation for this tick. Starts a new sweep only when the target
     * actually moved (movements re-assert the same rotation every tick; that must not restart
     * the sweep).
     *
     * @param rotation      the desired rotation (center of the face for interactions)
     * @param blockInteract whether the look is aimed at a block to interact with
     * @param prev          the rotation the camera is currently at (sweep start point)
     */
    public void onTargetUpdate(Rotation rotation, boolean blockInteract, Rotation prev) {
        if (!enabled()) {
            // feature off: forget every angle so yaw()/pitch() return NaN and the caller
            // falls back to the exact stock rotation (no stale target can pin the camera)
            this.active = false;
            this.lastTargetYaw = Double.NaN;
            this.lastTargetPitch = Double.NaN;
            this.targetYaw = Double.NaN;
            this.targetPitch = Double.NaN;
            this.noiseYaw = 0;
            this.noisePitch = 0;
            return;
        }
        double yaw = rotation.getYaw();
        double pitch = rotation.getPitch();
        boolean newTarget = Double.isNaN(this.lastTargetYaw)
                || Math.abs(wrap(yaw - this.lastTargetYaw)) > NEW_TARGET_EPSILON
                || Math.abs(pitch - this.lastTargetPitch) > NEW_TARGET_EPSILON;
        this.lastTargetYaw = yaw;
        this.lastTargetPitch = pitch;
        if (!newTarget) {
            return;
        }
        this.isInteract = blockInteract;

        // random point of the face: a one-shot jitter baked into the target itself
        if (blockInteract) {
            this.targetYaw = yaw + (this.random.nextDouble() - 0.5) * 2 * faceJitter();
            this.targetPitch = pitch + (this.random.nextDouble() - 0.5) * 2 * faceJitter();
        } else {
            this.targetYaw = yaw;
            this.targetPitch = pitch;
        }

        this.startYaw = prev.getYaw();
        this.startPitch = prev.getPitch();
        this.active = true;

        double deltaYaw = wrap(this.targetYaw - this.startYaw);
        double deltaPitch = wrap(this.targetPitch - this.startPitch);
        double maxDelta = Math.max(Math.abs(deltaYaw), Math.abs(deltaPitch));

        double speed = this.random.uniform(minSpeed(), maxSpeed());
        if (this.isInteract) {
            // aiming at a block to break/interact must converge in a few ticks: the crosshair
            // only deals damage while it is on the block. But not "snappy" fast either — a head
            // turn of 600 deg/s reads as a bot. Floor at half the configured max speed
            // (at least 16 deg/s), which keeps a 90-degree turn to ~5-6 ticks.
            speed = Math.max(speed, Math.max(16.0, maxSpeed() * 0.5));
        } else {
            // casual glances (walking direction, looking around) are slower
            speed *= 0.7;
        }
        speed = Math.max(1.0, speed / this.random.fatigue());
        this.ticksMain = (int) Math.min(MAX_SWEEP_TICKS, Math.max(1, Math.ceil(maxDelta / speed)));
        this.tickIndex = 0;
        this.noiseYaw = 0;
        this.noisePitch = 0;

        // light overshoot then a correction: only for meaningful moves
        if (maxDelta > 4 && this.random.chance(overshootChance())) {
            double amp = this.random.uniform(0.3, 1.0) * overshootMagnitude() * this.random.fatigue();
            this.overshootYaw = Math.signum(deltaYaw) * amp;
            this.overshootPitch = Math.signum(deltaPitch) * amp * 0.6;
            this.ticksSettle = Math.max(1, this.ticksMain / 3);
        } else {
            this.overshootYaw = 0;
            this.overshootPitch = 0;
            this.ticksSettle = 0;
        }
    }

    /**
     * Advances the sweep by one game tick and re-rolls the micro-noise.
     */
    public void tick() {
        if (!this.active) {
            return;
        }
        this.tickIndex++;
        double noise = this.random.uniform(0, microNoise());
        if (this.isInteract) {
            // while aiming at a block to hit, keep the crosshair steady on the face
            // (a few tenths of a degree of drift, not a jittering reticle)
            noise *= 0.25;
        }
        this.noiseYaw = (this.random.nextDouble() - 0.5) * 2 * noise;
        this.noisePitch = (this.random.nextDouble() - 0.5) * 2 * noise * 0.7;
        if (this.tickIndex >= this.ticksMain + this.ticksSettle) {
            this.active = false;
            this.noiseYaw = 0;
            this.noisePitch = 0;
        }
    }

    /**
     * @return the yaw the camera should be at right now (sweep angle, or target + micro-noise
     *         once the sweep is done; NaN when no target was ever registered)
     */
    public double yaw() {
        if (Double.isNaN(this.targetYaw)) {
            return Double.NaN;
        }
        if (!this.active) {
            return this.targetYaw + this.noiseYaw;
        }
        return angleAt(this.startYaw, wrap(this.targetYaw - this.startYaw), this.overshootYaw) + this.noiseYaw;
    }

    /**
     * @return the pitch the camera should be at right now (sweep angle, or target + micro-noise
     *         once the sweep is done; NaN when no target was ever registered)
     */
    public double pitch() {
        if (Double.isNaN(this.targetPitch)) {
            return Double.NaN;
        }
        if (!this.active) {
            return this.targetPitch + this.noisePitch;
        }
        return angleAt(this.startPitch, wrap(this.targetPitch - this.startPitch), this.overshootPitch) + this.noisePitch;
    }

    /**
     * Cancels any in-flight sweep (world change, teleport, ...).
     */
    public void reset() {
        this.active = false;
        this.lastTargetYaw = Double.NaN;
        this.lastTargetPitch = Double.NaN;
        this.noiseYaw = 0;
        this.noisePitch = 0;
    }

    private double angleAt(double start, double delta, double overshoot) {
        int total = this.ticksMain + this.ticksSettle;
        if (this.tickIndex >= total) {
            return start + delta;
        }
        if (this.ticksSettle == 0) {
            // pure ease-in/ease-out to the target
            return start + delta * easeInOutCubic((double) this.tickIndex / this.ticksMain);
        }
        if (this.tickIndex <= this.ticksMain) {
            // phase 1: ease in past the target by the overshoot amount
            return start + (delta + overshoot) * easeInCubic((double) this.tickIndex / this.ticksMain);
        }
        // phase 2: settle back to the target
        double t = (double) (this.tickIndex - this.ticksMain) / this.ticksSettle;
        return start + delta + overshoot * (1 - easeOutQuad(t));
    }

    private static double easeInCubic(double t) {
        t = clamp01(t);
        return t * t * t;
    }

    private static double easeOutQuad(double t) {
        t = clamp01(t);
        return 1 - (1 - t) * (1 - t);
    }

    private static double easeInOutCubic(double t) {
        t = clamp01(t);
        return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
    }

    private static double clamp01(double t) {
        return t < 0 ? 0 : t > 1 ? 1 : t;
    }

    /** Normalizes an angle difference to {@code [-180, 180)} */
    static double wrap(double degrees) {
        double a = degrees % 360;
        if (a >= 180) {
            a -= 360;
        }
        if (a < -180) {
            a += 360;
        }
        return a;
    }

    private static Settings s() {
        return Baritone.settings();
    }

    private static boolean enabled() {
        return s().humanRotationEnabled.value;
    }

    private static double minSpeed() {
        return s().humanRotationSpeedMin.value;
    }

    private static double maxSpeed() {
        return s().humanRotationSpeedMax.value;
    }

    private static double overshootChance() {
        return s().humanRotationOvershootChance.value;
    }

    private static double overshootMagnitude() {
        return s().humanRotationOvershootDegrees.value;
    }

    private static double microNoise() {
        return s().humanRotationMicroNoise.value;
    }

    private static double faceJitter() {
        return s().humanFaceJitter.value;
    }
}
