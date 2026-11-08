package com.liverpool.pedidos.pedido.arquitectura;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Las tres reglas duras de docs/architecture/11--ESTRATEGIA-PRUEBAS.md, corriendo
 * con el build: el dominio no depende del framework, los adaptadores no entran al
 * núcleo y no hay ciclos entre capas.
 */
@AnalyzeClasses(packages = "com.liverpool.pedidos.pedido")
class ArquitecturaTest {

    @ArchTest
    static final ArchRule elDominioNoDependeDeSpringNiDeMongoNiDePubSub = noClasses()
            .that().resideInAPackage("..pedido.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..",
                    "com.mongodb..",
                    "org.bson..",
                    "com.google.cloud..",
                    "com.google.pubsub..",
                    "io.grpc..")
            .because("el núcleo es Java puro según ADR-002");

    @ArchTest
    static final ArchRule elNucleoNoImportaAdaptadores = noClasses()
            .that().resideInAnyPackage("..pedido.domain..", "..pedido.application..")
            .should().dependOnClassesThat().resideInAPackage("..pedido.adapter..")
            .because("los adaptadores dependen de los puertos, nunca al revés");

    @ArchTest
    static final ArchRule capasSinCiclos = slices()
            .matching("com.liverpool.pedidos.pedido.(*)..")
            .should().beFreeOfCycles();
}
