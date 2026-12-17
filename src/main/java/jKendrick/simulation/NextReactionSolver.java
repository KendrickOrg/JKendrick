package jKendrick.simulation;

import jKendrick.model.GroundModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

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
 * meanwhile. Each transition has its {@link TransitionClock}, which keeps these times.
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
        int nextRecord = 1;
        List<TransitionClock> clocks = startedClocks(model, from, to, step, state, random);
        List<Set<TransitionClock>> affectedByFiring = affectedByFiring(clocks, model);
        while (true) {
            TransitionClock fired = earliest(clocks);
            if (fired == null) {
                break; // nothing fires before the end of the simulation
            }
            double t = fired.firingTime();
            while (nextRecord < times.length && times[nextRecord] <= t) {
                states[nextRecord++] = state.clone();
            }
            if (nextRecord >= times.length) {
                break;
            }
            Set<TransitionClock> affected = affectedByFiring.get(fired.transition());
            for (TransitionClock clock : affected) {
                if (clock != fired) {
                    clock.advanceTo(t, state); // with the propensity it had before the event
                }
            }
            fired.passFiring(exponential(random));
            fire(model, fired.transition(), state, 1);
            for (TransitionClock clock : affected) {
                clock.schedule(t, state); // with the propensity it has after the event
            }
        }
        while (nextRecord < times.length) {
            states[nextRecord++] = state.clone();
        }
        return new Trajectory(model, times, states);
    }

    /** One clock per transition, in the order of the model, which is that of the random draws. */
    private List<TransitionClock> startedClocks(
            GroundModel model, double from, double to, double step, double[] state, Random random) {
        double panelWidth = Math.min(step / panels, quadratureStep);
        TransitionClock.Setting setting = new TransitionClock.Setting(model, to, panelWidth);
        Set<Integer> timeDependent = new HashSet<>();
        for (int k : model.timeDependent()) {
            timeDependent.add(k);
        }
        List<TransitionClock> clocks = new ArrayList<>();
        for (int k = 0; k < model.transitions().size(); k++) {
            boolean readsTime = timeDependent.contains(k);
            clocks.add(
                    new TransitionClock(setting, k, readsTime, exponential(random), from, state));
        }
        return clocks;
    }

    /** The clock that fires first, the first of them in a tie, or null when none does. */
    private static TransitionClock earliest(List<TransitionClock> clocks) {
        TransitionClock earliest = null;
        double t = Double.POSITIVE_INFINITY;
        for (TransitionClock clock : clocks) {
            if (clock.firingTime() < t) {
                t = clock.firingTime();
                earliest = clock;
            }
        }
        return earliest;
    }

    /**
     * For each transition, the clocks that its firing affects: its own, and those of the
     * transitions whose propensity reads a compartment that the firing changes. Their order is
     * fixed, so that the same one is reported when several propensities are invalid.
     */
    private static List<Set<TransitionClock>> affectedByFiring(
            List<TransitionClock> clocks, GroundModel model) {
        List<Set<TransitionClock>> affectedByFiring = new ArrayList<>();
        for (int fired = 0; fired < clocks.size(); fired++) {
            Set<TransitionClock> affected = new LinkedHashSet<>();
            affected.add(clocks.get(fired));
            for (int compartment : new int[] {model.source(fired), model.target(fired)}) {
                if (compartment >= 0) { // an inflow has no source, an outflow has no target
                    for (int k : model.dependents(compartment)) {
                        affected.add(clocks.get(k));
                    }
                }
            }
            affectedByFiring.add(affected);
        }
        return affectedByFiring;
    }

    private static double exponential(Random random) {
        return -Math.log(1 - random.nextDouble());
    }
}
