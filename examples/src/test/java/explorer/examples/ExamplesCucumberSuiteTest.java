package explorer.examples;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Standard CI JUnit 5 runner executing all untouched {@code .feature} files in
 * {@code src/test/resources/features/} with zero Explorer involvement
 * ({@code ExplorerContext.current().isActive() == false}, {@code isTeardownEnabled() == true}).
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "explorer.examples.steps")
public class ExamplesCucumberSuiteTest {}
