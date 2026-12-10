package jKendrick.simulation;

import jKendrick.model.Compartment;
import jKendrick.model.GroundModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The result of a simulation: the cardinality of every compartment at every recorded time. A
 * stochastic solver returns one trajectory per run.
 */
public final class Trajectory {
    /** The ground model this trajectory was computed from. */
    public final GroundModel groundModel;

    public final double[] times;

    /** {@code states[i][c]}: cardinality of compartment c at times[i]. */
    public final double[][] states;

    public Trajectory(GroundModel groundModel, double[] times, double[][] states) {
        this.groundModel = groundModel;
        this.times = times;
        this.states = states;
    }

    public int size() {
        return times.length;
    }

    public double[] last() {
        return states[states.length - 1];
    }

    /** The compartment names, in the model's order (column headers). */
    public List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (Compartment c : groundModel.composed.compartments) {
            labels.add(c.toString());
        }
        return labels;
    }

    /**
     * Totals over the compartments that agree on the given attributes. For instance, the call
     * {@code aggregate("status", "species")} gives one series per (status, species), summed over
     * the zones. The keys are the values joined by underscores.
     */
    public Map<String, double[]> aggregate(String... attributes) {
        Map<String, double[]> series = new LinkedHashMap<>();
        List<Compartment> compartments = groundModel.composed.compartments;
        for (int c = 0; c < compartments.size(); c++) {
            StringBuilder key = new StringBuilder();
            for (String attribute : attributes) {
                String value = compartments.get(c).get(attribute);
                if (value == null) {
                    continue;
                }
                if (key.length() > 0) {
                    key.append('_');
                }
                key.append(value);
            }
            double[] sum =
                    series.computeIfAbsent(key.toString(), label -> new double[times.length]);
            for (int i = 0; i < times.length; i++) {
                sum[i] += states[i][c];
            }
        }
        return series;
    }

    /** The trajectory as CSV: a time column, then one column per compartment. */
    public String toCsv() {
        StringBuilder sb = new StringBuilder("t");
        for (String label : labels()) {
            sb.append(',').append(label);
        }
        sb.append('\n');
        for (int i = 0; i < times.length; i++) {
            sb.append(times[i]);
            for (double size : states[i]) {
                sb.append(',').append(size);
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
