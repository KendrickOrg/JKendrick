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
 * the ground model, which is not modified. A solver refuses a model that it cannot simulate, with
 * an {@link IllegalStateException} that says why: {@link StochasticSolver} and {@link
 * GillespieSolver} state what they refuse.
 */
public interface Solver {

    List<Trajectory> solve(GroundModel model, double from, double to, double step);

    /** The recording grid from..to by step, including both ends. */
    static double[] grid(double from, double to, double step) {
        int n = (int) Math.floor((to - from) / step + 1e-9) + 1;
        double[] times = new double[n];
        for (int i = 0; i < n; i++) {
            times[i] = from + i * step;
        }
        return times;
    }
}
