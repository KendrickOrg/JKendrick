package jKendrick.dsl.semantics;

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
 * Reads a system of ODEs as a set of transitions, under the hypotheses that let a deterministic
 * compartmental model be interpreted as a CTMC (Section 3 of the paper): every term of a right-hand
 * side is a flow between two compartments, or between a compartment and the outside, proportional
 * to the size of its source compartment, and events are Poisson.
 *
 * <ul>
 *   <li>A term {@code -T} in the equation of X and the same term {@code +T} in the equation of Y is
 *       the transition X --> Y; its per-capita rate is T with one factor X removed (for example,
 *       {@code -lambda*S} in S and {@code +lambda*S} in E give {@code S -- lambda --> E}).
 *   <li>A term {@code -T} in X matched by no {@code +T} is a death, X --> outside, at per-capita
 *       rate T/X.
 *   <li>A term {@code +T} matched by no {@code -T} is a birth, outside --> Y, at absolute rate T
 *       ({@code mu*N} in S).
 * </ul>
 *
 * The equations are in flow form when every negative term contains its own compartment as a factor
 * and no term appears twice with the same sign in the system (the pairing would be ambiguous).
 * Otherwise {@link #extract} returns null and the concern keeps its ODE reading only.
 */
public final class FlowExtractor {
    private FlowExtractor() {}

    /** A signed product of factors: {@code sign * (numerator factors) / (denominator factors)}. */
    private static final class Term {
        int sign;
        final List<Expression> numerator = new ArrayList<>();
        final List<Expression> denominator = new ArrayList<>();

        Term(int sign) {
            this.sign = sign;
        }

        String key() {
            List<String> numeratorTexts = new ArrayList<>();
            List<String> denominatorTexts = new ArrayList<>();
            for (Expression e : numerator) {
                numeratorTexts.add(text(e));
            }
            for (Expression e : denominator) {
                denominatorTexts.add(text(e));
            }
            Collections.sort(numeratorTexts);
            Collections.sort(denominatorTexts);
            return numeratorTexts + "/" + denominatorTexts;
        }

        /**
         * The term without one occurrence of the compartment factor, as an expression; null if
         * absent.
         */
        Expression rateWithout(String compartment) {
            List<Expression> rest = new ArrayList<>(numerator);
            boolean removed = false;
            for (int i = 0; i < rest.size(); i++) {
                if (rest.get(i) instanceof Expression.Name factor
                        && factor.name().toString().equals(compartment)) {
                    rest.remove(i);
                    removed = true;
                    break;
                }
            }
            return removed ? product(rest, denominator) : null;
        }

        Expression asExpression() {
            return product(numerator, denominator);
        }

        private static Expression product(
                List<Expression> numerator, List<Expression> denominator) {
            Expression product = numerator.isEmpty() ? new Expression.Number(1) : numerator.get(0);
            for (int i = 1; i < numerator.size(); i++) {
                product = new Expression.Binary('*', product, numerator.get(i));
            }
            for (Expression factor : denominator) {
                product = new Expression.Binary('/', product, factor);
            }
            return product;
        }
    }

    /**
     * The transitions denoted by the equations, or null when they are not in flow form.
     *
     * @param equations one right-hand side per compartment (attribute value)
     */
    public static List<Concern.LocalTransition> extract(Map<String, Expression> equations) {
        // 1. flatten every right-hand side into signed terms
        Map<String, List<Term>> terms = new LinkedHashMap<>();
        for (Map.Entry<String, Expression> equation : equations.entrySet()) {
            List<Term> equationTerms = new ArrayList<>();
            if (!flatten(equation.getValue(), 1, equationTerms)) {
                return null;
            }
            terms.put(equation.getKey(), equationTerms);
        }
        // 2. index the positive terms by their canonical text, per compartment; a term may appear
        //    at most once with each sign in the whole system, otherwise the pairing of -T with +T
        //    would be ambiguous and the equations are not read as flows
        Map<String, Map<String, Term>> positives = new LinkedHashMap<>();
        Set<String> seenPositive = new HashSet<>();
        Set<String> seenNegative = new HashSet<>();
        for (Map.Entry<String, List<Term>> entry : terms.entrySet()) {
            Map<String, Term> byKey = new LinkedHashMap<>();
            for (Term term : entry.getValue()) {
                if (!(term.sign > 0 ? seenPositive : seenNegative).add(term.key())) {
                    return null;
                }
                if (term.sign > 0) {
                    byKey.put(term.key(), term);
                }
            }
            positives.put(entry.getKey(), byKey);
        }
        // 3. each negative term is an outflow: to the compartment that has the same term as an
        // inflow, or to the outside
        List<Concern.LocalTransition> result = new ArrayList<>();
        for (Map.Entry<String, List<Term>> entry : terms.entrySet()) {
            String source = entry.getKey();
            for (Term term : entry.getValue()) {
                if (term.sign > 0) {
                    continue;
                }
                Expression rate = term.rateWithout(source);
                if (rate == null) {
                    return null; // an outflow not proportional to its source: not a flow
                }
                String target = null;
                for (Map.Entry<String, Map<String, Term>> inflows : positives.entrySet()) {
                    if (inflows.getKey().equals(source)) {
                        continue;
                    }
                    if (inflows.getValue().remove(term.key()) != null) {
                        target = inflows.getKey();
                        break;
                    }
                }
                result.add(new Concern.LocalTransition(source, rate, target));
            }
        }
        // 4. the positive terms left are inflows from the outside (births), at absolute rate
        for (Map.Entry<String, Map<String, Term>> inflows : positives.entrySet()) {
            for (Term term : inflows.getValue().values()) {
                result.add(
                        new Concern.LocalTransition(null, term.asExpression(), inflows.getKey()));
            }
        }
        return result;
    }

    /** Splits a sum of products into terms; false when the expression has another shape. */
    private static boolean flatten(Expression expression, int sign, List<Term> out) {
        return switch (expression) {
            case Expression.Binary binary when binary.operator() == '+' ->
                    flatten(binary.left(), sign, out) && flatten(binary.right(), sign, out);
            case Expression.Binary binary when binary.operator() == '-' ->
                    flatten(binary.left(), sign, out) && flatten(binary.right(), -sign, out);
            case Expression.Negation negation -> flatten(negation.operand(), -sign, out);
            case Expression.Binary _,
                    Expression.Number _,
                    Expression.Name _,
                    Expression.Call _,
                    Expression.Sum _ -> {
                // a product, a quotient or a single factor: one term
                Term term = new Term(sign);
                if (!factors(expression, term, false)) {
                    yield false;
                }
                out.add(term);
                yield true;
            }
        };
    }

    /** Collects the factors of a product/quotient tree; false when a sum is nested inside. */
    private static boolean factors(Expression expression, Term term, boolean inverted) {
        return switch (expression) {
            case Expression.Binary binary when binary.operator() == '*' ->
                    factors(binary.left(), term, inverted)
                            && factors(binary.right(), term, inverted);
            case Expression.Binary binary when binary.operator() == '/' ->
                    factors(binary.left(), term, inverted)
                            && factors(binary.right(), term, !inverted);
            // a sum or a difference inside a product: not a product of factors
            case Expression.Binary _, Expression.Sum _ -> false;
            case Expression.Negation negation -> {
                // a negated factor, -beta in -beta*S*I/N, flips the sign of the term
                term.sign = -term.sign;
                yield factors(negation.operand(), term, inverted);
            }
            case Expression.Number _, Expression.Name _, Expression.Call _ -> {
                (inverted ? term.denominator : term.numerator).add(expression);
                yield true;
            }
        };
    }

    /** Canonical text of a factor, for matching terms across equations. */
    public static String text(Expression expression) {
        return switch (expression) {
            case Expression.Number number -> Double.toString(number.value());
            case Expression.Name reference -> reference.name().toString();
            case Expression.Binary binary ->
                    "(" + text(binary.left()) + binary.operator() + text(binary.right()) + ")";
            case Expression.Negation negation -> "(-" + text(negation.operand()) + ")";
            case Expression.Call call -> {
                StringBuilder sb = new StringBuilder(call.function()).append('(');
                for (Expression argument : call.arguments()) {
                    sb.append(text(argument)).append(',');
                }
                yield sb.append(')').toString();
            }
            case Expression.Sum sum ->
                    "sum_" + sum.variable() + "in" + sum.attribute() + "(" + text(sum.body()) + ")";
        };
    }
}
