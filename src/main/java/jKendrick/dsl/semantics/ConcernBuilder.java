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
 * rate, which {@link MatrixTransitions} reads; or it is given by equations. {@link FlowExtractor}
 * reads the equations in flow form as transitions when it can; otherwise the concern keeps its
 * equations and has no transitions. A concern is given either by equations or by transitions, not
 * both. Its independence is then checked by {@link IndependenceCheck}.
 */
final class ConcernBuilder {
    /**
     * The name of the outside in the transition syntax: for example {@code Empty -- mu --> S},
     * {@code status -- mu --> Empty}.
     */
    static final String OUTSIDE = "Empty";

    private final Ast.KModel kmodel;

    /** The prefix of the messages. */
    private final String where;

    /** The attribute of the concern, or null. */
    private final Attribute attribute;

    /** The values of the attribute; empty without one. */
    private final Set<String> values;

    /**
     * The concerns of a script, by KModel name, in the order of the script. A KModel name is
     * defined once. An error in a KModel is located at it unless it is already located.
     */
    static Map<String, Concern> concerns(Ast.Script script) {
        Map<String, Concern> concerns = new LinkedHashMap<>();
        for (Ast.KModel kmodel : script.entitiesOf(Ast.KModel.class)) {
            checkIsDefinedOnce(kmodel, concerns);
            try {
                concerns.put(kmodel.name(), new ConcernBuilder(kmodel).build());
            } catch (SemanticException e) {
                throw e.at(kmodel);
            }
        }
        return concerns;
    }

    private static void checkIsDefinedOnce(Ast.KModel kmodel, Map<String, Concern> concerns) {
        if (concerns.containsKey(kmodel.name())) {
            throw new SemanticException("KModel %s is defined twice".formatted(kmodel.name()))
                    .at(kmodel);
        }
    }

    private ConcernBuilder(Ast.KModel kmodel) {
        this.kmodel = kmodel;
        this.where = "KModel " + kmodel.name();
        this.attribute =
                kmodel.attribute() == null
                        ? null
                        : new Attribute(
                                kmodel.attribute().name(),
                                kmodel.attribute().values(),
                                kmodel.entry(),
                                kmodel.inherited());
        this.values =
                attribute == null ? Collections.emptySet() : new HashSet<>(attribute.values());
    }

    private Concern build() {
        checkEntryHasAttribute();
        checkInheritedHasAttribute();
        checkHasNotBothInheritedAndEntry();
        checkEntryIsAValue();
        Map<String, Expression> equations = equations();
        List<Concern.LocalTransition> transitions = declaredTransitions();
        transitions.addAll(MatrixTransitions.transitions(kmodel, attribute, where));
        checkHasNotBothEquationsAndTransitions(equations, transitions);
        if (!equations.isEmpty()) {
            // Under the hypotheses of the meta-model, equations in flow form denote transitions.
            List<Concern.LocalTransition> derived = FlowExtractor.extract(equations);
            if (derived != null) {
                transitions = derived;
            }
        }
        Concern concern =
                new Concern(
                        kmodel.name(),
                        attribute,
                        kmodel.parameters(),
                        parameterFormulas(),
                        equations,
                        transitions);
        IndependenceCheck.checkIndependence(concern, where);
        return concern;
    }

    /** The default formulas of the parameters, in the order of the KModel. */
    private Map<String, Expression> parameterFormulas() {
        Map<String, Expression> formulas = new LinkedHashMap<>();
        for (Map.Entry<String, Ast.Expr> formula : kmodel.parameterFormulas().entrySet()) {
            formulas.put(formula.getKey(), ExpressionBuilder.expression(formula.getValue()));
        }
        return formulas;
    }

    // ------------------------------------------------------------------ entry: and inherited

    private void checkEntryHasAttribute() {
        if (kmodel.entry() != null && attribute == null) {
            throw new SemanticException("%s: entry without attribute".formatted(where));
        }
    }

    private void checkInheritedHasAttribute() {
        if (kmodel.inherited() && attribute == null) {
            throw new SemanticException("%s: inherited without attribute".formatted(where));
        }
    }

    private void checkHasNotBothInheritedAndEntry() {
        if (kmodel.inherited() && kmodel.entry() != null) {
            throw new SemanticException(
                    "%s: an attribute is either inherited or has an entry value, not both"
                            .formatted(where));
        }
    }

    private void checkEntryIsAValue() {
        if (kmodel.entry() != null && !values.contains(kmodel.entry())) {
            throw new SemanticException(
                    "%s: entry value %s is not a value of %s"
                            .formatted(where, kmodel.entry(), attribute.name()));
        }
    }

    // ------------------------------------------------------------------ equations:

    /** The right-hand side of each equation, by the value it is for. */
    private Map<String, Expression> equations() {
        Map<String, Expression> equations = new LinkedHashMap<>();
        for (Ast.Equation equation : kmodel.equations()) {
            checkEquationIsForAValue(equation);
            checkIsTheOnlyEquationOfItsValue(equation, equations);
            equations.put(equation.compartment(), ExpressionBuilder.expression(equation.rhs()));
        }
        return equations;
    }

    private void checkEquationIsForAValue(Ast.Equation equation) {
        if (!values.contains(equation.compartment())) {
            throw new SemanticException(
                            "%s: equation for %s, which is not a value of its attribute"
                                    .formatted(where, equation.compartment()))
                    .at(equation);
        }
    }

    private void checkIsTheOnlyEquationOfItsValue(
            Ast.Equation equation, Map<String, Expression> equations) {
        if (equations.containsKey(equation.compartment())) {
            throw new SemanticException(
                            "%s: two equations for %s".formatted(where, equation.compartment()))
                    .at(equation);
        }
    }

    /** Equations exclude transitions. A connection matrix of zeros gives none: it is accepted. */
    private void checkHasNotBothEquationsAndTransitions(
            Map<String, Expression> equations, List<Concern.LocalTransition> transitions) {
        if (!equations.isEmpty() && !transitions.isEmpty()) {
            throw new SemanticException(
                    "%s: a concern is defined either by equations or by transitions, not both"
                            .formatted(where));
        }
    }

    // ------------------------------------------------------------------ transitions:

    /** The transitions of the clause {@code transitions:}, in its order. */
    private List<Concern.LocalTransition> declaredTransitions() {
        List<Concern.LocalTransition> transitions = new ArrayList<>();
        for (Ast.Transition transition : kmodel.transitions()) {
            checkTargetIsAValueOrEmpty(transition);
            checkSourceIsAValueOrTheAttributeOrEmpty(transition);
            checkIsNotFromEmptyToEmpty(transition);
            Expression rate = ExpressionBuilder.expression(transition.rate());
            String target = isOutside(transition.target()) ? null : transition.target();
            for (String source : sources(transition)) {
                transitions.add(new Concern.LocalTransition(source, rate, target));
            }
        }
        return transitions;
    }

    /**
     * The values that the source of a transition denotes: null for the outside, every value for the
     * name of the attribute.
     */
    private List<String> sources(Ast.Transition transition) {
        if (isOutside(transition.source())) {
            return Collections.singletonList(null);
        }
        return isAttributeName(transition.source())
                ? attribute.values()
                : List.of(transition.source());
    }

    private static boolean isOutside(String name) {
        return name.equals(OUTSIDE);
    }

    private boolean isAttributeName(String name) {
        return attribute != null && name.equals(attribute.name());
    }

    private void checkTargetIsAValueOrEmpty(Ast.Transition transition) {
        if (!isOutside(transition.target()) && !values.contains(transition.target())) {
            throw new SemanticException(
                            "%s: transition to %s, which is not a value of its attribute"
                                    .formatted(where, transition.target()))
                    .at(transition);
        }
    }

    private void checkSourceIsAValueOrTheAttributeOrEmpty(Ast.Transition transition) {
        if (!isOutside(transition.source())
                && !isAttributeName(transition.source())
                && !values.contains(transition.source())) {
            throw new SemanticException(
                            "%s: transition from %s, which is not a value of its attribute"
                                    .formatted(where, transition.source()))
                    .at(transition);
        }
    }

    private void checkIsNotFromEmptyToEmpty(Ast.Transition transition) {
        if (isOutside(transition.source()) && isOutside(transition.target())) {
            throw new SemanticException("%s: transition from Empty to Empty".formatted(where))
                    .at(transition);
        }
    }
}
