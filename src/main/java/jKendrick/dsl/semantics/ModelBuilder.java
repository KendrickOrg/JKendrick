package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.GroundModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the meta-model objects denoted by a script: this is the semantics of Kendrick, given by
 * translation into the mathematical meta-model.
 *
 * <ol>
 *   <li>Each {@code KModel} denotes a {@link Concern}: its attribute is an equivalence relation
 *       whose classes are the attribute's values; its transitions (or its equations, or its
 *       connection matrix) give the transition rates between those classes; its parameters are the
 *       names it introduces. A concern may only mention its own parameters and values (structural
 *       independence of concerns).
 *   <li>The {@code Composition} denotes the tensor sum of the concerns: a {@link ComposedModel}
 *       whose compartments are the product of the attributes' values.
 *   <li>The {@code Scenario} denotes a {@link GroundModel}: it binds index variables to attributes,
 *       gives parameters constant, tabulated or functional values (the heterogeneities, which are
 *       the only place where concerns interact), and gives the compartments their initial
 *       cardinalities.
 * </ol>
 *
 * <p>Rule B.2, the concerns, is translated by {@link ConcernBuilder}, which calls {@link
 * IndependenceCheck}; rule B.4, the scenario, by {@link ScenarioBuilder}.
 */
public final class ModelBuilder {

    /**
     * The name of the outside in the transition syntax: for example {@code Empty -- mu --> S},
     * {@code status -- mu --> Empty}.
     */
    public static final String OUTSIDE = "Empty";

    private ModelBuilder() {}

    public static GroundModel build(Ast.Script script) {
        // ---- concerns
        Map<String, Concern> concerns = new LinkedHashMap<>();
        for (Ast.KModel kmodel : script.entitiesOf(Ast.KModel.class)) {
            if (concerns.containsKey(kmodel.name)) {
                throw new SemanticException("KModel %s is defined twice".formatted(kmodel.name))
                        .at(kmodel);
            }
            try {
                concerns.put(kmodel.name, ConcernBuilder.concern(kmodel));
            } catch (SemanticException e) {
                throw e.at(kmodel);
            }
        }

        // ---- composition
        List<Ast.Composition> compositions = script.entitiesOf(Ast.Composition.class);
        if (compositions.size() != 1) {
            throw new SemanticException(
                    "a script must contain exactly one Composition, found %s"
                            .formatted(compositions.size()));
        }
        Ast.Composition composition = compositions.get(0);
        List<Concern> members = new ArrayList<>();
        Set<String> composedNames = new HashSet<>();
        for (int i = 0; i < composition.models.size(); i++) {
            String name = composition.models.get(i);
            Concern concern = concerns.get(name);
            if (concern == null) {
                throw new SemanticException(
                                "Composition %s: unknown KModel '%s'"
                                        .formatted(composition.name, name))
                        .at(composition);
            }
            if (!composedNames.add(name)) {
                throw new SemanticException(
                                "Composition %s: %s is composed twice"
                                        .formatted(composition.name, name))
                        .at(composition);
            }
            // renaming: the concern is composed under other names for some of the names it declares
            Map<String, String> renaming = composition.renamings.get(i);
            Set<String> declared = concern.declaredNames();
            for (Map.Entry<String, String> pair : renaming.entrySet()) {
                if (!declared.contains(pair.getKey())) {
                    throw new SemanticException(
                                    ("Composition %s: %s declares no '%s' to rename "
                                                    + "(its names are %s)")
                                            .formatted(
                                                    composition.name,
                                                    name,
                                                    pair.getKey(),
                                                    declared))
                            .at(composition);
                }
                if (pair.getValue().equals("N") || pair.getValue().equals("t")) {
                    throw new SemanticException(
                                    "Composition %s: '%s' cannot be renamed to the reserved name %s"
                                            .formatted(
                                                    composition.name,
                                                    pair.getKey(),
                                                    pair.getValue()))
                            .at(composition);
                }
            }
            members.add(concern.renamed(renaming));
        }
        ComposedModel composed;
        try {
            composed = new ComposedModel(composition.name, members);
        } catch (IllegalArgumentException e) {
            throw new SemanticException(
                            "Composition %s: %s".formatted(composition.name, e.getMessage()))
                    .at(composition);
        }

        // ---- scenario
        List<Ast.Scenario> scenarios = script.entitiesOf(Ast.Scenario.class);
        if (scenarios.size() != 1) {
            throw new SemanticException(
                    "a script must contain exactly one Scenario, found %s"
                            .formatted(scenarios.size()));
        }
        Ast.Scenario scenario = scenarios.get(0);
        if (!scenario.composition.equals(composition.name)) {
            throw new SemanticException(
                            "Scenario %s is on '%s' but the Composition is %s"
                                    .formatted(
                                            scenario.name, scenario.composition, composition.name))
                    .at(scenario);
        }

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

        try {
            return new ScenarioBuilder(composed, scenario)
                    .build(simulationArguments, visualizations);
        } catch (SemanticException e) {
            throw e.at(scenario);
        }
    }
}
