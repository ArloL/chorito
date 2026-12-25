package io.github.arlol.chorito.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.nodes.Node;

/**
 * The templates chorito ships are symlinks to the workflows it runs on itself,
 * so every capability chorito adopts is one edit away from being handed to
 * every managed repository. That has happened twice -- release attestation and
 * a GraalVM toolchain pin -- and both times the correction was written after
 * the leak had shipped.
 * <p>
 * These assertions are the guard rail: whatever chorito grants itself next
 * fails here instead.
 */
public class TemplateTest {

	private static final List<Supplier<GitHubActionsWorkflowFile>> TEMPLATES = List
			.of(
					Template::mainWorkflow,
					Template::choresWorkflow,
					Template::checkActionsWorkflow,
					Template::checkRenovateWorkflow,
					Template::checkDependabotWorkflow,
					Template::codeQlAnalysisWorkflow
			);

	@Test
	public void noTemplateHandsOutChoritosOwnPermissions() {
		for (Supplier<GitHubActionsWorkflowFile> template : TEMPLATES) {
			assertThat(template.get().asString())
					.doesNotContain("attestations:", "id-token:");
		}
	}

	@Test
	public void mainTemplateHandsNoTokenToTheBuild() {
		String step = "Build with Maven";
		var own = new GitHubActionsWorkflowFile(
				ClassPathFiles.readString("github-settings/workflows/main.yaml")
		);
		var template = Template.mainWorkflow();

		for (String job : WorkflowJobs.PLATFORMS) {
			// Keeps the assertion below honest.
			assertThat(Yamls.asString(own.getStepByName(job, step)))
					.contains("GH_TOKEN");
			assertThat(Yamls.asString(template.getStepByName(job, step)))
					.contains("mvnw")
					.doesNotContain("GH_TOKEN", "NativeExecutableIT");
		}
	}

	@Test
	public void mainTemplateCachesNoSonarPlugin() {
		assertThat(Template.mainWorkflow().asString())
				.doesNotContain("sonar", "maven-cache");
		assertThat(Yamls.asString(Template.mavenCacheStep()))
				.doesNotContain("id:");
		// Keeps the assertions above honest.
		assertThat(Yamls.asString(Template.sonarPluginStep()))
				.contains("sonar:help");
	}

	@Test
	public void noTemplateUsesSetupJava() {
		for (Supplier<GitHubActionsWorkflowFile> template : TEMPLATES) {
			assertThat(template.get().asString())
					.doesNotContain("actions/setup-java");
		}
	}

	@Test
	public void miseStepIsPinnedAndUncached() {
		assertThat(Yamls.asString(Template.miseStep())).contains(
				"jdx/mise-action@",
				"cache: false",
				"MISE_VERSION",
				"# renovate: datasource=github-releases depName=jdx/mise"
		);
	}

	@Test
	public void mavenCacheStepCachesTheMavenRepository() {
		assertThat(Yamls.asString(Template.mavenCacheStep())).contains(
				"actions/cache@",
				"~/.m2/repository",
				GitHubActionsWorkflowFile.MAVEN_CACHE_KEY
		);
		assertThat(Template.mainWorkflow().savesMavenCache(WorkflowJobs.LINUX))
				.isTrue();
	}

	@Test
	public void deployRestoresNoCache() {
		assertThat(
				Template.mainWorkflow()
						.hasStepUsing(WorkflowJobs.DEPLOY, "actions/cache")
		).isFalse();
	}

	@Test
	public void codeQlRestoresTheMavenCacheOnlyForJava() {
		var analyze = Template.codeQlAnalysisWorkflow()
				.getStepUsing(WorkflowJobs.ANALYZE, "actions/cache/restore");
		assertThat(Yamls.asString(analyze))
				.contains("if: matrix.language == 'java-kotlin'");
	}

	@Test
	public void choritosOwnWorkflowStillCarriesWhatWasStripped() {
		// Without this the assertions above pass just as happily once chorito
		// stops attesting its releases, and the guard rail quietly stops
		// guarding anything.
		String own = ClassPathFiles
				.readString("github-settings/workflows/main.yaml");

		assertThat(own).contains("attestations: write", "id-token: write");
		assertThat(Template.attestReleaseAssetsStep()).isPresent();
	}

	@Test
	public void checkActionsTemplateNeedsNoCodeScanning() {
		var template = Template.checkActionsWorkflow();

		assertThat(template.hasJob(WorkflowJobs.DEBUG)).isFalse();
		assertThat(template.asString()).contains("--format github .")
				.doesNotContain("sarif", "security-events", "actions: read");
	}

	@Test
	public void choritosOwnCheckActionsStillUploadsSarif() {
		// Keeps the assertion above honest, and is the job a repository that
		// already uploads SARIF is handed.
		assertThat(
				Yamls.asString(Template.zizmorSarifJob().map(Node.class::cast))
		).contains("--format sarif", "upload-sarif", "security-events: write");
	}

	@Test
	public void generalisingLeavesThePermissionsAJobEarnsOnItsOwn() {
		assertThat(Template.mainWorkflow().asString())
				.contains("contents: write");
	}

}
