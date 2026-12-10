package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Rule B.5 of the paper (Appendix B), as far as the translation goes: the arguments of the {@code
 * Simulation} and {@code Visualization} entities, which the {@link jKendrick.model.GroundModel}
 * carries. The arguments of the Simulations are merged in their order, a later one overriding an
 * earlier one. A Visualization is named once and, when the script has a Simulation, its {@code
 * for:} argument, when it is a name, names one of them. The rest of the rule is checked later, when
 * the script is run ({@link jKendrick.simulation.SimulationRunner} and the solvers) or its series
 * are built ({@link jKendrick.simulation.VisualizationSpec}).
 *
 * @param simulationArguments the arguments of all the Simulations, by argument name, a later
 *     Simulation overriding an earlier one
 * @param visualizations the arguments of each Visualization, by the name of the Visualization
 */
record RunSettings(
        Map<String, Ast.Literal> simulationArguments,
        Map<String, Map<String, Ast.Literal>> visualizations) {

    /** The run settings of a script. */
    static RunSettings of(Ast.Script script) {
        Map<String, Ast.Literal> simulationArguments = new LinkedHashMap<>();
        for (Ast.Simulation simulation : script.entitiesOf(Ast.Simulation.class)) {
            simulationArguments.putAll(simulation.arguments);
        }
        Map<String, Map<String, Ast.Literal>> visualizations = new LinkedHashMap<>();
        for (Ast.Visualization visualization : script.entitiesOf(Ast.Visualization.class)) {
            if (visualizations.put(visualization.name, visualization.arguments) != null) {
                throw new SemanticException(
                                "Visualization %s is defined twice".formatted(visualization.name))
                        .at(visualization);
            }
            Ast.Literal target = visualization.arguments.get("for");
            if (target != null
                    && target.string != null
                    && !script.entitiesOf(Ast.Simulation.class).isEmpty()) {
                boolean found = false;
                for (Ast.Simulation simulation : script.entitiesOf(Ast.Simulation.class)) {
                    found |= simulation.name.equals(target.string);
                }
                if (!found) {
                    throw new SemanticException(
                                    "Visualization %s is for unknown Simulation '%s'"
                                            .formatted(visualization.name, target.string))
                            .at(visualization);
                }
            }
        }
        return new RunSettings(simulationArguments, visualizations);
    }
}
