package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.Expression;
import jKendrick.model.GroundModel;
import jKendrick.model.IndexedName;
import jKendrick.model.NumberArray;
import jKendrick.model.ParameterValue;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rule B.4 of the paper (Appendix B): the {@code Scenario} denotes a {@link GroundModel}. A script
 * has exactly one Scenario, and it must be on the Composition of the script. Its {@code var:}
 * clause binds single-letter variables to attributes of the composition, each variable once. The
 * default formulas of the concerns are installed first. Then the assignments are applied in order,
 * and a later assignment overrides an earlier one. An assignment to a parameter gives it a
 * constant, a table or a formula; an assignment to a value sets initial sizes, through {@link
 * InitialStateBuilder}. Finally, the formulas must not depend on each other circularly.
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
        return scenario;
    }

    /**
     * The ground model denoted by the scenario; its errors are located at the scenario unless they
     * are already located at one of its assignments.
     */
    static GroundModel groundModel(
            ComposedModel composed, Ast.Scenario scenario, RunSettings settings) {
        try {
            return new ScenarioBuilder(composed, scenario)
                    .build(settings.simulationArguments(), settings.visualizations());
        } catch (SemanticException e) {
            throw e.at(scenario);
        }
    }

    private ScenarioBuilder(ComposedModel composed, Ast.Scenario scenario) {
        this.composed = composed;
        this.scenario = scenario;
        this.where = "Scenario " + scenario.name;
        this.initialState = new InitialStateBuilder(composed, where);
    }

    private GroundModel build(
            Map<String, Ast.Literal> simulationArguments,
            Map<String, Map<String, Ast.Literal>> visualizations) {
        for (Ast.Binding binding : scenario.bindings) {
            if (binding.variable.length() != 1) {
                throw new SemanticException(
                        "%s: variable '%s' must be a single letter"
                                .formatted(where, binding.variable));
            }
            if (composed.attribute(binding.attribute) == null) {
                throw new SemanticException(
                        "%s: variable %s ranges over unknown attribute %s"
                                .formatted(where, binding.variable, binding.attribute));
            }
            if (variables.put(binding.variable, binding.attribute) != null) {
                throw new SemanticException(
                        "%s: variable %s is bound twice".formatted(where, binding.variable));
            }
        }
        // concern defaults first, so that scenario assignments override them
        for (Concern concern : composed.concerns) {
            for (Map.Entry<String, Expression> defaultFormula :
                    concern.parameterFormulas.entrySet()) {
                parameters.put(
                        defaultFormula.getKey(),
                        new ParameterValue.Formula(
                                Collections.emptyList(), defaultFormula.getValue(), concern));
            }
        }
        for (Ast.Assignment assignment : scenario.assignments) {
            try {
                assign(assignment);
            } catch (SemanticException e) {
                throw e.at(assignment);
            }
        }
        checkFormulaCycles();
        return new GroundModel(
                scenario.name,
                composed,
                parameters,
                variables,
                initialState.state(),
                simulationArguments,
                visualizations,
                initialState.warnings());
    }

    /**
     * A parameter formula must not depend on itself, directly or through other formulas (the
     * default formulas of the concerns included), or its evaluation would not terminate.
     */
    private void checkFormulaCycles() {
        Map<String, List<String>> dependencies = new LinkedHashMap<>();
        for (Map.Entry<String, ParameterValue> parameter : parameters.entrySet()) {
            if (!(parameter.getValue() instanceof ParameterValue.Formula formula)) {
                continue;
            }
            List<String> dependsOn = new ArrayList<>();
            for (IndexedName name : formula.expression.names()) {
                if (parameters.get(name.base()) instanceof ParameterValue.Formula
                        && !dependsOn.contains(name.base())) {
                    dependsOn.add(name.base());
                }
            }
            dependencies.put(parameter.getKey(), dependsOn);
        }
        Set<String> done = new HashSet<>();
        for (String parameter : dependencies.keySet()) {
            visit(parameter, dependencies, new ArrayList<>(), done);
        }
    }

    private void visit(
            String parameter,
            Map<String, List<String>> dependencies,
            List<String> path,
            Set<String> done) {
        if (done.contains(parameter)) {
            return;
        }
        int start = path.indexOf(parameter);
        if (start >= 0) {
            List<String> cycle = new ArrayList<>(path.subList(start, path.size()));
            cycle.add(parameter);
            throw new SemanticException(
                    "%s: the formulas of %s depend on each other (%s)"
                            .formatted(
                                    where,
                                    String.join(", ", path.subList(start, path.size())),
                                    String.join(" -> ", cycle)));
        }
        path.add(parameter);
        for (String dependency : dependencies.get(parameter)) {
            visit(dependency, dependencies, path, done);
        }
        path.remove(path.size() - 1);
        done.add(parameter);
    }

    private void assign(Ast.Assignment assignment) {
        String base = assignment.target.base;
        if (composed.isParameter(base)) {
            assignParameter(assignment);
        } else if (composed.attributeOfValue(base) != null) {
            if (!(assignment instanceof Ast.ValueAssignment)) {
                throw new SemanticException(
                        "%s: compartment %s cannot be given a formula"
                                .formatted(where, assignment.target));
            }
            initialState.assignCompartment((Ast.ValueAssignment) assignment);
        } else if (base.equals("N")) {
            throw new SemanticException(
                    "%s: N is not assignable, it denotes the cardinality of the population"
                            .formatted(where));
        } else {
            throw new SemanticException(
                    "%s: '%s' is neither a parameter nor a compartment of %s"
                            .formatted(where, base, composed.name));
        }
    }

    private void assignParameter(Ast.Assignment assignment) {
        List<ParameterValue.IndexSpec> specs = new ArrayList<>();
        for (String token : assignment.target.indices) {
            if (composed.attribute(token) != null) {
                specs.add(new ParameterValue.IndexSpec(token, null));
            } else if (isVariableRun(token)) {
                for (char letter : token.toCharArray()) {
                    String variable = String.valueOf(letter);
                    specs.add(new ParameterValue.IndexSpec(variables.get(variable), variable));
                }
            } else if (composed.attributeOfValue(token) != null) {
                throw new SemanticException(
                        ("%s: %s: a parameter cannot be indexed by the value '%s'; "
                                        + "index it by the attribute %s "
                                        + "and give one value per attribute value")
                                .formatted(
                                        where,
                                        assignment.target,
                                        token,
                                        composed.attributeOfValue(token).name));
            } else {
                throw new SemanticException(
                        "%s: %s: '%s' is neither an attribute nor bound variables"
                                .formatted(where, assignment.target, token));
            }
        }
        if (assignment instanceof Ast.FormulaAssignment) {
            for (ParameterValue.IndexSpec spec : specs) {
                if (spec.variable == null) {
                    throw new SemanticException(
                            "%s: %s: a formula is indexed by variables, not by attribute names"
                                    .formatted(where, assignment.target));
                }
            }
            Expression formula =
                    ExpressionBuilder.expression(((Ast.FormulaAssignment) assignment).formula);
            parameters.put(
                    assignment.target.base, new ParameterValue.Formula(specs, formula, null));
            return;
        }
        Ast.NumberArray value = ((Ast.ValueAssignment) assignment).value;
        if (specs.isEmpty()) {
            if (!value.isScalar()) {
                throw new SemanticException(
                        "%s: %s is not indexed but is given an array"
                                .formatted(where, assignment.target));
            }
            parameters.put(assignment.target.base, new ParameterValue.Constant(value.scalar));
            return;
        }
        List<Attribute> domains = new ArrayList<>();
        for (ParameterValue.IndexSpec spec : specs) {
            domains.add(composed.attribute(spec.attribute));
        }
        initialState.checkShape(value, domains, 0, assignment.target.toString());
        NumberArray table = ExpressionBuilder.numberArray(value);
        parameters.put(assignment.target.base, new ParameterValue.Table(specs, domains, table));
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
}
