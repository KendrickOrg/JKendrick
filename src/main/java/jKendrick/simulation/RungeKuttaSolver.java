package jKendrick.simulation;

import jKendrick.model.GroundModel;
import java.util.Collections;
import java.util.List;

/**
 * Classical fourth-order Runge-Kutta with a fixed step, on the composed ODE system of the ground
 * model. The integration step is the recording step divided by {@code substeps}. The names follow
 * the classical notation: h is the integration step, k1 to k4 are the four slopes of a step, and
 * stage is the state at which the next slope is evaluated.
 *
 * <p>The rates are not checked: rule B.5 of the paper (Appendix B) leaves to the author of the
 * scenario that they are nonnegative and finite. When the rate of a transition or of an outflow is
 * negative, or when any rate is undefined, the trajectory has no meaning. A negative inflow rate is
 * read as zero (rule B.3).
 */
public final class RungeKuttaSolver implements Solver {
    private final int substeps;

    public RungeKuttaSolver() {
        this(1);
    }

    public RungeKuttaSolver(int substeps) {
        if (substeps < 1) {
            throw new IllegalArgumentException("substeps must be >= 1");
        }
        this.substeps = substeps;
    }

    @Override
    public List<Trajectory> solve(GroundModel model, double from, double to, double step) {
        double[] times = Solver.grid(from, to, step);
        int dimension = model.dimension();
        double[][] states = new double[times.length][];
        double[] state = model.initialState();
        states[0] = state.clone();
        double h = step / substeps;
        double[] stage = new double[dimension];
        for (int i = 1; i < times.length; i++) {
            double t = times[i - 1];
            for (int substep = 0; substep < substeps; substep++) {
                double[] k1 = model.derivatives(t, state);
                for (int j = 0; j < dimension; j++) {
                    stage[j] = state[j] + h / 2 * k1[j];
                }
                double[] k2 = model.derivatives(t + h / 2, stage);
                for (int j = 0; j < dimension; j++) {
                    stage[j] = state[j] + h / 2 * k2[j];
                }
                double[] k3 = model.derivatives(t + h / 2, stage);
                for (int j = 0; j < dimension; j++) {
                    stage[j] = state[j] + h * k3[j];
                }
                double[] k4 = model.derivatives(t + h, stage);
                for (int j = 0; j < dimension; j++) {
                    state[j] += h / 6 * (k1[j] + 2 * k2[j] + 2 * k3[j] + k4[j]);
                }
                t += h;
            }
            states[i] = state.clone();
        }
        return Collections.singletonList(new Trajectory(model, times, states));
    }
}
