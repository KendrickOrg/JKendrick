package jKendrick.simulation;

import jKendrick.model.GroundModel;
import java.util.List;
import java.util.Map;

/**
 * Interprets the {@code Simulation} entity of a script and runs it:
 *
 * <pre>
 * Simulation InfluenzaSim
 *     solver: 'rungeKutta';      -- or 'gillespie', 'nextReaction', 'tauLeap'
 *     scenario: 'Scr1';
 *     from: 0; to: 1500; step: 1;
 *     runs: 10; seed: 42;        -- stochastic solvers only (defaults: 1 run, seed 0)
 *     substeps: 4;               -- integration or leap sub-steps per recording step (default 1)
 *     panels: 8;                 -- nextReaction only: starting Simpson panels per step,
 *                                   for rates that read the time
 *                                   (default 8; each panel is refined adaptively, see Quadrature)
 *     quadratureStep: 0.125.     -- nextReaction only: largest width of a starting panel,
 *                                   whatever the step
 *                                   (default 0.125 time unit)
 * </pre>
 */
public final class SimulationRunner {
    private SimulationRunner() {}

    /**
     * The arguments of the Simulation, checked and completed with their defaults. {@link
     * RunSettings} holds them as written.
     */
    public static final class Settings {
        public final String solver;
        public final double from;
        public final double to;
        public final double step;
        public final int runs;
        public final int substeps;
        public final int panels;
        public final double quadratureStep;
        public final long seed;

        Settings(
                String solver,
                double from,
                double to,
                double step,
                int runs,
                long seed,
                int substeps,
                int panels,
                double quadratureStep) {
            this.solver = solver;
            this.from = from;
            this.to = to;
            this.step = step;
            this.runs = runs;
            this.seed = seed;
            this.substeps = substeps;
            this.panels = panels;
            this.quadratureStep = quadratureStep;
        }

        public static Settings of(Map<String, Argument> arguments) {
            String solver = string(arguments, "solver", "rungeKutta");
            double from = number(arguments, "from", 0);
            double to = number(arguments, "to", -1);
            double step = number(arguments, "step", 1);
            if (to < 0) {
                throw new IllegalArgumentException("Simulation: 'to:' is required");
            }
            if (step <= 0 || to <= from) {
                throw new IllegalArgumentException("Simulation: need from < to and step > 0");
            }
            int runs = (int) number(arguments, "runs", 1);
            int substeps = (int) number(arguments, "substeps", 1);
            long seed = (long) number(arguments, "seed", 0);
            int panels = (int) number(arguments, "panels", 8);
            double quadratureStep =
                    number(arguments, "quadratureStep", NextReactionSolver.QUADRATURE_STEP);
            return new Settings(
                    solver, from, to, step, runs, seed, substeps, panels, quadratureStep);
        }

        public Solver solver() {
            switch (solver) {
                case "rungeKutta":
                case "rk4":
                    return new RungeKuttaSolver(substeps);
                case "gillespie":
                    return new GillespieSolver(runs, seed);
                case "nextReaction":
                case "anderson":
                    return new NextReactionSolver(runs, seed, panels, quadratureStep);
                case "tauLeap":
                    return new TauLeapSolver(runs, seed, substeps);
                default:
                    throw new IllegalArgumentException(
                            ("Simulation: unknown solver '%s' "
                                            + "(rungeKutta, gillespie, nextReaction, tauLeap)")
                                    .formatted(solver));
            }
        }

        private static String string(
                Map<String, Argument> arguments, String key, String defaultValue) {
            Argument argument = arguments.get(key);
            if (argument == null) {
                return defaultValue;
            }
            return argument.asString()
                    .orElseThrow(
                            () ->
                                    new IllegalArgumentException(
                                            "Simulation: '%s:' expects a string".formatted(key)));
        }

        private static double number(
                Map<String, Argument> arguments, String key, double defaultValue) {
            Argument argument = arguments.get(key);
            if (argument == null) {
                return defaultValue;
            }
            if (argument instanceof Argument.Number number) {
                return number.value();
            }
            throw new IllegalArgumentException("Simulation: '%s:' expects a number".formatted(key));
        }
    }

    /** Runs the ground model of the experiment as its Simulation entity says. */
    public static List<Trajectory> run(Experiment experiment) {
        return run(experiment.groundModel(), Settings.of(experiment.settings().simulation()));
    }

    public static List<Trajectory> run(GroundModel model, Settings settings) {
        return settings.solver().solve(model, settings.from, settings.to, settings.step);
    }
}
