package jKendrick.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The value of a parameter in a ground model: a function of the compartment, of the state, of the
 * time and of the bound variables. It makes a rate functional, in the sense of stochastic automata
 * networks, when it depends on the state of another concern. It is given either as a constant, as a
 * table indexed by attributes ({@code mu_species: #(...)}) or by bound variables ({@code beta_ki:
 * #(...)}), or as a formula ({@code lambda_pk: #(sum_ ...)}).
 */
public sealed interface ParameterValue {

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

    /**
     * How one declared index is resolved: by an attribute of the compartment or by a variable.
     *
     * @param variable null when the index is the attribute itself, e.g. {@code mu_species}
     */
    record IndexSpec(String attribute, String variable) {
        @Override
        public String toString() {
            return variable == null ? attribute : variable + " in " + attribute;
        }
    }

    // ------------------------------------------------------------------ implementations

    record Constant(double value) implements ParameterValue {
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
    record Table(List<IndexSpec> specs, List<Attribute> domains, NumberArray values)
            implements ParameterValue {
        public Table {
            if (specs.size() != domains.size()) {
                throw new IllegalArgumentException("specs/domains mismatch");
            }
            specs = List.copyOf(specs);
            domains = List.copyOf(domains);
        }

        @Override
        public double at(List<String> referenceValues, Context context) {
            List<String> key =
                    referenceValues.isEmpty() ? declaredValues(specs, context) : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "parameter indexed by %s referenced with %s indices"
                                .formatted(specs, key.size()));
            }
            NumberArray cursor = values;
            for (int dimension = 0; dimension < key.size(); dimension++) {
                int position = domains.get(dimension).indexOf(key.get(dimension));
                if (position < 0) {
                    throw new IllegalStateException(
                            "%s is not a value of %s"
                                    .formatted(key.get(dimension), domains.get(dimension).name()));
                }
                if (!(cursor instanceof NumberArray.Nested array)
                        || position >= array.elements().size()) {
                    throw new IllegalStateException(
                            "table of %s has no entry for %s".formatted(specs, key));
                }
                cursor = array.elements().get(position);
            }
            if (!(cursor instanceof NumberArray.Scalar scalar)) {
                throw new IllegalStateException(
                        "table of %s needs more indices than %s".formatted(specs, key));
            }
            return scalar.value();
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
     *
     * @param owner the concern the formula belongs to (localization of unindexed names), or null
     *     for a scenario formula
     */
    record Formula(List<IndexSpec> specs, Expression expression, Concern owner)
            implements ParameterValue {
        public Formula {
            specs = List.copyOf(specs);
        }

        @Override
        public double at(List<String> referenceValues, Context context) {
            List<String> key =
                    referenceValues.isEmpty() ? declaredValues(specs, context) : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "formula indexed by %s referenced with %s indices"
                                .formatted(specs, key.size()));
            }
            return Evaluator.eval(expression, bound(key, context));
        }

        @Override
        public Compiled compile(
                List<String> referenceValues, Context context, RateCompiler.Reads reads) {
            List<String> key =
                    referenceValues.isEmpty() ? declaredValues(specs, context) : referenceValues;
            if (key.size() != specs.size()) {
                throw new IllegalStateException(
                        "formula indexed by %s referenced with %s indices"
                                .formatted(specs, key.size()));
            }
            return RateCompiler.compile(expression, bound(key, context), reads);
        }

        /** The context of the formula's body: its variables bound to the key, its owner. */
        private Context bound(List<String> key, Context context) {
            Map<String, String> variableValues = new HashMap<>(context.variableValues());
            for (int i = 0; i < specs.size(); i++) {
                variableValues.put(specs.get(i).variable(), key.get(i));
            }
            return context.withVariableValues(variableValues).withOwner(owner);
        }

        @Override
        public String toString() {
            return "formula" + specs;
        }
    }

    /** The values of declared indices taken from the context. */
    private static List<String> declaredValues(List<IndexSpec> specs, Context context) {
        List<String> key = new ArrayList<>();
        for (IndexSpec spec : specs) {
            String value;
            if (spec.variable() != null) {
                value = context.variableValues().get(spec.variable());
                if (value == null && context.current() != null) {
                    value = context.current().get(spec.attribute());
                }
                if (value == null) {
                    throw new IllegalStateException(
                            "variable %s is not bound".formatted(spec.variable()));
                }
            } else {
                if (context.current() == null) {
                    throw new IllegalStateException(
                            "index %s needs a compartment to be resolved"
                                    .formatted(spec.attribute()));
                }
                value = context.current().get(spec.attribute());
                if (value == null) {
                    throw new IllegalStateException(
                            "the model has no attribute %s".formatted(spec.attribute()));
                }
            }
            key.add(value);
        }
        return key;
    }
}
