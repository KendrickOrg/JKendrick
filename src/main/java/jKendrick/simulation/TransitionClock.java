package jKendrick.simulation;

import jKendrick.model.GroundModel;

/**
 * The clock of one transition k in {@link NextReactionSolver}: Anderson's internal times P_k and
 * T_k, and the real time of the next firing, which follows from them.
 *
 * <p>The internal time runs at the speed of the propensity of the transition. It is brought up to
 * date only at an event that fires the transition or changes its propensity. At such an event, at
 * the real time t, the solver must do this, in this order:
 *
 * <ol>
 *   <li>call {@link #passFiring} on the clock that fires, and {@link #advanceTo} on the others,
 *       with the state before the event;
 *   <li>change the state;
 *   <li>call {@link #schedule} on all of them, with the state after the event. Until then, {@link
 *       #firingTime} is out of date.
 * </ol>
 */
final class TransitionClock {
    /**
     * What the clocks of a run have in common.
     *
     * @param model the ground model, which gives the propensities
     * @param end the end of the simulation: the quadrature looks for no firing after it
     * @param panelWidth largest width of the starting panels of the quadrature
     */
    record Setting(GroundModel model, double end, double panelWidth) {}

    private final Setting setting;

    /** The index k of the transition in {@link GroundModel#transitions()}. */
    private final int transition;

    /** Whether the propensity reads the time, and so changes between two events. */
    private final boolean readsTime;

    /** P_k, the internal time of the next firing. */
    private double internalFiringTime;

    /** T_k, the internal time reached at {@code lastUpdate}. */
    private double internalTime;

    /** The real time at which {@code internalTime} was last brought up to date. */
    private double lastUpdate;

    /** The real time of the next firing, or +infinity: see {@link #timeToFire}. */
    private double firingTime;

    /**
     * A clock started at the real time {@code start} in the given state, whose first firing is at
     * the internal time {@code firstInternalDelay}.
     */
    TransitionClock(
            Setting setting,
            int transition,
            boolean readsTime,
            double firstInternalDelay,
            double start,
            double[] state) {
        this.setting = setting;
        this.transition = transition;
        this.readsTime = readsTime;
        this.internalFiringTime = firstInternalDelay;
        this.lastUpdate = start;
        schedule(start, state);
    }

    int transition() {
        return transition;
    }

    double firingTime() {
        return firingTime;
    }

    /**
     * Brings the internal time up to date at t, the state being unchanged since the last update.
     */
    void advanceTo(double t, double[] state) {
        internalTime += integratedPropensity(lastUpdate, t, state);
        lastUpdate = t;
    }

    /** The transition fires: T_k reaches P_k, and P_k moves on by {@code nextInternalDelay}. */
    void passFiring(double nextInternalDelay) {
        internalTime = internalFiringTime;
        internalFiringTime += nextInternalDelay;
        lastUpdate = firingTime;
    }

    /** Computes the real time of the next firing, the state being fixed from t on. */
    void schedule(double t, double[] state) {
        firingTime = t + timeToFire(t, state);
    }

    /** The integral of the propensity over [t0, t1], the state being fixed. */
    private double integratedPropensity(double t0, double t1, double[] state) {
        if (!readsTime) {
            return propensity(t0, state) * (t1 - t0);
        }
        return Quadrature.integral(time -> propensity(time, state), t0, t1, setting.panelWidth());
    }

    /**
     * The delay after t at which the integrated propensity covers the internal time P_k - T_k still
     * to cover. It is +infinity when the propensity is zero or, for a rate that reads the time,
     * when the transition does not fire before the end of the simulation.
     */
    private double timeToFire(double t, double[] state) {
        double remainingInternalTime = internalFiringTime - internalTime;
        if (!readsTime) {
            double propensity = propensity(t, state);
            return propensity > 0 ? remainingInternalTime / propensity : Double.POSITIVE_INFINITY;
        }
        double reached =
                Quadrature.timeToReach(
                        time -> propensity(time, state),
                        t,
                        remainingInternalTime,
                        setting.end(),
                        setting.panelWidth());
        return reached - t;
    }

    private double propensity(double t, double[] state) {
        return StochasticSolver.propensity(setting.model(), transition, t, state);
    }
}
