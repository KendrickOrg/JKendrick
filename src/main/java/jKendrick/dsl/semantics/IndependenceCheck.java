package jKendrick.dsl.semantics;

import jKendrick.model.Concern;
import jKendrick.model.Expression;
import jKendrick.model.IndexedName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks the independence of a concern, rule B.2 of the paper (Appendix B). In the default
 * formulas, transition rates and equations of a concern, every sum ranges over the concern's own
 * attribute, and every name has for base one of its own parameters, one of its own values, {@code
 * N} or {@code t}. No name has an index token, since heterogeneities belong to scenarios. The check
 * is the condition under which a concern denotes a model whose expressions name only its own
 * compartments and parameters.
 */
final class IndependenceCheck {

    private IndependenceCheck() {}

    static void checkIndependence(Concern concern, String where) {
        Set<String> allowedNames = allowedNames(concern);
        for (Expression expression : expressions(concern)) {
            for (String attribute : expression.summedAttributes()) {
                checkIsOwnAttribute(attribute, concern, where);
            }
            for (IndexedName name : expression.names()) {
                checkIsAnAllowedName(name, allowedNames, where);
                checkHasNoIndexToken(name, where);
            }
        }
    }

    /** The names that the expressions of a concern may use. */
    private static Set<String> allowedNames(Concern concern) {
        Set<String> names = new HashSet<>(concern.parameters());
        if (concern.attribute() != null) {
            names.addAll(concern.attribute().values());
        }
        names.add("N");
        names.add("t");
        return names;
    }

    /** The equations, the default formulas and the transition rates of a concern. */
    private static List<Expression> expressions(Concern concern) {
        List<Expression> expressions = new ArrayList<>(concern.equations().values());
        expressions.addAll(concern.parameterFormulas().values());
        for (Concern.LocalTransition local : concern.transitions()) {
            expressions.add(local.rate());
        }
        return expressions;
    }

    private static void checkIsOwnAttribute(String summed, Concern concern, String where) {
        if (concern.attribute() == null || !concern.attribute().name().equals(summed)) {
            throw new SemanticException(
                    ("%s sums over '%s', which is not its attribute: "
                                    + "a concern must not depend on another one")
                            .formatted(where, summed));
        }
    }

    private static void checkIsAnAllowedName(
            IndexedName name, Set<String> allowedNames, String where) {
        if (!allowedNames.contains(name.base())) {
            throw new SemanticException(
                    ("%s uses '%s', which it does not declare: "
                                    + "a concern must not depend on another one")
                            .formatted(where, name.base()));
        }
    }

    private static void checkHasNoIndexToken(IndexedName name, String where) {
        if (name.hasIndices()) {
            throw new SemanticException(
                    "%s uses the indexed name '%s': heterogeneities belong to scenarios"
                            .formatted(where, name));
        }
    }
}
