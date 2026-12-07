package explorer;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import explorer.api.Secret;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Day-1 ArchUnit suite enforcing FCIS purity, strict inward Hexagonal layering,
 * Glossary ubiquitous language, {@link Secret} confidentiality, and the Outward Humble Shell Guard.
 */
@AnalyzeClasses(packages = "explorer", importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureRulesTest {

    private static final Pattern AVOID_LINE =
            Pattern.compile("(?m)^(?:_Avoid_:|\\-\\s+\\*\\*Avoid:\\*\\*)\\s*(.+)$");
    private static final List<String> SENSITIVE_FIELD_TOKENS =
            List.of("secret", "password", "passwd", "apikey", "token", "ssn", "email");
    /**
     * Canonical public types whose names legitimately contain a Glossary Avoid token
     * in a non-synonym domain role (e.g. ExplorerLogBridge and LogLine belong to the
     * log-streaming subsystem, not synonyms for Artifact).
     */
    private static final Set<String> ALLOWED_GLOSSARY_EXCEPTIONS = Set.of("ExplorerLogBridge", "LogLine");
    private static final int HUMBLE_SHELL_MAX_CALLS_PER_METHOD = 25;

    // 1. FCIS Purity: explorer.core.. has zero I/O, zero clocks/random/process, zero logging, zero outer layers.
    @ArchTest
    static final ArchRule coreHasZeroForbiddenDependencies = noClasses()
            .that()
            .resideInAPackage("..core..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..shell..",
                    "..platform..",
                    "..web..",
                    "..cli..",
                    "..logback..",
                    "java.io..",
                    "java.net..",
                    "java.nio.channels..",
                    "java.nio.file..",
                    "java.util.logging..",
                    "org.slf4j..",
                    "com.sun.net.httpserver..",
                    "io.cucumber.core..",
                    "io.cucumber.plugin..",
                    "io.cucumber.junit..",
                    "io.cucumber.java..");

    @ArchTest
    static final ArchRule coreNeverCallsAmbientClocksOrEnvOrProcess = noClasses()
            .that()
            .resideInAPackage("..core..")
            .should()
            .callMethod(Instant.class, "now")
            .orShould()
            .callMethod(System.class, "currentTimeMillis")
            .orShould()
            .callMethod(System.class, "nanoTime")
            .orShould()
            .callMethod(System.class, "getenv")
            .orShould()
            .callMethod(System.class, "getenv", String.class)
            .orShould()
            .callMethod(Math.class, "random")
            .orShould()
            .callMethod(Runtime.class, "getRuntime")
            .orShould()
            .dependOnClassesThat()
            .areAssignableTo(ProcessBuilder.class);

    @ArchTest
    static final ArchRule coreFieldsAreImmutable = fields()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..core..")
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should()
            .beFinal();

    @ArchTest
    static final ArchRule coreMethodsAvoidOptionalParameters = noMethods()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..core..")
            .should()
            .haveRawParameterTypes(Optional.class);

    @ArchTest
    static final ArchRule coreMethodsDoNotDeclareCheckedExceptions = noMethods()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..core..")
            .should()
            .declareThrowableOfType(Exception.class);

    @ArchTest
    static final ArchRule coreSubdomainsAreFreeOfCycles = slices()
            .matching("..core.(*)..")
            .should()
            .beFreeOfCycles();

    // 2. Strict Inward Hexagonal Layering (core <- shell + shell.ports <- platform & web)
    @ArchTest
    static final ArchRule shellNeverDependsOnAdapters = noClasses()
            .that()
            .resideInAPackage("..shell..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..platform..", "..web..", "..cli..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule platformNeverDependsOnDrivingAdapters = noClasses()
            .that()
            .resideInAPackage("..platform..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..web..", "..cli..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule webNeverDependsOnPlatform = noClasses()
            .that()
            .resideInAPackage("..web..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("..platform..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule portMethodsHaveActiveShellCallers = methods()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..shell.ports..")
            .and()
            .arePublic()
            .should(new ArchCondition<>("be called by at least one class in ..shell..") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    boolean called = method.getCallsOfSelf().stream()
                            .anyMatch(call -> call.getOriginOwner().getPackageName().contains(".shell")
                                    && !call.getOriginOwner().getPackageName().contains(".shell.ports"));
                    if (!called) {
                        events.add(SimpleConditionEvent.violated(
                                method, method.getFullName() + " has no active caller in ..shell.."));
                    }
                }
            })
            .allowEmptyShould(true);

    // 3. Type-Level Confidentiality: Secret<T> guardrails
    @ArchTest
    static final ArchRule sensitiveCoreFieldsMustUseSecret = fields()
            .that()
            .areDeclaredInClassesThat()
            .resideInAPackage("..core..")
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should(new ArchCondition<JavaField>("wrap sensitive fields in Secret<T>") {
                @Override
                public void check(JavaField field, ConditionEvents events) {
                    if (field.getOwner().isEquivalentTo(Secret.class)) {
                        return;
                    }
                    String lower = field.getName().toLowerCase(Locale.ROOT);
                    boolean looksSensitive = SENSITIVE_FIELD_TOKENS.stream().anyMatch(lower::contains);
                    if (looksSensitive && !field.getRawType().isEquivalentTo(Secret.class)) {
                        events.add(SimpleConditionEvent.violated(
                                field,
                                field.getFullName() + " looks sensitive and must be wrapped in Secret<T>"));
                    }
                }
            });

    @ArchTest
    static final ArchRule coreNeverRevealsSecrets = noClasses()
            .that()
            .resideInAPackage("..core..")
            .and()
            .areNotAssignableTo(Secret.class)
            .should()
            .callMethod(Secret.class, "reveal");

    // 4. Ubiquitous Language: public type names must not use terms listed under Avoid in GLOSSARY.md
    @ArchTest
    static void publicTypesAvoidBannedGlossarySynonyms(JavaClasses analyzedClasses) throws IOException {
        Path glossaryPath = resolveGlossaryPath();
        Set<String> banned = loadBannedGlossaryTerms(glossaryPath);
        assertFalse(banned.isEmpty(), "Expected banned terms in GLOSSARY.md at " + glossaryPath);
        ArchRule rule = classes()
                .that()
                .arePublic()
                .should(new ArchCondition<>("not use banned GLOSSARY.md synonyms " + banned) {
                    @Override
                    public void check(JavaClass javaClass, ConditionEvents events) {
                        String simpleName = javaClass.getSimpleName();
                        if (ALLOWED_GLOSSARY_EXCEPTIONS.contains(simpleName)) {
                            return;
                        }
                        for (String term : banned) {
                            if (simpleName.contains(term)) {
                                events.add(SimpleConditionEvent.violated(
                                        javaClass,
                                        simpleName + " uses banned GLOSSARY.md synonym '" + term + "'"));
                            }
                        }
                    }
                });
        rule.check(analyzedClasses);
    }

    // 5. Outward Humble Shell Guard:
    // Ban mutable non-final domain fields and mutable collection fields in shell/ and web/,
    // and enforce a stricter method complexity ceiling on shell/ and web/.
    @ArchTest
    static final ArchRule shellAndWebAvoidMutableFields = fields()
            .that()
            .areDeclaredInClassesThat()
            .resideInAnyPackage("..shell..", "..web..")
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should()
            .beFinal()
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shellAndWebAvoidMutableCollectionState = fields()
            .that()
            .areDeclaredInClassesThat()
            .resideInAnyPackage("..shell..", "..web..")
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .and()
            .doNotHaveModifier(JavaModifier.STATIC)
            .should()
            .notHaveRawType(Map.class)
            .andShould()
            .notHaveRawType(Set.class)
            .andShould()
            .notHaveRawType(List.class)
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shellAndWebMethodsStayHumble = methods()
            .that()
            .areDeclaredInClassesThat()
            .resideInAnyPackage("..shell..", "..web..")
            .and()
            .doNotHaveModifier(JavaModifier.SYNTHETIC)
            .should(new ArchCondition<>("stay humble with at most " + HUMBLE_SHELL_MAX_CALLS_PER_METHOD + " calls") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    int callCount = method.getCallsFromSelf().size();
                    if (callCount > HUMBLE_SHELL_MAX_CALLS_PER_METHOD) {
                        events.add(SimpleConditionEvent.violated(
                                method,
                                method.getFullName()
                                        + " has "
                                        + callCount
                                        + " calls (max "
                                        + HUMBLE_SHELL_MAX_CALLS_PER_METHOD
                                        + "); push logic into explorer.core"));
                    }
                }
            })
            .allowEmptyShould(true);

    private static Path resolveGlossaryPath() {
        String configured = System.getProperty("explorer.glossary.path");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        Path direct = Path.of("GLOSSARY.md");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        return Path.of("../GLOSSARY.md");
    }

    private static Set<String> loadBannedGlossaryTerms(Path glossaryPath) throws IOException {
        if (!Files.isRegularFile(glossaryPath)) {
            return Set.of();
        }
        String content = Files.readString(glossaryPath, StandardCharsets.UTF_8);
        Set<String> banned = new HashSet<>();
        Matcher matcher = AVOID_LINE.matcher(content);
        while (matcher.find()) {
            for (String raw : matcher.group(1).split(",")) {
                String cleaned = raw.replace("`", "").trim();
                if (!cleaned.isEmpty() && !cleaned.startsWith("<")) {
                    banned.add(toPascalCase(cleaned));
                }
            }
        }
        return banned;
    }

    private static String toPascalCase(String phrase) {
        StringBuilder sb = new StringBuilder();
        for (String part : phrase.split("[\\s\\-]+")) {
            if (!part.isEmpty()) {
                sb.append(Character.toUpperCase(part.charAt(0)));
                sb.append(part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return sb.toString();
    }
}
