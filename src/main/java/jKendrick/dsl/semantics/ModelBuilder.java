package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.GroundModel;
import jKendrick.simulation.Experiment;
import jKendrick.simulation.RunSettings;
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
 *   <li>The {@code Simulation} and {@code Visualization} entities give the {@link RunSettings} of
 *       the ground model. The two together are an {@link Experiment}.
 * </ol>
 *
 * <p>Each rule of Appendix B of the paper is translated by its own class: {@link ConcernBuilder}
 * the concerns (rule B.2), with {@link MatrixTransitions} and {@link IndependenceCheck}; {@link
 * CompositionBuilder} the composition (B.3); {@link ScenarioBuilder} the scenario (B.4), with
 * {@link InitialStateBuilder} and {@link FormulaCycleCheck}; {@link RunSettingsBuilder} the
 * arguments of the Simulations and Visualizations (B.5).
 */
public final class ModelBuilder {

    /**
     * The name of the outside in the transition syntax: for example {@code Empty -- mu --> S},
     * {@code status -- mu --> Empty}.
     */
    public static final String OUTSIDE = ConcernBuilder.OUTSIDE;

    private ModelBuilder() {}

    /**
     * The ground model denoted by a script, with its run settings. The rules are applied, and their
     * checks made, in this order: the concerns (B.2), the composition (B.3), the Scenario entity
     * (B.4), the arguments of the Simulations and Visualizations (B.5), and then the body of the
     * scenario (B.4): its bindings, its assignments and the cycles between its formulas. A script
     * with several errors reports the first one in this order.
     */
    public static Experiment build(Ast.Script script) {
        Map<String, Concern> concerns = ConcernBuilder.concerns(script);
        Ast.Composition composition = CompositionBuilder.composition(script);
        ComposedModel composed = CompositionBuilder.compose(composition, concerns);
        Ast.Scenario scenario = ScenarioBuilder.scenario(script, composition);
        RunSettings settings = RunSettingsBuilder.runSettings(script);
        GroundModel groundModel = ScenarioBuilder.groundModel(composed, scenario);
        return new Experiment(groundModel, settings);
    }
}
