package com.teleprompter;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "com.teleprompter", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureBoundaryTest {

    @ArchTest
    static final ArchRule interactionShouldNotDependOnOtherBusinessPackages =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.interaction..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(not(resideInAPackage("com.teleprompter.interaction.."))));

    @ArchTest
    static final ArchRule sellingPointShouldOnlyDependOnInteraction =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.sellingpoint..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(
                                            not(
                                                    resideInAnyPackage(
                                                            "com.teleprompter.sellingpoint..",
                                                            "com.teleprompter.interaction.."))));

    @ArchTest
    static final ArchRule stageShouldOnlyDependOnInteraction =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.stage..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(
                                            not(
                                                    resideInAnyPackage(
                                                            "com.teleprompter.stage..",
                                                            "com.teleprompter.interaction.."))));

    @ArchTest
    static final ArchRule decisionShouldNotDependOnOtherBusinessPackages =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.decision..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(not(resideInAPackage("com.teleprompter.decision.."))));

    @ArchTest
    static final ArchRule promptGenShouldOnlyDependOnDecision =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.promptgen..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(
                                            not(
                                                    resideInAnyPackage(
                                                            "com.teleprompter.promptgen..",
                                                            "com.teleprompter.decision.."))));

    @ArchTest
    static final ArchRule complianceShouldNotDependOnOtherBusinessPackages =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.compliance..")
                    .should()
                    .dependOnClassesThat(
                            resideInAPackage("com.teleprompter..")
                                    .and(not(resideInAPackage("com.teleprompter.compliance.."))));

    @ArchTest
    static final ArchRule businessPackagesShouldNotDependOnPersistenceOrPipeline =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "com.teleprompter.interaction..",
                            "com.teleprompter.sellingpoint..",
                            "com.teleprompter.stage..",
                            "com.teleprompter.decision..",
                            "com.teleprompter.promptgen..",
                            "com.teleprompter.compliance..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.teleprompter.persistence..", "com.teleprompter.pipeline..");

    @ArchTest
    static final ArchRule persistenceShouldNotDependOnPipeline =
            noClasses()
                    .that()
                    .resideInAPackage("com.teleprompter.persistence..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.teleprompter.pipeline..");

    @ArchTest
    static final ArchRule businessPackagesShouldBeFreeOfCycles =
            slices().matching("com.teleprompter.(*)..").should().beFreeOfCycles();
}
