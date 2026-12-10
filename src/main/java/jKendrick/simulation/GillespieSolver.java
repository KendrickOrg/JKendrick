package jKendrick.simulation;

import jKendrick.model.ComposedModel;
import jKendrick.model.GroundModel;
import java.util.List;
import java.util.Random;

/**
 * Gillespie's direct method (stochastic simulation algorithm) on the composed CTMC: the time to the
 * next event is exponential with rate the sum of the propensities, the event is drawn in proportion
 * to its propensity. The propensities are held constant between two events, which is exact when no
 * rate reads the time; a model with a rate that reads the time is refused and directed to the next
 * reaction solver, which integrates the propensities between events.
 */
public final class GillespieSolver extends StochasticSolver {

    public GillespieSolver(int runs, long seed) {
        super(runs, seed);
    }

    @Override
    protected Trajectory run(
            GroundModel model, double from, double to, double step, Random random) {
        int[] timed = model.timeDependent();
        if (timed.length > 0) {
            throw new IllegalStateException(
                    "the rate of "
                            + model.transitions().get(timed[0])
                            + " reads the time: "
                            + "Gillespie's direct method holds the rates constant between events; "
                            + "use the nextReaction solver, which integrates them");
        }
        double[] times = Solver.grid(from, to, step);
        List<ComposedModel.Transition> transitions = model.transitions();
        double[] state = model.initialState();
        double[][] states = new double[times.length][];
        states[0] = state.clone();
        int nextRecord = 1;
        double t = from;
        double[] propensities = new double[transitions.size()];
        propensities(model, t, state, propensities);
        while (nextRecord < times.length) {
            double total = 0;
            for (double propensity : propensities) {
                total += propensity;
            }
            if (total <= 0) {
                break; // absorbing state: nothing happens any more
            }
            t += -Math.log(1 - random.nextDouble()) / total;
            while (nextRecord < times.length && times[nextRecord] <= t) {
                states[nextRecord++] = state.clone();
            }
            if (nextRecord >= times.length) {
                break;
            }
            double draw = random.nextDouble() * total;
            double cumulative = 0;
            int chosen = propensities.length - 1;
            for (int i = 0; i < propensities.length; i++) {
                cumulative += propensities[i];
                if (draw < cumulative) {
                    chosen = i;
                    break;
                }
            }
            fire(model, chosen, state, 1);
            // only the propensities that read a changed compartment need recomputing
            int source = model.source(chosen);
            int target = model.target(chosen);
            if (source >= 0) {
                for (int dependent : model.dependents(source)) {
                    propensities[dependent] = propensity(model, dependent, t, state);
                }
            }
            if (target >= 0) {
                for (int dependent : model.dependents(target)) {
                    propensities[dependent] = propensity(model, dependent, t, state);
                }
            }
        }
        while (nextRecord < times.length) {
            states[nextRecord++] = state.clone();
        }
        return new Trajectory(model, times, states);
    }
}
