package jKendrick.dsl.semantics;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jKendrick.dsl.parser.KendrickParserFacade;
import jKendrick.model.Compartment;
import jKendrick.model.GroundModel;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The renaming clause of a composition: {@code model: 'Zone' renaming: #((1 z1) (2 z2))} composes a
 * concern under other names for some of the names it declares, so that two concerns written
 * independently, with the same values or the same parameter names, compose without editing either
 * (Appendix B.3 of the paper). The scenario uses the names after renaming.
 */
class RenamingTest {

    static final String INFECTION =
            """
            KModel Infection
                attribute: #(status in (S I));
                parameters: #(beta lambda mu);
                lambda: #(beta*I/N);
                transitions: #(S -- lambda --> I. Empty -- mu*N --> S. status -- mu --> Empty).
            """;

    static final String TAIL =
            "Simulation Sim solver: 'rungeKutta'; scenario: 'Sc'; from: 0; to: 1; step: 1.";

    static GroundModel built(String script) {
        return ModelBuilder.build(KendrickParserFacade.parse(script, "renaming.kendrick"))
                .groundModel();
    }

    static List<String> compartmentNames(GroundModel groundModel) {
        List<String> names = new ArrayList<>();
        for (Compartment compartment : groundModel.composed.compartments) {
            names.add(compartment.toString());
        }
        return names;
    }

    @Test
    void twoConcernsWithTheSameValuesComposeOnceOneIsRenamed() {
        String script =
                INFECTION
                        + """
                        KModel Age attribute: #(age in (1 2)); inherited.
                        KModel Zone attribute: #(zone in (1 2)); inherited; parameters: #(rho);
                            topology: #(complete); transitionRate: #(rho).
                        Composition C model: 'Infection'; model: 'Age';
                            model: 'Zone' renaming: #((1 z1) (2 z2)).
                        Scenario Sc on: 'C'; beta: 1; mu: 0; rho: 0.1; S_1_z1: 100; I_1_z1: 1.
                        """
                        + TAIL;
        GroundModel groundModel = built(script);
        List<String> names = compartmentNames(groundModel);
        assertEquals(8, names.size());
        assertTrue(names.contains("S_1_z1"), names.toString());
        assertTrue(names.contains("I_2_z2"), names.toString());
    }

    @Test
    void aRenamedParameterIsBoundUnderItsNewNameAndReadInTheConcernsExpressions() {
        String script =
                INFECTION
                        + """
                        KModel Vaccination attribute: #(vac in (unvaccinated vaccinated));
                            parameters: #(mu); transitions: #(unvaccinated -- mu --> vaccinated).
                        Composition C model: 'Infection';
                            model: 'Vaccination' renaming: #((mu birth)).
                        Scenario Sc on: 'C'; beta: 1; mu: 0.01; birth: 0.02;
                            S_unvaccinated: 100; I_unvaccinated: 1.
                        """
                        + TAIL;
        GroundModel groundModel = built(script);
        String parameters = groundModel.parameters.keySet().toString();
        assertTrue(groundModel.parameters.containsKey("birth"), parameters);
        assertTrue(groundModel.parameters.containsKey("mu"), parameters);
    }

    @Test
    void aRenamingReachesTheNamesUnderANegationACallAndASum() {
        String concern =
                """
                KModel Infection attribute: #(status in (S I)); parameters: #(beta gamma);
                    transitions: #(S -- (-(-beta))*exp(-I/N) + (sum_ (i in status) gamma) --> I).
                """;
        GroundModel original =
                built(
                        concern
                                + """
                                Composition C model: 'Infection'.
                                Scenario Sc on: 'C'; beta: 0.5; gamma: 0.25; S: 90; I: 10.
                                """);
        GroundModel renamed =
                built(
                        concern
                                + """
                                Composition C model: 'Infection'
                                    renaming: #((status state) (S X) (I Y) (beta b) (gamma c)).
                                Scenario Sc on: 'C'; b: 0.5; c: 0.25; X: 90; Y: 10.
                                """);
        // exp(-I/N) with I = 10 and N = 100; the sum counts gamma once for S and once for I
        double outflowOfS = (0.5 * Math.exp(-0.1) + 2 * 0.25) * 90;
        double[] state = {90, 10};
        assertArrayEquals(
                new double[] {-outflowOfS, outflowOfS}, original.derivatives(0, state), 1e-12);
        assertArrayEquals(original.derivatives(0, state), renamed.derivatives(0, state));
    }

    @Test
    void withoutTheRenamingTheSameValuesAreRejected() {
        String script =
                INFECTION
                        + """
                        KModel Age attribute: #(age in (1 2)); inherited.
                        KModel Zone attribute: #(zone in (1 2)); inherited.
                        Composition C model: 'Infection'; model: 'Age'; model: 'Zone'.
                        Scenario Sc on: 'C'; beta: 1; mu: 0; S_1_1: 100.
                        """
                        + TAIL;
        SemanticException e = assertThrows(SemanticException.class, () -> built(script));
        assertTrue(e.getMessage().contains("1"), e.getMessage());
    }

    @Test
    void renamingAnUndeclaredNameIsRejected() {
        String script =
                INFECTION
                        + """
                        KModel Zone attribute: #(zone in (1 2)); inherited.
                        Composition C model: 'Infection'; model: 'Zone' renaming: #((3 z3)).
                        Scenario Sc on: 'C'; beta: 1; mu: 0; S_1: 100.
                        """
                        + TAIL;
        SemanticException e = assertThrows(SemanticException.class, () -> built(script));
        assertTrue(e.getMessage().contains("declares no '3'"), e.getMessage());
    }

    @Test
    void aRenamingThatStillClashesIsRejected() {
        String script =
                INFECTION
                        + """
                        KModel Zone attribute: #(zone in (1 2)); inherited.
                        Composition C model: 'Infection'; model: 'Zone' renaming: #((1 S)).
                        Scenario Sc on: 'C'; beta: 1; mu: 0; S_2: 100.
                        """
                        + TAIL;
        SemanticException e = assertThrows(SemanticException.class, () -> built(script));
        assertTrue(e.getMessage().contains("S"), e.getMessage());
    }

    @Test
    void renamingToAReservedNameIsRejected() {
        String script =
                INFECTION
                        + """
                        KModel Zone attribute: #(zone in (a b)); inherited; parameters: #(rho);
                            topology: #(complete); transitionRate: #(rho).
                        Composition C model: 'Infection'; model: 'Zone' renaming: #((rho N)).
                        Scenario Sc on: 'C'; beta: 1; mu: 0; S_a: 100.
                        """
                        + TAIL;
        Exception e = assertThrows(Exception.class, () -> built(script));
        assertTrue(
                e instanceof SemanticException
                        || e instanceof KendrickParserFacade.KendrickSyntaxException,
                e.toString());
    }
}
