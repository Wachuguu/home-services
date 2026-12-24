package com.tasker;

import com.tasker.job.JobAccess;
import com.tasker.repository.JobRepository;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Rules that keep mistakes out of new code. */
@AnalyzeClasses(packages = "com.tasker", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule timeAlwaysComesFromTheClock = noClasses()
            .should().callMethod(Instant.class, "now")
            .orShould().callMethod(LocalDateTime.class, "now")
            .orShould().callConstructor(java.util.Date.class)
            .orShould().callMethod(System.class, "currentTimeMillis")
            .because("tests must be able to move the time: use the " + Clock.class.getSimpleName());

    @ArchTest
    static final ArchRule jobsAreOnlyOpenedThroughJobAccess = noClasses()
            .that().doNotHaveFullyQualifiedName(JobAccess.class.getName())
            .should().callMethodWhere(target(owner(assignableTo(JobRepository.class)))
                    .and(target(nameMatching("find(AndLock)?ById|findAll.*|getReferenceById|getById|getOne|findByStatus|delete.*"))))
            .because("a missing check would show or change someone else's job");

    @ArchTest
    static final ArchRule databaseEntitiesNeverLeaveTheServer = methods()
            .that().areDeclaredInClassesThat().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
            .should(new ArchCondition<JavaMethod>("not return database entities") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    method.getReturnType().getAllInvolvedRawTypes().stream()
                            .filter(type -> type.isAnnotatedWith(Entity.class))
                            .forEach(type -> events.add(SimpleConditionEvent.violated(method,
                                    method.getFullName() + " returns the entity " + type.getSimpleName())));
                }
            });
}
