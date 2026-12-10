package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Attribute;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.GroundModel;
import java.util.ArrayList;
import java.util.Collections;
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
 * <p>Rule B.4, the scenario, is translated by {@link ScenarioBuilder}.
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
                concerns.put(kmodel.name, concern(kmodel));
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

    // ------------------------------------------------------------------ concerns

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
    static double[][] topologyMatrix(Ast.Topology topology, int size, String where) {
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

        Map<String, Ast.Expr> equations = new LinkedHashMap<>();
        for (Ast.Equation equation : kmodel.equations) {
            if (!values.contains(equation.compartment)) {
                throw new SemanticException(
                                "%s: equation for %s, which is not a value of its attribute"
                                        .formatted(where, equation.compartment))
                        .at(equation);
            }
            if (equations.put(equation.compartment, equation.rhs) != null) {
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
            for (String source : sources) {
                if (source == null && target == null) {
                    throw new SemanticException(
                                    "%s: transition from Empty to Empty".formatted(where))
                            .at(transition);
                }
                transitions.add(new Concern.LocalTransition(source, transition.rate, target));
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
                    Ast.Expr rate =
                            weight == 1
                                    ? kmodel.transitionRate
                                    : new Ast.Binary(
                                            '*', new Ast.Num(weight), kmodel.transitionRate);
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
                        kmodel.parameterFormulas,
                        equations,
                        transitions);
        checkIndependence(concern, where);
        return concern;
    }

    /** A concern's expressions may only name its own parameters and values, N and t. */
    private static void checkIndependence(Concern concern, String where) {
        Set<String> allowed = new HashSet<>(concern.parameters);
        if (concern.attribute != null) {
            allowed.addAll(concern.attribute.values);
        }
        allowed.add("N");
        allowed.add("t");
        List<Ast.Expr> expressions = new ArrayList<>(concern.equations.values());
        expressions.addAll(concern.parameterFormulas.values());
        for (Concern.LocalTransition local : concern.transitions) {
            expressions.add(local.rate);
        }
        for (Ast.Expr e : expressions) {
            for (String attribute : summedAttributes(e)) {
                if (concern.attribute == null || !concern.attribute.name.equals(attribute)) {
                    throw new SemanticException(
                            ("%s sums over '%s', which is not its attribute: "
                                            + "a concern must not depend on another one")
                                    .formatted(where, attribute));
                }
            }
            for (Ast.Indexed name : names(e)) {
                if (!allowed.contains(name.base)) {
                    throw new SemanticException(
                            ("%s uses '%s', which it does not declare: "
                                            + "a concern must not depend on another one")
                                    .formatted(where, name.base));
                }
                if (name.hasIndices()) {
                    throw new SemanticException(
                            "%s uses the indexed name '%s': heterogeneities belong to scenarios"
                                    .formatted(where, name));
                }
            }
        }
    }

    /** The attributes that the sums of an expression range over. */
    private static List<String> summedAttributes(Ast.Expr e) {
        List<String> out = new ArrayList<>();
        e.accept(
                new Ast.ExprVisitor<Void>() {
                    @Override
                    public Void visitNumber(Ast.Num number) {
                        return null;
                    }

                    @Override
                    public Void visitName(Ast.Name name) {
                        return null;
                    }

                    @Override
                    public Void visitBinary(Ast.Binary binary) {
                        binary.left.accept(this);
                        binary.right.accept(this);
                        return null;
                    }

                    @Override
                    public Void visitNeg(Ast.Neg negation) {
                        negation.operand.accept(this);
                        return null;
                    }

                    @Override
                    public Void visitCall(Ast.Call call) {
                        for (Ast.Expr argument : call.arguments) {
                            argument.accept(this);
                        }
                        return null;
                    }

                    @Override
                    public Void visitSum(Ast.Sum sum) {
                        out.add(sum.attribute);
                        sum.body.accept(this);
                        return null;
                    }
                });
        return out;
    }

    /** The names that an expression uses, those in the bodies of its sums included. */
    static List<Ast.Indexed> names(Ast.Expr e) {
        List<Ast.Indexed> out = new ArrayList<>();
        e.accept(
                new Ast.ExprVisitor<Void>() {
                    @Override
                    public Void visitNumber(Ast.Num number) {
                        return null;
                    }

                    @Override
                    public Void visitName(Ast.Name name) {
                        out.add(name.name);
                        return null;
                    }

                    @Override
                    public Void visitBinary(Ast.Binary binary) {
                        binary.left.accept(this);
                        binary.right.accept(this);
                        return null;
                    }

                    @Override
                    public Void visitNeg(Ast.Neg negation) {
                        negation.operand.accept(this);
                        return null;
                    }

                    @Override
                    public Void visitCall(Ast.Call call) {
                        for (Ast.Expr argument : call.arguments) {
                            argument.accept(this);
                        }
                        return null;
                    }

                    @Override
                    public Void visitSum(Ast.Sum sum) {
                        sum.body.accept(this);
                        return null;
                    }
                });
        return out;
    }
}
