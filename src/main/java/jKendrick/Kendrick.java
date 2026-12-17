package jKendrick;

import jKendrick.chart.ChartRenderer;
import jKendrick.dsl.ast.Ast;
import jKendrick.dsl.parser.KendrickParserFacade;
import jKendrick.dsl.semantics.ModelBuilder;
import jKendrick.model.GroundModel;
import jKendrick.simulation.Argument;
import jKendrick.simulation.Experiment;
import jKendrick.simulation.SimulationRunner;
import jKendrick.simulation.Trajectory;
import jKendrick.simulation.VisualizationSpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.knowm.xchart.XYChart;

/**
 * Entry point of the DSL pipeline: script -> AST -> ground model and its run settings ->
 * trajectories.
 *
 * <p>Command line:
 *
 * <pre>
 * java -cp ... jKendrick.Kendrick model.kendrick [--csv out.csv] [--png out.png] [--show]
 * </pre>
 *
 * It runs the script's Simulation entity and prints the totals per status (and species) at the last
 * time. {@code --csv} writes the full trajectory of the first run; {@code --png} draws the script's
 * Visualization entities (one file per entity when there are several, suffixed with the entity's
 * name) and {@code --show} opens them in windows. Without a Visualization entity the chart shows
 * one curve per status.
 */
public final class Kendrick {
    private Kendrick() {}

    public static Experiment load(Path script) throws IOException {
        return build(KendrickParserFacade.parseFile(script));
    }

    public static Experiment load(String source) {
        return build(KendrickParserFacade.parse(source));
    }

    public static Experiment build(Ast.Script ast) {
        return ModelBuilder.build(ast);
    }

    public static List<Trajectory> run(Experiment experiment) {
        return SimulationRunner.run(experiment);
    }

    /**
     * The Visualization entities of the script as specifications; a default one when it has none.
     */
    public static List<VisualizationSpec> visualizations(Experiment experiment) {
        List<VisualizationSpec> specs = new ArrayList<>();
        for (Map.Entry<String, Map<String, Argument>> entry :
                experiment.settings().visualizations().entrySet()) {
            specs.add(VisualizationSpec.of(entry.getKey(), entry.getValue()));
        }
        if (specs.isEmpty()) {
            specs.add(VisualizationSpec.of(experiment.groundModel().name, Collections.emptyMap()));
        }
        return specs;
    }

    public static void main(String[] args) throws IOException {
        String script = null;
        String csv = null;
        String png = null;
        boolean show = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--csv":
                    csv = args[++i];
                    break;
                case "--png":
                    png = args[++i];
                    break;
                case "--show":
                    show = true;
                    break;
                default:
                    if (script == null) {
                        script = args[i];
                    } else if (csv == null) {
                        csv = args[i]; // legacy positional CSV
                    } else {
                        script = null;
                    }
            }
        }
        if (script == null) {
            System.err.println(
                    "usage: jKendrick.Kendrick <script.kendrick> [--csv out.csv] [--png out.png]"
                            + " [--show]");
            System.exit(2);
        }
        Experiment experiment = load(Paths.get(script));
        GroundModel groundModel = experiment.groundModel();
        for (String warning : groundModel.warnings) {
            System.err.println("warning: " + warning);
        }
        System.out.printf(
                "%s: %d concerns, %d compartments, %d transitions%n",
                groundModel.composed.name,
                groundModel.composed.concerns.size(),
                groundModel.composed.compartments.size(),
                groundModel.transitions().size());
        List<Trajectory> runs = run(experiment);
        Trajectory first = runs.get(0);
        System.out.printf(
                "%d run(s), t = %s .. %s%n",
                runs.size(), first.times[0], first.times[first.size() - 1]);
        String[] keys =
                groundModel.composed.attribute("species") == null
                        ? new String[] {"status"}
                        : new String[] {"status", "species"};
        for (Map.Entry<String, double[]> entry : first.aggregate(keys).entrySet()) {
            System.out.printf(
                    "  %-24s %12.4f%n", entry.getKey(), entry.getValue()[first.size() - 1]);
        }
        if (csv != null) {
            Files.write(Paths.get(csv), first.toCsv().getBytes());
            System.out.println("trajectory written to " + csv);
        }
        if (png != null || show) {
            List<VisualizationSpec> specs = visualizations(experiment);
            for (VisualizationSpec spec : specs) {
                XYChart chart = ChartRenderer.chart(spec, runs);
                if (png != null) {
                    Path file = Paths.get(png);
                    if (specs.size() > 1) {
                        String name =
                                file.getFileName().toString().replaceFirst("\\.png$", "")
                                        + "-"
                                        + spec.name
                                        + ".png";
                        file = file.resolveSibling(name);
                    }
                    ChartRenderer.savePng(chart, file);
                    System.out.println("chart written to " + file);
                }
                if (show) {
                    ChartRenderer.show(chart);
                }
            }
        }
    }
}
