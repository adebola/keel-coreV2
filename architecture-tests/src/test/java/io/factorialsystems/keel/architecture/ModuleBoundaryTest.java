package io.factorialsystems.keel.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces the Keel module DAG and the api/internal boundary across the whole codebase. In a
 * modular monolith this test is load-bearing - it is the primary thing stopping the modules
 * congealing. A violation is a red build.
 */
@AnalyzeClasses(
    packages = "io.factorialsystems.keel",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleBoundaryTest {

  private static final String BASE = "io.factorialsystems.keel.";

  // 1. Dependency direction - the business-module DAG.
  //    account -> ledger ; transaction -> ledger, account, rails, compliance ;
  //    customer -> rails, compliance ; tenant is the control plane and may be
  //    accessed by NO data-plane module.
  @ArchTest
  static final ArchRule module_dependency_dag =
      layeredArchitecture()
          .consideringOnlyDependenciesInLayers()
          .layer("ledger")
          .definedBy(BASE + "ledger..")
          .layer("account")
          .definedBy(BASE + "account..")
          .layer("transaction")
          .definedBy(BASE + "transaction..")
          .layer("customer")
          .definedBy(BASE + "customer..")
          .layer("rails")
          .definedBy(BASE + "rails..")
          .layer("compliance")
          .definedBy(BASE + "compliance..")
          .layer("tenant")
          .definedBy(BASE + "tenant..")
          .whereLayer("transaction")
          .mayNotBeAccessedByAnyLayer()
          .whereLayer("customer")
          .mayNotBeAccessedByAnyLayer()
          .whereLayer("account")
          .mayOnlyBeAccessedByLayers("transaction")
          .whereLayer("ledger")
          .mayOnlyBeAccessedByLayers("account", "transaction")
          .whereLayer("rails")
          .mayOnlyBeAccessedByLayers("transaction", "customer")
          .whereLayer("compliance")
          .mayOnlyBeAccessedByLayers("transaction", "customer")
          .whereLayer("tenant")
          .mayNotBeAccessedByAnyLayer();

  // 2. api/internal privacy - even an allowed caller may only touch the published API.
  @ArchTest static final ArchRule ledger_internals = internalsArePrivate("ledger");
  @ArchTest static final ArchRule account_internals = internalsArePrivate("account");
  @ArchTest static final ArchRule transaction_internals = internalsArePrivate("transaction");
  @ArchTest static final ArchRule customer_internals = internalsArePrivate("customer");
  @ArchTest static final ArchRule rails_internals = internalsArePrivate("rails");
  @ArchTest static final ArchRule compliance_internals = internalsArePrivate("compliance");
  @ArchTest static final ArchRule tenant_internals = internalsArePrivate("tenant");

  // 3. No cycles between any module slices.
  @ArchTest
  static final ArchRule no_cycles = slices().matching(BASE + "(*)..").should().beFreeOfCycles();

  private static ArchRule internalsArePrivate(String module) {
    return noClasses()
        .that()
        .resideOutsideOfPackage(BASE + module + "..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(BASE + module + ".internal..")
        .as("module '" + module + "' internals must not be accessed from outside the module")
        .allowEmptyShould(true);
  }
}
