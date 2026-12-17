package jKendrick;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jKendrick.simulation.Argument;
import jKendrick.simulation.Experiment;
import jKendrick.simulation.RunSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The Dependency Rule (Martin, Clean Architecture, ch. 22): the dependencies of the source code
 * point inward. The meta-model ({@code model}) is at the center. The simulation runs its ground
 * models. The translation ({@code dsl.semantics}) reads the syntax tree and builds what it denotes:
 * a ground model and its run settings. The parser, the charts and the user interface are outside.
 *
 * <p>The rules list what each package may use, so that a new package is forbidden to the others
 * until it is listed. The entry point ({@code Kendrick}) connects the packages and may use them
 * all, except the user interface, which uses it.
 */
class DependencyRuleTest {
    private static final String JAVA = "java..";
    private static final String MODEL = "jKendrick.model..";
    private static final String SYNTAX_TREE = "jKendrick.dsl.ast..";
    private static final String PARSER = "jKendrick.dsl.parser..";
    private static final String GRAMMAR = "jKendrick.dsl.grammar..";
    private static final String TRANSLATION = "jKendrick.dsl.semantics..";
    private static final String SIMULATION = "jKendrick.simulation..";
    private static final String CHART = "jKendrick.chart..";
    private static final String USER_INTERFACE = "jKendrick.ui..";
    private static final String ENTRY_POINT = "jKendrick";

    private static JavaClasses classes;

    @BeforeAll
    static void importTheClasses() {
        classes =
                new ClassFileImporter()
                        .withImportOption(new ImportOption.DoNotIncludeTests())
                        .importPackages("jKendrick");
        // a class file version that ArchUnit cannot read would leave nothing to check
        assertTrue(classes.size() > 100, "only " + classes.size() + " classes imported");
    }

    @Test
    void theModelUsesNoOtherPackage() {
        assertUsesOnly(MODEL, resideInAnyPackage(MODEL, JAVA));
    }

    @Test
    void theSyntaxTreeUsesNoOtherPackage() {
        assertUsesOnly(SYNTAX_TREE, resideInAnyPackage(SYNTAX_TREE, JAVA));
    }

    @Test
    void theSimulationUsesOnlyTheModel() {
        assertUsesOnly(SIMULATION, resideInAnyPackage(SIMULATION, MODEL, JAVA));
    }

    @Test
    void theTranslationUsesOnlyTheSyntaxTreeTheModelAndTheRunSettings() {
        assertUsesOnly(
                TRANSLATION,
                resideInAnyPackage(TRANSLATION, SYNTAX_TREE, MODEL, JAVA)
                        .or(belongToAnyOf(Experiment.class, RunSettings.class, Argument.class)));
    }

    @Test
    void theParserUsesOnlyTheSyntaxTreeAndAntlr() {
        assertUsesOnly(
                PARSER, resideInAnyPackage(PARSER, GRAMMAR, SYNTAX_TREE, "org.antlr..", JAVA));
    }

    @Test
    void theChartsUseOnlyTheSimulationTheModelAndXChart() {
        assertUsesOnly(
                CHART, resideInAnyPackage(CHART, SIMULATION, MODEL, "org.knowm.xchart..", JAVA));
    }

    @Test
    void nothingUsesTheUserInterface() {
        noClasses()
                .that()
                .resideOutsideOfPackage(USER_INTERFACE)
                .should()
                .dependOnClassesThat()
                .resideInAPackage(USER_INTERFACE)
                .check(classes);
    }

    @Test
    void everyClassIsInAPackageThatTheRulesPlace() {
        classes()
                .should()
                .resideInAnyPackage(
                        MODEL,
                        SYNTAX_TREE,
                        PARSER,
                        GRAMMAR,
                        TRANSLATION,
                        SIMULATION,
                        CHART,
                        USER_INTERFACE,
                        ENTRY_POINT)
                .check(classes);
    }

    private static void assertUsesOnly(
            String packageIdentifier, DescribedPredicate<JavaClass> allowed) {
        classes()
                .that()
                .resideInAPackage(packageIdentifier)
                .should()
                .onlyDependOnClassesThat(allowed)
                .check(classes);
    }

    @Test
    void onlyTheParserUsesAntlr() {
        noClasses()
                .that()
                .resideOutsideOfPackages(PARSER, GRAMMAR)
                .should()
                .dependOnClassesThat()
                .resideInAPackage("org.antlr..")
                .check(classes);
    }

    @Test
    void onlyTheChartsTheUserInterfaceAndTheEntryPointDraw() {
        noClasses()
                .that()
                .resideOutsideOfPackages(CHART, USER_INTERFACE, ENTRY_POINT)
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.knowm.xchart..", "java.awt..", "javax.swing..")
                .check(classes);
    }
}
