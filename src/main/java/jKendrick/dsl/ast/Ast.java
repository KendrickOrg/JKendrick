package jKendrick.dsl.ast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Abstract syntax of a Kendrick script (new syntax, see {@code kendrick models/SYNTAX.md} in the
 * artifacts repository).
 *
 * <p>The AST is a faithful image of the text. Names are kept as written; the underscored names of
 * expressions and assignments are split into a base and its indices ({@link Indexed}). Nothing is
 * checked against the meta-model: the translation, {@code jKendrick.dsl.semantics.ModelBuilder},
 * finds which attributes exist, which variables are bound and whether a concern is independent.
 *
 * <p>The nodes are records, and their lists and maps are unmodifiable, in the order of the text.
 */
public final class Ast {
    private Ast() {}

    // ------------------------------------------------------------------ script

    /** A whole script: the entities in textual order. */
    public record Script(List<Entity> entities) {
        public Script {
            entities = List.copyOf(entities);
        }

        public <T extends Entity> List<T> entitiesOf(Class<T> kind) {
            return entities.stream().filter(kind::isInstance).map(kind::cast).toList();
        }
    }

    /** Where a node starts in the script; the first line and the first column are 1. */
    public record Position(int line, int column) {}

    /** A node that knows where it comes from in the script, so that an error can be located. */
    public sealed interface Node permits Entity, Topology, Equation, Transition, Assignment {
        Position position();
    }

    /** One of the five kinds of entities that make a script. */
    public sealed interface Entity extends Node
            permits KModel, Composition, Scenario, Simulation, Visualization {
        String name();
    }

    // ------------------------------------------------------------------ KModel

    /**
     * {@code KModel <name> ...}: a concern, i.e. a (possibly incomplete) model. A clause that the
     * script does not give is null, or an empty list or map.
     *
     * @param attribute the single attribute of the concern, or null when the concern has none
     * @param parameterFormulas the default formulas of parameters, e.g. {@code lambda: #(beta*I/N)}
     * @param connectionMatrix the rows of {@code connectionMatrix:}, or null
     * @param topology the named graph of {@code topology:}, or null
     * @param transitionRate the rate of {@code transitionRate:}, or null
     * @param entry the value of {@code entry:}, taken by individuals entering the population
     *     (births, immigration), or null
     * @param inherited whether the attribute is declared {@code inherited}: its values are
     *     inherited on purpose
     */
    public record KModel(
            String name,
            Attribute attribute,
            List<String> parameters,
            Map<String, Expr> parameterFormulas,
            List<Equation> equations,
            List<Transition> transitions,
            List<List<Double>> connectionMatrix,
            Topology topology,
            Expr transitionRate,
            String entry,
            boolean inherited,
            Position position)
            implements Entity {
        public KModel {
            parameters = List.copyOf(parameters);
            parameterFormulas = copy(parameterFormulas);
            equations = List.copyOf(equations);
            transitions = List.copyOf(transitions);
            if (connectionMatrix != null) {
                connectionMatrix = connectionMatrix.stream().map(List::copyOf).toList();
            }
        }
    }

    /**
     * {@code topology: #(ring oneWay)}: a named graph over the attribute's values.
     *
     * @param kind {@code ring}, {@code line} or {@code complete}
     * @param direction {@code oneWay}, {@code twoWay} or null (two-way)
     */
    public record Topology(String kind, String direction, Position position) implements Node {
        public boolean oneWay() {
            return "oneWay".equals(direction);
        }
    }

    /**
     * {@code attribute: #(status in (S E I R))} or {@code #(zone in (range 1 5))}.
     *
     * @param values the values in declaration order; a range is expanded ("1", "2", ...)
     */
    public record Attribute(String name, List<String> values) {
        public Attribute {
            values = List.copyOf(values);
        }
    }

    /** {@code S:t = expr}. */
    public record Equation(String compartment, Expr rhs, Position position) implements Node {}

    /** {@code source -- rate --> target}. */
    public record Transition(String source, Expr rate, String target, Position position)
            implements Node {}

    // ------------------------------------------------------------------ Composition

    /** {@code Composition <name> model: 'A'; model: 'B' renaming: #((1 z1) (2 z2)).} */
    public record Composition(String name, List<ModelRef> models, Position position)
            implements Entity {
        public Composition {
            models = List.copyOf(models);
        }
    }

    /**
     * {@code model: 'B' renaming: #((1 z1) (2 z2))}: a concern of a composition.
     *
     * @param model the name of the KModel
     * @param renaming maps declared names of the concern (its attribute, values or parameters) to
     *     the names they take in this composition; empty when the concern is composed as written
     */
    public record ModelRef(String model, Map<String, String> renaming) {
        public ModelRef {
            renaming = copy(renaming);
        }
    }

    // ------------------------------------------------------------------ Scenario

    /**
     * {@code Scenario <name> on: 'Composition'; ...}
     *
     * @param bindings {@code var: #((k in species) (p in zone))}, in order
     */
    public record Scenario(
            String name,
            String composition,
            List<Binding> bindings,
            List<Assignment> assignments,
            Position position)
            implements Entity {
        public Scenario {
            bindings = List.copyOf(bindings);
            assignments = List.copyOf(assignments);
        }
    }

    /** {@code (k in species)}: an index variable bound to an attribute. */
    public record Binding(String variable, String attribute) {}

    /** One assignment of a scenario: numbers or a formula for an indexed name. */
    public sealed interface Assignment extends Node permits ValueAssignment, FormulaAssignment {
        /** The left-hand side, e.g. {@code beta_ki}, {@code S_birds_1}, {@code lambda_pk}. */
        Indexed target();
    }

    /** {@code mu_species: #(0.0000365 0.00137)} or {@code nu: 0.00274}. */
    public record ValueAssignment(Indexed target, NumberArray value, Position position)
            implements Assignment {}

    /** {@code lambda_pk: #(sum_ (i in species) beta_ki * I_ip / N_ip)}. */
    public record FormulaAssignment(Indexed target, Expr formula, Position position)
            implements Assignment {}

    /** A number or a (nested) array of numbers, as written. */
    public sealed interface NumberArray {

        /** A single number. */
        record Scalar(double value) implements NumberArray {}

        /** {@code #(0 0.012)} or {@code #(#(0 0.012) #(0 0.24))}. */
        record Nested(List<NumberArray> elements) implements NumberArray {
            public Nested {
                elements = List.copyOf(elements);
            }
        }
    }

    // ------------------------------------------------------------------ Simulation / Visualization

    /** {@code Simulation <name> solver: 'rungeKutta'; from: 0; ...} */
    public record Simulation(String name, Map<String, Literal> arguments, Position position)
            implements Entity {
        public Simulation {
            arguments = copy(arguments);
        }
    }

    /** {@code Visualization <name> plot: 'diagram'; for: 'Sim'; ...} */
    public record Visualization(String name, Map<String, Literal> arguments, Position position)
            implements Entity {
        public Visualization {
            arguments = copy(arguments);
        }
    }

    /** A literal argument: a number, a text between quotes, an identifier or an array. */
    public sealed interface Literal {

        /** {@code 1500}. */
        record Number(double value) implements Literal {}

        /** {@code 'rungeKutta'}, without its quotes. */
        record Text(String value) implements Literal {}

        /** {@code I_species}. */
        record Identifier(String name) implements Literal {}

        /** {@code #('humans' 'birds')}. */
        record Array(List<Literal> elements) implements Literal {
            public Array {
                elements = List.copyOf(elements);
            }
        }
    }

    // ------------------------------------------------------------------ names

    /**
     * An underscored name split at its underscores: {@code beta_ki} is base {@code beta}, indices
     * {@code ["ki"]}; {@code I_ip_free} is base {@code I}, indices {@code ["ip", "free"]}. Each
     * index is either a run of bound single-letter variables (e.g. {@code ki}), an attribute name
     * (e.g. {@code species}), or an attribute value (e.g. {@code free}, {@code 1}); telling them
     * apart needs the scenario's bindings and the composed model, so it is left to the semantic
     * layer.
     */
    public record Indexed(String base, List<String> indices) {
        public Indexed {
            indices = List.copyOf(indices);
        }

        public static Indexed parse(String text) {
            List<String> parts = Arrays.asList(text.split("_"));
            return new Indexed(parts.get(0), parts.subList(1, parts.size()));
        }

        /** The name with its underscores, except trailing ones, which the split drops. */
        @Override
        public String toString() {
            List<String> parts = new ArrayList<>(List.of(base));
            parts.addAll(indices);
            return String.join("_", parts);
        }
    }

    // ------------------------------------------------------------------ expressions

    /**
     * Arithmetic expressions of rates and formulas, as written. The translation converts them into
     * the expressions of the meta-model.
     */
    public sealed interface Expr {}

    public record Num(double value) implements Expr {}

    /** A (possibly indexed) name: {@code beta}, {@code I_ip}, {@code N_ip}, {@code I_ip_free}. */
    public record Name(Indexed name) implements Expr {}

    /** {@code left operator right}, where the operator is +, -, * or /. */
    public record Binary(char operator, Expr left, Expr right) implements Expr {}

    /** {@code -operand}. */
    public record Neg(Expr operand) implements Expr {}

    /** {@code sin(t)}, {@code sqrt(x)}... */
    public record Call(String function, List<Expr> arguments) implements Expr {
        public Call {
            arguments = List.copyOf(arguments);
        }
    }

    /** {@code sum_ (i in species) body}: the body is summed over the values of the attribute. */
    public record Sum(String variable, String attribute, Expr body) implements Expr {}

    /** An unmodifiable copy that keeps the order, which {@code Map.copyOf} does not. */
    private static <V> Map<String, V> copy(Map<String, V> map) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }
}
