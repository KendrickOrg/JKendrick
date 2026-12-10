package jKendrick.simulation;

import jKendrick.model.ComposedModel;
import jKendrick.model.GroundModel;
import java.util.List;
import java.util.Random;

/**
 * Tau-leaping with a fixed leap equal to the recording step divided by {@code substeps}: in each
 * leap every transition fires a Poisson number of times with mean propensity * tau, the
 * propensities being those at the start of the leap (a rate that reads the time is thus held
 * constant within a leap, an error of the order of the leap's own). A compartment cannot go
 * negative: the transitions are taken in order and the firings of each beyond what its source
 * compartment still holds are dropped, so the population is conserved.
 */
public final class TauLeapSolver extends StochasticSolver {
    private final int substeps;

    public TauLeapSolver(int runs, long seed) {
        this(runs, seed, 1);
    }

    public TauLeapSolver(int runs, long seed, int substeps) {
        super(runs, seed);
        if (substeps < 1) {
            throw new IllegalArgumentException("substeps must be >= 1");
        }
        this.substeps = substeps;
    }

    @Override
    protected Trajectory run(
            GroundModel model, double from, double to, double step, Random random) {
        double[] times = Solver.grid(from, to, step);
        List<ComposedModel.Transition> transitions = model.transitions();
        double[] state = model.initialState();
        double[][] states = new double[times.length][];
        states[0] = state.clone();
        double tau = step / substeps;
        double[] propensities = new double[transitions.size()];
        // what each compartment still holds for the leap's departures
        double[] left = new double[state.length];
        double[] delta = new double[state.length];
        for (int i = 1; i < times.length; i++) {
            double t = times[i - 1];
            for (int substep = 0; substep < substeps; substep++) {
                propensities(model, t, state, propensities);
                System.arraycopy(state, 0, left, 0, state.length);
                java.util.Arrays.fill(delta, 0);
                for (int k = 0; k < propensities.length; k++) {
                    if (propensities[k] <= 0) {
                        continue;
                    }
                    int firings = poisson(propensities[k] * tau, random);
                    int source = model.source(k);
                    if (source >= 0) {
                        firings = (int) Math.min(firings, left[source]);
                        left[source] -= firings;
                    }
                    fire(model, k, delta, firings);
                }
                for (int j = 0; j < state.length; j++) {
                    state[j] += delta[j];
                }
                t += tau;
            }
            states[i] = state.clone();
        }
        return new Trajectory(model, times, states);
    }

    /** Poisson sample: Knuth's method for small means, normal approximation beyond. */
    static int poisson(double mean, Random random) {
        if (mean <= 0) {
            return 0;
        }
        if (mean > 500) {
            return (int) Math.max(0, Math.round(mean + Math.sqrt(mean) * random.nextGaussian()));
        }
        double threshold = Math.exp(-mean);
        double product = 1;
        int count = 0;
        do {
            count++;
            product *= random.nextDouble();
        } while (product > threshold);
        return count - 1;
    }
}
