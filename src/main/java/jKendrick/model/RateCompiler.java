package jKendrick.model;

import jKendrick.dsl.ast.Ast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles an expression into a {@link Compiled} closure for a fixed context (compartment, owner
 * concern, bound variables). It resolves names exactly as {@link Evaluator} does, but once:
 * parameters given by tables become constants, cardinalities become sums over precomputed
 * compartment indices, {@code sum_} is unrolled over the attribute's values and formulas are
 * inlined with their indices bound. Only {@code t} and the state remain to be read at evaluation
 * time, so evaluating a compiled rate allocates nothing.
 *
 * <p>The context passed to the compiler needs no state: only its ground model, compartment, owner
 * and environment are used.
 */
public final class RateCompiler {
    private RateCompiler() {}

    /** What a compiled expression reads: the state indices, and whether it reads the time. */
    public static final class Reads {
        public final java.util.Set<Integer> state = new java.util.TreeSet<>();
        public boolean time;
    }

    public static Compiled compile(Ast.Expr expr, Context context) {
        return compile(expr, context, new Reads());
    }

    /** Compiles, recording in {@code reads} the state indices and the time the closure reads. */
    public static Compiled compile(Ast.Expr expr, Context context, Reads reads) {
        return expr.accept(
                new Ast.ExprVisitor<Compiled>() {
                    private Compiled compile(Ast.Expr e, Context subContext) {
                        return RateCompiler.compile(e, subContext, reads);
                    }

                    @Override
                    public Compiled visitNumber(Ast.Num e) {
                        return new Compiled.Const(e.value);
                    }

                    @Override
                    public Compiled visitName(Ast.Name e) {
                        return name(e.name, context, reads);
                    }

                    @Override
                    public Compiled visitNeg(Ast.Neg e) {
                        Compiled operand = compile(e.operand, context);
                        if (operand instanceof Compiled.Const) {
                            return new Compiled.Const(-((Compiled.Const) operand).value);
                        }
                        return (t, state) -> -operand.eval(t, state);
                    }

                    @Override
                    public Compiled visitBinary(Ast.Binary e) {
                        Compiled left = compile(e.left, context);
                        Compiled right = compile(e.right, context);
                        if (left instanceof Compiled.Const && right instanceof Compiled.Const) {
                            return new Compiled.Const(
                                    apply(
                                            e.op,
                                            ((Compiled.Const) left).value,
                                            ((Compiled.Const) right).value));
                        }
                        switch (e.op) {
                            case '+':
                                return (t, state) -> left.eval(t, state) + right.eval(t, state);
                            case '-':
                                return (t, state) -> left.eval(t, state) - right.eval(t, state);
                            case '*':
                                if (left instanceof Compiled.Const) {
                                    double constant = ((Compiled.Const) left).value;
                                    return (t, state) -> constant * right.eval(t, state);
                                }
                                if (right instanceof Compiled.Const) {
                                    double constant = ((Compiled.Const) right).value;
                                    return (t, state) -> left.eval(t, state) * constant;
                                }
                                return (t, state) -> left.eval(t, state) * right.eval(t, state);
                            case '/':
                                return (t, state) -> left.eval(t, state) / right.eval(t, state);
                            default:
                                throw new IllegalStateException("operator " + e.op);
                        }
                    }

                    @Override
                    public Compiled visitCall(Ast.Call e) {
                        Compiled[] arguments = new Compiled[e.arguments.size()];
                        for (int i = 0; i < arguments.length; i++) {
                            arguments[i] = compile(e.arguments.get(i), context);
                        }
                        Compiled first = arguments.length > 0 ? arguments[0] : null;
                        Compiled second = arguments.length > 1 ? arguments[1] : null;
                        switch (e.function) {
                            case "sin":
                                return (t, state) -> Math.sin(first.eval(t, state));
                            case "cos":
                                return (t, state) -> Math.cos(first.eval(t, state));
                            case "exp":
                                return (t, state) -> Math.exp(first.eval(t, state));
                            case "log":
                                return (t, state) -> Math.log(first.eval(t, state));
                            case "sqrt":
                                return (t, state) -> Math.sqrt(first.eval(t, state));
                            case "abs":
                                return (t, state) -> Math.abs(first.eval(t, state));
                            case "min":
                                return (t, state) ->
                                        Math.min(first.eval(t, state), second.eval(t, state));
                            case "max":
                                return (t, state) ->
                                        Math.max(first.eval(t, state), second.eval(t, state));
                            case "pow":
                                return (t, state) ->
                                        Math.pow(first.eval(t, state), second.eval(t, state));
                            default:
                                throw new IllegalStateException("unknown function " + e.function);
                        }
                    }

                    @Override
                    public Compiled visitSum(Ast.Sum e) {
                        Attribute attribute = context.ground.model.attribute(e.attribute);
                        if (attribute == null) {
                            throw new IllegalStateException(
                                    "sum over unknown attribute " + e.attribute);
                        }
                        List<Compiled> terms = new ArrayList<>();
                        double constant = 0;
                        for (String value : attribute.values) {
                            Compiled term = compile(e.body, context.bind(e.variable, value));
                            if (term instanceof Compiled.Const) {
                                constant += ((Compiled.Const) term).value;
                            } else {
                                terms.add(term);
                            }
                        }
                        if (terms.isEmpty()) {
                            return new Compiled.Const(constant);
                        }
                        Compiled[] summands = terms.toArray(new Compiled[0]);
                        double constantPart = constant;
                        return (t, state) -> {
                            double total = constantPart;
                            for (Compiled summand : summands) {
                                total += summand.eval(t, state);
                            }
                            return total;
                        };
                    }
                });
    }

    private static double apply(char op, double left, double right) {
        switch (op) {
            case '+':
                return left + right;
            case '-':
                return left - right;
            case '*':
                return left * right;
            case '/':
                return left / right;
            default:
                throw new IllegalStateException("operator " + op);
        }
    }

    private static Compiled name(Ast.Indexed name, Context context, Reads reads) {
        ComposedModel composed = context.ground.model;
        if (name.base.equals("t") && !name.hasIndices()) {
            reads.time = true;
            return (t, state) -> t;
        }
        if (composed.isParameter(name.base)) {
            ParameterValue value = context.ground.parameters.get(name.base);
            if (value == null) {
                throw new IllegalStateException(
                        "parameter " + name.base + " has no value in the scenario");
            }
            return value.compile(Evaluator.indexValues(name, context), context, reads);
        }
        if (name.base.equals("N")) {
            return cardinality(
                    Evaluator.constraints(new LinkedHashMap<>(), name, context, true),
                    composed,
                    reads);
        }
        Attribute attribute = composed.attributeOfValue(name.base);
        if (attribute != null) {
            Map<String, String> constraints = new LinkedHashMap<>();
            constraints.put(attribute.name, name.base);
            return cardinality(
                    Evaluator.constraints(constraints, name, context, false), composed, reads);
        }
        throw new IllegalStateException("unknown name " + name);
    }

    /** The sum of the state over the compartments matching the constraints. */
    private static Compiled cardinality(
            Map<String, String> constraints, ComposedModel composed, Reads reads) {
        List<Compartment> matched = composed.matching(constraints);
        int[] indices = new int[matched.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = composed.indexOf(matched.get(i));
            reads.state.add(indices[i]);
        }
        if (indices.length == 0) {
            return new Compiled.Const(0);
        }
        if (indices.length == 1) {
            int index = indices[0];
            return (t, state) -> state[index];
        }
        return (t, state) -> {
            double total = 0;
            for (int index : indices) {
                total += state[index];
            }
            return total;
        };
    }
}
