package jKendrick.simulation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How a script asks to run its ground model and to show the result: the arguments of its {@code
 * Simulation} and {@code Visualization} entities (rule B.5 of the paper, Appendix B), as written.
 * They are checked when they are used, by {@link SimulationRunner} and {@link VisualizationSpec}.
 *
 * @param simulation the arguments of the Simulations (solver, from, to, step...), by argument name,
 *     a later Simulation overriding an earlier one; empty when the script has none
 * @param visualizations the arguments of each Visualization (plot, data, legends...), by the name
 *     of the Visualization, in the order of the script
 */
public record RunSettings(
        Map<String, Argument> simulation, Map<String, Map<String, Argument>> visualizations) {
    public RunSettings {
        simulation = copy(simulation);
        Map<String, Map<String, Argument>> copies = new LinkedHashMap<>();
        visualizations.forEach((name, arguments) -> copies.put(name, copy(arguments)));
        visualizations = Collections.unmodifiableMap(copies);
    }

    /** An unmodifiable copy that keeps the order, which {@code Map.copyOf} does not. */
    private static Map<String, Argument> copy(Map<String, Argument> arguments) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }
}
