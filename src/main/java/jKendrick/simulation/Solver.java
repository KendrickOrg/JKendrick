package jKendrick.simulation;

import jKendrick.model.GroundModel;
import java.util.List;

/**
 * Runs a ground model from {@code from} to {@code to}, recording the state every {@code step}.
 *
 * <p>Deterministic solvers integrate {@link GroundModel#derivatives(double, double[])} and return
 * one trajectory. Stochastic solvers simulate the composed CTMC, whose transitions are given by
 * {@link GroundModel#transitions()}, and return one trajectory per run.
 *
 * <p>Every trajectory is recorded at the times of {@link #grid} and starts at the initial state of
 * the ground model, which is not modified. Solving again gives the same trajectories: a stochastic
 * solver draws from its seed.
 *
 * <p>Every solver refuses, with an {@link IllegalStateException} that says why, a model in which a
 * rate uses a parameter without a value or an unknown name. The stochastic solvers also refuse what
 * {@link StochasticSolver} and {@link GillespieSolver} state. {@link RungeKuttaSolver} does not
 * check the rates.
 */
public interface Solver {

    /**
     * The trajectories of the model.
     *
     * @param from the time of the initial state, less than {@code to}
     * @param to the end of the simulation
     * @param step the time between two records, positive
     */
    List<Trajectory> solve(GroundModel model, double from, double to, double step);

    /**
     * The recording times: {@code from}, {@code from + step}... up to {@code to}, which is included
     * when {@code step} divides the duration.
     */
    static double[] grid(double from, double to, double step) {
        int n = (int) Math.floor((to - from) / step + 1e-9) + 1;
        double[] times = new double[n];
        for (int i = 0; i < n; i++) {
            times[i] = from + i * step;
        }
        return times;
    }
}
