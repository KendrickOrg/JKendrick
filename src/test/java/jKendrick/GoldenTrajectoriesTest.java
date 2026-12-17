package jKendrick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import jKendrick.dsl.semantics.FlowExtractor;
import jKendrick.model.Attribute;
import jKendrick.model.Compartment;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.GroundModel;
import jKendrick.model.ParameterValue;
import jKendrick.simulation.Trajectory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The safety net of behavior-preserving changes, such as the refactorings of the readability plan.
 *
 * <p>The scripts {@code Model1.st} to {@code Model4.st} in {@code src/test/resources/golden} are
 * those of the artifacts repository ({@code kendrick models}, commit fa034d3). The deterministic
 * references {@code Model1.csv} to {@code Model4.csv} are rows of the trajectories committed there
 * ({@code generated/kendrick-trajectories}, computed with JKendrick v0.2.6 and reported in the
 * paper), at the times of {@link #PAPER_TIMES}. The other references pin what the paper's
 * trajectories do not see:
 *
 * <ul>
 *   <li>the draws of the three stochastic solvers for a fixed seed, on Model 1 (two runs, so that
 *       the seeding of the second run is pinned too) and on Model 4, whose order of the 990
 *       composed transitions decides which transition a draw selects (the stochastic reading of
 *       Section 5.2 of the paper runs Model 4 by tau-leaping);
 *   <li>that order itself, as text;
 *   <li>a rate that reads the time (a seasonal force of infection), which only the next reaction
 *       method and the sub-steps of a step exercise;
 *   <li>the constructs of the language that the four models leave out, with two scripts that are
 *       not models of the paper: {@code Constructs.st} (renamed concerns, inflows and outflows, a
 *       negated factor and a negated term, nested sums, a two-way topology, a weighted connection
 *       matrix, entry values) and {@code OdesOnly.st} (equations that are not in flow form). Their
 *       translation is pinned as text, and their trajectory as numbers.
 * </ul>
 *
 * <p>The deterministic values may move by {@link #RELATIVE_TOLERANCE}; the stochastic values are
 * counts and must be equal. After a deliberate change of behavior, regenerate the references with
 * {@code mvn test -Dtest=GoldenTrajectoriesTest -Dgolden.update=true} (the run then fails, so that
 * a forgotten switch cannot turn the net off), review {@code git diff}, regenerate the directory
 * {@code generated/kendrick-trajectories} in the artifacts repository, check that the paper's
 * numbers still hold, and say in the commit why the references changed.
 */
class GoldenTrajectoriesTest {

    private static final Path REFERENCES =
            Paths.get(System.getProperty("basedir", "."), "src", "test", "resources", "golden");
    private static final boolean UPDATE = Boolean.getBoolean("golden.update");

    /**
     * Room for the rounding of reordered floating-point operations, not for a change: a change of
     * one ulp in the initial state moves Model 4 by at most 7e-16 of a column maximum, and a
     * relative change of 1e-7 of one value fails. The tolerance is relative to the largest absolute
     * value of the column in the reference, or to 1 when that value is smaller (an absolute
     * tolerance for the nearly empty compartments).
     */
    private static final double RELATIVE_TOLERANCE = 1e-9;

    /** Days 0, 1, 2, 5, 10, 20, then every 50 days up to 1500. */
    private static final double[] PAPER_TIMES = paperTimes();

    private static final long SEED = 42;

    /** The seed of the first of the ten tau-leaping runs of Model 4 in Section 5.2 of the paper. */
    private static final long PAPER_FIRST_SEED = 1;

    /**
     * Short, because the next reaction method integrates a rate that reads the time at every event.
     */
    private static final int SEASONAL_HORIZON = 30;

    private static final String SEASONAL_FORCE_OF_INFECTION =
            "    lambda: #(beta*(1+0.3*cos(0.0172*t))*I/N);";

    private static double[] paperTimes() {
        List<Double> times = new ArrayList<>(List.of(0.0, 1.0, 2.0, 5.0, 10.0, 20.0));
        for (double day = 50; day <= 1500; day += 50) {
            times.add(day);
        }
        return times.stream().mapToDouble(Double::doubleValue).toArray();
    }

    @ParameterizedTest(name = "Model {0}")
    @ValueSource(ints = {1, 2, 3, 4})
    void modelGivesThePaperTrajectory(int number) throws IOException {
        Trajectory trajectory = Kendrick.run(Kendrick.load(paperScript(number))).get(0);
        assertMatchesReference(
                "Model" + number + ".csv", sampled(trajectory, PAPER_TIMES), RELATIVE_TOLERANCE);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"gillespie", "nextReaction", "tauLeap"})
    void model1DrawsArePinned(String solver) throws IOException {
        String script = simulation(paperScript(1), solver, 200, 2, SEED, 1);
        List<Trajectory> runs = Kendrick.run(Kendrick.load(script));
        assertMatchesReference(
                "Model1-" + solver + ".csv", sampledRuns(runs, everyTenDays(200)), 0);
    }

    @Test
    void model4TauLeapRunIsPinned() throws IOException {
        String script = simulation(paperScript(4), "tauLeap", 1500, 1, PAPER_FIRST_SEED, 1);
        Trajectory run = Kendrick.run(Kendrick.load(script)).get(0);
        assertMatchesReference("Model4-tauLeap.csv", sampled(run, PAPER_TIMES), 0);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"gillespie", "nextReaction"})
    void model4FirstDayDrawsArePinned(String solver) throws IOException {
        String script = simulation(paperScript(4), solver, 1, 1, SEED, 1);
        Trajectory run = Kendrick.run(Kendrick.load(script)).get(0);
        assertMatchesReference(
                "Model4-" + solver + "-day1.csv", sampled(run, new double[] {0, 1}), 0);
    }

    @Test
    void model4TransitionOrderIsPinned() throws IOException {
        StringBuilder order = new StringBuilder();
        GroundModel groundModel = Kendrick.load(paperScript(4)).groundModel();
        for (ComposedModel.Transition transition : groundModel.transitions()) {
            order.append(transition).append(" : ").append(transition.local()).append('\n');
        }
        assertMatchesReference("Model4-transitions.txt", order.toString());
    }

    @ParameterizedTest(name = "{0}, {1} sub-steps")
    @CsvSource({"nextReaction, 1", "tauLeap, 4", "rungeKutta, 4"})
    void seasonalModel1IsPinned(String solver, int substeps) throws IOException {
        String paper = paperScript(1);
        assertTrue(
                paper.contains("    lambda: #(beta*I/N);"),
                "Model1.st no longer has the expected force of infection");
        String seasonal = paper.replace("    lambda: #(beta*I/N);", SEASONAL_FORCE_OF_INFECTION);
        boolean deterministic = solver.equals("rungeKutta");
        String script =
                simulation(
                        seasonal, solver, SEASONAL_HORIZON, deterministic ? 1 : 2, SEED, substeps);
        List<Trajectory> runs = Kendrick.run(Kendrick.load(script));
        String name = "Model1-seasonal-" + solver + "-" + substeps + ".csv";
        assertMatchesReference(
                name,
                sampledRuns(runs, everyTenDays(SEASONAL_HORIZON)),
                deterministic ? RELATIVE_TOLERANCE : 0);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Constructs", "OdesOnly"})
    void translationIsPinned(String name) throws IOException {
        GroundModel groundModel = Kendrick.load(resource(name + ".st")).groundModel();
        assertMatchesReference(name + "-translation.txt", translation(groundModel));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Constructs", "OdesOnly"})
    void otherConstructsGiveThePinnedTrajectory(String name) throws IOException {
        Trajectory trajectory = Kendrick.run(Kendrick.load(resource(name + ".st"))).get(0);
        assertMatchesReference(name + ".csv", sampled(trajectory, PAPER_TIMES), RELATIVE_TOLERANCE);
    }

    @Test
    void constructsTauLeapRunIsPinned() throws IOException {
        String script = simulation(resource("Constructs.st"), "tauLeap", 200, 1, SEED, 1);
        Trajectory run = Kendrick.run(Kendrick.load(script)).get(0);
        assertMatchesReference("Constructs-tauLeap.csv", sampled(run, everyTenDays(200)), 0);
    }

    /**
     * The command line writes the trajectory that {@link Trajectory#toCsv()} gives, which the
     * artifacts read.
     */
    @Test
    void commandLineWritesTheTrajectoryCsv(@TempDir Path directory) throws IOException {
        Path script = directory.resolve("Model1.st");
        Path csv = directory.resolve("Model1.csv");
        Files.writeString(script, paperScript(1), StandardCharsets.UTF_8);
        Kendrick.main(new String[] {script.toString(), "--csv", csv.toString()});
        String expected = Kendrick.run(Kendrick.load(script)).get(0).toCsv();
        assertEquals(expected, Files.readString(csv, StandardCharsets.UTF_8));
    }

    /**
     * The ground model as text, one line per warning, attribute, equation kept, parameter, nonzero
     * initial size and transition, in the order of the model. The values of a table are not shown:
     * the trajectory depends on them. Neither script gives a warning, so the references pin only
     * their absence.
     *
     * <p>Expressions are written as {@link FlowExtractor#text} writes them to match terms, which is
     * not the syntax of Kendrick: {@code cos(t,)} is {@code cos(t)}, and {@code sum_iinspecies(I)}
     * is {@code sum_ (i in species) I}.
     */
    private static String translation(GroundModel groundModel) {
        List<String> lines = new ArrayList<>();
        for (String warning : groundModel.warnings) {
            lines.add("warning " + warning);
        }
        ComposedModel composed = groundModel.composed;
        for (Attribute attribute : composed.attributes) {
            String entry = attribute.entry() == null ? "" : ", entry " + attribute.entry();
            String inherited = attribute.inherited() ? ", inherited" : "";
            lines.add("attribute " + attribute + entry + inherited);
        }
        for (Concern concern : composed.concerns) {
            if (concern.definedByOdesOnly()) {
                concern.equations()
                        .forEach(
                                (value, rhs) ->
                                        lines.add(
                                                "d" + value + "/dt = " + FlowExtractor.text(rhs)));
            }
        }
        groundModel.parameters.forEach(
                (name, value) -> {
                    String body =
                            value instanceof ParameterValue.Formula formula
                                    ? " " + FlowExtractor.text(formula.expression())
                                    : "";
                    lines.add("parameter " + name + " = " + value + body);
                });
        for (Compartment compartment : composed.compartments) {
            double size = groundModel.initialCardinality(compartment);
            if (size != 0) {
                lines.add("initial " + compartment + " = " + size);
            }
        }
        for (ComposedModel.Transition transition : groundModel.transitions()) {
            lines.add(transition + " : " + FlowExtractor.text(transition.local().rate()));
        }
        return String.join("\n", lines) + "\n";
    }

    private static String paperScript(int number) throws IOException {
        return resource("Model" + number + ".st");
    }

    /**
     * The script with its Simulation entity replaced: solver, horizon, runs and seed (if
     * stochastic), sub-steps.
     */
    private static String simulation(
            String script, String solver, int horizon, int runs, long seed, int substeps) {
        String solverClause = "    solver: 'rungeKutta';";
        String horizonClause = "    to: 1500;";
        assertTrue(
                script.contains(solverClause) && script.contains(horizonClause),
                "the script no longer has the solver and the horizon to replace");
        StringBuilder settings = new StringBuilder("    solver: '" + solver + "';");
        if (!solver.equals("rungeKutta")) {
            settings.append("\n    runs: ")
                    .append(runs)
                    .append(";\n    seed: ")
                    .append(seed)
                    .append(';');
        }
        if (substeps != 1) {
            settings.append("\n    substeps: ").append(substeps).append(';');
        }
        return script.replace(solverClause, settings.toString())
                .replace(horizonClause, "    to: " + horizon + ";");
    }

    private static double[] everyTenDays(int horizon) {
        double[] times = new double[horizon / 10 + 1];
        for (int i = 0; i < times.length; i++) {
            times[i] = 10.0 * i;
        }
        return times;
    }

    /**
     * The header and the rows at the given times of {@link Trajectory#toCsv()}, the format the
     * artifacts read.
     */
    private static String sampled(Trajectory trajectory, double[] times) {
        String[] lines = trajectory.toCsv().split("\n");
        StringBuilder csv = new StringBuilder(lines[0]).append('\n');
        for (int row = 0; row < trajectory.size(); row++) {
            if (isSampled(trajectory.times[row], times)) {
                csv.append(lines[row + 1]).append('\n');
            }
        }
        assertEquals(
                times.length + 1,
                csv.toString().split("\n").length,
                "the trajectory misses a sampled time");
        return csv.toString();
    }

    /**
     * {@link #sampled} for every run, each row prefixed by its run number in a first column named
     * {@code run}.
     */
    private static String sampledRuns(List<Trajectory> runs, double[] times) {
        StringBuilder csv = new StringBuilder();
        for (int run = 1; run <= runs.size(); run++) {
            String[] lines = sampled(runs.get(run - 1), times).split("\n");
            if (run == 1) {
                csv.append("run,").append(lines[0]).append('\n');
            }
            for (int line = 1; line < lines.length; line++) {
                csv.append(run).append(',').append(lines[line]).append('\n');
            }
        }
        return csv.toString();
    }

    private static boolean isSampled(double time, double[] times) {
        for (double sampledTime : times) {
            if (Math.abs(time - sampledTime) < 1e-9) {
                return true;
            }
        }
        return false;
    }

    /**
     * A text reference, compared exactly but for line endings (a checkout may turn them into CRLF).
     */
    private static void assertMatchesReference(String name, String actual) throws IOException {
        if (UPDATE) {
            regenerate(name, actual);
        }
        assertEquals(resource(name).replace("\r\n", "\n"), actual, name);
    }

    /**
     * A CSV reference, compared value by value within the given {@code relativeTolerance} (see
     * {@link #RELATIVE_TOLERANCE}).
     */
    private static void assertMatchesReference(String name, String actual, double relativeTolerance)
            throws IOException {
        if (UPDATE) {
            regenerate(name, actual);
        }
        List<String[]> expectedRows = rows(resource(name));
        List<String[]> actualRows = rows(actual);
        String[] header = expectedRows.get(0);
        assertEquals(
                String.join(",", header), String.join(",", actualRows.get(0)), name + ": columns");
        assertEquals(expectedRows.size(), actualRows.size(), name + ": number of rows");
        double[] scale = columnScales(expectedRows);
        for (int row = 1; row < expectedRows.size(); row++) {
            for (int column = 0; column < header.length; column++) {
                double expected = Double.parseDouble(expectedRows.get(row)[column]);
                double actualValue = Double.parseDouble(actualRows.get(row)[column]);
                if (Math.abs(actualValue - expected) > relativeTolerance * scale[column]) {
                    fail(
                            name
                                    + ", "
                                    + location(expectedRows.get(row), header)
                                    + ", "
                                    + header[column]
                                    + ": expected "
                                    + expected
                                    + ", got "
                                    + actualValue);
                }
            }
        }
    }

    private static double[] columnScales(List<String[]> rows) {
        double[] scale = new double[rows.get(0).length];
        Arrays.fill(scale, 1);
        for (int row = 1; row < rows.size(); row++) {
            for (int column = 0; column < scale.length; column++) {
                scale[column] =
                        Math.max(
                                scale[column], Math.abs(Double.parseDouble(rows.get(row)[column])));
            }
        }
        return scale;
    }

    /** The run and time of a row ({@code run=2, t=150.0}), to locate a mismatch. */
    private static String location(String[] row, String[] header) {
        int locating = header[0].equals("run") ? 2 : 1;
        List<String> located = new ArrayList<>();
        for (int column = 0; column < locating; column++) {
            located.add(header[column] + "=" + row[column]);
        }
        return String.join(", ", located);
    }

    private static List<String[]> rows(String csv) {
        List<String[]> rows = new ArrayList<>();
        for (String line : csv.replace("\r\n", "\n").split("\n")) {
            if (!line.isEmpty()) {
                rows.add(line.split(","));
            }
        }
        return rows;
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = GoldenTrajectoriesTest.class.getResourceAsStream("/golden/" + name)) {
            if (in == null) {
                throw new AssertionError(
                        "missing reference /golden/"
                                + name
                                + "; generate it with -Dgolden.update=true");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Writes the reference, then fails: a regenerated reference is reviewed before the net is
     * trusted again.
     */
    private static void regenerate(String name, String content) throws IOException {
        Files.createDirectories(REFERENCES);
        Files.writeString(REFERENCES.resolve(name), content, StandardCharsets.UTF_8);
        fail(
                "reference "
                        + name
                        + " regenerated in "
                        + REFERENCES
                        + ": review git diff, then rerun without -Dgolden.update");
    }
}
