package jKendrick.model;

import jKendrick.dsl.ast.Ast;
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
    public final Map<String, Ast.Expr> parameterFormulas;

    /** One equation per attribute value, when the dynamics is given as ODEs. */
    public final Map<String, Ast.Expr> equations;

    /** Transitions between attribute values, when the dynamics is given as a SAN. */
    public final List<LocalTransition> transitions;

    public Concern(
            String name,
            Attribute attribute,
            List<String> parameters,
            Map<String, Ast.Expr> parameterFormulas,
            Map<String, Ast.Expr> equations,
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
        Map<String, Ast.Expr> renamedFormulas = new LinkedHashMap<>();
        for (Map.Entry<String, Ast.Expr> formula : parameterFormulas.entrySet()) {
            renamedFormulas.put(
                    rename(formula.getKey(), renaming), rename(formula.getValue(), renaming));
        }
        Map<String, Ast.Expr> renamedEquations = new LinkedHashMap<>();
        for (Map.Entry<String, Ast.Expr> equation : equations.entrySet()) {
            renamedEquations.put(
                    rename(equation.getKey(), renaming), rename(equation.getValue(), renaming));
        }
        List<LocalTransition> renamedTransitions = new ArrayList<>();
        for (LocalTransition transition : transitions) {
            renamedTransitions.add(
                    new LocalTransition(
                            transition.source == null ? null : rename(transition.source, renaming),
                            rename(transition.rate, renaming),
                            transition.target == null
                                    ? null
                                    : rename(transition.target, renaming)));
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
    private static Ast.Expr rename(Ast.Expr expr, Map<String, String> renaming) {
        return expr.accept(
                new Ast.ExprVisitor<Ast.Expr>() {
                    @Override
                    public Ast.Expr visitNumber(Ast.Num e) {
                        return e;
                    }

                    @Override
                    public Ast.Expr visitName(Ast.Name e) {
                        List<String> indices = renameAll(e.name.indices, renaming);
                        return new Ast.Name(
                                new Ast.Indexed(rename(e.name.base, renaming), indices));
                    }

                    @Override
                    public Ast.Expr visitBinary(Ast.Binary e) {
                        return new Ast.Binary(
                                e.operator, e.left.accept(this), e.right.accept(this));
                    }

                    @Override
                    public Ast.Expr visitNeg(Ast.Neg e) {
                        return new Ast.Neg(e.operand.accept(this));
                    }

                    @Override
                    public Ast.Expr visitCall(Ast.Call e) {
                        List<Ast.Expr> arguments = new ArrayList<>();
                        for (Ast.Expr argument : e.arguments) {
                            arguments.add(argument.accept(this));
                        }
                        return new Ast.Call(e.function, arguments);
                    }

                    @Override
                    public Ast.Expr visitSum(Ast.Sum e) {
                        return new Ast.Sum(
                                e.variable, rename(e.attribute, renaming), e.body.accept(this));
                    }
                });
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

        public final Ast.Expr rate;

        public LocalTransition(String source, Ast.Expr rate, String target) {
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
