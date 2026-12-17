package jKendrick.model;

/**
 * An expression compiled for a fixed compartment, concern, variable values and summed attributes
 * (c, J, rho and F of rule B.1): only the time and the state vary between evaluations. See the
 * class {@link RateCompiler}.
 */
@FunctionalInterface
public interface Compiled {
    double eval(double t, double[] state);

    /** A constant, so that the compiler can fold products of constants. */
    record Constant(double value) implements Compiled {
        @Override
        public double eval(double t, double[] state) {
            return value;
        }
    }
}
