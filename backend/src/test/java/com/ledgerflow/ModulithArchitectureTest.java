package com.ledgerflow;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ModulithArchitectureTest {

    @Test
    void verifyModulithBoundaries() {
        ApplicationModules.of(LedgerflowApplication.class).verify();
    }

    @Test
    void restControllersOnlyInApiModule() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.ledgerflow");

        classes().that().areAnnotatedWith(RestController.class)
                .should().resideInAPackage("..api..")
                .check(classes);
    }

    @Test
    void ledgerDoesNotDependOnPaymentOrRefund() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.ledgerflow");

        noClasses().that().resideInAPackage("..ledger..")
                .should().dependOnClassesThat().resideInAnyPackage("..payment..", "..refund..")
                .check(classes);
    }
}
