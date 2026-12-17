package jKendrick.simulation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import jKendrick.model.GroundModel;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Every solver keeps the contract of {@link Solver}, so that code that uses a {@code Solver} need
 * not know which one it has (Liskov's substitution principle).
 */
class SolverContractTest {
    private static final int POPULATION = 100;

    /** A closed population: no births and no deaths, so every solver must conserve it. */
    private static final String SIR =
            """
KModel SIR attribute: #(status in (S I R)); parameters: #(beta gamma);
    transitions: #(S -- beta*I/N --> I. I -- gamma --> R).
Composition C model: 'SIR'.
Scenario Sc on: 'C'; beta: 0.5; gamma: 0.1; S: 90; I: 10.
Simulation Sim solver: '%s'; scenario: 'Sc'; from: 2; to: 12; step: 0.5; runs: 3; seed: 1.
""";

    @ParameterizedTest
    @CsvSource({"rungeKutta, 1", "gillespie, 3", "nextReaction, 3", "tauLeap, 3"})
    void aSolverKeepsTheContract(String solver, int expectedRuns) {
        Experiment experiment = Kendrick.load(SIR.formatted(solver));
        GroundModel groundModel = experiment.groundModel();
        double[] initialState = groundModel.initialState();

        List<Trajectory> runs = Kendrick.run(experiment);

        assertEquals(expectedRuns, runs.size());
        for (Trajectory run : runs) {
            assertArrayEquals(Solver.grid(2, 12, 0.5), run.times);
            assertEquals(run.times.length, run.states.length);
            assertArrayEquals(initialState, run.states[0]);
            for (double[] state : run.states) {
                assertEquals(POPULATION, Arrays.stream(state).sum(), 1e-9);
                assertTrue(Arrays.stream(state).allMatch(size -> size >= 0));
            }
        }
        assertArrayEquals(initialState, groundModel.initialState());
    }

    @ParameterizedTest
    @CsvSource({"rungeKutta", "gillespie", "nextReaction", "tauLeap"})
    void aSolverGivesTheSameTrajectoriesWhenItRunsAgain(String solver) {
        Experiment experiment = Kendrick.load(SIR.formatted(solver));
        GroundModel groundModel = experiment.groundModel();
        List<Trajectory> first = Kendrick.run(experiment);
        List<Trajectory> second = Kendrick.run(experiment);
        for (int i = 0; i < first.size(); i++) {
            assertTrue(Arrays.deepEquals(first.get(i).states, second.get(i).states));
        }
    }
}
