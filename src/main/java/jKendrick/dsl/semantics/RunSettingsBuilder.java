package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.simulation.Argument;
import jKendrick.simulation.RunSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rule B.5 of the paper (Appendix B), as far as the translation goes: builds the {@link
 * RunSettings} from the {@code Simulation} and {@code Visualization} entities. The arguments of the
 * Simulations are merged in their order, a later one overriding an earlier one. A Visualization is
 * named once and, when the script has a Simulation, its {@code for:} argument, when it is a text,
 * names one of them. The rest of the rule is checked later, when the script is run ({@link
 * jKendrick.simulation.SimulationRunner} and the solvers) or its series are built ({@link
 * jKendrick.simulation.VisualizationSpec}).
 */
final class RunSettingsBuilder {

    private RunSettingsBuilder() {}

    /** The run settings of a script. */
    static RunSettings runSettings(Ast.Script script) {
        Map<String, Argument> simulationArguments = new LinkedHashMap<>();
        for (Ast.Simulation simulation : script.entitiesOf(Ast.Simulation.class)) {
            simulationArguments.putAll(arguments(simulation.arguments));
        }
        Map<String, Map<String, Argument>> visualizations = new LinkedHashMap<>();
        for (Ast.Visualization visualization : script.entitiesOf(Ast.Visualization.class)) {
            checkIsDefinedOnce(visualization, visualizations);
            checkIsForAKnownSimulation(visualization, script);
            visualizations.put(visualization.name, arguments(visualization.arguments));
        }
        return new RunSettings(simulationArguments, visualizations);
    }

    private static void checkIsDefinedOnce(
            Ast.Visualization visualization, Map<String, Map<String, Argument>> visualizations) {
        if (visualizations.containsKey(visualization.name)) {
            throw new SemanticException(
                            "Visualization %s is defined twice".formatted(visualization.name))
                    .at(visualization);
        }
    }

    /** Checked only when the script has a Simulation and the {@code for:} argument is a text. */
    private static void checkIsForAKnownSimulation(
            Ast.Visualization visualization, Ast.Script script) {
        List<Ast.Simulation> simulations = script.entitiesOf(Ast.Simulation.class);
        Ast.Literal target = visualization.arguments.get("for");
        if (simulations.isEmpty() || target == null || target.string == null) {
            return;
        }
        if (simulations.stream().noneMatch(known -> known.name.equals(target.string))) {
            throw new SemanticException(
                            "Visualization %s is for unknown Simulation '%s'"
                                    .formatted(visualization.name, target.string))
                    .at(visualization);
        }
    }

    private static Map<String, Argument> arguments(Map<String, Ast.Literal> literals) {
        Map<String, Argument> arguments = new LinkedHashMap<>();
        literals.forEach((keyword, literal) -> arguments.put(keyword, argument(literal)));
        return arguments;
    }

    private static Argument argument(Ast.Literal literal) {
        if (literal.number != null) {
            return new Argument.Number(literal.number);
        }
        if (literal.string != null) {
            return new Argument.Text(literal.string);
        }
        if (literal.identifier != null) {
            return new Argument.Name(
                    literal.identifier,
                    ExpressionBuilder.indexedName(Ast.Indexed.parse(literal.identifier)));
        }
        List<Argument> elements = new ArrayList<>();
        for (Ast.Literal element : literal.elements) {
            elements.add(argument(element));
        }
        return new Argument.Array(elements);
    }
}
