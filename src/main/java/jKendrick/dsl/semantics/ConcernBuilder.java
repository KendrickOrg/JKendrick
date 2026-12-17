package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.Concern;
import jKendrick.model.Expression;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rule B.2 of the paper (Appendix B): a {@code KModel} denotes a {@link Concern}. Its attribute has
 * an entry value, or is inherited, or neither. Its dynamics is given by declared transitions, where
 * {@code Empty} denotes the outside, and by a connection matrix or a topology with a transition
 * rate; or it is given by equations. {@link FlowExtractor} reads the equations in flow form as
 * transitions when it can; otherwise the concern keeps its equations and has no transitions. A
 * concern is given either by equations or by transitions, not both. Its independence is then
 * checked by {@link IndependenceCheck}.
 */
final class ConcernBuilder {

    private ConcernBuilder() {}

    /**
     * The name of the outside in the transition syntax: for example {@code Empty -- mu --> S},
     * {@code status -- mu --> Empty}.
     */
    static final String OUTSIDE = "Empty";

    /**
     * The concerns of a script, by KModel name, in the order of the script. A KModel name is
     * defined once. An error in a KModel is located at it unless it is already located.
     */
    static Map<String, Concern> concerns(Ast.Script script) {
        Map<String, Concern> concerns = new LinkedHashMap<>();
        for (Ast.KModel kmodel : script.entitiesOf(Ast.KModel.class)) {
            if (concerns.containsKey(kmodel.name)) {
                throw new SemanticException("KModel %s is defined twice".formatted(kmodel.name))
                        .at(kmodel);
            }
            try {
                concerns.put(kmodel.name, concern(kmodel));
            } catch (SemanticException e) {
                throw e.at(kmodel);
            }
        }
        return concerns;
    }

    /**
     * The adjacency matrix denoted by {@code topology: #(kind [direction])} over the values of an
     * attribute in declaration order, the attribute having n = {@code size} values; two-way unless
     * the direction is {@code oneWay}:
     *
     * <ul>
     *   <li>{@code ring}: 1 -> 2 -> ... -> n -> 1;
     *   <li>{@code line}: 1 -> 2 -> ... -> n;
     *   <li>{@code complete}: every pair.
     * </ul>
     */
    private static double[][] topologyMatrix(Ast.Topology topology, int size, String where) {
        if (topology.direction != null
                && !topology.direction.equals("oneWay")
                && !topology.direction.equals("twoWay")) {
            throw new SemanticException(
                            "%s: topology direction must be oneWay or twoWay, not %s"
                                    .formatted(where, topology.direction))
                    .at(topology);
        }
        double[][] matrix = new double[size][size];
        switch (topology.kind) {
            case "ring":
                if (size < 2) {
                    throw new SemanticException(
                                    "%s: a ring needs at least two values".formatted(where))
                            .at(topology);
                }
                for (int i = 0; i < size; i++) {
                    matrix[i][(i + 1) % size] = 1;
                }
                break;
            case "line":
                for (int i = 0; i + 1 < size; i++) {
                    matrix[i][i + 1] = 1;
                }
                break;
            case "complete":
                for (int i = 0; i < size; i++) {
                    for (int j = 0; j < size; j++) {
                        if (i != j) {
                            matrix[i][j] = 1;
                        }
                    }
                }
                break;
            default:
                throw new SemanticException(
                                "%s: unknown topology '%s' (ring, line, complete)"
                                        .formatted(where, topology.kind))
                        .at(topology);
        }
        if (!topology.oneWay()) {
            for (int i = 0; i < size; i++) {
                for (int j = 0; j < size; j++) {
                    if (matrix[i][j] == 1) {
                        matrix[j][i] = 1;
                    }
                }
            }
        }
        return matrix;
    }

    private static Concern concern(Ast.KModel kmodel) {
        String where = "KModel " + kmodel.name;
        if (kmodel.entry != null && kmodel.attribute == null) {
            throw new SemanticException("%s: entry without attribute".formatted(where)).at(kmodel);
        }
        if (kmodel.inherited && kmodel.attribute == null) {
            throw new SemanticException("%s: inherited without attribute".formatted(where))
                    .at(kmodel);
        }
        if (kmodel.inherited && kmodel.entry != null) {
            throw new SemanticException(
                            "%s: an attribute is either inherited or has an entry value, not both"
                                    .formatted(where))
                    .at(kmodel);
        }
        if (kmodel.entry != null && !kmodel.attribute.values.contains(kmodel.entry)) {
            throw new SemanticException(
                            "%s: entry value %s is not a value of %s"
                                    .formatted(where, kmodel.entry, kmodel.attribute.name))
                    .at(kmodel);
        }
        Attribute attribute =
                kmodel.attribute == null
                        ? null
                        : new Attribute(
                                kmodel.attribute.name,
                                kmodel.attribute.values,
                                kmodel.entry,
                                kmodel.inherited);
        Set<String> values =
                attribute == null ? Collections.emptySet() : new HashSet<>(attribute.values);

        Map<String, Expression> equations = new LinkedHashMap<>();
        for (Ast.Equation equation : kmodel.equations) {
            if (!values.contains(equation.compartment)) {
                throw new SemanticException(
                                "%s: equation for %s, which is not a value of its attribute"
                                        .formatted(where, equation.compartment))
                        .at(equation);
            }
            Expression rhs = ExpressionBuilder.expression(equation.rhs);
            if (equations.put(equation.compartment, rhs) != null) {
                throw new SemanticException(
                                "%s: two equations for %s".formatted(where, equation.compartment))
                        .at(equation);
            }
        }

        List<Concern.LocalTransition> transitions = new ArrayList<>();
        for (Ast.Transition transition : kmodel.transitions) {
            // 'Empty' is the outside (births and deaths); the attribute's name as a source
            // means every value
            String target = transition.target.equals(OUTSIDE) ? null : transition.target;
            if (target != null && !values.contains(target)) {
                throw new SemanticException(
                                "%s: transition to %s, which is not a value of its attribute"
                                        .formatted(where, target))
                        .at(transition);
            }
            List<String> sources = new ArrayList<>();
            if (transition.source.equals(OUTSIDE)) {
                sources.add(null);
            } else if (attribute != null && transition.source.equals(attribute.name)) {
                sources.addAll(attribute.values);
            } else if (values.contains(transition.source)) {
                sources.add(transition.source);
            } else {
                throw new SemanticException(
                                "%s: transition from %s, which is not a value of its attribute"
                                        .formatted(where, transition.source))
                        .at(transition);
            }
            Expression rate = ExpressionBuilder.expression(transition.rate);
            for (String source : sources) {
                if (source == null && target == null) {
                    throw new SemanticException(
                                    "%s: transition from Empty to Empty".formatted(where))
                            .at(transition);
                }
                transitions.add(new Concern.LocalTransition(source, rate, target));
            }
        }
        double[][] matrix = kmodel.connectionMatrix;
        if (kmodel.topology != null) {
            if (matrix != null) {
                throw new SemanticException(
                                "%s: connectionMatrix and topology are exclusive".formatted(where))
                        .at(kmodel.topology);
            }
            if (attribute == null) {
                throw new SemanticException("%s: topology without attribute".formatted(where))
                        .at(kmodel.topology);
            }
            matrix = topologyMatrix(kmodel.topology, attribute.values.size(), where);
        }
        if (matrix != null) {
            String clause = kmodel.topology != null ? "topology" : "connectionMatrix";
            if (attribute == null) {
                throw new SemanticException("%s: %s without attribute".formatted(where, clause));
            }
            if (kmodel.transitionRate == null) {
                throw new SemanticException(
                        "%s: %s needs a transitionRate".formatted(where, clause));
            }
            Expression transitionRate = ExpressionBuilder.expression(kmodel.transitionRate);
            int size = attribute.values.size();
            if (matrix.length != size) {
                throw new SemanticException(
                        "%s: connectionMatrix has %s rows for %s values"
                                .formatted(where, matrix.length, size));
            }
            for (int i = 0; i < size; i++) {
                if (matrix[i].length != size) {
                    throw new SemanticException(
                            "%s: connectionMatrix row %s has %s entries for %s values"
                                    .formatted(where, i + 1, matrix[i].length, size));
                }
                for (int j = 0; j < size; j++) {
                    double weight = matrix[i][j];
                    if (weight == 0) {
                        continue;
                    }
                    Expression rate =
                            weight == 1
                                    ? transitionRate
                                    : new Expression.Binary(
                                            '*', new Expression.Number(weight), transitionRate);
                    Concern.LocalTransition matrixTransition =
                            new Concern.LocalTransition(
                                    attribute.values.get(i), rate, attribute.values.get(j));
                    transitions.add(matrixTransition);
                }
            }
        }
        if (!equations.isEmpty() && !transitions.isEmpty()) {
            throw new SemanticException(
                    "%s: a concern is defined either by equations or by transitions, not both"
                            .formatted(where));
        }
        if (!equations.isEmpty()) {
            // Under the hypotheses of the meta-model, equations in flow form denote transitions.
            List<Concern.LocalTransition> derived = FlowExtractor.extract(equations);
            if (derived != null) {
                transitions = derived;
            }
        }

        Concern concern =
                new Concern(
                        kmodel.name,
                        attribute,
                        kmodel.parameters,
                        parameterFormulas(kmodel),
                        equations,
                        transitions);
        IndependenceCheck.checkIndependence(concern, where);
        return concern;
    }

    /** The default formulas of the parameters, in the order of the KModel. */
    private static Map<String, Expression> parameterFormulas(Ast.KModel kmodel) {
        Map<String, Expression> formulas = new LinkedHashMap<>();
        for (Map.Entry<String, Ast.Expr> formula : kmodel.parameterFormulas.entrySet()) {
            formulas.put(formula.getKey(), ExpressionBuilder.expression(formula.getValue()));
        }
        return formulas;
    }
}
