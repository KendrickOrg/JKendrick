package jKendrick.model;

import jKendrick.dsl.ast.Ast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The value of a parameter in a ground model: a function of the compartment and of the bound
 * variables (a functional rate in the sense of stochastic automata networks), given either as a
 * constant, as a table indexed by attributes ({@code mu_species: #(...)}) or by bound variables
 * ({@code beta_ki: #(...)}), or as a formula ({@code lambda_pk: #(sum_ ...)}).
 */
public interface ParameterValue {

    /**
     * The value for the given reference indices.
     *
     * @param referenceValues the attribute values the reference supplies, in order ({@code beta_ki}
     *     supplies the values of k and i); empty when the reference is unindexed ({@code mu}), in
     *     which case the declared indices are taken from the current compartment or the variable
     *     values of {@code context}.
     */
    double at(List<String> referenceValues, Context context);

    /**
     * The value compiled, by {@link RateCompiler}, for the context's compartment and variable
     * values; a constant unless the parameter is a formula that depends on the state or the time.
     */
    Compiled compile(List<String> referenceValues, Context context, RateCompiler.Reads reads);

    /** How one declared index is resolved: by an attribute of the compartment or by a variable. */
    final class IndexSpec {
        public final String attribute;

        /** Null when the index is the attribute itself, e.g. {@code mu_species}. */
        public final String variable;

        public IndexSpec(String attribute, String variable) {
            this.attribute = attribute;
            this.variable = variable;
        }

        @Override
        public String toString() {
            return variable == null ? attribute : variable + " in " + attribute;
        }
    }

    // ------------------------------------------------------------------ implementations

    final class Constant implements ParameterValue {
        public final double value;

        public Constant(double value) {
            this.value = value;
        }

        @Override
        public double at(List<String> referenceValues, Context context) {
            return value;
        }

        @Override
        public Compiled compile(
                List<String> referenceValues, Context context, RateCompiler.Reads reads) {
            return new Compiled.Constant(value);
        }

        @Override
        public String toString() {
            return Double.toString(value);
        }
    }

    /** A (nested) array of values indexed by the declared attributes or variables. */
    final class Table implements ParameterValue {
        public final List<IndexSpec> specs;
        public final List<Attribute> domains;
        private final Ast.NumberArray values;

        public Table(List<IndexSpec> specs, List<Attribute> domains, Ast.NumberArray values) {
            if (specs.size() != domains.size()) {
                throw new IllegalArgumentException("specs/domains mismatch");
            }
            this.specs = Collections.unmodifiableList(specs);
            this.domains = Collections.unmodifiableList(domains);
            this.values = values;
        }

        @Override
        public double at(List<String> referenceValues, Context context) {
            List<String> key =
                    referenceValues.isEmpty()
                            ? Resolution.declaredValues(specs, context)
                            : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "parameter indexed by "
                                + specs
                                + " referenced with "
                                + key.size()
                                + " indices");
            }
            Ast.NumberArray cursor = values;
            for (int dimension = 0; dimension < key.size(); dimension++) {
                int position = domains.get(dimension).indexOf(key.get(dimension));
                if (position < 0) {
                    throw new IllegalStateException(
                            key.get(dimension)
                                    + " is not a value of "
                                    + domains.get(dimension).name);
                }
                if (cursor.isScalar() || position >= cursor.elements.size()) {
                    throw new IllegalStateException(
                            "table of " + specs + " has no entry for " + key);
                }
                cursor = cursor.elements.get(position);
            }
            if (!cursor.isScalar()) {
                throw new IllegalStateException(
                        "table of " + specs + " needs more indices than " + key);
            }
            return cursor.scalar;
        }

        @Override
        public Compiled compile(
                List<String> referenceValues, Context context, RateCompiler.Reads reads) {
            return new Compiled.Constant(at(referenceValues, context));
        }

        @Override
        public String toString() {
            return "table" + specs;
        }
    }

    /**
     * A formula over zero or more bound variables. A concern's default formula has none, as in
     * {@code lambda: #(beta*I/N)}. A scenario formula may have several: Model 3 binds k and p in
     * {@code lambda_pk: #(sum_ (i in species) beta_ki*I_ip/N_ip)}.
     */
    final class Formula implements ParameterValue {
        public final List<IndexSpec> specs;
        public final Ast.Expr expression;

        /**
         * The concern the formula belongs to (localization of unindexed names), or null for a
         * scenario formula.
         */
        public final Concern owner;

        public Formula(List<IndexSpec> specs, Ast.Expr expression, Concern owner) {
            this.specs = Collections.unmodifiableList(specs);
            this.expression = expression;
            this.owner = owner;
        }

        @Override
        public double at(List<String> referenceValues, Context context) {
            List<String> key =
                    referenceValues.isEmpty()
                            ? Resolution.declaredValues(specs, context)
                            : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "formula indexed by "
                                + specs
                                + " referenced with "
                                + key.size()
                                + " indices");
            }
            return Evaluator.eval(expression, bound(key, context));
        }

        @Override
        public Compiled compile(
                List<String> referenceValues, Context context, RateCompiler.Reads reads) {
            List<String> key =
                    referenceValues.isEmpty()
                            ? Resolution.declaredValues(specs, context)
                            : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "formula indexed by "
                                + specs
                                + " referenced with "
                                + key.size()
                                + " indices");
            }
            return RateCompiler.compile(expression, bound(key, context), reads);
        }

        /** The context of the formula's body: its variables bound to the key, its owner. */
        private Context bound(List<String> key, Context context) {
            Map<String, String> variableValues = new HashMap<>(context.variableValues);
            for (int i = 0; i < specs.size(); i++) {
                variableValues.put(specs.get(i).variable, key.get(i));
            }
            return context.withVariableValues(variableValues).withOwner(owner);
        }

        @Override
        public String toString() {
            return "formula" + specs;
        }
    }

    /** Shared helper: the values of declared indices taken from the context. */
    final class Resolution {
        private Resolution() {}

        static List<String> declaredValues(List<IndexSpec> specs, Context context) {
            List<String> key = new ArrayList<>();
            for (IndexSpec spec : specs) {
                String value;
                if (spec.variable != null) {
                    value = context.variableValues.get(spec.variable);
                    if (value == null && context.current != null) {
                        value = context.current.get(spec.attribute);
                    }
                    if (value == null) {
                        throw new IllegalStateException(
                                "variable " + spec.variable + " is not bound");
                    }
                } else {
                    if (context.current == null) {
                        throw new IllegalStateException(
                                "index " + spec.attribute + " needs a compartment to be resolved");
                    }
                    value = context.current.get(spec.attribute);
                    if (value == null) {
                        throw new IllegalStateException(
                                "the model has no attribute " + spec.attribute);
                    }
                }
                key.add(value);
            }
            return key;
        }
    }
}
