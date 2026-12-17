package jKendrick.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A concern: a (possibly incomplete) model, i.e. an attribute whose values are the states of an
 * automaton, the parameters the concern introduces, and its dynamics given either as transitions
 * between the attribute's values (the transition rate matrix Q) or as one ODE per value (from which
 * Q is not recovered; the equations are localized and summed at composition).
 *
 * <p>A concern that only declares an attribute (e.g. {@code MultiSpecies}) has a zero Q: its
 * automaton never changes state on its own.
 */
public final class Concern {
    public final String name;

    /** Null when the concern has no attribute. */
    public final Attribute attribute;

    public final List<String> parameters;

    /**
     * Default formulas given in the concern, e.g. {@code lambda: #(beta*I/N)}; scenarios may
     * override them.
     */
    public final Map<String, Expression> parameterFormulas;

    /** One equation per attribute value, when the dynamics is given as ODEs. */
    public final Map<String, Expression> equations;

    /** Transitions between attribute values, when the dynamics is given as a SAN. */
    public final List<LocalTransition> transitions;

    public Concern(
            String name,
            Attribute attribute,
            List<String> parameters,
            Map<String, Expression> parameterFormulas,
            Map<String, Expression> equations,
            List<LocalTransition> transitions) {
        this.name = name;
        this.attribute = attribute;
        this.parameters = Collections.unmodifiableList(parameters);
        this.parameterFormulas =
                Collections.unmodifiableMap(new LinkedHashMap<>(parameterFormulas));
        this.equations = Collections.unmodifiableMap(new LinkedHashMap<>(equations));
        this.transitions = Collections.unmodifiableList(transitions);
    }

    /**
     * The same concern with the declared names of {@code renaming} (its attribute, values or
     * parameters) replaced in its declarations and in every expression, as a composition reads it
     * under a {@code renaming:} clause. Names not in the map are kept; the map may only name
     * declared names.
     */
    public Concern renamed(Map<String, String> renaming) {
        if (renaming.isEmpty()) {
            return this;
        }
        Attribute renamedAttribute =
                attribute == null
                        ? null
                        : new Attribute(
                                rename(attribute.name, renaming),
                                renameAll(attribute.values, renaming),
                                attribute.entry == null ? null : rename(attribute.entry, renaming),
                                attribute.inherited);
        Map<String, Expression> renamedFormulas = new LinkedHashMap<>();
        for (Map.Entry<String, Expression> formula : parameterFormulas.entrySet()) {
            renamedFormulas.put(
                    rename(formula.getKey(), renaming), rename(formula.getValue(), renaming));
        }
        Map<String, Expression> renamedEquations = new LinkedHashMap<>();
        for (Map.Entry<String, Expression> equation : equations.entrySet()) {
            renamedEquations.put(
                    rename(equation.getKey(), renaming), rename(equation.getValue(), renaming));
        }
        List<LocalTransition> renamedTransitions = new ArrayList<>();
        for (LocalTransition transition : transitions) {
            String source = transition.source == null ? null : rename(transition.source, renaming);
            Expression rate = rename(transition.rate, renaming);
            String target = transition.target == null ? null : rename(transition.target, renaming);
            renamedTransitions.add(new LocalTransition(source, rate, target));
        }
        return new Concern(
                name,
                renamedAttribute,
                renameAll(parameters, renaming),
                renamedFormulas,
                renamedEquations,
                renamedTransitions);
    }

    private static String rename(String name, Map<String, String> renaming) {
        return renaming.getOrDefault(name, name);
    }

    private static List<String> renameAll(List<String> names, Map<String, String> renaming) {
        List<String> out = new ArrayList<>();
        for (String name : names) {
            out.add(rename(name, renaming));
        }
        return out;
    }

    /** The expression with every name of the map replaced; a concern's names carry no index. */
    private static Expression rename(Expression expression, Map<String, String> renaming) {
        return switch (expression) {
            case Expression.Number number -> number;
            case Expression.Name reference -> {
                IndexedName name = reference.name();
                yield new Expression.Name(
                        new IndexedName(
                                rename(name.base(), renaming),
                                renameAll(name.indices(), renaming)));
            }
            case Expression.Binary binary ->
                    new Expression.Binary(
                            binary.operator(),
                            rename(binary.left(), renaming),
                            rename(binary.right(), renaming));
            case Expression.Negation negation ->
                    new Expression.Negation(rename(negation.operand(), renaming));
            case Expression.Call call -> {
                List<Expression> arguments = new ArrayList<>();
                for (Expression argument : call.arguments()) {
                    arguments.add(rename(argument, renaming));
                }
                yield new Expression.Call(call.function(), arguments);
            }
            case Expression.Sum sum ->
                    new Expression.Sum(
                            sum.variable(),
                            rename(sum.attribute(), renaming),
                            rename(sum.body(), renaming));
        };
    }

    /**
     * The names this concern declares: its attribute, the attribute's values and its parameters.
     */
    public Set<String> declaredNames() {
        Set<String> out = new LinkedHashSet<>(parameters);
        if (attribute != null) {
            out.add(attribute.name);
            out.addAll(attribute.values);
        }
        return out;
    }

    /**
     * True when the dynamics is only known as ODEs: the equations were given and could not be read
     * as flows (see {@code FlowExtractor}). Such a concern can be integrated but not simulated
     * stochastically.
     */
    public boolean definedByOdesOnly() {
        return !equations.isEmpty() && transitions.isEmpty();
    }

    /** True when the equations were given (whether or not transitions were derived from them). */
    public boolean hasEquations() {
        return !equations.isEmpty();
    }

    @Override
    public String toString() {
        return "Concern " + name + (attribute == null ? "" : " (" + attribute + ")");
    }

    /**
     * A transition {@code source -- rate --> target} between two values of the concern's attribute.
     * A null {@code source} is an inflow (a birth) from the outside, at an absolute rate. A null
     * {@code target} is an outflow (a death) to the outside. Otherwise the rate is per capita of
     * the source compartment.
     */
    public static final class LocalTransition {
        /** Null for a birth (from the outside). */
        public final String source;

        /** Null for a death (to the outside). */
        public final String target;

        public final Expression rate;

        public LocalTransition(String source, Expression rate, String target) {
            this.source = source;
            this.rate = rate;
            this.target = target;
        }

        public boolean isBirth() {
            return source == null;
        }

        public boolean isDeath() {
            return target == null;
        }

        @Override
        public String toString() {
            return (source == null ? "outside" : source)
                    + " --> "
                    + (target == null ? "outside" : target);
        }
    }
}
