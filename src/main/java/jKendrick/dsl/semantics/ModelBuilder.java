package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.GroundModel;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
 * <p>Each rule of Appendix B of the paper is translated by its own class: {@link ConcernBuilder}
 * the concerns (rule B.2), with {@link IndependenceCheck}; {@link CompositionBuilder} the
 * composition (B.3); {@link ScenarioBuilder} the scenario (B.4); {@link RunSettings} the arguments
 * of the Simulations and Visualizations (B.5).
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
        Ast.Composition composition = CompositionBuilder.composition(script);
        ComposedModel composed = CompositionBuilder.compose(composition, concerns);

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

        RunSettings settings = RunSettings.of(script);

        try {
            return new ScenarioBuilder(composed, scenario)
                    .build(settings.simulationArguments(), settings.visualizations());
        } catch (SemanticException e) {
            throw e.at(scenario);
        }
    }
}
