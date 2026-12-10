package jKendrick.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jKendrick.dsl.parser.KendrickParserFacade;
import jKendrick.dsl.semantics.ModelBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Integrates the composed models with a fixed-step RK4 and compares the totals at t = 1500 days
 * with the results of the hand-written MATLAB versions of the same models, run with Octave 8.4 and
 * ode45. The MATLAB versions are {@code matlab models/M1..M4} in the artifacts repository
 * (KendrickOrg/Kendrick-separation-of-concerns-artifacts). They write the combined ODE system by
 * hand; here it is produced by the tensor sum of the concerns.
 */
class GroundModelSimulationTest {

    private static final double RELATIVE_TOLERANCE = 5e-3; // ode45 (adaptive) vs RK4 with h = 1 day

    static GroundModel model(int number) throws IOException {
        String path = "/models/Model" + number + ".kendrick";
        try (InputStream in = GroundModelSimulationTest.class.getResourceAsStream(path)) {
            return ModelBuilder.build(
                    KendrickParserFacade.parse(
                            new String(in.readAllBytes(), StandardCharsets.UTF_8), path));
        }
    }

    /** Classical fixed-step Runge-Kutta 4. */
    static double[] rk4(GroundModel groundModel, double t0, double t1, double h) {
        double[] state = groundModel.initialState();
        int dimension = state.length;
        double[] stage = new double[dimension];
        for (double t = t0; t < t1 - 1e-9; t += h) {
            double[] k1 = groundModel.derivatives(t, state);
            for (int i = 0; i < dimension; i++) {
                stage[i] = state[i] + h / 2 * k1[i];
            }
            double[] k2 = groundModel.derivatives(t + h / 2, stage);
            for (int i = 0; i < dimension; i++) {
                stage[i] = state[i] + h / 2 * k2[i];
            }
            double[] k3 = groundModel.derivatives(t + h / 2, stage);
            for (int i = 0; i < dimension; i++) {
                stage[i] = state[i] + h * k3[i];
            }
            double[] k4 = groundModel.derivatives(t + h, stage);
            for (int i = 0; i < dimension; i++) {
                state[i] += h / 6 * (k1[i] + 2 * k2[i] + 2 * k3[i] + k4[i]);
            }
        }
        return state;
    }

    /** Totals per status (and species when present) at the end of the run. */
    static Map<String, Double> totals(GroundModel groundModel, double[] state) {
        Map<String, Double> totals = new TreeMap<>();
        for (int i = 0; i < state.length; i++) {
            Compartment c = groundModel.composed.compartments.get(i);
            String key = c.get("status") + (c.get("species") == null ? "" : "_" + c.get("species"));
            totals.merge(key, state[i], Double::sum);
        }
        return totals;
    }

    static void assertClose(double expected, double actual, String what) {
        assertEquals(expected, actual, Math.abs(expected) * RELATIVE_TOLERANCE, what);
    }

    @Test
    void model1_matchesMatlabSEIRS() throws IOException {
        GroundModel groundModel = model(1);
        Map<String, Double> totals = totals(groundModel, rk4(groundModel, 0, 1500, 1));
        // Octave, M1 (beta = 0.5, R0 = 2.13): final state [23422.4 160.03 458.58 25959.0];
        // the wave peaks at 6629 infectious on day 37
        assertClose(23422.4, totals.get("S"), "S");
        assertClose(160.03, totals.get("E"), "E");
        assertClose(458.58, totals.get("I"), "I");
        assertClose(25959.0, totals.get("R"), "R");
    }

    @Test
    void model2_birdsBehaveAsInModel1AndHumansAreInfectedByBirds() throws IOException {
        GroundModel groundModel = model(2);
        Map<String, Double> totals = totals(groundModel, rk4(groundModel, 0, 1500, 1));
        // Octave, M2: [S_h S_b E_h E_b I_h I_b R_h R_b] = [4614.9 23422.4 2.1177 160.05 4.2431
        // 458.55 378.69 25959]
        assertClose(4614.9, totals.get("S_humans"), "S_humans");
        assertClose(23422.4, totals.get("S_birds"), "S_birds");
        assertClose(2.1177, totals.get("E_humans"), "E_humans");
        assertClose(160.05, totals.get("E_birds"), "E_birds");
        assertClose(4.2431, totals.get("I_humans"), "I_humans");
        assertClose(458.55, totals.get("I_birds"), "I_birds");
        assertClose(378.69, totals.get("R_humans"), "R_humans");
        assertClose(25959, totals.get("R_birds"), "R_birds");
    }

    @Test
    void model3_matchesTheHandWrittenMetapopulationSystem() throws IOException {
        GroundModel groundModel = model(3);
        double[] state = rk4(groundModel, 0, 1500, 1);
        Map<String, Double> totals = totals(groundModel, state);
        // Octave, M3, totals over the 15 patches at t=1500 (humans / birds): S 69227.3 / 351444,
        // E 31.934 / 2414.5, I 63.955 / 6914.5, R 5676.8 / 389227; the wave peaks at 67200
        // infectious birds on day 60
        assertClose(69227.3, totals.get("S_humans"), "S_humans");
        assertClose(351444, totals.get("S_birds"), "S_birds");
        assertClose(31.934, totals.get("E_humans"), "E_humans");
        assertClose(2414.5, totals.get("E_birds"), "E_birds");
        assertClose(63.955, totals.get("I_humans"), "I_humans");
        assertClose(6914.5, totals.get("I_birds"), "I_birds");
        assertClose(5676.8, totals.get("R_humans"), "R_humans");
        assertClose(389227, totals.get("R_birds"), "R_birds");
        double total = 0;
        for (double size : state) {
            total += size;
        }
        assertEquals(825000, total, 1e-6);
    }

    @Test
    void model4_isolationDampensTheEpidemicAsInMatlab() throws IOException {
        GroundModel groundModel = model(4);
        double[] state = rk4(groundModel, 0, 1500, 1);
        Map<String, Double> totals = totals(groundModel, state);
        // Octave, M4 (free + isolated, humans / birds): S 74194.9 / 654902, E 4.017 / 528.4,
        // I 8.002 / 1504.1, R 793.1 / 93064.9; with delta = 0.2 the controlled reproduction number
        // of the birds is 1.15 and the wave peaks at 4330 infectious birds on day 159 instead of
        // 67200. The agreement needs the entry value of the Isolation concern (newborns are free):
        // without it the tensor sum would also create newborns in the isolated compartments.
        assertClose(74194.9, totals.get("S_humans"), "S_humans");
        assertClose(654902, totals.get("S_birds"), "S_birds");
        assertClose(4.017, totals.get("E_humans"), "E_humans");
        assertClose(528.4, totals.get("E_birds"), "E_birds");
        assertClose(8.002, totals.get("I_humans"), "I_humans");
        assertClose(1504.1, totals.get("I_birds"), "I_birds");
        assertClose(793.1, totals.get("R_humans"), "R_humans");
        assertClose(93064.9, totals.get("R_birds"), "R_birds");
        double total = 0;
        for (double size : state) {
            total += size;
        }
        assertEquals(825000, total, 1e-6);
    }
}
