package jKendrick.dsl.semantics;

import jKendrick.dsl.ast.Ast;
import jKendrick.model.Concern;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks the independence of a concern, rule B.2 of the paper (Appendix B). Every name in the
 * default formulas, transition rates and equations of a concern has for base one of its own
 * parameters, one of its own values, {@code N} or {@code t}, and has no index token:
 * heterogeneities belong to scenarios. In addition, which rule B.2 does not state, a sum must range
 * over the concern's own attribute. The check is the condition under which a concern denotes a
 * model whose expressions name only its own compartments and parameters.
 */
final class IndependenceCheck {

    private IndependenceCheck() {}

    /** A concern's expressions may only name its own parameters and values, N and t. */
    static void checkIndependence(Concern concern, String where) {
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
