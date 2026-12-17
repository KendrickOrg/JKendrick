package jKendrick.simulation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import jKendrick.model.GroundModel;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Every solver keeps the contract of {@link Solver}, so that code that uses a {@code Solver} need
 * not know which one it has (Liskov's substitution principle).
 */
class SolverContractTest {
    private static final int POPULATION = 100;

    private static final String SIR =
            """
            KModel SIR
                attribute: #(status in (S I R));
                parameters: #(beta gamma);
                transitions: #(S -- beta*I/N --> I. I -- gamma --> R).
            Composition C model: 'SIR'.
            Scenario Sc on: 'C';
                beta: 0.5; gamma: 0.1;
                S: 90; I: 10.
            Simulation Sim solver: '%s'; scenario: 'Sc';
                from: 2; to: 12; step: 0.5; runs: 3; seed: 1.
            """;

    private static List<Trajectory> solve(Solver solver, GroundModel groundModel) {
        return solver.solve(groundModel, 2, 12, 0.5);
    }

    private static Solver solverOf(Experiment experiment) {
        return SimulationRunner.Settings.of(experiment.settings().simulation()).newSolver();
    }

    @ParameterizedTest
    @CsvSource({"rungeKutta, 1", "gillespie, 3", "nextReaction, 3", "tauLeap, 3"})
    void aSolverRecordsTheGridFromTheInitialState(String name, int expectedRuns) {
        Experiment experiment = Kendrick.load(SIR.formatted(name));
        GroundModel groundModel = experiment.groundModel();
        double[] initialState = groundModel.initialState();

        List<Trajectory> runs = solve(solverOf(experiment), groundModel);

        assertEquals(expectedRuns, runs.size());
        for (Trajectory run : runs) {
            assertArrayEquals(Solver.grid(2, 12, 0.5), run.times);
            assertEquals(run.times.length, run.states.length);
            assertArrayEquals(initialState, run.states[0]);
        }
        assertArrayEquals(initialState, groundModel.initialState());
    }

    /**
     * Not in the contract, since Runge-Kutta does not check the rates, but true of this closed
     * model with its nonnegative rates.
     */
    @ParameterizedTest
    @ValueSource(strings = {"rungeKutta", "gillespie", "nextReaction", "tauLeap"})
    void aSolverConservesAClosedPopulation(String name) {
        for (Trajectory run : Kendrick.run(Kendrick.load(SIR.formatted(name)))) {
            for (double[] state : run.states) {
                assertEquals(POPULATION, Arrays.stream(state).sum(), 1e-9);
                assertTrue(Arrays.stream(state).allMatch(size -> size >= 0));
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rungeKutta", "gillespie", "nextReaction", "tauLeap"})
    void solvingAgainGivesTheSameTrajectories(String name) {
        Experiment experiment = Kendrick.load(SIR.formatted(name));
        Solver solver = solverOf(experiment);

        List<Trajectory> first = solve(solver, experiment.groundModel());
        List<Trajectory> second = solve(solver, experiment.groundModel());

        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertTrue(Arrays.deepEquals(first.get(i).states, second.get(i).states));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rungeKutta", "gillespie", "nextReaction", "tauLeap"})
    void aSolverRefusesAParameterWithoutAValue(String name) {
        String withoutBeta = SIR.formatted(name).replace("beta: 0.5;", "");
        Experiment experiment = Kendrick.load(withoutBeta);
        Solver solver = solverOf(experiment);

        IllegalStateException refusal =
                assertThrows(
                        IllegalStateException.class, () -> solve(solver, experiment.groundModel()));
        assertEquals("parameter beta has no value in the scenario", refusal.getMessage());
    }
}
