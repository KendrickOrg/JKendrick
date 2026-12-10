package jKendrick.simulation;

import jKendrick.model.GroundModel;
import java.util.Random;

/**
 * Anderson's modified next reaction method on the composed CTMC, for models in which some rates
 * read the time, which Gillespie's direct method refuses. The law it simulates is exact up to the
 * error of the quadrature that integrates those rates ({@link Quadrature}).
 *
 * <p>Every transition k is driven by its own unit-rate Poisson process: P_k is the internal time of
 * its next firing and T_k the internal time reached so far, the integral of its propensity a_k over
 * the elapsed real time. The transition fires at the real time t + dt_k at which the integral of
 * a_k over [t, t + dt_k] equals P_k - T_k; the next event is the transition with the smallest
 * firing time. When a propensity does not read the time it is constant between two changes of the
 * state and dt_k = (P_k - T_k) / a_k; when it does, the integral is computed by adaptive Simpson's
 * rule ({@link Quadrature}) on starting panels of width min(step / panels, quadratureStep), so that
 * the resolution does not depend on the recording step alone. The firing time of a transition is
 * recomputed only when the event changes a compartment its propensity reads, or fires it; its
 * internal time is brought up to date at that moment, with the propensity the transition had
 * meanwhile.
 *
 * <p>A transition whose integrated propensity stays below P_k - T_k up to the end of the simulation
 * does not fire before it; when no transition fires before the end, the run is over.
 */
public final class NextReactionSolver extends StochasticSolver {
    /** Default of {@link #quadratureStep}: one eighth of a time unit. */
    public static final double QUADRATURE_STEP = 0.125;

    /** Simpson panels per recording step for the propensities that read the time. */
    private final int panels;

    /** Largest width of a starting panel, whatever the recording step. */
    private final double quadratureStep;

    public NextReactionSolver(int runs, long seed) {
        this(runs, seed, 8, QUADRATURE_STEP);
    }

    public NextReactionSolver(int runs, long seed, int panels) {
        this(runs, seed, panels, QUADRATURE_STEP);
    }

    public NextReactionSolver(int runs, long seed, int panels, double quadratureStep) {
        super(runs, seed);
        if (panels < 1) {
            throw new IllegalArgumentException("panels must be >= 1");
        }
        if (!(quadratureStep > 0)) {
            throw new IllegalArgumentException("quadratureStep must be > 0");
        }
        this.panels = panels;
        this.quadratureStep = quadratureStep;
    }

    @Override
    protected Trajectory run(
            GroundModel model, double from, double to, double step, Random random) {
        double[] times = Solver.grid(from, to, step);
        double[] state = model.initialState();
        double[][] states = new double[times.length][];
        states[0] = state.clone();
        int transitionCount = model.transitions().size();
        double panelWidth = Math.min(step / panels, quadratureStep);
        boolean[] timed = new boolean[transitionCount];
        for (int i : model.timeDependent()) {
            timed[i] = true;
        }
        // Anderson's P_k (internal time of the next firing) and T_k (internal time reached so far),
        // and the real time t + dt_k of the next firing
        double[] internalFiringTimes = new double[transitionCount];
        double[] internalTimes = new double[transitionCount];
        double[] realFiringTimes = new double[transitionCount];
        double[] lastUpdate = new double[transitionCount];
        for (int k = 0; k < transitionCount; k++) {
            internalFiringTimes[k] = exponential(random);
            lastUpdate[k] = from;
            realFiringTimes[k] =
                    from
                            + timeToFire(
                                    model,
                                    k,
                                    timed[k],
                                    from,
                                    state,
                                    internalFiringTimes[k],
                                    to,
                                    panelWidth);
        }
        boolean[] marked = new boolean[transitionCount];
        int[] affected = new int[transitionCount];
        int nextRecord = 1;
        while (true) {
            int chosen = -1;
            double t = Double.POSITIVE_INFINITY;
            for (int k = 0; k < transitionCount; k++) {
                if (realFiringTimes[k] < t) {
                    t = realFiringTimes[k];
                    chosen = k;
                }
            }
            if (chosen < 0) {
                break; // nothing fires before the end of the simulation
            }
            while (nextRecord < times.length && times[nextRecord] <= t) {
                states[nextRecord++] = state.clone();
            }
            if (nextRecord >= times.length) {
                break;
            }
            // the transitions whose propensity the event may change, and the fired one
            int affectedCount = 0;
            marked[chosen] = true;
            affected[affectedCount++] = chosen;
            int source = model.source(chosen);
            int target = model.target(chosen);
            if (source >= 0) {
                for (int k : model.dependents(source)) {
                    if (!marked[k]) {
                        marked[k] = true;
                        affected[affectedCount++] = k;
                    }
                }
            }
            if (target >= 0) {
                for (int k : model.dependents(target)) {
                    if (!marked[k]) {
                        marked[k] = true;
                        affected[affectedCount++] = k;
                    }
                }
            }
            // their internal times, with the propensities they had before the event
            for (int i = 0; i < affectedCount; i++) {
                int k = affected[i];
                if (k != chosen) {
                    internalTimes[k] +=
                            integrated(model, k, timed[k], lastUpdate[k], t, state, panelWidth);
                }
                lastUpdate[k] = t;
            }
            internalTimes[chosen] = internalFiringTimes[chosen];
            internalFiringTimes[chosen] += exponential(random);
            fire(model, chosen, state, 1);
            // their firing times, with the propensities they have after it
            for (int i = 0; i < affectedCount; i++) {
                int k = affected[i];
                realFiringTimes[k] =
                        t
                                + timeToFire(
                                        model,
                                        k,
                                        timed[k],
                                        t,
                                        state,
                                        internalFiringTimes[k] - internalTimes[k],
                                        to,
                                        panelWidth);
                marked[k] = false;
            }
        }
        while (nextRecord < times.length) {
            states[nextRecord++] = state.clone();
        }
        return new Trajectory(model, times, states);
    }

    /** The integral of the propensity of k over [t0, t1], the state being fixed. */
    private static double integrated(
            GroundModel model,
            int k,
            boolean timed,
            double t0,
            double t1,
            double[] state,
            double panelWidth) {
        if (!timed) {
            return propensity(model, k, t0, state) * (t1 - t0);
        }
        return Quadrature.integral(time -> propensity(model, k, time, state), t0, t1, panelWidth);
    }

    /**
     * The delay after t at which the integrated propensity of k covers remainingInternalTime (the
     * internal time P_k - T_k still to cover), or +infinity if not before to.
     */
    private static double timeToFire(
            GroundModel model,
            int k,
            boolean timed,
            double t,
            double[] state,
            double remainingInternalTime,
            double to,
            double panelWidth) {
        if (!timed) {
            double propensity = propensity(model, k, t, state);
            return propensity > 0 ? remainingInternalTime / propensity : Double.POSITIVE_INFINITY;
        }
        double firingTime =
                Quadrature.timeToReach(
                        time -> propensity(model, k, time, state),
                        t,
                        remainingInternalTime,
                        to,
                        panelWidth);
        return firingTime - t;
    }

    private static double exponential(Random random) {
        return -Math.log(1 - random.nextDouble());
    }
}
