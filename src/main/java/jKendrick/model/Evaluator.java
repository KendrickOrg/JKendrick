package jKendrick.model;

import jKendrick.dsl.ast.Ast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Evaluates expressions of the DSL in a {@link Context}: this is where the meaning of names is
 * fixed.
 *
 * <ul>
 *   <li>{@code t} is the time.
 *   <li>A parameter name ({@code mu}, {@code beta_ki}, {@code lambda}) denotes the parameter's
 *       value for the indices supplied by the reference, or for the current compartment.
 *   <li>{@code N} and a value of an attribute ({@code S}, {@code I_ip_free}) denote cardinalities:
 *       the sum of the compartments selected by the name and its indices. An unindexed name is
 *       localised to the current compartment (all other attributes fixed to its values, except the
 *       owner's attribute for {@code N}); an indexed name fixes only the attributes its indices
 *       mention and sums over the others.
 *   <li>An index token is an attribute name (value taken from the current compartment), an
 *       attribute value ({@code free}, {@code 1}) or a run of bound single-letter variables ({@code
 *       ip}).
 *   <li>{@code sum_ (i in a) e} sums e over the values of attribute a.
 * </ul>
 */
public final class Evaluator {
    private Evaluator() {}

    public static double eval(Ast.Expr expr, Context context) {
        return expr.accept(
                new Ast.ExprVisitor<Double>() {
                    @Override
                    public Double visitNumber(Ast.Num e) {
                        return e.value;
                    }

                    @Override
                    public Double visitName(Ast.Name e) {
                        return name(e.name, context);
                    }

                    @Override
                    public Double visitNeg(Ast.Neg e) {
                        return -eval(e.operand, context);
                    }

                    @Override
                    public Double visitBinary(Ast.Binary e) {
                        double left = eval(e.left, context);
                        double right = eval(e.right, context);
                        switch (e.op) {
                            case '+':
                                return left + right;
                            case '-':
                                return left - right;
                            case '*':
                                return left * right;
                            case '/':
                                return left / right;
                            default:
                                throw new IllegalStateException("operator " + e.op);
                        }
                    }

                    @Override
                    public Double visitCall(Ast.Call e) {
                        double[] arguments = new double[e.arguments.size()];
                        for (int i = 0; i < arguments.length; i++) {
                            arguments[i] = eval(e.arguments.get(i), context);
                        }
                        switch (e.function) {
                            case "sin":
                                return Math.sin(arguments[0]);
                            case "cos":
                                return Math.cos(arguments[0]);
                            case "exp":
                                return Math.exp(arguments[0]);
                            case "log":
                                return Math.log(arguments[0]);
                            case "sqrt":
                                return Math.sqrt(arguments[0]);
                            case "abs":
                                return Math.abs(arguments[0]);
                            case "min":
                                return Math.min(arguments[0], arguments[1]);
                            case "max":
                                return Math.max(arguments[0], arguments[1]);
                            case "pow":
                                return Math.pow(arguments[0], arguments[1]);
                            default:
                                throw new IllegalStateException("unknown function " + e.function);
                        }
                    }

                    @Override
                    public Double visitSum(Ast.Sum e) {
                        Attribute attribute = context.ground.model.attribute(e.attribute);
                        if (attribute == null) {
                            throw new IllegalStateException(
                                    "sum over unknown attribute " + e.attribute);
                        }
                        double total = 0;
                        for (String value : attribute.values) {
                            total += eval(e.body, context.bind(e.variable, value));
                        }
                        return total;
                    }
                });
    }

    // ------------------------------------------------------------------ names

    private static double name(Ast.Indexed name, Context context) {
        ComposedModel composed = context.ground.model;
        if (name.base.equals("t") && !name.hasIndices()) {
            return context.t;
        }
        if (composed.isParameter(name.base)) {
            ParameterValue value = context.ground.parameters.get(name.base);
            if (value == null) {
                throw new IllegalStateException(
                        "parameter " + name.base + " has no value in the scenario");
            }
            return value.at(indexValues(name, context), context);
        }
        if (name.base.equals("N")) {
            return cardinality(new LinkedHashMap<>(), name, context, true);
        }
        Attribute attribute = composed.attributeOfValue(name.base);
        if (attribute != null) {
            Map<String, String> constraints = new LinkedHashMap<>();
            constraints.put(attribute.name, name.base);
            return cardinality(constraints, name, context, false);
        }
        throw new IllegalStateException("unknown name " + name);
    }

    /** The attribute values a parameter reference supplies through its indices, in order. */
    static List<String> indexValues(Ast.Indexed name, Context context) {
        ComposedModel composed = context.ground.model;
        List<String> values = new ArrayList<>();
        for (String token : name.indices) {
            if (composed.attribute(token) != null) {
                if (context.current == null) {
                    throw new IllegalStateException(
                            name + ": index " + token + " needs a compartment");
                }
                values.add(context.current.get(token));
            } else if (composed.attributeOfValue(token) != null) {
                values.add(token);
            } else {
                for (char letter : token.toCharArray()) {
                    values.add(variableValue(String.valueOf(letter), token, name, context));
                }
            }
        }
        return values;
    }

    private static String variableValue(
            String variable, String token, Ast.Indexed name, Context context) {
        if (context.ground.attributeOfVariable(variable) == null) {
            throw new IllegalStateException(
                    name
                            + ": '"
                            + token
                            + "' is neither an attribute, a value nor bound variables");
        }
        String value = context.env.get(variable);
        if (value == null) {
            throw new IllegalStateException(name + ": variable " + variable + " is not bound here");
        }
        return value;
    }

    /** The constraints (attribute -> value) that index tokens add to a cardinality. */
    private static void constrain(
            Map<String, String> constraints, Ast.Indexed name, Context context) {
        ComposedModel composed = context.ground.model;
        for (String token : name.indices) {
            Attribute byName = composed.attribute(token);
            Attribute byValue = composed.attributeOfValue(token);
            if (byName != null) {
                if (context.current == null) {
                    throw new IllegalStateException(
                            name + ": index " + token + " needs a compartment");
                }
                constraints.put(token, context.current.get(token));
            } else if (byValue != null) {
                constraints.put(byValue.name, token);
            } else {
                constraints.putAll(variables(token, name, context));
            }
        }
    }

    /** {@code "ip"} -> {species=<env(i)>, zone=<env(p)>}. */
    private static Map<String, String> variables(String token, Ast.Indexed name, Context context) {
        Map<String, String> result = new LinkedHashMap<>();
        for (char letter : token.toCharArray()) {
            String variable = String.valueOf(letter);
            String value = variableValue(variable, token, name, context);
            String attribute = context.ground.attributeOfVariable(variable);
            if (result.containsKey(attribute)) {
                throw new IllegalStateException(
                        name + ": two variables of '" + token + "' range over " + attribute);
            }
            result.put(attribute, value);
        }
        return result;
    }

    private static double cardinality(
            Map<String, String> constraints, Ast.Indexed name, Context context, boolean isN) {
        ComposedModel composed = context.ground.model;
        double total = 0;
        for (Compartment c : composed.matching(constraints(constraints, name, context, isN))) {
            total += context.state[composed.indexOf(c)];
        }
        return total;
    }

    /**
     * The compartments a cardinality name denotes, as constraints attribute -> value, given the
     * initial constraints (the owner attribute's value for an attribute value, none for N). This
     * depends on the compartment and the environment of the context only, not on its state.
     */
    static Map<String, String> constraints(
            Map<String, String> constraints, Ast.Indexed name, Context context, boolean isN) {
        ComposedModel composed = context.ground.model;
        if (name.hasIndices()) {
            constrain(constraints, name, context);
        } else {
            if (context.current == null) {
                throw new IllegalStateException(
                        name + " must be indexed outside a compartment's equation or transition");
            }
            String free = null;
            if (isN) {
                if (context.owner == null || context.owner.attribute == null) {
                    throw new IllegalStateException("N must be indexed in a scenario formula");
                }
                free = context.owner.attribute.name;
            }
            for (Attribute attribute : composed.attributes) {
                if (!constraints.containsKey(attribute.name)
                        && !attribute.name.equals(free)
                        && !context.free.contains(attribute.name)) {
                    constraints.put(attribute.name, context.current.get(attribute.name));
                }
            }
        }
        return constraints;
    }
}
