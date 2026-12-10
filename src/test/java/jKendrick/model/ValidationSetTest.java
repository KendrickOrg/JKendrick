package jKendrick.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jKendrick.Kendrick;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * The validation set of the translation (Section 4.5 of the paper): the semantic cases that one
 * trajectory does not exercise, checked on the derivatives and on the event system (the transitions
 * of the composed model with their rates) at chosen states, against values computed by hand.
 */
class ValidationSetTest {

    static final double TOLERANCE = 1e-12;

    static String sir(String extra) {
        return "KModel SIR\n"
                + "    attribute: #(status in (S I R));\n"
                + "    parameters: #(beta gamma lambda);\n"
                + "    lambda: #(beta*I/N);\n"
                + "    transitions: #(S -- lambda --> I. I -- gamma --> R).\n"
                + extra
                + "Simulation Sim solver: 'rungeKutta'; scenario: 'Sc'; from: 0; to: 1; step: 1.\n";
    }

    /**
     * The compartment of the model with these attribute values (attribute, value, attribute,
     * value...).
     */
    static Compartment compartment(GroundModel groundModel, String... pairs) {
        Map<String, String> wanted = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            wanted.put(pairs[i], pairs[i + 1]);
        }
        for (Compartment c : groundModel.composed.compartments) {
            boolean match = true;
            for (Map.Entry<String, String> entry : wanted.entrySet()) {
                if (!entry.getValue().equals(c.get(entry.getKey()))) {
                    match = false;
                }
            }
            if (match) {
                return c;
            }
        }
        throw new IllegalArgumentException("no compartment " + wanted);
    }

    static double derivative(GroundModel groundModel, double[] state, String... pairs) {
        return groundModel
                .derivatives(0, state)[
                groundModel.composed.indexOf(compartment(groundModel, pairs))];
    }

    /** The transitions from one compartment to another with their rates in the state. */
    static List<Double> rates(
            GroundModel groundModel, double[] state, Compartment source, Compartment target) {
        List<Double> rates = new ArrayList<>();
        for (ComposedModel.Transition transition : groundModel.transitions()) {
            if (source.equals(transition.source) && target.equals(transition.target)) {
                rates.add(groundModel.rate(transition, 0, state));
            }
        }
        return rates;
    }

    @Test
    void aHeterogeneousRateGivesEachSpeciesItsOwnTransition() {
        GroundModel groundModel =
                Kendrick.load(
                        sir(
                                "KModel Species attribute: #(species in (humans birds)).\n"
                                    + "Composition C model: 'SIR'; model: 'Species'.\n"
                                    + "Scenario Sc on: 'C'; beta: 0; gamma_species: #(0.25 0.1);"
                                    + " S_species: #(100 100); I_species: #(10 20).\n"));
        double[] state = groundModel.initialState();
        // dR/dt = gamma_species * I_species: 0.25 * 10 and 0.1 * 20
        assertEquals(
                2.5, derivative(groundModel, state, "status", "R", "species", "humans"), TOLERANCE);
        assertEquals(
                2.0, derivative(groundModel, state, "status", "R", "species", "birds"), TOLERANCE);
        // one I -> R transition per species, with the species' rate
        assertEquals(
                List.of(0.25),
                rates(
                        groundModel,
                        state,
                        compartment(groundModel, "status", "I", "species", "humans"),
                        compartment(groundModel, "status", "R", "species", "humans")));
        assertEquals(
                List.of(0.1),
                rates(
                        groundModel,
                        state,
                        compartment(groundModel, "status", "I", "species", "birds"),
                        compartment(groundModel, "status", "R", "species", "birds")));
    }

    @Test
    void aFunctionalRateAcrossConcernsSumsOverTheOtherConcern() {
        GroundModel groundModel =
                Kendrick.load(
                        sir(
                                "KModel Species attribute: #(species in (humans birds)).\n"
                                    + "Composition C model: 'SIR'; model: 'Species'.\n"
                                    + "Scenario Sc on: 'C'; var: #((k in species) (i in species));"
                                    + " gamma: 0;\n"
                                    + "    beta_ki: #(#(0.5 0.1) #(0.2 0.3)); lambda_k: #(sum_ (i"
                                    + " in species) beta_ki*I_i/N_i);\n"
                                    + "    S_species: #(90 180); I_species: #(10 20).\n"));
        double[] state = groundModel.initialState();
        // lambda_humans = 0.5 * 10/100 + 0.1 * 20/200 = 0.06; lambda_birds = 0.2 * 10/100 +
        // 0.3 * 20/200 = 0.05
        assertEquals(
                -0.06 * 90,
                derivative(groundModel, state, "status", "S", "species", "humans"),
                TOLERANCE);
        assertEquals(
                -0.05 * 180,
                derivative(groundModel, state, "status", "S", "species", "birds"),
                TOLERANCE);
        List<Double> rates =
                rates(
                        groundModel,
                        state,
                        compartment(groundModel, "status", "S", "species", "humans"),
                        compartment(groundModel, "status", "I", "species", "humans"));
        assertEquals(1, rates.size());
        assertEquals(0.06, rates.get(0), TOLERANCE);
    }

    @Test
    void mixedInheritedAndAcquiredEntryStatesPlaceTheBirthsPerZoneAmongTheFree() {
        String si =
                "KModel SI\n"
                    + "    attribute: #(status in (S I));\n"
                    + "    parameters: #(beta mu);\n"
                    + "    transitions: #(S -- beta*I/N --> I. Empty -- mu*N --> S. status -- mu"
                    + " --> Empty).\n"
                    + "KModel Zone attribute: #(zone in (a b)).\n"
                    + "KModel Isolation attribute: #(isolation in (free isolated)); entry:"
                    + " #(free).\n"
                    + "Composition C model: 'SI'; model: 'Zone'; model: 'Isolation'.\n"
                    + "Scenario Sc on: 'C'; beta: 0.5; mu: 0.1; I: 0;\n"
                    + "    S_a_free: 80; S_a_isolated: 20; S_b_free: 40; S_b_isolated: 10.\n"
                    + "Simulation Sim solver: 'rungeKutta'; scenario: 'Sc'; from: 0; to: 1; step:"
                    + " 1.\n";
        GroundModel groundModel = Kendrick.load(si);
        double[] state = groundModel.initialState();
        // zone a: births mu * N_a = 10 enter S_a_free; deaths 8 among the free and 2
        // among the isolated
        assertEquals(
                10.0 - 8.0,
                derivative(groundModel, state, "status", "S", "zone", "a", "isolation", "free"),
                TOLERANCE);
        assertEquals(
                -2.0,
                derivative(groundModel, state, "status", "S", "zone", "a", "isolation", "isolated"),
                TOLERANCE);
        // zone b: births 5, deaths 4 and 1
        assertEquals(
                5.0 - 4.0,
                derivative(groundModel, state, "status", "S", "zone", "b", "isolation", "free"),
                TOLERANCE);
        assertEquals(
                -1.0,
                derivative(groundModel, state, "status", "S", "zone", "b", "isolation", "isolated"),
                TOLERANCE);
        // the population of each zone is conserved: births equal deaths
        double changeA = 0;
        double changeB = 0;
        double[] derivatives = groundModel.derivatives(0, state);
        for (Compartment c : groundModel.composed.compartments) {
            if (c.get("zone").equals("a")) {
                changeA += derivatives[groundModel.composed.indexOf(c)];
            } else {
                changeB += derivatives[groundModel.composed.indexOf(c)];
            }
        }
        assertEquals(0.0, changeA, TOLERANCE);
        assertEquals(0.0, changeB, TOLERANCE);
    }

    @Test
    void twoTransitionsBetweenTheSameCompartmentsStayTwoEventsWhoseRatesAdd() {
        String two =
                "KModel SI\n"
                    + "    attribute: #(status in (S I));\n"
                    + "    parameters: #(beta lambda iota);\n"
                    + "    lambda: #(beta*I/N);\n"
                    + "    transitions: #(S -- lambda --> I. S -- iota --> I).\n"
                    + "Composition C model: 'SI'.\n"
                    + "Scenario Sc on: 'C'; beta: 0.5; iota: 0.02; S: 90; I: 10.\n"
                    + "Simulation Sim solver: 'rungeKutta'; scenario: 'Sc'; from: 0; to: 1; step:"
                    + " 1.\n";
        GroundModel groundModel = Kendrick.load(two);
        double[] state = groundModel.initialState();
        // lambda = 0.5 * 10 / 100 = 0.05: two events S -> I, rates 0.05 and 0.02, dS/dt =
        // -(0.05 + 0.02) * 90
        assertEquals(
                List.of(0.05, 0.02),
                rates(
                        groundModel,
                        state,
                        compartment(groundModel, "status", "S"),
                        compartment(groundModel, "status", "I")));
        assertEquals(-0.07 * 90, derivative(groundModel, state, "status", "S"), TOLERANCE);
        assertEquals(0.07 * 90, derivative(groundModel, state, "status", "I"), TOLERANCE);
    }

    @Test
    void twoCoincidentTermsOfEquationsInFlowFormAreTwoEvents() {
        String two =
                "KModel SI\n"
                    + "    attribute: #(status in (S I));\n"
                    + "    parameters: #(beta lambda iota);\n"
                    + "    lambda: #(beta*I/N);\n"
                    + "    equations: #(S:t=0 - lambda*S - iota*S. I:t=lambda*S + iota*S).\n"
                    + "Composition C model: 'SI'.\n"
                    + "Scenario Sc on: 'C'; beta: 0.5; iota: 0.02; S: 90; I: 10.\n"
                    + "Simulation Sim solver: 'rungeKutta'; scenario: 'Sc'; from: 0; to: 1; step:"
                    + " 1.\n";
        GroundModel groundModel = Kendrick.load(two);
        double[] state = groundModel.initialState();
        assertEquals(
                List.of(0.05, 0.02),
                rates(
                        groundModel,
                        state,
                        compartment(groundModel, "status", "S"),
                        compartment(groundModel, "status", "I")));
        assertEquals(-0.07 * 90, derivative(groundModel, state, "status", "S"), TOLERANCE);
    }

    /**
     * The compartment's attribute values, in a fixed order of the attributes, as a key independent
     * of the model.
     */
    static String key(Compartment c, List<String> attributes) {
        StringBuilder sb = new StringBuilder();
        for (String attribute : attributes) {
            sb.append(attribute).append('=').append(c.get(attribute)).append(';');
        }
        return sb.toString();
    }

    @Test
    void theCompositionInTheOtherOrderIsTheSameModelUpToThePermutationOfTheCompartments() {
        String zones =
                "KModel Zones\n"
                        + "    attribute: #(zone in (a b));\n"
                        + "    parameters: #(rho);\n"
                        + "    transitions: #(a -- rho --> b. b -- 2*rho --> a).\n";
        String scenario =
                "Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; rho: 0.1; S_zone: #(80 40); I_zone:"
                        + " #(10 20); R: 0.\n";
        GroundModel groundModel1 =
                Kendrick.load(
                        sir(zones + "Composition C model: 'SIR'; model: 'Zones'.\n" + scenario));
        GroundModel groundModel2 =
                Kendrick.load(
                        sir(zones + "Composition C model: 'Zones'; model: 'SIR'.\n" + scenario));
        List<String> attributes = new ArrayList<>();
        for (Attribute attribute : groundModel1.composed.attributes) {
            attributes.add(attribute.name);
        }
        java.util.Collections.sort(attributes);
        // the compartments are a permutation of each other
        Map<String, Integer> index1 = new TreeMap<>();
        Map<String, Integer> index2 = new TreeMap<>();
        for (Compartment c : groundModel1.composed.compartments) {
            index1.put(key(c, attributes), groundModel1.composed.indexOf(c));
        }
        for (Compartment c : groundModel2.composed.compartments) {
            index2.put(key(c, attributes), groundModel2.composed.indexOf(c));
        }
        assertEquals(index1.keySet(), index2.keySet());
        assertEquals(6, index1.size());
        // a random admissible state, the same under the permutation
        Random random = new Random(5);
        double[] state1 = new double[6];
        double[] state2 = new double[6];
        for (String key : index1.keySet()) {
            double n = random.nextInt(200);
            state1[index1.get(key)] = n;
            state2[index2.get(key)] = n;
        }
        // the derivatives agree under the permutation
        double[] derivatives1 = groundModel1.derivatives(0, state1);
        double[] derivatives2 = groundModel2.derivatives(0, state2);
        for (String key : index1.keySet()) {
            assertEquals(
                    derivatives1[index1.get(key)], derivatives2[index2.get(key)], TOLERANCE, key);
        }
        // the event systems are equal as multisets of (source, target, rate)
        assertEquals(
                events(groundModel1, state1, attributes), events(groundModel2, state2, attributes));
        assertEquals(
                10,
                groundModel1
                        .transitions()
                        .size()); // 2 x 2 infection and recovery, 3 x 2 migrations
    }

    static Map<String, Integer> events(
            GroundModel groundModel, double[] state, List<String> attributes) {
        Map<String, Integer> counts = new TreeMap<>();
        for (ComposedModel.Transition transition : groundModel.transitions()) {
            String event =
                    key(transition.source, attributes)
                            + " -> "
                            + key(transition.target, attributes)
                            + " @ "
                            + Math.round(groundModel.rate(transition, 0, state) * 1e9);
            counts.merge(event, 1, Integer::sum);
        }
        return counts;
    }
}
