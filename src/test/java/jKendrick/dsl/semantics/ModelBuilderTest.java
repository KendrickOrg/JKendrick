package jKendrick.dsl.semantics;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.dsl.ast.Ast;
import jKendrick.dsl.parser.KendrickParserFacade;
import jKendrick.model.Compartment;
import jKendrick.model.ComposedModel;
import jKendrick.model.Concern;
import jKendrick.model.Evaluator;
import jKendrick.model.GroundModel;
import jKendrick.model.ParameterValue;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The meaning of the four models of the paper: state spaces, resolved values, transitions. */
class ModelBuilderTest {

    static GroundModel model(int number) throws IOException {
        String path = "/models/Model" + number + ".kendrick";
        try (InputStream stream = ModelBuilderTest.class.getResourceAsStream(path)) {
            return ModelBuilder.build(
                    KendrickParserFacade.parse(
                            new String(stream.readAllBytes(), StandardCharsets.UTF_8), path));
        }
    }

    static Compartment compartment(String... attributeValuePairs) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < attributeValuePairs.length; i += 2) {
            values.put(attributeValuePairs[i], attributeValuePairs[i + 1]);
        }
        return new Compartment(values);
    }

    @Test
    void stateSpacesAreTheProductsOfTheAttributes() throws IOException {
        assertEquals(4, model(1).composed.compartments.size());
        assertEquals(8, model(2).composed.compartments.size());
        assertEquals(120, model(3).composed.compartments.size());
        assertEquals(240, model(4).composed.compartments.size());
        // lexicographic order, concerns in composition order
        ComposedModel composed = model(3).composed;
        assertEquals("S_humans_1", composed.compartments.get(0).toString());
        assertEquals("S_humans_2", composed.compartments.get(1).toString());
        assertEquals("S_birds_1", composed.compartments.get(15).toString());
        assertEquals("E_humans_1", composed.compartments.get(30).toString());
    }

    @Test
    void initialCardinalitiesFollowTheSpreadingAndLastWinsRules() throws IOException {
        GroundModel groundModel = model(3);
        // S_species: #(75000 750000) spread over the 15 zones, then S_birds_1: 49900
        // and I_birds_1: 100
        assertEquals(
                5000.0,
                groundModel.initialCardinality(
                        compartment("status", "S", "species", "humans", "zone", "3")));
        assertEquals(
                50000.0,
                groundModel.initialCardinality(
                        compartment("status", "S", "species", "birds", "zone", "2")));
        assertEquals(
                49900.0,
                groundModel.initialCardinality(
                        compartment("status", "S", "species", "birds", "zone", "1")));
        assertEquals(
                100.0,
                groundModel.initialCardinality(
                        compartment("status", "I", "species", "birds", "zone", "1")));
        assertEquals(
                0.0,
                groundModel.initialCardinality(
                        compartment("status", "E", "species", "birds", "zone", "1")));
        double total = 0;
        for (double size : groundModel.initialState()) {
            total += size;
        }
        assertEquals(825000.0, total, 1e-9);
    }

    @Test
    void parametersAreResolvedFromTheCompartment() throws IOException {
        GroundModel groundModel = model(3);
        double[] state = groundModel.initialState();
        Compartment birds1 = compartment("status", "S", "species", "birds", "zone", "1");
        Compartment humans1 = compartment("status", "S", "species", "humans", "zone", "1");
        assertEquals(0.00137, groundModel.parameter("mu", birds1, 0, state), 1e-12);
        assertEquals(0.0000365, groundModel.parameter("mu", humans1, 0, state), 1e-12);
        assertEquals(0.1, groundModel.parameter("rho", birds1, 0, state), 1e-12);
        // lambda_pk = sum_i beta_ki * I_ip / N_ip, with only 100 infectious birds in zone 1
        assertEquals(0.5 * 100 / 50000, groundModel.parameter("lambda", birds1, 0, state), 1e-15);
        assertEquals(
                0.025 * 100 / 50000, groundModel.parameter("lambda", humans1, 0, state), 1e-15);
        assertEquals(
                0.0,
                groundModel.parameter(
                        "lambda",
                        compartment("status", "S", "species", "birds", "zone", "2"),
                        0,
                        state),
                1e-15);
        assertTrue(groundModel.parameters.get("beta") instanceof ParameterValue.Table);
        assertTrue(groundModel.parameters.get("lambda") instanceof ParameterValue.Formula);
    }

    @Test
    void model1UsesTheConcernsDefaultFormulaForLambda() throws IOException {
        GroundModel groundModel = model(1);
        double[] state = groundModel.initialState();
        assertEquals(
                0.5 * 100 / 50000,
                groundModel.parameter("lambda", compartment("status", "S"), 0, state),
                1e-15);
    }

    @Test
    void transitionsOfTheComposedAutomatonAreReplicatedOverTheOtherConcerns() throws IOException {
        GroundModel model3 = model(3);
        // the ring: 15 local transitions x 2 species x 4 statuses = 120; SEIRS read as flows: 9
        // local transitions (4 moves, 4 deaths, 1 birth) x 2 species x 15 zones = 270
        assertEquals(390, model3.transitions().size());
        GroundModel model4 = model(4);
        // ring: 15 x 2 x 4 x 2 isolation states = 240; isolation: 2 x 4 x 2 x 15 = 240;
        // SEIRS: 8 moves and deaths x 2 x 15 x 2 = 480, and the birth lands on the entry value
        // only: 1 x 2 x 15 = 30
        assertEquals(990, model4.transitions().size());
        for (ComposedModel.Transition transition : model4.transitions()) {
            if (transition.isBirth()) {
                assertEquals(
                        "free",
                        transition.target.get("isolation"),
                        "births land on the entry value");
            }
        }

        double[] state = model4.initialState();
        Compartment iFree =
                compartment("status", "I", "species", "birds", "zone", "1", "isolation", "free");
        Compartment rIsolated =
                compartment(
                        "status", "R", "species", "birds", "zone", "1", "isolation", "isolated");
        int seen = 0;
        for (ComposedModel.Transition transition : model4.transitions()) {
            if (transition.source == null) {
                continue; // births
            }
            if (transition.source.equals(iFree) && transition.concern.name.equals("Isolation")) {
                assertEquals("I_birds_1_isolated", transition.target.toString());
                assertEquals(0.2, model4.rate(transition, 0, state), 1e-12);
                seen++;
            }
            if (transition.source.equals(iFree)
                    && transition.concern.name.equals("MetaPopulation")) {
                assertEquals("I_birds_2_free", transition.target.toString());
                // rho_species_isolation for birds, free
                assertEquals(0.1, model4.rate(transition, 0, state), 1e-12);
                seen++;
            }
            if (transition.source.equals(rIsolated)
                    && transition.concern.name.equals("MetaPopulation")) {
                // no migration while isolated
                assertEquals(0.0, model4.rate(transition, 0, state), 1e-12);
                seen++;
            }
            if (transition.source.equals(rIsolated)
                    && transition.concern.name.equals("Isolation")) {
                assertEquals(1.0, model4.rate(transition, 0, state), 1e-12); // epsilon_status for R
                seen++;
            }
        }
        assertEquals(4, seen);
    }

    @Test
    void isolatedInfectiousAreExcludedFromTheForceOfInfection() throws IOException {
        GroundModel groundModel = model(4);
        double[] state = groundModel.initialState();
        Compartment sBirds1 =
                compartment("status", "S", "species", "birds", "zone", "1", "isolation", "free");
        assertEquals(0.5 * 100 / 50000, groundModel.parameter("lambda", sBirds1, 0, state), 1e-15);
        // move the 100 infectious birds into isolation: lambda drops to 0, N - I_isolated = 49900
        int free =
                groundModel.composed.indexOf(
                        compartment(
                                "status",
                                "I",
                                "species",
                                "birds",
                                "zone",
                                "1",
                                "isolation",
                                "free"));
        int isolated =
                groundModel.composed.indexOf(
                        compartment(
                                "status",
                                "I",
                                "species",
                                "birds",
                                "zone",
                                "1",
                                "isolation",
                                "isolated"));
        state[free] = 0;
        state[isolated] = 100;
        assertEquals(0.0, groundModel.parameter("lambda", sBirds1, 0, state), 1e-15);
    }

    @Test
    void derivativesConservePopulationAndMatchTheHandWrittenSEIRS() throws IOException {
        GroundModel groundModel = model(1);
        double[] state = groundModel.initialState(); // S=49900 E=0 I=100 R=0
        double[] derivatives = groundModel.derivatives(0, state);
        double mu = 0.00137;
        double beta = 0.5;
        double gamma = 0.233;
        double N = 50000;
        double lambda = beta * 100 / N;
        assertEquals(mu * N - lambda * 49900 - mu * 49900, derivatives[0], 1e-9);
        assertEquals(lambda * 49900, derivatives[1], 1e-9);
        assertEquals(-gamma * 100 - mu * 100, derivatives[2], 1e-9);
        assertEquals(gamma * 100, derivatives[3], 1e-9);
        assertEquals(0.0, derivatives[0] + derivatives[1] + derivatives[2] + derivatives[3], 1e-9);
    }

    @Test
    void equationsInFlowFormAreReadAsTransitions() throws IOException {
        Concern seirs = model(1).composed.concerns.get(0);
        assertTrue(seirs.hasEquations());
        assertTrue(!seirs.definedByOdesOnly());
        List<String> got = new ArrayList<>();
        for (Concern.LocalTransition transition : seirs.transitions) {
            got.add(transition + " @ " + FlowExtractor.text(transition.rate));
        }
        assertEquals(
                List.of(
                        "S --> E @ lambda",
                        "S --> outside @ mu",
                        "E --> I @ sigma",
                        "E --> outside @ mu",
                        "I --> R @ gamma",
                        "I --> outside @ mu",
                        "R --> outside @ mu",
                        "R --> S @ nu",
                        "outside --> S @ (mu*N)"),
                got);
    }

    @Test
    void theDerivedTransitionsGiveTheSameDerivativesAsTheEquations() throws IOException {
        GroundModel groundModel = model(3);
        double[] state = groundModel.initialState();
        for (int i = 0; i < state.length; i++) {
            state[i] += 7 * (i % 3); // a generic state
        }
        double[] viaTransitions = groundModel.derivatives(0, state);
        // the same model with the SEIRS equations kept as ODEs (no transitions):
        // evaluate them directly
        Concern seirs = groundModel.composed.concerns.get(0);
        Concern odeOnly =
                new Concern(
                        seirs.name,
                        seirs.attribute,
                        seirs.parameters,
                        seirs.parameterFormulas,
                        seirs.equations,
                        List.of());
        double[] viaEquations = new double[state.length];
        for (Compartment c : groundModel.composed.compartments) {
            viaEquations[groundModel.composed.indexOf(c)] +=
                    Evaluator.eval(
                            odeOnly.equations.get(c.get("status")),
                            groundModel.context(0, state, c, odeOnly));
        }
        for (ComposedModel.Transition transition : groundModel.transitions()) {
            if (transition.concern == seirs) {
                continue; // the ring's flows, added on both sides
            }
            double flow = groundModel.propensity(transition, 0, state);
            viaEquations[groundModel.composed.indexOf(transition.source)] -= flow;
            viaEquations[groundModel.composed.indexOf(transition.target)] += flow;
        }
        for (int i = 0; i < state.length; i++) {
            assertEquals(
                    viaEquations[i],
                    viaTransitions[i],
                    1e-9 * Math.max(1, Math.abs(viaEquations[i])));
        }
    }

    @Test
    void equationsNotInFlowFormKeepTheOdeReadingOnly() {
        // the outflow of S is not proportional to S
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta);
                    equations: #(S:t=0 - beta*I. I:t=beta*I).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; beta: 1; S: 10; I: 1.
                """;
        GroundModel groundModel = ModelBuilder.build(KendrickParserFacade.parse(script));
        assertTrue(groundModel.composed.concerns.get(0).definedByOdesOnly());
        assertEquals(0, groundModel.transitions().size());
        double[] derivatives = groundModel.derivatives(0, groundModel.initialState());
        assertEquals(-1.0, derivatives[0], 1e-12);
        assertEquals(1.0, derivatives[1], 1e-12);
        // the same term with the same sign in two equations makes the pairing ambiguous:
        // ODE reading only (+beta*S in I and in R)
        String ambiguous =
                """
                KModel A attribute: #(status in (S I R)); parameters: #(beta);
                    equations: #(S:t=0 - beta*S. I:t=beta*S. R:t=beta*S).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; beta: 1; S: 10; I: 1.
                """;
        GroundModel ambiguousModel = ModelBuilder.build(KendrickParserFacade.parse(ambiguous));
        assertTrue(ambiguousModel.composed.concerns.get(0).definedByOdesOnly());
        assertEquals(0, ambiguousModel.transitions().size());
        double[] ambiguousDerivatives =
                ambiguousModel.derivatives(0, ambiguousModel.initialState());
        assertEquals(-10.0, ambiguousDerivatives[0], 1e-12);
        assertEquals(10.0, ambiguousDerivatives[1], 1e-12);
        assertEquals(10.0, ambiguousDerivatives[2], 1e-12);
    }

    @Test
    void emptyDenotesTheOutsideInTheTransitionSyntax() {
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta mu);
                    transitions: #(S -- beta --> I. status -- mu --> Empty. Empty -- mu*N --> S).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; beta: 0.5; mu: 0.1; S: 90; I: 10.
                """;
        GroundModel groundModel = ModelBuilder.build(KendrickParserFacade.parse(script));
        assertEquals(4, groundModel.transitions().size()); // S->I, S->out, I->out, out->S
        double[] derivatives = groundModel.derivatives(0, groundModel.initialState());
        assertEquals(0.1 * 100 - 0.5 * 90 - 0.1 * 90, derivatives[0], 1e-9);
        assertEquals(0.5 * 90 - 0.1 * 10, derivatives[1], 1e-9);
    }

    @Test
    void inflowsLandOnTheEntryValueAndAreBornFromTheWholePopulation() throws IOException {
        String sir =
                """
                KModel SIR attribute: #(status in (S I R)); parameters: #(beta gamma mu);
                  transitions: #(Empty -- mu*N --> S. status -- mu --> Empty. \
                S -- beta*I/N --> I. I -- gamma --> R).
                """;
        String age =
                """
                KModel Age attribute: #(age in (young old)); parameters: #(a); %s \
                transitions: #(young -- a --> old).
                """;
        String rest =
                """
                Composition C model: 'SIR'; model: 'Age'.
                Scenario Sc on: 'C'; beta: 1; gamma: 0.1; mu: 0.01; a: 0.02; \
                S_age: #(60 30); I_age: #(5 5).
                """;
        // without entry, age is inherited: one birth per age class, proportional to its population
        GroundModel inherited =
                ModelBuilder.build(KendrickParserFacade.parse(sir + String.format(age, "") + rest));
        double[] state = inherited.initialState();
        double births = 0;
        for (ComposedModel.Transition transition : inherited.transitions()) {
            if (transition.isBirth()) {
                births += inherited.propensity(transition, 0, state);
                assertEquals(
                        0.01 * (transition.target.get("age").equals("young") ? 65 : 35),
                        inherited.propensity(transition, 0, state),
                        1e-12);
            }
        }
        assertEquals(0.01 * 100, births, 1e-12);
        // with entry: #(young), the whole inflow lands on the young, at the rate mu x
        // whole population
        GroundModel acquired =
                ModelBuilder.build(
                        KendrickParserFacade.parse(
                                sir + String.format(age, "entry: #(young);") + rest));
        int count = 0;
        for (ComposedModel.Transition transition : acquired.transitions()) {
            if (transition.isBirth()) {
                count++;
                assertEquals("S_young", transition.target.toString());
                assertEquals(
                        0.01 * 100,
                        acquired.propensity(transition, 0, acquired.initialState()),
                        1e-12);
            }
        }
        assertEquals(1, count);
        assertEquals(inherited.transitions().size() - 1, acquired.transitions().size());
        // the other transitions are unchanged: deaths from every compartment, infections per class
        assertArrayEquals(
                inherited.derivatives(0, state),
                plusBirthShift(acquired.derivatives(0, state), acquired, 0.01 * 35),
                1e-12);
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () ->
                                ModelBuilder.build(
                                        KendrickParserFacade.parse(
                                                sir
                                                        + String.format(age, "entry: #(newborn);")
                                                        + rest)));
        assertTrue(
                e.getMessage().contains("entry value newborn is not a value of age"),
                e.getMessage());
        e =
                assertThrows(
                        SemanticException.class,
                        () ->
                                ModelBuilder.build(
                                        KendrickParserFacade.parse(
                                                """
                                                KModel A entry: #(x); parameters: #(p).
                                                Composition C model: 'A'.
                                                Scenario Sc on: 'C'; p: 1.
                                                """)));
        assertTrue(e.getMessage().contains("entry without attribute"), e.getMessage());
    }

    /**
     * The derivatives of the inherited model equal those of the acquired one, except that the old
     * receive their own births.
     */
    private static double[] plusBirthShift(
            double[] derivatives, GroundModel groundModel, double oldBirths) {
        double[] shifted = derivatives.clone();
        shifted[groundModel.composed.indexOf(compartment("status", "S", "age", "young"))] -=
                oldBirths;
        shifted[groundModel.composed.indexOf(compartment("status", "S", "age", "old"))] +=
                oldBirths;
        return shifted;
    }

    @Test
    void topologiesDenoteTheirAdjacencyMatrices() throws IOException {
        String head =
                """
                KModel Z attribute: #(zone in (range 1 4)); parameters: #(rho); \
                transitionRate: #(rho); topology: #(%s).
                Composition C model: 'Z'.
                Scenario Sc on: 'C'; rho: 1.
                """;
        assertEquals(List.of("1>2", "2>3", "3>4", "4>1"), arcs(String.format(head, "ring oneWay")));
        assertEquals(
                List.of("1>2", "1>4", "2>1", "2>3", "3>2", "3>4", "4>1", "4>3"),
                arcs(String.format(head, "ring")));
        assertEquals(arcs(String.format(head, "ring")), arcs(String.format(head, "ring twoWay")));
        assertEquals(List.of("1>2", "2>3", "3>4"), arcs(String.format(head, "line oneWay")));
        assertEquals(
                List.of("1>2", "2>1", "2>3", "3>2", "3>4", "4>3"),
                arcs(String.format(head, "line")));
        assertEquals(12, arcs(String.format(head, "complete")).size());
        // the ring of Model 3 is the one the explicit matrix used to give
        assertEquals(
                15 * 8,
                model(3).transitions().stream()
                        .filter(transition -> transition.concern.name.equals("MetaPopulation"))
                        .count());
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () ->
                                ModelBuilder.build(
                                        KendrickParserFacade.parse(String.format(head, "torus"))));
        assertTrue(e.getMessage().contains("unknown topology 'torus'"), e.getMessage());
        e =
                assertThrows(
                        SemanticException.class,
                        () ->
                                ModelBuilder.build(
                                        KendrickParserFacade.parse(
                                                String.format(head, "ring backwards"))));
        assertTrue(e.getMessage().contains("oneWay or twoWay"), e.getMessage());
        String both =
                head.replace(
                        "topology: #(%s)",
                        "topology: #(ring); connectionMatrix:"
                                + " #(#(0 1 0 0) #(0 0 1 0) #(0 0 0 1) #(1 0 0 0))");
        e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(both)));
        assertTrue(e.getMessage().contains("exclusive"), e.getMessage());
    }

    private static List<String> arcs(String script) throws SemanticException {
        GroundModel groundModel = ModelBuilder.build(KendrickParserFacade.parse(script));
        List<String> arcs = new java.util.ArrayList<>();
        for (Concern.LocalTransition transition :
                groundModel.composed.concerns.get(0).transitions) {
            arcs.add(transition.source + ">" + transition.target);
        }
        java.util.Collections.sort(arcs);
        return arcs;
    }

    // ---- errors

    @Test
    void aConcernMayNotDependOnAnotherOne() {
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta); \
                transitions: #(S -- beta*humans --> I).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; beta: 1.
                """;
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(script)));
        assertTrue(e.getMessage().contains("humans"), e.getMessage());
    }

    @Test
    void arrayShapesMustMatchTheAttributes() {
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta); \
                transitions: #(S -- beta --> I).
                KModel B attribute: #(species in (h b)).
                Composition C model: 'A'; model: 'B'.
                Scenario Sc on: 'C'; beta_species: #(1 2 3).
                """;
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(script)));
        assertTrue(
                e.getMessage().contains("3 values given for the 2 values of species"),
                e.getMessage());
    }

    @Test
    void unknownTargetsAreReported() {
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta); \
                transitions: #(S -- beta --> I).
                Composition C model: 'A'.
                Scenario Sc on: 'C'; gamma: 1.
                """;
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(script)));
        assertTrue(
                e.getMessage().contains("'gamma' is neither a parameter nor a compartment"),
                e.getMessage());
    }

    @Test
    void theSameAttributeValueMayNotBelongToTwoConcerns() {
        String script =
                """
                KModel A attribute: #(status in (S I)).
                KModel B attribute: #(other in (I J)).
                Composition C model: 'A'; model: 'B'.
                Scenario Sc on: 'C'.
                """;
        assertThrows(
                SemanticException.class,
                () -> ModelBuilder.build(KendrickParserFacade.parse(script)));
    }

    @Test
    void semanticErrorsAreLocatedInTheScript() {
        // the backslash joins the first two lines of the block into line 1 of the script, where the
        // faulty transition starts at column 77; the faulty assignment is on line 4, column 22
        String script =
                """
                KModel A attribute: #(status in (S I)); parameters: #(beta); \
                transitions: #(S -- beta --> I).
                Composition C model: 'A'.
                Scenario Sc on: 'C';
                    beta: 1;         gamma: 1.
                """;
        SemanticException e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(script)));
        assertTrue(e.getMessage().endsWith("(line 4, column 22)"), e.getMessage());
        String bad =
                script.replace("S -- beta --> I", "S -- beta --> J").replace("gamma: 1", "beta: 2");
        e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(bad)));
        assertTrue(e.getMessage().contains("transition to J"), e.getMessage());
        assertTrue(e.getMessage().endsWith("(line 1, column 77)"), e.getMessage());
        // an error about the entity as a whole points at the entity
        String twice =
                script.replace(
                        "Composition C model: 'A'.",
                        """
                        KModel A attribute: #(x in (a b)).
                        Composition C model: 'A'.\
                        """);
        e =
                assertThrows(
                        SemanticException.class,
                        () -> ModelBuilder.build(KendrickParserFacade.parse(twice)));
        assertTrue(e.getMessage().endsWith("defined twice (line 2, column 1)"), e.getMessage());
    }

    @Test
    void scriptShapeIsChecked() {
        List<String> bad =
                List.of(
                        // no composition
                        """
                        KModel A attribute: #(status in (S I)).
                        Scenario Sc on: 'C'.
                        """,
                        // no scenario
                        """
                        KModel A attribute: #(status in (S I)).
                        Composition C model: 'A'.
                        """,
                        // the composition names an undefined concern
                        """
                        KModel A attribute: #(status in (S I)).
                        Composition C model: 'X'.
                        Scenario Sc on: 'C'.
                        """);
        for (String script : bad) {
            assertThrows(
                    SemanticException.class,
                    () -> ModelBuilder.build(KendrickParserFacade.parse(script)),
                    script);
        }
        Ast.Script ok =
                KendrickParserFacade.parse(
                        """
                        KModel A attribute: #(status in (S I)).
                        Composition C model: 'A'.
                        Scenario Sc on: 'C'.
                        """);
        assertEquals(2, ModelBuilder.build(ok).dimension());
    }
}
