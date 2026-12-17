package jKendrick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import jKendrick.model.GroundModel;
import jKendrick.simulation.Experiment;
import jKendrick.simulation.Trajectory;
import jKendrick.simulation.VisualizationSpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The safety net for the error messages and warnings: every message that a script can trigger, word
 * for word, with its line and column when it has one. A change that should not change behavior,
 * such as a refactoring, must leave every message unchanged (the readability plan in the README of
 * the paper's repository relies on it for its steps 2d and 3).
 *
 * <p>Each group of cases is a pair of files in {@code src/test/resources/golden/errors}. The file
 * {@code <group>.cases} holds the cases: a header {@code ### name [stage]}, then the script, up to
 * the next header. The stage says how far the case goes: {@code load} builds the ground model,
 * {@code run} also runs its Simulation entity, {@code visualize} also computes the series of every
 * Visualization entity on the first run. Lines before the first header are a comment. A script line
 * that starts with {@code ### } starts a new case, and the lines of a script, blank ones included,
 * are the lines the messages count. The file {@code <group>.messages} holds, for each case, its
 * warnings and the class and message of the exception it raises, or {@code ok}.
 *
 * <p>Every case runs under three locales (the root locale, French with its decimal comma, Arabic
 * with its own digits) and must give the same text: a message must not depend on the machine.
 *
 * <p>{@link GoldenMessagesCoverageTest} checks that every place of the code that raises an error or
 * a warning is reached by a case, or is listed in a {@code .unreachable} or {@code .unchecked} file
 * of this directory with the reason.
 *
 * <p>After a deliberate change of a message, regenerate the references with {@code mvn test
 * -Dtest=GoldenMessagesTest -Dgolden.update=true} (the run then fails, so that a forgotten switch
 * cannot turn the net off), review {@code git diff --word-diff}, and say in the commit why the
 * messages changed.
 */
class GoldenMessagesTest {

    static final Path REFERENCES =
            Paths.get(
                    System.getProperty("basedir", "."),
                    "src",
                    "test",
                    "resources",
                    "golden",
                    "errors");
    private static final boolean UPDATE = Boolean.getBoolean("golden.update");
    private static final String HEADER = "### ";

    /** The groups of cases, one pair of files each. */
    static final List<String> GROUPS =
            List.of("syntax", "concerns", "scenario", "model", "simulation");

    /** The locales under which every case must give the same text. */
    private static final List<Locale> LOCALES =
            List.of(Locale.ROOT, Locale.FRANCE, Locale.forLanguageTag("ar-EG"));

    /** How far a case goes. */
    private enum Stage {
        LOAD,
        RUN,
        VISUALIZE
    }

    /** A case: its script and its stage. */
    private record Case(String script, Stage stage) {}

    @TestFactory
    Stream<DynamicTest> everyMessageIsUnchanged() throws IOException {
        List<DynamicTest> tests = new ArrayList<>();
        for (String group : GROUPS) {
            Map<String, Case> cases = cases(group + ".cases");
            if (UPDATE) {
                Map<String, String> outcomes = new LinkedHashMap<>();
                for (Map.Entry<String, Case> entry : cases.entrySet()) {
                    outcomes.put(entry.getKey(), outcome(entry.getKey(), entry.getValue()));
                }
                write(group + ".messages", render(outcomes));
                continue;
            }
            Map<String, String> expected = sections(group + ".messages");
            tests.add(
                    DynamicTest.dynamicTest(
                            group + ": every case has a reference",
                            () -> assertSameCases(group, expected, cases)));
            for (Map.Entry<String, Case> entry : cases.entrySet()) {
                String name = entry.getKey();
                tests.add(
                        DynamicTest.dynamicTest(
                                group + ": " + name,
                                () ->
                                        assertEquals(
                                                expected.get(name),
                                                outcome(name, entry.getValue()),
                                                name)));
            }
        }
        if (UPDATE) {
            fail(
                    "references regenerated in "
                            + REFERENCES
                            + ": review git diff, then rerun without -Dgolden.update");
        }
        return tests.stream();
    }

    private static void assertSameCases(
            String group, Map<String, String> expected, Map<String, Case> cases) {
        List<String> withoutReference = new ArrayList<>(cases.keySet());
        withoutReference.removeAll(expected.keySet());
        List<String> withoutCase = new ArrayList<>(expected.keySet());
        withoutCase.removeAll(cases.keySet());
        if (!withoutReference.isEmpty() || !withoutCase.isEmpty()) {
            fail(
                    group
                            + ": cases without a reference "
                            + withoutReference
                            + ", references without a case "
                            + withoutCase
                            + "; regenerate with -Dgolden.update=true");
        }
    }

    /**
     * What a case gives under every locale of {@link #LOCALES}, which must be the same text; an
     * {@link Error} (a stack overflow, say) fails the case with its name.
     */
    private static String outcome(String name, Case testCase) {
        Locale defaultLocale = Locale.getDefault();
        String first = null;
        try {
            for (Locale locale : LOCALES) {
                Locale.setDefault(locale);
                String outcome = outcomeInTheCurrentLocale(testCase);
                if (first == null) {
                    first = outcome;
                } else if (!first.equals(outcome)) {
                    fail(name + " depends on the locale: " + first + " but " + outcome);
                }
            }
        } catch (AssertionError e) {
            throw e;
        } catch (Error e) {
            throw new AssertionError(name, e);
        } finally {
            Locale.setDefault(defaultLocale);
        }
        return first;
    }

    /**
     * The warnings of a case, one per line, then the class and message of the exception it raises,
     * or {@code ok}.
     */
    private static String outcomeInTheCurrentLocale(Case testCase) {
        StringBuilder result = new StringBuilder();
        try {
            Experiment experiment = Kendrick.load(testCase.script());
            GroundModel groundModel = experiment.groundModel();
            for (String warning : groundModel.warnings) {
                result.append("warning: ").append(warning).append('\n');
            }
            if (testCase.stage() != Stage.LOAD) {
                List<Trajectory> runs = Kendrick.run(experiment);
                if (testCase.stage() == Stage.VISUALIZE) {
                    for (VisualizationSpec spec : Kendrick.visualizations(experiment)) {
                        spec.series(runs.get(0));
                    }
                }
            }
            result.append("ok");
        } catch (RuntimeException e) {
            result.append(e.getClass().getSimpleName()).append(": ").append(e.getMessage());
        }
        return normalized(result.toString());
    }

    /** The cases of a file, by name: each header {@code name [stage]} with the script after it. */
    private static Map<String, Case> cases(String file) throws IOException {
        Map<String, Case> cases = new LinkedHashMap<>();
        for (Map.Entry<String, String> section : sections(file).entrySet()) {
            String header = section.getKey();
            int open = header.lastIndexOf(" [");
            if (open < 0 || !header.endsWith("]")) {
                throw new AssertionError(file + ": the header '" + header + "' has no [stage]");
            }
            String name = header.substring(0, open);
            String stage = header.substring(open + 2, header.length() - 1);
            Stage parsed;
            try {
                parsed = Stage.valueOf(stage.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new AssertionError(
                        file + ", case " + name + ": stage must be load, run or visualize");
            }
            if (cases.put(name, new Case(section.getValue(), parsed)) != null) {
                throw new AssertionError(file + ": two cases named " + name);
            }
        }
        return cases;
    }

    /**
     * The sections of a file, by header: the lines after each {@code ### } line up to the next.
     * Lines before the first header are a comment.
     */
    private static Map<String, String> sections(String file) throws IOException {
        Map<String, String> sections = new LinkedHashMap<>();
        String header = null;
        StringBuilder body = new StringBuilder();
        for (String line : (resource(file) + "\n" + HEADER).split("\n", -1)) {
            if (line.startsWith(HEADER)) {
                if (header != null && sections.put(header, normalized(body.toString())) != null) {
                    throw new AssertionError(file + ": two sections named " + header);
                }
                header = line.substring(HEADER.length()).strip();
                body.setLength(0);
            } else if (header != null) {
                body.append(line).append('\n');
            }
        }
        return sections;
    }

    /**
     * A section as compared: without trailing blank space, ending with one new line; an empty
     * section stays empty (a case may check an empty script).
     */
    private static String normalized(String text) {
        String stripped = text.stripTrailing();
        return stripped.isEmpty() ? "" : stripped + "\n";
    }

    /** The inverse of {@link #sections}: a reference file from the outcomes. */
    private static String render(Map<String, String> outcomes) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : outcomes.entrySet()) {
            text.append(HEADER).append(entry.getKey()).append('\n').append(entry.getValue());
            text.append('\n');
        }
        return text.toString();
    }

    private static String resource(String name) throws IOException {
        try (InputStream in =
                GoldenMessagesTest.class.getResourceAsStream("/golden/errors/" + name)) {
            if (in == null) {
                throw new AssertionError(
                        "missing /golden/errors/"
                                + name
                                + "; generate it with -Dgolden.update=true");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    /**
     * Writes a reference; the run then fails, so that a regenerated reference is reviewed before
     * the net is trusted again.
     */
    private static void write(String name, String content) throws IOException {
        Files.createDirectories(REFERENCES);
        Files.writeString(REFERENCES.resolve(name), content, StandardCharsets.UTF_8);
    }
}
