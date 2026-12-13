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

/**
 * The single source of randomness for all humanization features.
 *
 * <p>Centralizing the random generation (instead of scattering {@code Math.random()} calls)
 * makes the humanization behavior tunable and consistent. It provides:</p>
 * <ul>
 *   <li>a uniform draw in {@code [0, 1)}</li>
 *   <li>a Gaussian (normal) sample, via Box-Muller</li>
 *   <li>a log-normal sample, useful for "mostly short, occasionally long" delays</li>
 *   <li>a slowly drifting <b>fatigue</b> factor in {@code [0.75, 1.35]}: a mean-reverting random
 *       walk that varies over a few minutes, so the bot's pace is not perfectly steady over a
 *       whole session (a tired "player" moves and reacts a bit slower, a fresh one a bit faster)</li>
 * </ul>
 *
 * <p>This class is only used from the client (game) thread; it is not thread-safe by design.</p>
 */
public final class HumanRandom {

    /** Fatigue can't make the bot faster than 25% of the nominal pace... */
    private static final double MIN_FATIGUE = 0.75;
    /** ...nor slower than 35% of it */
    private static final double MAX_FATIGUE = 1.35;
    /** Per-tick step of the fatigue random walk (kept tiny: a full drift takes minutes) */
    private static final double FATIGUE_STEP = 0.004;
    /** Pull of the mean reversion back towards 1.0 */
    private static final double FATIGUE_PULL = 0.0005;

    private double cachedGaussian;
    private boolean hasCachedGaussian = false;

    private double fatigue = 1.0;

    private long state0 = System.nanoTime();
    private long state1 = System.nanoTime() ^ 0x9E3779B97F4A7C15L;

    /**
     * Advances the fatigue random walk by one game tick.
     * Mean-reverting: small step plus a gentle pull back to {@code 1.0}.
     */
    public void tick() {
        fatigue += (nextDouble() - 0.5) * FATIGUE_STEP;
        fatigue += (1.0 - fatigue) * FATIGUE_PULL;
        if (fatigue < MIN_FATIGUE) {
            fatigue = MIN_FATIGUE;
        } else if (fatigue > MAX_FATIGUE) {
            fatigue = MAX_FATIGUE;
        }
    }

    /**
     * @return the current fatigue factor. Around 1.0 is nominal; values above 1.0 mean the bot is
     *         "tired" (slower rotations, longer reaction times); below 1.0 it is "fresh".
     */
    public double fatigue() {
        return fatigue;
    }

    /** @return a uniform random double in {@code [0, 1)} */
    public double nextDouble() {
        return (double) (nextLong() >>> 11) / (double) (1L << 53);
    }

    /** @return {@code true} with the given probability (clamped to {@code [0, 1]}) */
    public boolean chance(double probability) {
        if (probability <= 0) {
            return false;
        }
        return nextDouble() < (probability >= 1 ? 1 : probability);
    }

    /** @return a uniform random double in {@code [min, max)} */
    public double uniform(double min, double max) {
        if (max <= min) {
            return min;
        }
        return min + nextDouble() * (max - min);
    }

    /**
     * @param mean    the expected value
     * @param stdDev  the standard deviation
     * @return a Gaussian (normally distributed) random double
     */
    public double gaussian(double mean, double stdDev) {
        if (hasCachedGaussian) {
            hasCachedGaussian = false;
            return mean + cachedGaussian * stdDev;
        }
        double x, y, r;
        do {
            x = uniform(-1, 1);
            y = uniform(-1, 1);
            r = x * x + y * y;
        } while (r >= 1 || r == 0);
        double multiplier = Math.sqrt(-2 * Math.log(r) / r);
        cachedGaussian = y * multiplier;
        hasCachedGaussian = true;
        return mean + x * multiplier * stdDev;
    }

    /**
     * A log-normal sample: {@code exp(gaussian(log(mean), sigma))} — skewed towards small values
     * with a long tail, which is exactly the shape of human pauses (usually short, sometimes long).
     *
     * @param mean  the intended scale of the delay (not the strict mathematical mean)
     * @param sigma the spread of the log; keep between 0.2 and 1.0
     * @return a positive random double
     */
    public double logNormal(double mean, double sigma) {
        double logMean = Math.log(Math.max(1e-3, mean));
        return Math.exp(gaussian(logMean, sigma));
    }

    private long nextLong() {
        // xorshift128+, seeded per instance; good enough and allocation-free
        long x = state0;
        long y = state1;
        state0 = y;
        x ^= x << 23;
        state1 = x ^ y ^ (x >> 17) ^ (y >> 26);
        return state1 + y;
    }
}
