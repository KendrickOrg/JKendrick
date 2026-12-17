package jKendrick.model;

import java.util.ArrayList;
import java.util.List;

/**
 * An expression of the meta-model: the rate expression of a transition, the right-hand side of an
 * equation, or the formula of a parameter. Its meaning is given by rule B.1 of the paper (Appendix
 * B): {@link Evaluator} computes its value in a {@link Context}, and {@link RateCompiler} compiles
 * it for a fixed one.
 *
 * <p>The names of an expression are kept as written. What they denote depends on the context.
 */
public sealed interface Expression {

    /** A number, which denotes itself. */
    record Number(double value) implements Expression {}

    /** A parameter, a cardinality ({@code N} or a value of an attribute) or the time {@code t}. */
    record Name(IndexedName name) implements Expression {}

    /** {@code left operator right}, where the operator is +, -, * or /. */
    record Binary(char operator, Expression left, Expression right) implements Expression {}

    /** {@code -operand}. */
    record Negation(Expression operand) implements Expression {}

    /** A function applied to its arguments, such as {@code sin(t)}. */
    record Call(String function, List<Expression> arguments) implements Expression {
        public Call {
            arguments = List.copyOf(arguments);
        }
    }

    /** {@code sum_ (variable in attribute) body}: the sum over the values of the attribute. */
    record Sum(String variable, String attribute, Expression body) implements Expression {}

    /**
     * The names that the expression uses, those in the bodies of its sums included, from left to
     * right. A name used twice appears twice.
     */
    default List<IndexedName> names() {
        List<IndexedName> names = new ArrayList<>();
        if (this instanceof Name reference) {
            names.add(reference.name());
        }
        for (Expression operand : operands()) {
            names.addAll(operand.names());
        }
        return names;
    }

    /**
     * The attributes that the sums of the expression range over, from left to right, that of a sum
     * before those of its body. An attribute summed over twice appears twice.
     */
    default List<String> summedAttributes() {
        List<String> attributes = new ArrayList<>();
        if (this instanceof Sum sum) {
            attributes.add(sum.attribute());
        }
        for (Expression operand : operands()) {
            attributes.addAll(operand.summedAttributes());
        }
        return attributes;
    }

    /** The expressions that this one is directly made of, from left to right. */
    private List<Expression> operands() {
        return switch (this) {
            case Number _, Name _ -> List.of();
            case Binary binary -> List.of(binary.left(), binary.right());
            case Negation negation -> List.of(negation.operand());
            case Call call -> call.arguments();
            case Sum sum -> List.of(sum.body());
        };
    }
}
