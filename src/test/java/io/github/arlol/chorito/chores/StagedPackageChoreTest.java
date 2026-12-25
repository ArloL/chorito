package io.github.arlol.chorito.chores;

import static io.github.arlol.chorito.tools.GitHubActionsWorkflowFile.removeVersions;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.snakeyaml.engine.v2.nodes.Node;

import io.github.arlol.chorito.tools.ClassPathFiles;
import io.github.arlol.chorito.tools.FakeRandomGenerator;
import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.GitHubActionsWorkflowFile;
import io.github.arlol.chorito.tools.Template;
import io.github.arlol.chorito.tools.WorkflowJobs;
import io.github.arlol.chorito.tools.Yamls;

public class StagedPackageChoreTest {

	/** The workflow of myprojects-cleaner, without its other jobs. */
	private static final String JVM = read("staged-package-jvm-input.yaml");
	private static final String JVM_STAGED = read(
			"staged-package-jvm-output.yaml"
	);
	/** The workflow of newlinechecker, without its other jobs. */
	private static final String GRAAL = read("staged-package-graal-input.yaml");

	private static final String POM = """
			<project>
				<artifactId>example</artifactId>
				<packaging>jar</packaging>
				<build>
					<plugins>
						<plugin>
							<groupId>org.apache.maven.plugins</groupId>
							<artifactId>maven-source-plugin</artifactId>
							<executions>
								<execution>
									<goals>
										<goal>jar-no-fork</goal>
									</goals>
								</execution>
							</executions>
						</plugin>
						<plugin>
							<groupId>org.apache.maven.plugins</groupId>
							<artifactId>maven-javadoc-plugin</artifactId>
							<executions>
								<execution>
									<goals>
										<goal>jar</goal>
									</goals>
								</execution>
							</executions>
						</plugin>
					</plugins>
				</build>
			</project>
			""";

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	private static String read(String file) {
		return ClassPathFiles.readString("github-actions/" + file);
	}

	private Path workflow() {
		return extension.root().resolve(".github/workflows/main.yaml");
	}

	private String run(String workflow, String pom) {
		FilesSilent.writeString(workflow(), workflow);
		FilesSilent.writeString(extension.root().resolve("pom.xml"), pom);
		new StagedPackageChore().doit(extension.choreContext());
		return FilesSilent.readString(workflow());
	}

	private String runAllWorkflowChores() {
		var context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		new StagedPackageChore().doit(context.refresh());
		return FilesSilent.readString(workflow());
	}

	private static String job(GitHubActionsWorkflowFile workflow, String job) {
		return removeVersions(
				Yamls.asString(workflow.getJob(job).map(Node.class::cast))
		);
	}

	@Test
	void deployPublishesWhatLinuxStaged() throws Exception {
		String once = run(JVM, POM);

		assertThat(removeVersions(once)).isEqualTo(removeVersions(JVM_STAGED));
		assertThat(run(once, POM)).isEqualTo(once);
	}

	@Test
	void graalRepositoryGetsTheJobsOfTheTemplate() throws Exception {
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				"java graalvm-community-innovation-25.0.5.1\n"
		);
		FilesSilent.writeString(extension.root().resolve("mvnw"), "#!/bin/sh");
		FilesSilent.writeString(extension.root().resolve("pom.xml"), POM);
		FilesSilent.writeString(workflow(), GRAAL);

		String once = runAllWorkflowChores();

		var converted = new GitHubActionsWorkflowFile(once);
		var template = Template.mainWorkflow();
		for (String job : List.of(WorkflowJobs.LINUX, WorkflowJobs.DEPLOY)) {
			assertThat(job(converted, job)).isEqualTo(job(template, job));
		}
		assertThat(runAllWorkflowChores()).isEqualTo(once);
	}

	@Test
	void jvmRepositoryGetsTheTimeoutAndKeepsTheMavenSettings()
			throws Exception {
		FilesSilent.writeString(extension.root().resolve("mvnw"), "#!/bin/sh");
		FilesSilent.writeString(extension.root().resolve("pom.xml"), POM);
		FilesSilent.writeString(workflow(), JVM);

		String once = runAllWorkflowChores();

		assertThat(once.substring(once.indexOf("  deploy:"))).contains("""
				    timeout-minutes: 30
				    permissions:
				      packages: write
				    cache-mode: none
				""").doesNotContain("SKIP_GRAALVM_NATIVE_IMAGE_BUILD");
		assertThat(once).containsOnlyOnce("packages: write");
		Path settings = extension.root().resolve(".github/maven-settings.xml");
		FilesSilent.writeString(settings, "outdated");
		assertThat(runAllWorkflowChores()).isEqualTo(once);
		assertThat(settings).content().isEqualTo(Template.mavenSettings());
	}

	@Test
	void deployKeepsWhatIsItsOwn() throws Exception {
		String own = """
				    environment: packages
				    timeout-minutes: 7
				""";
		String extraStep = """
				    # tell someone
				    - name: Notify
				      run: echo published
				""";
		String published = "    - name: Make sure build did not change anything\n";

		assertThat(removeVersions(run(ownDeploy(JVM, own, extraStep), POM)))
				.isEqualTo(
						removeVersions(ownDeploy(JVM_STAGED, own, extraStep))
				)
				.contains(own, extraStep + published);
	}

	private static String ownDeploy(
			String workflow,
			String keys,
			String lastStep
	) {
		int deploy = workflow.indexOf("  deploy:");
		String job = workflow.substring(deploy)
				.replace("    permissions:\n", keys + "    permissions:\n")
				.replace("    - version\n", "    - version\n    - lint\n")
				.replace("    - name: Make", lastStep + "    - name: Make");
		return workflow.substring(0, deploy) + job;
	}

	@Test
	void newerPinsOfTheRepositoryAreUsed() throws Exception {
		String pin = "actions/download-artifact@abc123 # v99.0.0";

		assertThat(
				run(JVM.replaceAll("actions/download-artifact@.*", pin), POM)
						.split(pin, -1)
		).hasSize(3);
	}

	@Test
	void argumentsLinuxHasTooAreNoObstacle() throws Exception {
		String argument = "          -Drevision=\"${REVISION}\" \\\n";
		String own = argument + "          -Pown \\\n";

		assertThat(run(JVM.replace(argument, own), POM))
				.contains(own + "          -Dmaven.install.skip=true \\\n");
	}

	/** Each a way the jobs differ from the ones the template replaces. */
	@ParameterizedTest
	@CsvSource(quoteCharacter = '`', delimiter = ';', textBlock = """
			deploy;          --batch-mode \\;          --batch-mode -Pown \\
			deploy;        REVISION:;        OWN: 1 #
			deploy;          deploy;          deploy site
			deploy;github.event_name == 'push';github.ref == 'refs/heads/main'
			deploy;'push' }};'push' || github.event_name == 'schedule' }}
			deploy;    - linux;    - lint
			deploy;run: git diff --exit-code;run: ls target
			deploy;run: git diff --exit-code;run: ./mvnw site
			linux;needs: version;needs: lint
			linux;          verify;          package
			linux;actions/upload-artifact@;example/upload-artifact@
			linux;BUILD_TIMESTAMP:;TIMESTAMP:
			linux;BUILD_TIMESTAMP: $;BUILD_TIMESTAMP: 1$
			linux;    - name: Build with Maven;    - name: B\\n      if: false
			""")
	void otherJobsStay(String job, String text, String replacement)
			throws Exception {
		int start = JVM.indexOf("  " + job + ":");
		String changed = JVM.substring(0, start) + JVM.substring(start)
				.replaceFirst(
						Pattern.quote(text),
						Matcher.quoteReplacement(
								replacement.replace("\\n", "\n")
						)
				);
		assertThat(changed).isNotEqualTo(JVM);

		assertThat(run(changed, POM)).isEqualTo(changed);
	}

	@ParameterizedTest
	@ValueSource(
			strings = { "<packaging>jar</packaging>",
					"<goal>jar-no-fork</goal>", "<goal>jar</goal>" }
	)
	void otherPomsKeepTheirJobs(String required) throws Exception {
		String pom = POM.replace(
				required,
				required.contains("goal") ? ""
						: "<packaging>pom</packaging><modules/>"
		);

		assertThat(run(JVM, pom)).isEqualTo(JVM);
	}

}
