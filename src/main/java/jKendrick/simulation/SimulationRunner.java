package jKendrick.simulation;

import jKendrick.dsl.ast.Ast;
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

        public static Settings of(Map<String, Ast.Literal> arguments) {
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
                Map<String, Ast.Literal> arguments, String key, String defaultValue) {
            Ast.Literal literal = arguments.get(key);
            if (literal == null) {
                return defaultValue;
            }
            if (literal.string != null) {
                return literal.string;
            }
            if (literal.identifier != null) {
                return literal.identifier;
            }
            throw new IllegalArgumentException("Simulation: '%s:' expects a string".formatted(key));
        }

        private static double number(
                Map<String, Ast.Literal> arguments, String key, double defaultValue) {
            Ast.Literal literal = arguments.get(key);
            if (literal == null) {
                return defaultValue;
            }
            if (literal.number == null) {
                throw new IllegalArgumentException(
                        "Simulation: '%s:' expects a number".formatted(key));
            }
            return literal.number;
        }
    }

    /** Runs the ground model with the settings of its Simulation entity. */
    public static List<Trajectory> run(GroundModel model) {
        return run(model, Settings.of(model.simulation));
    }

    public static List<Trajectory> run(GroundModel model, Settings settings) {
        return settings.solver().solve(model, settings.from, settings.to, settings.step);
    }
}
