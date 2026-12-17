package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Expression;
import jKendrick.model.IndexedName;
import jKendrick.model.NumberArray;

/**
 * Converts the expressions of a script into those of the meta-model, of the same shape and with the
 * same names. Rule B.1 of the paper (Appendix B) gives their syntax and their value. The value is
 * computed by {@link jKendrick.model.Evaluator} and {@link jKendrick.model.RateCompiler}, which
 * also resolve the names and the functions.
 *
 * <p>The conversion checks nothing: {@link ConcernBuilder} and {@link ScenarioBuilder} make the
 * checks of rules B.2 and B.4.
 */
final class ExpressionBuilder {

    private ExpressionBuilder() {}

    static Expression expression(Ast.Expr expr) {
        return switch (expr) {
            case Ast.Num number -> new Expression.Number(number.value());
            case Ast.Name reference -> new Expression.Name(indexedName(reference.name()));
            case Ast.Binary binary ->
                    new Expression.Binary(
                            binary.operator(),
                            expression(binary.left()),
                            expression(binary.right()));
            case Ast.Neg negation -> new Expression.Negation(expression(negation.operand()));
            case Ast.Call call ->
                    new Expression.Call(
                            call.function(),
                            call.arguments().stream().map(ExpressionBuilder::expression).toList());
            case Ast.Sum sum ->
                    new Expression.Sum(sum.variable(), sum.attribute(), expression(sum.body()));
        };
    }

    static IndexedName indexedName(Ast.Indexed name) {
        return new IndexedName(name.base(), name.indices());
    }

    /** The numbers of a table (rule B.4), with the same nesting. */
    static NumberArray numberArray(Ast.NumberArray array) {
        return switch (array) {
            case Ast.NumberArray.Scalar number -> new NumberArray.Scalar(number.value());
            case Ast.NumberArray.Nested nested ->
                    new NumberArray.Nested(
                            nested.elements().stream()
                                    .map(ExpressionBuilder::numberArray)
                                    .toList());
        };
    }
}
