package com.aisupport.orchestration.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;

@AnalyzeClasses(packages = "com.aisupport.orchestration", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    @ArchTest
    static final ArchRule applicationAndDomainShouldNotDependOnInfrastructure =
            FreezingArchRule.freeze(
                    noClasses()
                            .that().resideInAnyPackage("..application..", "..domain..")
                            .should().dependOnClassesThat().resideInAnyPackage("..infrastructure.."));
}
