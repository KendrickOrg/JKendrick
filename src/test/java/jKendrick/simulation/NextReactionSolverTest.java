package jKendrick.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.Kendrick;
import jKendrick.model.GroundModel;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The next reaction solver against processes whose law is known exactly. A pure death process A --
 * r --> B from n individuals leaves at time t a binomial number of them, with mean n * exp(-H(t))
 * where H is the integrated hazard; its mean-field equation is exact, and the ensemble mean of the
 * runs must agree with it to within the sampling error, which the binomial variance gives.
 */
class NextReactionSolverTest {

    static final int N = 1000;
    static final int RUNS = 200;

    static String decay(String rate, String solver) {
        // a number as written, otherwise a formula in #(...)
        String rateValue = rate.matches("[0-9.]+") ? rate : "#(" + rate + ")";
        return """
        KModel Decay
            attribute: #(status in (A B));
            parameters: #(r);
            transitions: #(A -- r --> B).
        Composition C model: 'Decay'.
        Scenario Sc on: 'C'; r: %s; A: %s; B: 0.
        Simulation Sim solver: '%s'; scenario: 'Sc'; from: 0; to: 10; step: 1; runs: %s; seed: 11.
        """
                .formatted(rateValue, N, solver, RUNS);
    }

    /** Mean of A at the given day over the runs. */
    static double meanA(List<Trajectory> runs, int day) {
        double sum = 0;
        for (Trajectory run : runs) {
            sum += run.states[day][0];
        }
        return sum / runs.size();
    }

    static double varianceA(List<Trajectory> runs, int day, double mean) {
        double sum = 0;
        for (Trajectory run : runs) {
            sum += (run.states[day][0] - mean) * (run.states[day][0] - mean);
        }
        return sum / (runs.size() - 1);
    }

    /** Asserts the ensemble mean of A at the day within three standard errors of n * survival. */
    static void assertSurvival(List<Trajectory> runs, int day, double survival) {
        double expected = N * survival;
        double sd = Math.sqrt(N * survival * (1 - survival));
        double standardError = sd / Math.sqrt(RUNS);
        assertEquals(
                expected,
                meanA(runs, day),
                3 * standardError,
                "mean of A at day " + day + " (standard error " + standardError + ")");
    }

    @Test
    void constantHazardAgreesWithTheExactLaw() {
        List<Trajectory> runs = Kendrick.run(Kendrick.load(decay("0.1", "nextReaction")));
        assertEquals(RUNS, runs.size());
        assertSurvival(runs, 5, Math.exp(-0.5));
        assertSurvival(runs, 10, Math.exp(-1));
        // the variance too: binomial, n p (1 - p); the sample variance of 200 runs has a relative
        // standard error of sqrt(2/199)
        double p = Math.exp(-1);
        double expectedVariance = N * p * (1 - p);
        assertEquals(
                expectedVariance,
                varianceA(runs, 10, meanA(runs, 10)),
                3 * expectedVariance * Math.sqrt(2.0 / (RUNS - 1)));
        for (Trajectory run : runs) {
            for (double[] state : run.states) {
                assertEquals(N, state[0] + state[1], 0.0);
                assertTrue(state[0] >= 0 && state[0] == Math.rint(state[0]));
            }
        }
    }

    @Test
    void constantHazardAgreesWithGillespie() {
        List<Trajectory> nextReaction = Kendrick.run(Kendrick.load(decay("0.1", "nextReaction")));
        List<Trajectory> gillespie = Kendrick.run(Kendrick.load(decay("0.1", "gillespie")));
        double sd = Math.sqrt(N * Math.exp(-1) * (1 - Math.exp(-1)));
        assertEquals(meanA(gillespie, 10), meanA(nextReaction, 10), 3 * sd * Math.sqrt(2.0 / RUNS));
        assertSurvival(gillespie, 5, Math.exp(-0.5)); // the exact law under Gillespie too
        assertSurvival(gillespie, 10, Math.exp(-1));
    }

    /**
     * An inflow whose rate does not read its target. Its own firing changes nothing that its
     * propensity reads, so only the rule that the fired clock is always scheduled again sets its
     * next firing. A solver that forgets this rule never ends.
     */
    @Test
    void inflowAtAConstantRateIsAPoissonProcess() {
        String arrivals =
                """
                KModel Arrivals
                    attribute: #(status in (A B));
                    parameters: #(r);
                    transitions: #(Empty -- r --> A).
                Composition C model: 'Arrivals'.
                Scenario Sc on: 'C'; r: 5; A: 0; B: 0.
                Simulation Sim solver: 'nextReaction'; scenario: 'Sc';
                    from: 0; to: 10; step: 1; runs: %s; seed: 11.
                """
                        .formatted(RUNS);
        List<Trajectory> runs =
                assertTimeoutPreemptively(
                        Duration.ofMinutes(1), () -> Kendrick.run(Kendrick.load(arrivals)));
        for (int day : new int[] {5, 10}) {
            double expected = 5 * day; // the mean of a Poisson variable, and its variance
            double mean = meanA(runs, day);
            assertEquals(expected, mean, 3 * Math.sqrt(expected / RUNS));
            double standardErrorOfVariance =
                    Math.sqrt(expected / RUNS + 2 * expected * expected / (RUNS - 1));
            assertEquals(expected, varianceA(runs, day, mean), 3 * standardErrorOfVariance);
        }
    }

    @Test
    void linearHazardFromZeroAgreesWithTheExactLaw() {
        // r = 0.1 t: H(t) = 0.05 t^2; the rate is zero at the start, where the direct method would
        // see an absorbing state
        List<Trajectory> runs = Kendrick.run(Kendrick.load(decay("0.1*t", "nextReaction")));
        assertSurvival(runs, 5, Math.exp(-0.05 * 25));
        assertSurvival(runs, 10, Math.exp(-0.05 * 100));
    }

    @Test
    void oscillatingHazardAgreesWithTheExactLaw() {
        // r = 0.1 (1 + cos t): H(t) = 0.1 (t + sin t), a seasonal forcing with a
        // period of 2 pi days
        List<Trajectory> runs =
                Kendrick.run(Kendrick.load(decay("0.1*(1+cos(t))", "nextReaction")));
        assertSurvival(runs, 5, Math.exp(-0.1 * (5 + Math.sin(5))));
        assertSurvival(runs, 10, Math.exp(-0.1 * (10 + Math.sin(10))));
    }

    @Test
    void hazardThatVanishesAtEveryNodeOfTheDefaultGridIsNotMissed() {
        // r = 1 - cos(32 pi t) is zero at every multiple of 1/16, the nodes of Simpson's rule on
        // the default eight panels per day; H(t) = t - sin(32 pi t) / (32 pi), so H(5) = 5 and
        // H(10) = 10: a fixed grid would fire nothing, the adaptive quadrature finds the hazard (a
        // referee's counterexample, Oct 2026)
        String script =
                decay("1-cos(100.53096491487338*t)", "nextReaction").replace("to: 10;", "to: 1;");
        List<Trajectory> runs = Kendrick.run(Kendrick.load(script));
        assertSurvival(runs, 1, Math.exp(-1));
    }

    @Test
    void thePanelsAndTheQuadratureStepBothBoundTheWidthOfThePanels() {
        // r = 1 - cos(64 pi t) is zero at every multiple of 1/32. With panels of one day, the
        // quadrature samples these points only and misses the hazard; eighths of a day find it.
        GroundModel groundModel =
                Kendrick.load(decay("1-cos(201.06192982974676*t)", "nextReaction")).groundModel();
        Solver onePanelOfOneDay = new NextReactionSolver(RUNS, 11, 1, 1);
        Solver eightPanelsPerDay = new NextReactionSolver(RUNS, 11, 8, 1);
        Solver panelsOfAnEighth = new NextReactionSolver(RUNS, 11, 1, 0.125);
        assertEquals(N, meanA(onePanelOfOneDay.solve(groundModel, 0, 1, 1), 1));
        assertSurvival(eightPanelsPerDay.solve(groundModel, 0, 1, 1), 1, Math.exp(-1));
        assertSurvival(panelsOfAnEighth.solve(groundModel, 0, 1, 1), 1, Math.exp(-1));
    }

    @Test
    void fasterHazardsThatVanishAtTheFirstSampledPointsAreNotMissed() {
        // 1 - cos(64 pi t) and 1 - cos(128 pi t): H(1) = 1, so the survival at day 1 is exp(-1); a
        // rule that accepted a panel after one comparison returned 1000 survivors for both
        // (referee, Oct 2026)
        for (String omega : new String[] {"201.06192982974676", "402.1238596594935"}) {
            String script =
                    decay("1-cos(" + omega + "*t)", "nextReaction").replace("to: 10;", "to: 1;");
            assertSurvival(Kendrick.run(Kendrick.load(script)), 1, Math.exp(-1));
        }
    }

    @Test
    void theRecordingStepDoesNotChangeTheSimulatedLaw() {
        // a daily cycle 0.05 (1 - cos 2 pi t) recorded every 32 days: H(32) = 1.6; with
        // starting panels of step / panels = 4 days every sampled point was an integer day,
        // where the hazard is zero (referee, Oct 2026); the panels are now capped at
        // quadratureStep, 1/8 day by default
        String script =
                decay("0.05*(1-cos(6.283185307179586*t))", "nextReaction")
                        .replace("to: 10; step: 1;", "to: 32; step: 32;");
        List<Trajectory> runs = Kendrick.run(Kendrick.load(script));
        double expected = N * Math.exp(-1.6);
        double sd = Math.sqrt(N * Math.exp(-1.6) * (1 - Math.exp(-1.6)));
        double last = 0;
        for (Trajectory run : runs) {
            last += run.last()[0];
        }
        assertEquals(
                expected,
                last / runs.size(),
                3 * sd / Math.sqrt(runs.size()),
                "mean of A at day 32");
    }

    @Test
    void hazardThatStartsLaterAgreesWithTheExactLaw() {
        // r = 0.2 max(0, t - 5): nothing before day 5, then H(t) = 0.1 (t - 5)^2
        List<Trajectory> runs =
                Kendrick.run(Kendrick.load(decay("0.2*max(0, t-5)", "nextReaction")));
        for (Trajectory run : runs) {
            assertEquals(N, run.states[5][0], 0.0);
        }
        assertSurvival(runs, 10, Math.exp(-0.1 * 25));
    }

    @Test
    void gillespieRefusesARateThatReadsTheTime() {
        Experiment experiment = Kendrick.load(decay("0.1*t", "gillespie"));
        IllegalStateException ex =
                assertThrows(IllegalStateException.class, () -> Kendrick.run(experiment));
        assertTrue(ex.getMessage().contains("reads the time"), ex.getMessage());
        assertTrue(ex.getMessage().contains("nextReaction"), ex.getMessage());
    }

    @Test
    void sameSeedSameTrajectory() {
        GroundModel groundModel =
                Kendrick.load(decay("0.1*(1+cos(t))", "nextReaction")).groundModel();
        Trajectory first = new NextReactionSolver(1, 3).solve(groundModel, 0, 10, 1).get(0);
        Trajectory second = new NextReactionSolver(1, 3).solve(groundModel, 0, 10, 1).get(0);
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.states[i][0], second.states[i][0], 0.0);
        }
    }

    @Test
    void sirEpidemicWithSeasonalForcingIsCloseToTheOdeOnAverage() {
        String sir =
                """
                KModel SIR
                    attribute: #(status in (S I R));
                    parameters: #(beta gamma lambda);
                    lambda: #(beta*(1+0.5*cos(t/10))*I/N);
                    transitions: #(S -- lambda --> I. I -- gamma --> R).
                Composition C model: 'SIR'.
                Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; S: 9900; I: 100.
                Simulation Sim solver: 'nextReaction'; scenario: 'Sc';
                    from: 0; to: 60; step: 1; runs: 20; seed: 7.
                """;
        Experiment experiment = Kendrick.load(sir);
        GroundModel groundModel = experiment.groundModel();
        List<Trajectory> runs = Kendrick.run(experiment);
        double meanR60 = 0;
        for (Trajectory run : runs) {
            for (double[] state : run.states) {
                assertEquals(10000.0, state[0] + state[1] + state[2], 0.0);
            }
            meanR60 += run.last()[2];
        }
        meanR60 /= runs.size();
        double odeR60 = new RungeKuttaSolver(4).solve(groundModel, 0, 60, 1).get(0).last()[2];
        assertEquals(odeR60, meanR60, odeR60 * 0.05);
    }
}
