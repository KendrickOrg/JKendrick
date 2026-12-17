package jKendrick.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import jKendrick.model.GroundModel;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SolversTest {

    static GroundModel model(int number) throws IOException {
        return experiment(number).groundModel();
    }

    static Experiment experiment(int number) throws IOException {
        String path = "/models/Model" + number + ".kendrick";
        try (InputStream in = SolversTest.class.getResourceAsStream(path)) {
            return Kendrick.load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    /** SIR with the transition syntax, so that the stochastic solvers apply. */
    static final String SIR =
            """
            KModel SIR
                attribute: #(status in (S I R));
                parameters: #(beta gamma lambda);
                lambda: #(beta*I/N);
                transitions: #(S -- lambda --> I. I -- gamma --> R).
            Composition C model: 'SIR'.
            Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; S: 990; I: 10.
            Simulation Sim solver: 'gillespie'; scenario: 'Sc';
                from: 0; to: 60; step: 1; runs: 20; seed: 7.
            """;

    @Test
    void theSimulationEntityDrivesTheRun() throws IOException {
        List<Trajectory> runs = Kendrick.run(experiment(3)); // rungeKutta, 0..1500, step 1
        assertEquals(1, runs.size());
        Trajectory trajectory = runs.get(0);
        assertEquals(1501, trajectory.size());
        assertEquals(1500.0, trajectory.times[1500]);
        Map<String, double[]> byStatusSpecies = trajectory.aggregate("status", "species");
        assertEquals(6914.5, byStatusSpecies.get("I_birds")[1500], 6914.5 * 5e-3); // Octave, M3
        assertEquals(8, byStatusSpecies.size());
        assertTrue(trajectory.toCsv().startsWith("t,S_humans_1,S_humans_2"));
    }

    @Test
    void substepsRefineTheIntegration() throws IOException {
        GroundModel groundModel = model(1);
        double coarse = new RungeKuttaSolver(1).solve(groundModel, 0, 1500, 1).get(0).last()[2];
        double fine = new RungeKuttaSolver(8).solve(groundModel, 0, 1500, 1).get(0).last()[2];
        assertEquals(458.58, fine, 458.58 * 2e-3);
        assertEquals(fine, coarse, fine * 2e-3);
    }

    @Test
    void gillespieRunsAreIntegerConservativeAndCloseToTheOdeOnAverage() {
        Experiment experiment = Kendrick.load(SIR);
        GroundModel groundModel = experiment.groundModel();
        List<Trajectory> runs = Kendrick.run(experiment);
        assertEquals(20, runs.size());
        double meanR60 = 0;
        for (Trajectory trajectory : runs) {
            for (double[] state : trajectory.states) {
                double total = 0;
                for (double size : state) {
                    assertEquals(size, Math.rint(size), 0.0);
                    assertTrue(size >= 0);
                    total += size;
                }
                assertEquals(1000.0, total, 0.0);
            }
            meanR60 += trajectory.last()[2];
        }
        meanR60 /= runs.size();
        double odeR60 = new RungeKuttaSolver(4).solve(groundModel, 0, 60, 1).get(0).last()[2];
        // R0 = 2: the mean final size of 20 stochastic epidemics is within 5% of the ODE's
        assertEquals(odeR60, meanR60, odeR60 * 0.05);
        // same seed, same trajectory
        Trajectory again = new GillespieSolver(1, 7).solve(groundModel, 0, 60, 1).get(0);
        assertEquals(runs.get(0).states[45][1], again.states[45][1], 0.0);
    }

    @Test
    void tauLeapIsCloseToGillespieOnAverage() {
        GroundModel groundModel = Kendrick.load(SIR).groundModel();
        double odeR60 = new RungeKuttaSolver(4).solve(groundModel, 0, 60, 1).get(0).last()[2];
        double mean = 0;
        List<Trajectory> runs = new TauLeapSolver(20, 3, 4).solve(groundModel, 0, 60, 1);
        for (Trajectory trajectory : runs) {
            mean += trajectory.last()[2];
        }
        mean /= runs.size();
        assertEquals(odeR60, mean, odeR60 * 0.15);
    }

    @Test
    void concernsGivenByEquationsInFlowFormRunStochastically() throws IOException {
        // SEIRS is given by ODEs, read as flows (with births and deaths)
        GroundModel groundModel = model(1);
        Trajectory trajectory = new GillespieSolver(1, 0).solve(groundModel, 0, 20, 1).get(0);
        double total = 0;
        for (double size : trajectory.last()) {
            total += size;
        }
        assertTrue(
                total > 49000 && total < 51000,
                "births and deaths keep the population around 50000: " + total);
        for (double size : trajectory.last()) {
            assertTrue(size >= 0 && size == Math.rint(size));
        }
    }

    @Test
    void stochasticSolversRefuseEquationsThatAreNotFlows() {
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta);
                    equations: #(S:t=0 - beta*I. I:t=beta*I).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; beta: 1; S: 10; I: 1.
                """;
        GroundModel groundModel = Kendrick.load(script).groundModel();
        IllegalStateException ex =
                assertThrows(
                        IllegalStateException.class,
                        () -> new GillespieSolver(1, 0).solve(groundModel, 0, 10, 1));
        assertTrue(ex.getMessage().contains("A"), ex.getMessage());
        assertTrue(ex.getMessage().contains("flow"), ex.getMessage());
    }

    @Test
    void simulationSettingsAreValidated() {
        String bad = SIR.replace("to: 60", "to: 0");
        assertThrows(IllegalArgumentException.class, () -> Kendrick.run(Kendrick.load(bad)));
        String unknown = SIR.replace("'gillespie'", "'euler'");
        assertThrows(IllegalArgumentException.class, () -> Kendrick.run(Kendrick.load(unknown)));
    }
}
