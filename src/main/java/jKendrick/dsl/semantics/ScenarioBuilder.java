package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.Expression;
import jKendrick.model.GroundModel;
import jKendrick.model.ParameterValue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rule B.4 of the paper (Appendix B): the {@code Scenario} denotes a {@link GroundModel}. A script
 * has exactly one Scenario, and it must be on the Composition of the script. Its {@code var:}
 * clause binds single-letter variables to attributes of the composition, each variable once. The
 * default formulas of the concerns are installed first. Then the assignments are applied in order,
 * and a later assignment overrides an earlier one. An assignment to a parameter gives it a
 * constant, a table or a formula; an assignment to a value sets initial sizes, through {@link
 * InitialStateBuilder}. Finally, the formulas must not depend on each other circularly ({@link
 * FormulaCycleCheck}).
 *
 * <p>Underscore rules of the scenario. The indices of a name are its underscore-separated tokens. A
 * token is an attribute name, an attribute value, or a run of bound single-letter variables. For a
 * parameter given an array, {@code p_a_b: #(...)}, the array has one dimension per attribute or
 * variable index, in that order, and the dimension's size is the attribute's number of values. For
 * a compartment assignment {@code S_species: #(...)}, {@code S_birds_1: 49990}, the given amount is
 * spread evenly over the compartments it designates; a later assignment overrides an earlier one
 * for the compartments it covers. A formula {@code lambda_pk: #(...)} is indexed by variables only.
 * {@code N} is never assigned: it denotes cardinalities.
 */
final class ScenarioBuilder {
    private final ComposedModel composed;
    private final Ast.Scenario scenario;
    private final String where;
    private final Map<String, String> variables = new LinkedHashMap<>();
    private final Map<String, ParameterValue> parameters = new LinkedHashMap<>();
    private final InitialStateBuilder initialState;

    /**
     * The Scenario of a script. The script must have exactly one, and it must be on the script's
     * Composition.
     */
    static Ast.Scenario scenario(Ast.Script script, Ast.Composition composition) {
        List<Ast.Scenario> scenarios = script.entitiesOf(Ast.Scenario.class);
        checkHasOneScenario(scenarios);
        checkIsOnTheComposition(scenarios.get(0), composition);
        return scenarios.get(0);
    }

    private static void checkHasOneScenario(List<Ast.Scenario> scenarios) {
        if (scenarios.size() != 1) {
            throw new SemanticException(
                    "a script must contain exactly one Scenario, found %s"
                            .formatted(scenarios.size()));
        }
    }

    private static void checkIsOnTheComposition(
            Ast.Scenario scenario, Ast.Composition composition) {
        if (!scenario.composition().equals(composition.name())) {
            throw new SemanticException(
                            "Scenario %s is on '%s' but the Composition is %s"
                                    .formatted(
                                            scenario.name(),
                                            scenario.composition(),
                                            composition.name()))
                    .at(scenario);
        }
    }

    /**
     * The ground model denoted by the scenario; its errors are located at the scenario unless they
     * are already located at one of its assignments.
     */
    static GroundModel groundModel(ComposedModel composed, Ast.Scenario scenario) {
        try {
            return new ScenarioBuilder(composed, scenario).build();
        } catch (SemanticException e) {
            throw e.at(scenario);
        }
    }

    private ScenarioBuilder(ComposedModel composed, Ast.Scenario scenario) {
        this.composed = composed;
        this.scenario = scenario;
        this.where = "Scenario " + scenario.name();
        this.initialState = new InitialStateBuilder(composed, where);
    }

    private GroundModel build() {
        bindVariables();
        installDefaultFormulas();
        for (Ast.Assignment assignment : scenario.assignments()) {
            try {
                assign(assignment);
            } catch (SemanticException e) {
                throw e.at(assignment);
            }
        }
        FormulaCycleCheck.checkNoCycle(parameters, where);
        return new GroundModel(
                scenario.name(),
                composed,
                parameters,
                variables,
                initialState.state(),
                initialState.warnings());
    }

    /** The default formulas of the concerns, which the assignments of the scenario override. */
    private void installDefaultFormulas() {
        for (Concern concern : composed.concerns) {
            for (Map.Entry<String, Expression> defaultFormula :
                    concern.parameterFormulas().entrySet()) {
                parameters.put(
                        defaultFormula.getKey(),
                        new ParameterValue.Formula(
                                Collections.emptyList(), defaultFormula.getValue(), concern));
            }
        }
    }

    // ------------------------------------------------------------------ the variables

    private void bindVariables() {
        for (Ast.Binding binding : scenario.bindings()) {
            checkIsASingleLetter(binding);
            checkRangesOverAnAttribute(binding);
            checkIsBoundOnce(binding);
            variables.put(binding.variable(), binding.attribute());
        }
    }

    private void checkIsASingleLetter(Ast.Binding binding) {
        if (binding.variable().length() != 1) {
            throw new SemanticException(
                    "%s: variable '%s' must be a single letter"
                            .formatted(where, binding.variable()));
        }
    }

    private void checkRangesOverAnAttribute(Ast.Binding binding) {
        if (composed.attribute(binding.attribute()) == null) {
            throw new SemanticException(
                    "%s: variable %s ranges over unknown attribute %s"
                            .formatted(where, binding.variable(), binding.attribute()));
        }
    }

    private void checkIsBoundOnce(Ast.Binding binding) {
        if (variables.containsKey(binding.variable())) {
            throw new SemanticException(
                    "%s: variable %s is bound twice".formatted(where, binding.variable()));
        }
    }

    // ------------------------------------------------------------------ the assignments

    private void assign(Ast.Assignment assignment) {
        String base = assignment.target().base();
        if (composed.isParameter(base)) {
            parameters.put(base, parameterValue(assignment));
            return;
        }
        checkIsNotN(base);
        checkIsAValue(base);
        initialState.assignCompartment(requireNumbers(assignment));
    }

    private void checkIsNotN(String base) {
        if (base.equals("N")) {
            throw new SemanticException(
                    "%s: N is not assignable, it denotes the cardinality of the population"
                            .formatted(where));
        }
    }

    private void checkIsAValue(String base) {
        if (composed.attributeOfValue(base) == null) {
            throw new SemanticException(
                    "%s: '%s' is neither a parameter nor a compartment of %s"
                            .formatted(where, base, composed.name));
        }
    }

    /** The assignment, if it gives numbers: initial sizes are not given by a formula. */
    private Ast.ValueAssignment requireNumbers(Ast.Assignment assignment) {
        return switch (assignment) {
            case Ast.ValueAssignment numbers -> numbers;
            case Ast.FormulaAssignment formula ->
                    throw new SemanticException(
                            "%s: compartment %s cannot be given a formula"
                                    .formatted(where, formula.target()));
        };
    }

    /** The constant, the table or the formula that an assignment gives to a parameter. */
    private ParameterValue parameterValue(Ast.Assignment assignment) {
        Ast.Indexed target = assignment.target();
        List<ParameterValue.IndexSpec> specs = indexSpecs(target);
        return switch (assignment) {
            case Ast.FormulaAssignment assigned -> {
                checkIsIndexedByVariables(specs, target);
                Expression formula = ExpressionBuilder.expression(assigned.formula());
                yield new ParameterValue.Formula(specs, formula, null);
            }
            case Ast.ValueAssignment numbers when specs.isEmpty() ->
                    new ParameterValue.Constant(requireNumber(numbers.value(), target));
            case Ast.ValueAssignment numbers -> {
                List<Attribute> domains = new ArrayList<>();
                for (ParameterValue.IndexSpec spec : specs) {
                    domains.add(composed.attribute(spec.attribute()));
                }
                initialState.checkShape(numbers.value(), domains, 0, target.toString());
                yield new ParameterValue.Table(
                        specs, domains, ExpressionBuilder.numberArray(numbers.value()));
            }
        };
    }

    /**
     * The indices of a parameter, in the order of its tokens: an attribute name gives one, a run of
     * bound variables gives one per variable.
     */
    private List<ParameterValue.IndexSpec> indexSpecs(Ast.Indexed target) {
        List<ParameterValue.IndexSpec> specs = new ArrayList<>();
        for (String token : target.indices()) {
            if (composed.attribute(token) != null) {
                specs.add(new ParameterValue.IndexSpec(token, null));
                continue;
            }
            checkIsAVariableRun(token, target);
            for (char letter : token.toCharArray()) {
                String variable = String.valueOf(letter);
                specs.add(new ParameterValue.IndexSpec(variables.get(variable), variable));
            }
        }
        return specs;
    }

    /** A value has its own message, which says to index by its attribute instead. */
    private void checkIsAVariableRun(String token, Ast.Indexed target) {
        if (isVariableRun(token)) {
            return;
        }
        Attribute attribute = composed.attributeOfValue(token);
        if (attribute != null) {
            throw new SemanticException(
                    ("%s: %s: a parameter cannot be indexed by the value '%s'; "
                                    + "index it by the attribute %s "
                                    + "and give one value per attribute value")
                            .formatted(where, target, token, attribute.name()));
        }
        throw new SemanticException(
                "%s: %s: '%s' is neither an attribute nor bound variables"
                        .formatted(where, target, token));
    }

    private boolean isVariableRun(String token) {
        if (token.isEmpty()) {
            return false;
        }
        for (char letter : token.toCharArray()) {
            if (!variables.containsKey(String.valueOf(letter))) {
                return false;
            }
        }
        return true;
    }

    private void checkIsIndexedByVariables(
            List<ParameterValue.IndexSpec> specs, Ast.Indexed target) {
        for (ParameterValue.IndexSpec spec : specs) {
            if (spec.variable() == null) {
                throw new SemanticException(
                        "%s: %s: a formula is indexed by variables, not by attribute names"
                                .formatted(where, target));
            }
        }
    }

    /** The number, if it is one: a parameter without indices is not given an array. */
    private double requireNumber(Ast.NumberArray value, Ast.Indexed target) {
        return switch (value) {
            case Ast.NumberArray.Scalar number -> number.value();
            case Ast.NumberArray.Nested _ ->
                    throw new SemanticException(
                            "%s: %s is not indexed but is given an array".formatted(where, target));
        };
    }
}
