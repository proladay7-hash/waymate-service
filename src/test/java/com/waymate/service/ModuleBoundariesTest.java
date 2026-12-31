package com.waymate.service;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every package below com.waymate.service is a module, and could become a service of its own as long as these
 * rules hold. A new dependency is a decision: add it to the list below only if there is no other way.
 */
class ModuleBoundariesTest {

	private static final String ROOT = "com.waymate.service.";

	/** Which modules a module may use. All of them may use "common" and, to know who is signed in, "identity". */
	private static final Map<String, Set<String>> ALLOWED = Map.of(
		"agent", Set.of("premium"),
		"chat", Set.of("agent", "media", "notification"),
		"garage", Set.of("premium"),
		"map", Set.of("traffic"),
		"notification", Set.of("outbox"),
		"premium", Set.of("notification"),
		"social", Set.of("media", "notification"),
		"sos", Set.of("chat", "garage", "notification"),
		"traffic", Set.of("premium"));

	private static JavaClasses classes;

	@BeforeAll
	static void read() {
		classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.waymate.service");
	}

	private static String module(JavaClass type) {
		String name = type.getPackageName();
		return name.startsWith(ROOT) ? name.substring(ROOT.length()).split("\\.")[0] : "";
	}

	@Test
	@DisplayName("modules only use the modules they are allowed to use")
	void dependencies() {
		Map<String, Set<String>> unexpected = new TreeMap<>();
		classes.forEach(type -> type.getDirectDependenciesFromSelf().forEach(dependency -> {
			String from = module(type);
			String to = module(dependency.getTargetClass().getBaseComponentType());
			boolean shared = to.equals("common") || (to.equals("identity") && !List.of("common", "outbox", "notification").contains(from));
			if (!from.isEmpty() && !to.isEmpty() && !from.equals(to) && !shared && !ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
				unexpected.computeIfAbsent(from + " -> " + to, key -> new TreeSet<>()).add(type.getSimpleName() + " uses " + dependency.getTargetClass().getSimpleName());
			}
		}));
		assertEquals(Map.of(), unexpected);
	}

	@Test
	@DisplayName("no two modules depend on each other, not even through others")
	void noCycles() {
		slices().matching(ROOT + "(*)..").should().beFreeOfCycles().check(classes);
	}

	@Test
	@DisplayName("a module never reads the tables of another one")
	void repositoriesArePrivate() {
		Set<String> violations = new TreeSet<>();
		classes.forEach(type -> type.getDirectDependenciesFromSelf().stream()
			.map(dependency -> dependency.getTargetClass())
			.filter(target -> target.getSimpleName().endsWith("Repository") && !module(target).isEmpty() && !module(target).equals(module(type)))
			.forEach(target -> violations.add(type.getName() + " uses " + target.getSimpleName())));
		assertEquals(Set.of(), violations);
	}
}
