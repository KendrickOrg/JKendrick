package jKendrick.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import java.io.IOException;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** The compiled rates must mean exactly what the interpreter ({@link Evaluator}) computes. */
class RateCompilerTest {

    private static double[] randomState(GroundModel model, Random random) {
        double[] state = model.initialState();
        for (int i = 0; i < state.length; i++) {
            state[i] = Math.rint(state[i] * (0.5 + random.nextDouble()) + random.nextInt(50));
        }
        return state;
    }

    @Test
    void compiledPropensitiesEqualInterpretedOnesOnEveryModel() throws IOException {
        Random random = new Random(3);
        for (int number = 1; number <= 4; number++) {
            GroundModel model = GroundModelSimulationTest.model(number);
            List<ComposedModel.Transition> transitions = model.transitions();
            for (int trial = 0; trial < 5; trial++) {
                double[] state = randomState(model, random);
                double t = random.nextDouble() * 100;
                for (int i = 0; i < transitions.size(); i++) {
                    double interpreted = model.propensity(transitions.get(i), t, state);
                    double compiled = model.propensity(i, t, state);
                    assertEquals(
                            interpreted,
                            compiled,
                            Math.abs(interpreted) * 1e-12 + 1e-12,
                            "model " + number + ", " + transitions.get(i));
                }
            }
        }
    }

    @Test
    void derivativesOfOdeConcernsAreCompiledToo() {
        // an equation not in flow form (the concern keeps its ODE reading) and a
        // time-dependent rate
        String script =
                "KModel A attribute: #(status in (S I)); parameters: #(beta);\n"
                        + "    equations: #(S:t=0 - beta*I*sin(t). I:t=beta*I*sin(t)).\n"
                        + "Composition C model: 'A'.\n"
                        + "Scenario Sc on: 'C'; beta: 0.3; S: 10; I: 4.\n";
        GroundModel model = Kendrick.load(script);
        double[] derivatives = model.derivatives(2.0, new double[] {10, 4});
        assertEquals(-0.3 * 4 * Math.sin(2.0), derivatives[0], 1e-12);
        assertEquals(0.3 * 4 * Math.sin(2.0), derivatives[1], 1e-12);
    }

    @Test
    void dependenciesCoverEveryPropensityThatAnEventCanChange() throws IOException {
        Random random = new Random(11);
        for (int number = 1; number <= 4; number++) {
            GroundModel model = GroundModelSimulationTest.model(number);
            int transitionCount = model.transitions().size();
            double[] state = randomState(model, random);
            double[] propensities = new double[transitionCount];
            model.propensities(0.5, state, propensities);
            for (int fired = 0; fired < transitionCount; fired++) {
                double[] after = state.clone();
                int source = model.source(fired);
                int target = model.target(fired);
                if (source >= 0) {
                    after[source] -= 1;
                }
                if (target >= 0) {
                    after[target] += 1;
                }
                double[] full = new double[transitionCount];
                model.propensities(0.5, after, full);
                double[] incremental = propensities.clone();
                if (source >= 0) {
                    for (int i : model.dependents(source)) {
                        incremental[i] = model.propensity(i, 0.5, after);
                    }
                }
                if (target >= 0) {
                    for (int i : model.dependents(target)) {
                        incremental[i] = model.propensity(i, 0.5, after);
                    }
                }
                for (int i = 0; i < transitionCount; i++) {
                    assertEquals(
                            full[i],
                            incremental[i],
                            Math.abs(full[i]) * 1e-12 + 1e-12,
                            "model "
                                    + number
                                    + ": firing "
                                    + model.transitions().get(fired)
                                    + " misses "
                                    + model.transitions().get(i));
                }
            }
            assertEquals(
                    0, model.timeDependent().length, "the four models have no time-dependent rate");
        }
        String timed =
                "KModel SIR attribute: #(status in (S I R)); parameters: #(beta gamma lambda);\n"
                        + "    lambda: #(beta*(1+cos(t))*I/N);\n"
                        + "    transitions: #(S -- lambda --> I. I -- gamma --> R).\n"
                        + "Composition C model: 'SIR'.\n"
                        + "Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; S: 990; I: 10.\n";
        GroundModel model = Kendrick.load(timed);
        assertEquals(1, model.timeDependent().length);
        assertTrue(
                model.transitions().get(model.timeDependent()[0]).toString().startsWith("S --> I"));
    }
}
