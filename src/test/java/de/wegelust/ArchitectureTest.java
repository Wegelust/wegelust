package de.wegelust;

import com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** Each package is about one subject, so that it can be understood and changed without all others. */
@AnalyzeClasses(packages = "de.wegelust", importOptions = DoNotIncludeTests.class)
class ArchitectureTest {

	@ArchTest
	static final ArchRule packagesHaveNoCycles = slices().matching("de.wegelust.(*)..").should().beFreeOfCycles();

	@ArchTest
	static final ArchRule nothingDependsOnTheWeb = noClasses().that().resideOutsideOfPackage("de.wegelust.web..")
		.should().dependOnClassesThat().resideInAPackage("de.wegelust.web..");

	/** What is done with a file is not their concern. */
	@ArchTest
	static final ArchRule fileFormatsOnlyKnowTracks = noClasses().that().resideInAnyPackage("de.wegelust.gpx..", "de.wegelust.fit..")
		.should().dependOnClassesThat().resideOutsideOfPackages("de.wegelust.gpx..", "de.wegelust.fit..", "de.wegelust.track..",
			"de.wegelust.geo..", "java..", "javax.xml..", "org.jspecify..");
}
