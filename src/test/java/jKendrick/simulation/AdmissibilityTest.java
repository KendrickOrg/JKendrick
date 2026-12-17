package jKendrick.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import jKendrick.model.GroundModel;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the stochastic solvers check, and what they refuse. */
class AdmissibilityTest {

    static final String SIR =
            """
            KModel SIR
                attribute: #(status in (S I R));
                parameters: #(beta gamma lambda);
                lambda: #(beta*I/N);
                transitions: #(S -- lambda --> I. I -- gamma --> R).
            """;

    static final String ZONES = "KModel Zones attribute: #(zone in (a b)).\n";

    @Test
    void aNegativeRateStopsTheRun() {
        String script =
                SIR
                        + """
                        Composition C model: 'SIR'.
                        Scenario Sc on: 'C'; beta: 0.5; gamma: #(0-0.25); S: 990; I: 10.
                        Simulation Sim solver: 'gillespie'; scenario: 'Sc';
                            from: 0; to: 10; step: 1.
                        """;
        Experiment experiment = Kendrick.load(script);
        GroundModel groundModel = experiment.groundModel();
        IllegalStateException ex =
                assertThrows(IllegalStateException.class, () -> Kendrick.run(experiment));
        assertTrue(ex.getMessage().contains("I --> R"), ex.getMessage());
        assertTrue(ex.getMessage().contains("nonnegative"), ex.getMessage());
    }

    @Test
    void anUndefinedRateStopsTheRun() {
        // the force of infection of zone a reads the empty zone b: 0/0
        String script =
                SIR
                        + ZONES
                        + """
                        Composition C model: 'SIR'; model: 'Zones'.
                        Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25;
                            lambda: #(beta*I_b/N_b); S_zone: #(990 0); I_zone: #(10 0).
                        Simulation Sim solver: 'gillespie'; scenario: 'Sc';
                            from: 0; to: 10; step: 1.
                        """;
        Experiment experiment = Kendrick.load(script);
        GroundModel groundModel = experiment.groundModel();
        IllegalStateException ex =
                assertThrows(IllegalStateException.class, () -> Kendrick.run(experiment));
        assertTrue(ex.getMessage().contains("NaN"), ex.getMessage());
        assertTrue(ex.getMessage().contains("S_a --> I_a"), ex.getMessage());
    }

    @Test
    void theNextReactionSolverChecksToo() {
        String script =
                SIR
                        + """
                        Composition C model: 'SIR'.
                        Scenario Sc on: 'C'; beta: 0.5; gamma: #(0-0.25); S: 990; I: 10.
                        Simulation Sim solver: 'nextReaction'; scenario: 'Sc';
                            from: 0; to: 10; step: 1.
                        """;
        Experiment experiment = Kendrick.load(script);
        GroundModel groundModel = experiment.groundModel();
        assertThrows(IllegalStateException.class, () -> Kendrick.run(experiment));
    }

    @Test
    void aFractionalInitialStateIsRefused() {
        // 5 susceptibles spread evenly over two zones are 2.5 each
        String script =
                SIR
                        + ZONES
                        + """
                        Composition C model: 'SIR'; model: 'Zones'.
                        Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; S: 5; I: 1.
                        Simulation Sim solver: 'gillespie'; scenario: 'Sc';
                            from: 0; to: 2; step: 1.
                        """;
        Experiment experiment = Kendrick.load(script);
        GroundModel groundModel = experiment.groundModel();
        IllegalStateException ex =
                assertThrows(IllegalStateException.class, () -> Kendrick.run(experiment));
        assertTrue(ex.getMessage().contains("S_a is 2.5"), ex.getMessage());
        // the deterministic solver takes it
        Trajectory deterministic = new RungeKuttaSolver(1).solve(groundModel, 0, 2, 1).get(0);
        assertEquals(2.5, deterministic.states[0][0], 0.0);
    }

    @Test
    void tauLeapingConservesThePopulationWhenALeapOvershoots() {
        String script =
                SIR
                        + """
                        Composition C model: 'SIR'.
                        Scenario Sc on: 'C'; beta: 50; gamma: 0.25; S: 10; I: 990.
                        Simulation Sim solver: 'tauLeap'; scenario: 'Sc';
                            from: 0; to: 5; step: 1; seed: 7.
                        """;
        Experiment experiment = Kendrick.load(script);
        GroundModel groundModel = experiment.groundModel();
        List<Trajectory> runs = Kendrick.run(experiment);
        for (double[] state : runs.get(0).states) {
            assertEquals(1000.0, state[0] + state[1] + state[2], 0.0);
            for (double size : state) {
                assertTrue(size >= 0);
            }
        }
        assertEquals(
                0.0,
                runs.get(0).states[1][0],
                0.0); // the ten susceptibles are all infected in the first leap
    }
}
