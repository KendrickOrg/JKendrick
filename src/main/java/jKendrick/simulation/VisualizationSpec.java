package jKendrick.simulation;

import jKendrick.model.Attribute;
import jKendrick.model.Compartment;
import jKendrick.model.ComposedModel;
import jKendrick.model.IndexedName;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Interprets the {@code Visualization} entity of a script and extracts the series to plot from a
 * trajectory. It is independent of any charting library ({@code jKendrick.chart.ChartRenderer}
 * draws it).
 *
 * <pre>
 * Visualization InfluenzaViz
 *     plot: 'diagram';           -- the only kind for now: series against time
 *     for: 'InfluenzaSim';
 *     data: #(I_species);        -- one series per species, infectious summed over the
 *                                   other attributes
 *     legendTitle: 'Infectious';
 *     legends: #('humans' 'birds');
 *     xLabel: 'Time (days)';
 *     yLabel: 'Number of individuals';  -- optional (the default, as in the Pharo implementation)
 *     title: 'Avian influenza'.  -- optional (no title by default)
 * </pre>
 *
 * A data name is an attribute value ({@code I}) optionally followed by attribute names, as in
 * {@code I_species} or {@code I_species_zone}: the series are the totals of the compartments with
 * that value, one per combination of the listed attributes' values, summed over the attributes not
 * listed. Without {@code data:}, there is one series per value of the model's first attribute (the
 * statuses of the core concern).
 *
 * <p>{@link #of} checks the arguments of the script; the constructor does not.
 *
 * @param name the name of the Visualization entity
 * @param plot the kind of chart; only {@code diagram} for now
 * @param simulation the name of the Simulation that it shows, or null
 * @param data the names of the series; empty for one series per value of the first attribute
 * @param legendTitle the title of the legend, or null
 * @param legends one label per series, in their order, or empty; a label is null when the script
 *     gives something else than a text or a name
 * @param title the title of the chart, or null
 */
public record VisualizationSpec(
        String name,
        String plot,
        String simulation,
        List<IndexedName> data,
        String legendTitle,
        List<String> legends,
        String xLabel,
        String yLabel,
        String title) {
    public VisualizationSpec {
        data = List.copyOf(data);
        legends = Collections.unmodifiableList(new ArrayList<>(legends)); // some may be null
    }

    public static VisualizationSpec of(String entityName, Map<String, Argument> arguments) {
        String plot = string(arguments, "plot", "diagram");
        if (!plot.equals("diagram")) {
            throw new IllegalArgumentException(
                    "Visualization: unknown plot kind '%s' (diagram)".formatted(plot));
        }
        List<IndexedName> data = new ArrayList<>();
        Argument dataArgument = arguments.get("data");
        if (dataArgument != null) {
            if (!(dataArgument instanceof Argument.Array names)) {
                throw new IllegalArgumentException(
                        "Visualization: 'data:' expects an array such as #(I_species)");
            }
            for (Argument element : names.elements()) {
                if (!(element instanceof Argument.Name dataName)) {
                    throw new IllegalArgumentException(
                            "Visualization: 'data:' expects names such as I_species");
                }
                data.add(dataName.indexedName());
            }
        }
        List<String> legends = new ArrayList<>();
        Argument legendsArgument = arguments.get("legends");
        if (legendsArgument != null) {
            if (!(legendsArgument instanceof Argument.Array texts)) {
                throw new IllegalArgumentException(
                        "Visualization: 'legends:' expects an array of strings");
            }
            for (Argument element : texts.elements()) {
                // a number gives no label, and nothing checks it yet
                legends.add(element.asString().orElse(null));
            }
        }
        String legendTitle = string(arguments, "legendTitle", null);
        return new VisualizationSpec(
                entityName,
                plot,
                string(arguments, "for", null),
                data,
                legendTitle,
                legends,
                string(arguments, "xLabel", "Time (days)"),
                string(arguments, "yLabel", "Number of individuals"),
                string(arguments, "title", null));
    }

    private static String string(Map<String, Argument> arguments, String key, String defaultValue) {
        Argument argument = arguments.get(key);
        if (argument == null) {
            return defaultValue;
        }
        return argument.asString()
                .orElseThrow(
                        () ->
                                new IllegalArgumentException(
                                        "Visualization: '%s:' expects a string".formatted(key)));
    }

    /** The series to plot: label -> values at the trajectory's times, in a stable order. */
    public Map<String, double[]> series(Trajectory trajectory) {
        ComposedModel composed = trajectory.groundModel.composed;
        Map<String, double[]> all = new LinkedHashMap<>();
        if (data.isEmpty()) {
            Attribute first = composed.attributes.get(0);
            for (Map.Entry<String, double[]> entry :
                    trajectory.aggregate(first.name()).entrySet()) {
                all.put(entry.getKey(), entry.getValue());
            }
        } else {
            for (IndexedName name : data) {
                all.putAll(seriesOf(name, trajectory));
            }
        }
        if (!legends.isEmpty()) {
            if (legends.size() != all.size()) {
                throw new IllegalArgumentException(
                        "Visualization: %s legends for %s series %s"
                                .formatted(legends.size(), all.size(), all.keySet()));
            }
            Map<String, double[]> renamed = new LinkedHashMap<>();
            int i = 0;
            for (double[] values : all.values()) {
                renamed.put(legends.get(i++), values);
            }
            return renamed;
        }
        return all;
    }

    /**
     * The series of one data name: its base is an attribute value (the compartments it selects);
     * each index is either an attribute name, which splits the series by the values of that
     * attribute (I_species: one series per species), or an attribute value, which restricts the
     * series to it (I_birds_zone: the infectious birds, one series per zone).
     */
    private static Map<String, double[]> seriesOf(IndexedName name, Trajectory trajectory) {
        ComposedModel composed = trajectory.groundModel.composed;
        Attribute own = composed.attributeOfValue(name.base());
        if (own == null) {
            throw new IllegalArgumentException(
                    "Visualization: '%s' does not start with an attribute value".formatted(name));
        }
        List<String> groupBy = new ArrayList<>();
        Map<String, String> fixed = new LinkedHashMap<>(); // attribute -> value
        fixed.put(own.name(), name.base());
        for (String token : name.indices()) {
            if (composed.attribute(token) != null) {
                groupBy.add(token);
            } else if (composed.attributeOfValue(token) != null) {
                fixed.put(composed.attributeOfValue(token).name(), token);
            } else {
                throw new IllegalArgumentException(
                        "Visualization: '%s': %s is neither an attribute nor a value"
                                .formatted(name, token));
            }
        }
        Map<String, double[]> out = new LinkedHashMap<>();
        // keys in the order of the attributes' values: pre-create them
        List<String> keys = new ArrayList<>();
        keys.add("");
        for (String attribute : groupBy) {
            List<String> next = new ArrayList<>();
            for (String key : keys) {
                for (String value : composed.attribute(attribute).values()) {
                    next.add(key.isEmpty() ? value : key + "_" + value);
                }
            }
            keys = next;
        }
        String prefix = String.join("_", fixed.values());
        for (String key : keys) {
            out.put(
                    key.isEmpty() ? prefix : prefix + "_" + key,
                    new double[trajectory.times.length]);
        }
        List<Compartment> compartments = composed.compartments;
        for (int c = 0; c < compartments.size(); c++) {
            Compartment compartment = compartments.get(c);
            boolean selected = true;
            for (Map.Entry<String, String> constraint : fixed.entrySet()) {
                selected &= constraint.getValue().equals(compartment.get(constraint.getKey()));
            }
            if (!selected) {
                continue;
            }
            StringBuilder key = new StringBuilder(prefix);
            for (String attribute : groupBy) {
                key.append('_').append(compartment.get(attribute));
            }
            double[] sum = out.get(key.toString());
            for (int i = 0; i < trajectory.times.length; i++) {
                sum[i] += trajectory.states[i][c];
            }
        }
        return out;
    }
}
