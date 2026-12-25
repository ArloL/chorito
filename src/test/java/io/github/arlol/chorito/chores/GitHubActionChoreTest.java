package io.github.arlol.chorito.chores;

import static io.github.arlol.chorito.tools.GitHubActionsWorkflowFile.removeVersions;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.snakeyaml.engine.v2.nodes.Node;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.ClassPathFiles;
import io.github.arlol.chorito.tools.FakeRandomGenerator;
import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.GitHubActionsWorkflowFile;
import io.github.arlol.chorito.tools.Template;
import io.github.arlol.chorito.tools.WorkflowJobs;
import io.github.arlol.chorito.tools.Yamls;

public class GitHubActionChoreTest {

	private static final String INPUT_ADOPT = """
			jobs:
			  linux:
			    runs-on: ubuntu-latest
			    steps:
			    - uses: actions/setup-java@v3.5.1
			      with:
			        distribution: adopt
			""";
	private static final String EXPECTED_ADOPT = """
			jobs:
			  linux:
			    runs-on: ubuntu-latest
			    steps:
			    - uses: actions/setup-java@v3.5.1
			      with:
			        distribution: temurin
			""";

	private static final String GRAAL_TOOL_VERSIONS = "java graalvm-community-innovation-25.0.5.0.3\n";
	private static final String TEMURIN_TOOL_VERSIONS = "java temurin-25.0.5+8.0.LTS\n";
	private static final String DEPLOY_WITH_ALT_DEPLOYMENT_REPOSITORY = """
			jobs:
			  deploy:
			    runs-on: ubuntu-latest
			    steps:
			    - name: Publish
			      run: |
			        ./mvnw \\
			          --batch-mode \\
			          -DaltDeploymentRepository="github::https://maven.pkg.github.com/${GITHUB_REPOSITORY}" \\
			          deploy
			""";

	private static final String SETUP_MAVEN_WRAPPER = "uses: ArloL/setup-maven-wrapper@";
	private static final String GRAAL_MAIN_WORKFLOW = """
			jobs:
			  version:
			    runs-on: ubuntu-latest
			    steps:
			    - run: echo version
			  linux:
			    needs: version
			    runs-on: ubuntu-latest
			    steps:
			    - name: Build
			      run: ./mvnw verify
			  release:
			    runs-on: ubuntu-latest
			    steps:
			    - uses: actions/download-artifact@abc # v8.0.1
			""";

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	@Test
	public void testWithNothing() {
		new GitHubActionChore().doit(extension.choreContext());

		assertThat(extension.relativePaths()).isEmpty();
	}

	@Test
	public void testEmptyWorkflowFile() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.touch(workflow);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEmpty();
	}

	@Test
	public void testBasicWorkflowFile() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");

		FilesSilent.writeString(workflow, """
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    steps:
				    - run: whoami
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    steps:
				    - run: whoami
				""");
	}

	@Test
	public void testReusableWorkflowJobKeepsNoSteps() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");

		FilesSilent.writeString(workflow, """
				jobs:
				  call:
				    uses: ./.github/workflows/reusable.yaml
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  call:
				    uses: ./.github/workflows/reusable.yaml
				""");
	}

	@Test
	public void testAdoptTemurinMigration() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, INPUT_ADOPT);

		new GitHubActionChore().migrateJavaDistributionFromAdoptToTemurin(
				extension.choreContext()
		);

		assertThat(workflow).content().isEqualTo(EXPECTED_ADOPT);
	}

	@Test
	void choresWorkflowKeepsTheTopLevelKeysTheTemplateLacks() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/chores.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  workflow_dispatch:
				permissions: {}
				concurrency: chores

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				  chores:
				    runs-on: ubuntu-latest
				""");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().contains("""
				concurrency: chores

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				""");
	}

	@Test
	public void testChoresSetSchedule53445() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/chores.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  schedule:
				  - cron: '5 3 4 4 *'
				""");

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().startsWith("""
				name: Chores

				on:
				  workflow_dispatch:
				  repository_dispatch:
				    types:
				    - chores
				  schedule:
				  - cron: "5 3 4 4 *"
				""");
	}

	@Test
	public void testChoresSetSchedule26155() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/chores.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  schedule:
				  - cron: '26 15 * * 5'
				""");

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().doesNotStartWith("""
				name: Chores

				on:
				  workflow_dispatch:
				  repository_dispatch:
				    types:
				    - chores
				  schedule:
				  - cron: '26 15 * * 5'
				""");
	}

	@Test
	public void testCodeQlSetSchedule4203() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/codeql-analysis.yaml");
		String input = """
				on:
				  schedule:
				    - cron: '4 20 * * 3'
				""";
		FilesSilent.writeString(workflow, input);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo("""
				on:
				  schedule:
				  - cron: "1 3 1 * *"
				permissions: {}
				""");
	}

	@Test
	public void testMainSchedulDuplicated() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		String input = """
				on:
				  schedule:
				  - cron: '17 4 5 * *'
				""";
		FilesSilent.writeString(workflow, input);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo("""
				on:
				  schedule:
				  - cron: "1 3 1 * *"
				permissions: {}
				""");
	}

	@Test
	public void testMainScheduleAlreadyReplaced() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		String input = """
				on:
				  schedule:
				  - cron: '5 5 5 * *'
				""";
		FilesSilent.writeString(workflow, input);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo("""
				on:
				  schedule:
				  - cron: "5 5 5 * *"
				permissions: {}
				""");
	}

	@Test
	public void testUpxRemoval() {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path pom = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				pom,
				ClassPathFiles
						.readString("github-actions/upx-removal-input.yaml")
		);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().updateGraalSteps(context);

		String expected = ClassPathFiles
				.readString("github-actions/upx-removal-output.yaml");
		assertThat(removeVersions(FilesSilent.readString(pom)))
				.isEqualTo(removeVersions(expected));
	}

	/** chorito's own workflow, which passes a token to its builds. */
	@Test
	public void platformJobsKeepTheTokenOfTheBuild() {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		FilesSilent.writeString(extension.root().resolve("mvnw"), "");
		FilesSilent.writeString(extension.root().resolve("pom.xml"), "");
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		String own = ClassPathFiles
				.readString("github-settings/workflows/main.yaml");
		FilesSilent.writeString(workflow, own);
		FilesSilent.writeString(
				extension.root().resolve(".github/workflows/sonarcloud.yaml"),
				ClassPathFiles
						.readString("github-settings/workflows/sonarcloud.yaml")
		);
		ChoreContext context = extension.choreContext();

		new GitHubActionChore().updateGraalSteps(context);
		new NativeReleaseChore().doit(context);

		assertThat(own).contains("GH_TOKEN: ${{ github.token }}");
		assertThat(workflow).content().isEqualTo(own);
	}

	@Test
	public void testNoEmptyLines() {
		Path pom = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				pom,
				ClassPathFiles
						.readString("github-actions/no-empty-lines-input.yaml")
		);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		String expected = ClassPathFiles
				.readString("github-actions/no-empty-lines-output.yaml");
		assertThat(pom).content().isEqualTo(expected);
	}

	@Test
	public void testPermissionUpdate() {
		Path pom = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				pom,
				ClassPathFiles
						.readString("github-actions/permission-input.yaml")
		);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().updatePermissions(context);

		String expected = ClassPathFiles
				.readString("github-actions/permission-expected.yaml");
		assertThat(pom).content().isEqualTo(expected);
	}

	@Test
	public void testCodeQlRemovalOfSpecificVersions() {
		Path workflow = extension.root()
				.resolve(".github/workflows/codeql-analysis.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  analyze:
				    steps:
				    - uses: github/codeql-action/init@v3.24.4
				    - uses: github/codeql-action/autobuild@v3.24.5
				    - uses: github/codeql-action/analyze@v3.25.6
				""");

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  analyze:
				    steps:
				    - uses: github/codeql-action/init@v3
				    - uses: github/codeql-action/autobuild@v3
				    - uses: github/codeql-action/analyze@v3
				""");
	}

	@Test
	void choresWorkflowShouldNotUpdateVersions() throws Exception {
		String outdatedChoresWorkflow = ClassPathFiles
				.readString("github-actions/outdated-chores-workflow.yaml");
		Path workflow = extension.root()
				.resolve(".github/workflows/chores.yaml");
		FilesSilent.writeString(workflow, outdatedChoresWorkflow);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		assertThat(workflow).content().isEqualTo(outdatedChoresWorkflow);
	}

	@Test
	void shouldNotUpdateVersions() throws Exception {
		String outdatedWorkflow = ClassPathFiles
				.readString("github-actions/outdated-main-workflow.yaml");
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, outdatedWorkflow);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		assertThat(workflow).content().isEqualTo(outdatedWorkflow);
	}

	@Test
	void shouldCreateCheckActionsWorkflow() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		assertThat(workflow).content().contains("1 3 1 * *");
	}

	@Test
	void checkActionsWorkflowShouldNotUpdateToolVersions() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		String bumped = FilesSilent.readString(workflow)
				.replaceFirst("ZIZMOR_VERSION: \\S+", "ZIZMOR_VERSION: 99.0.0");
		FilesSilent.writeString(workflow, bumped);

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo(bumped);
	}

	private Path checkRenovateYaml() {
		return extension.root()
				.resolve(".github/workflows/check-renovate.yaml");
	}

	private ChoreContext githubContext() {
		return extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
	}

	@Test
	void shouldCreateCheckRenovateWorkflow() throws Exception {
		new GitHubActionChore().doit(githubContext());

		assertThat(checkRenovateYaml()).content().contains("""
				    paths:
				    - renovate.json5
				""", "renovate-config-validator --strict\n");
	}

	@Test
	void shouldNotCreateCheckRenovateWorkflowOutsideGitHub() throws Exception {
		FilesSilent.writeString(
				extension.root().resolve("renovate.json5"),
				"{}\n"
		);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://gitlab.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(checkRenovateYaml()).doesNotExist();
	}

	@Test
	void shouldCreateCheckRenovateWorkflowForAMasterRepository()
			throws Exception {
		ChoreContext context = githubContext().toBuilder()
				.branches(List.of("master"))
				.build();

		new GitHubActionChore().doit(context);

		assertThat(checkRenovateYaml()).content()
				.contains("    - master\n")
				.doesNotContain("- main");
	}

	@Test
	void checkRenovateWorkflowShouldKeepNewerVersions() throws Exception {
		new GitHubActionChore().doit(githubContext());
		String bumped = FilesSilent.readString(checkRenovateYaml())
				.replaceFirst(
						"RENOVATE_VERSION: \\S+",
						"RENOVATE_VERSION: 99.0.0"
				)
				.replaceFirst(
						"actions/checkout@\\S+ # \\S+",
						"actions/checkout@0000000000000000000000000000000000000000 # v99.0.0"
				);
		FilesSilent.writeString(checkRenovateYaml(), bumped);

		new GitHubActionChore().doit(githubContext());

		assertThat(checkRenovateYaml()).content().isEqualTo(bumped);
	}

	@Test
	void checkRenovateWorkflowShouldKeepTheRepositorysTriggers()
			throws Exception {
		new GitHubActionChore().doit(githubContext());
		String adapted = FilesSilent.readString(checkRenovateYaml())
				.replace(
						"    - renovate.json5\n",
						"    - renovate.json5\n    - .github/renovate/**\n"
				)
				.replace("timeout-minutes: 10", "timeout-minutes: 99");
		FilesSilent.writeString(checkRenovateYaml(), adapted);

		new GitHubActionChore().doit(githubContext());

		assertThat(checkRenovateYaml()).content()
				.contains("- .github/renovate/**")
				.contains("timeout-minutes: 10");
	}

	private Path checkDependabotYaml() {
		return extension.root()
				.resolve(".github/workflows/check-dependabot.yaml");
	}

	private void writeDependabotYml() {
		FilesSilent.writeString(
				extension.root().resolve(".github/dependabot.yml"),
				"version: 2\n"
		);
	}

	@Test
	void shouldCreateCheckDependabotWorkflow() throws Exception {
		writeDependabotYml();

		new GitHubActionChore().doit(githubContext());

		assertThat(checkDependabotYaml()).content()
				.contains(
						"""
								    paths:
								    - .github/dependabot.yml
								""",
						"--builtin-schema vendor.dependabot .github/dependabot.yml"
				);
	}

	@Test
	void shouldNotCreateCheckDependabotWorkflowWithoutConfig()
			throws Exception {
		new GitHubActionChore().doit(githubContext());

		assertThat(checkDependabotYaml()).doesNotExist();
	}

	@Test
	void checkDependabotWorkflowShouldKeepNewerVersions() throws Exception {
		writeDependabotYml();
		new GitHubActionChore().doit(githubContext());
		String bumped = FilesSilent.readString(checkDependabotYaml())
				.replaceFirst(
						"CHECK_JSONSCHEMA_VERSION: \\S+",
						"CHECK_JSONSCHEMA_VERSION: 99.0.0"
				);
		FilesSilent.writeString(checkDependabotYaml(), bumped);

		new GitHubActionChore().doit(githubContext());

		assertThat(checkDependabotYaml()).content().isEqualTo(bumped);
	}

	/**
	 * check-actions.yaml is shipped as written, and it says main because
	 * chorito does. A repository on master needs the name swapped or it
	 * receives a workflow whose triggers match nothing, which is not a failure
	 * anybody sees -- the workflow simply never runs.
	 */
	@Test
	void shouldCreateCheckActionsWorkflowForAMasterRepository()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("master"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().contains("""
				  push:
				    branches:
				    - master
				  pull_request:
				    branches:
				    - master
				""").doesNotContain("- main");
	}

	/**
	 * The template is chorito's own workflow. Code scanning is only there for a
	 * private repository with GitHub Code Security, so uploading SARIF would
	 * turn the check red on the others, and the debug job is chorito's habit
	 * rather than something every repository needs on every run.
	 */
	@Test
	void shouldCreateCheckActionsWorkflowWithoutSarifOrDebug()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content()
				.contains("--format github .")
				.doesNotContain(
						"debug:",
						"sarif",
						"upload-sarif",
						"security-events",
						"actions: read"
				);
	}

	private static final String ADAPTED_CHECK_ACTIONS = """
			name: Check actions

			on:
			  # only when a workflow or a composite action changes
			  push:
			    branches:
			    - main
			    paths: &paths
			    - .github/workflows/**
			    - .github/actions/**
			  pull_request:
			    paths: *paths
			  schedule:
			  - cron: "3 4 5 * *"
			permissions: {}

			jobs:
			  actionlint:
			    runs-on: ubuntu-slim
			""";

	@Test
	void checkActionsWorkflowKeepsTheTriggersItHas() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		FilesSilent.writeString(workflow, ADAPTED_CHECK_ACTIONS);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content()
				.startsWith(
						ADAPTED_CHECK_ACTIONS.substring(
								0,
								ADAPTED_CHECK_ACTIONS.indexOf("jobs:")
						)
				)
				.contains("zizmor:", "required-status-check:")
				.doesNotContain("debug:", "upload-sarif");
	}

	@Test
	void checkActionsWorkflowWithoutAScheduleKeepsHavingNone()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  pull_request:
				jobs:
				  actionlint:
				    runs-on: ubuntu-slim
				""");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().startsWith("""
				name: Check actions

				on:
				  pull_request:
				permissions: {}
				""").doesNotContain("schedule");
	}

	@Test
	void checkActionsWorkflowKeepsAnExistingDebugJob() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  pull_request:
				jobs:
				  debug:
				    runs-on: ubuntu-slim
				    steps:
				    - run: set
				  actionlint:
				    runs-on: ubuntu-slim
				""");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().contains("""
				jobs:
				  debug:
				""");
	}

	/**
	 * Without its defaults, a run step with no shell of its own runs bash
	 * without pipefail, and a piped command's failure passes.
	 */
	@Test
	void checkActionsWorkflowKeepsTheTopLevelKeysTheTemplateLacks()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  pull_request:
				permissions: {}
				concurrency: check-actions

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				  actionlint:
				    runs-on: ubuntu-slim
				""");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().contains("""
				permissions: {}
				concurrency: check-actions

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				""");
	}

	/**
	 * A repository that already uploads zizmor's findings to code scanning has
	 * code scanning, so it keeps doing so -- chorito's own among them.
	 */
	@Test
	void checkActionsWorkflowKeepsUploadingSarifWhereItAlreadyDoes()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		String own = ClassPathFiles
				.readString("github-settings/workflows/check-actions.yaml");
		FilesSilent.writeString(workflow, own);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content().isEqualTo(own);
	}

	/**
	 * The SARIF job comes from the template, so its pin must not set back the
	 * one Renovate already bumped.
	 */
	@Test
	void checkActionsWorkflowKeepsANewerUploadSarifPin() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		String own = ClassPathFiles
				.readString("github-settings/workflows/check-actions.yaml");
		FilesSilent.writeString(
				workflow,
				own.replaceAll("(?m)^ *timeout-minutes: .*\\n", "")
						.replaceAll(
								"upload-sarif@.*",
								"upload-sarif@abc123 # v999.0.0"
						)
		);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content()
				.contains("timeout-minutes")
				.contains("upload-sarif@abc123 # v999.0.0");
	}

	/**
	 * A public repository always has code scanning, and a ruleset that requires
	 * zizmor's analysis waits forever for one that is never uploaded.
	 */
	@Test
	void checkActionsWorkflowUploadsSarifOnAPublicRepository()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content()
				.contains("--format sarif . > results.sarif")
				.contains("security-events: write")
				.contains("github/codeql-action/upload-sarif");
	}

	@Test
	void checkActionsWorkflowReportsAnnotationsOnAPrivateRepository()
			throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> false)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new GitHubActionChore().doit(context);

		assertThat(workflow).content()
				.contains("--format github .")
				.doesNotContain("security-events")
				.doesNotContain("upload-sarif");
	}

	/**
	 * The annotation job chorito handed out before it could tell a public
	 * repository from a private one moves to SARIF once it can.
	 */
	@Test
	void checkActionsWorkflowMovesAPublicRepositoryToSarif() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/check-actions.yaml");
		ChoreContext privateContext = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(privateContext);
		assertThat(workflow).content().doesNotContain("upload-sarif");

		new GitHubActionChore().doit(
				privateContext.toBuilder()
						.gitHubRepositoryIsPublic(_ -> true)
						.build()
		);

		assertThat(workflow).content()
				.contains("--format sarif . > results.sarif")
				.contains("github/codeql-action/upload-sarif");
	}

	@Test
	void actionsCheckoutWithPersistCredentials() throws Exception {
		String input = ClassPathFiles
				.readString("github-actions/actions-checkout-input.yaml");
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, input);
		new GitHubActionChore().doit(extension.choreContext());
		String expected = ClassPathFiles
				.readString("github-actions/actions-checkout-output.yaml");
		assertThat(workflow).content().isEqualTo(expected);
	}

	@Test
	void actionsCheckoutWithPersistCredentialsInYmlWorkflow() throws Exception {
		String input = ClassPathFiles
				.readString("github-actions/actions-checkout-input.yaml");
		Path workflow = extension.root().resolve(".github/workflows/ci.yml");
		FilesSilent.writeString(workflow, input);
		new GitHubActionChore().doit(extension.choreContext());
		String expected = ClassPathFiles
				.readString("github-actions/actions-checkout-output.yaml");
		assertThat(workflow).content().isEqualTo(expected);
	}

	@Test
	public void testBasicWorkflowFileWithYmlExtension() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yml");

		FilesSilent.writeString(workflow, """
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    steps:
				    - run: whoami
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    steps:
				    - run: whoami
				""");
	}

	@Test
	void quotedRedirects() throws Exception {
		String input = ClassPathFiles
				.readString("github-actions/quoted-redirects-input.yaml");
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, input);
		new GitHubActionChore().doit(extension.choreContext());
		String expected = ClassPathFiles
				.readString("github-actions/quoted-redirects-output.yaml");
		assertThat(workflow).content().isEqualTo(expected);
	}

	@Test
	void migrateNcipoploReleaseAction() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				workflow,
				"""
						permissions: {}
						jobs:
						  release:
						    runs-on: ubuntu-latest
						    permissions:
						      contents: write
						    steps:
						    - name: Create Release
						      id: create_release
						      uses: ncipollo/release-action@b7eabc95ff50cbeeedec83973935c8f306dfcd0b # v1.20.0
						      with:
						        draft: true
						        name: Release ${{ needs.version.outputs.new_version }}
						        tag: v${{ needs.version.outputs.new_version }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-linux-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/linux.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/x-executable
						        asset_name: ${{ env.ARTIFACT }}-linux
						        asset_path: ./target/${{ env.ARTIFACT }}-linux-${{ needs.version.outputs.new_version }}/${{ env.ARTIFACT }}-linux-${{ needs.version.outputs.new_version }}
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-windows-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/windows.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/vnd.microsoft.portable-executable
						        asset_name: ${{ env.ARTIFACT }}-windows.exe
						        asset_path: ./target/${{ env.ARTIFACT }}-windows-${{ needs.version.outputs.new_version }}/${{ env.ARTIFACT }}-windows-${{ needs.version.outputs.new_version }}.exe
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-macos-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/macos.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@8f6863c6c894ba46f9e676ef5cccec4752723c1e # v1.9.2
						      with:
						        asset_content_type: application/octet-stream
						        asset_name: ${{ env.ARTIFACT }}-macos
						        asset_path: ./target/${{ env.ARTIFACT }}-macos-${{ needs.version.outputs.new_version }}/${{ env.ARTIFACT }}-macos-${{ needs.version.outputs.new_version }}
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - uses: ncipollo/release-action@b7eabc95ff50cbeeedec83973935c8f306dfcd0b # v1.20.0
						      with:
						        allowUpdates: true
						        immutableCreate: true
						        omitBodyDuringUpdate: true
						        omitNameDuringUpdate: true
						        tag: v${{ needs.version.outputs.new_version }}
						        updateOnlyUnreleased: true
						"""
		);
		new GitHubActionChore().doit(extension.choreContext());
		assertThat(workflow).content()
				.contains("gh release create")
				.doesNotContain("ncipollo/release-action")
				.doesNotContain("shogo82148/actions-upload-release-asset");
	}

	@Test
	void migrateNcipoploReleaseActionZipOnly() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				workflow,
				"""
						permissions: {}
						jobs:
						  release:
						    runs-on: ubuntu-latest
						    permissions:
						      contents: write
						    steps:
						    - name: Create Release
						      id: create_release
						      uses: ncipollo/release-action@339a81892b84b4eeb0f6e744e4574d79d0d9b8dd # v1.21.0
						      with:
						        draft: true
						        name: Release ${{ needs.version.outputs.new_version }}
						        tag: v${{ needs.version.outputs.new_version }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@96bc1f0cb850b65efd58a6b5eaa0a69f88d38077 # v1.10.0
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-linux-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/linux.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@96bc1f0cb850b65efd58a6b5eaa0a69f88d38077 # v1.10.0
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-windows-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/windows.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - name: Upload Release Asset
						      uses: shogo82148/actions-upload-release-asset@96bc1f0cb850b65efd58a6b5eaa0a69f88d38077 # v1.10.0
						      with:
						        asset_content_type: application/zip
						        asset_name: ${{ env.ARTIFACT }}-macos-${{ needs.version.outputs.new_version }}.zip
						        asset_path: ./target/macos.zip
						        upload_url: ${{ steps.create_release.outputs.upload_url }}
						    - uses: ncipollo/release-action@339a81892b84b4eeb0f6e744e4574d79d0d9b8dd # v1.21.0
						      with:
						        allowUpdates: true
						        immutableCreate: true
						        omitBodyDuringUpdate: true
						        omitNameDuringUpdate: true
						        tag: v${{ needs.version.outputs.new_version }}
						        updateOnlyUnreleased: true
						"""
		);
		new GitHubActionChore().doit(extension.choreContext());
		assertThat(workflow).content()
				.contains("gh release create")
				.doesNotContain("ncipollo/release-action")
				.doesNotContain("shogo82148/actions-upload-release-asset");
	}

	/**
	 * A project checked out into a subdirectory keeps its .tool-versions there,
	 * which mise would not find from the workspace root.
	 */
	@Test
	public void testKeepsSetupJavaForSubdirectoryVersionFile()
			throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		String content = """
				permissions: {}
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    steps:
				    - uses: actions/checkout@abc # v7.0.1
				      with:
				        path: src
				        persist-credentials: false
				        repository: example/backend
				    - uses: actions/setup-java@abc # v6.0.0
				      with:
				        distribution: temurin
				        java-version-file: src/.tool-versions
				""";
		FilesSilent.writeString(workflow, content);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo(content);
	}

	@Test
	public void testGraalProjectKeepsAJavaVersionFileOfTheAuthorsChoosing()
			throws Exception {
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				"java graalvm-community-25.0.2\n"
		);
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		String content = """
				permissions: {}
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/setup-java@abc # v6.0.0
				      with:
				        distribution: temurin
				        java-version-file: src/.tool-versions
				""";
		FilesSilent.writeString(workflow, content);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo(content);
	}

	@Test
	public void testAnchoredPathsSurviveTheChores() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/ruff.yaml");
		String content = """
				on:
				  push:
				    paths: &paths
				    - "**.py"
				    # ruff also formats the Python blocks in Markdown.
				    - "**.md"
				    - ruff.toml
				  pull_request:
				    paths: *paths
				permissions: {}
				jobs:
				  ruff:
				    runs-on: ubuntu-latest
				    steps:
				    - run: ruff check
				""";
		FilesSilent.writeString(workflow, content);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo(content);
	}

	private static final String GRAAL_MAIN_WITHOUT_RELEASE_ASSETS = """
			jobs:
			  version:
			    runs-on: ubuntu-latest
			    steps:
			    - run: echo version
			  linux:
			    needs: version
			    runs-on: ubuntu-latest
			    steps:
			    - uses: actions/setup-java@abc # v6.0.0
			      with:
			        distribution: graalvm
			        java-version-file: .tool-versions
			  release:
			    runs-on: ubuntu-latest
			    steps:
			    - name: Create Release
			      run: gh release create "v1"
			""";

	@Test
	public void testKeepsUploadsOutOfAReleaseThatDownloadsNothing()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, GRAAL_MAIN_WITHOUT_RELEASE_ASSETS);

		new GitHubActionChore().updateGraalSteps(extension.choreContext());

		assertThat(workflow).content()
				.doesNotContain("upload-artifact")
				.doesNotContain("Move artifacts");
	}

	@Test
	public void testKeepsUploadsWhenTheReleaseDownloadsThem() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				workflow,
				GRAAL_MAIN_WITHOUT_RELEASE_ASSETS.replace(
						"    - name: Create Release",
						"    - uses: actions/download-artifact@abc # v8.0.1\n"
								+ "    - name: Create Release"
				)
		);

		new GitHubActionChore().updateGraalSteps(extension.choreContext());

		assertThat(workflow).content()
				.contains("upload-artifact")
				.contains("Move artifacts");
	}

	@Test
	public void testReplacesSetupJavaWithMise() throws Exception {
		writeToolVersions(TEMURIN_TOOL_VERSIONS);
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/setup-java@abc # v6.0.0
				      with:
				        cache: maven
				        distribution: temurin
				        java-version: 21
				    - name: Build
				      run: ./mvnw verify
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						"""
								permissions: {}
								jobs:
								  sonarcloud:
								    runs-on: ubuntu-latest
								    steps:
								    - uses: jdx/mise-action@abc # v5
								      env:
								        # renovate: datasource=github-releases depName=jdx/mise extractVersion=^v(?<version>.+)
								        MISE_VERSION: 1.2.3
								      with:
								        cache: false
								        version: ${{ env.MISE_VERSION }}
								    - uses: actions/cache@abc # v6
								      with:
								        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
								        path: ~/.m2/repository
								        restore-keys: ${{ runner.os }}-${{ runner.arch }}-maven-
								    - name: Build
								      run: ./mvnw verify
								"""
				)
		);
	}

	@Test
	public void testGraalProjectSkipsNativeOutsidePlatformJobs()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Build
				      run: ./mvnw verify
				  deploy:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Publish
				      run: |
				        ./mvnw \\
				          --batch-mode \\
				          -P '!graal' \\
				          deploy
				    - name: Unrelated
				      run: echo hi
				  analyze:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: github/codeql-action/autobuild@v3
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  linux:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    steps:
				    - name: Build
				      run: ./mvnw verify
				  deploy:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    permissions:
				      packages: write
				    steps:
				    - name: Publish
				      env:
				        SKIP_GRAALVM_NATIVE_IMAGE_BUILD: true
				      run: |
				        ./mvnw \\
				          --batch-mode \\
				          deploy
				    - name: Unrelated
				      run: echo hi
				  analyze:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: github/codeql-action/autobuild@v3
				      env:
				        SKIP_GRAALVM_NATIVE_IMAGE_BUILD: true
				""");
	}

	/** chorito's own, whose deploy job publishes what linux staged. */
	@Test
	public void testLinuxKeepsStagingForTheDeployThatPublishesIt()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				workflow,
				ClassPathFiles.readString("github-settings/workflows/main.yaml")
		);

		new GitHubActionChore().updateGraalSteps(extension.choreContext());

		assertThat(workflow).content()
				.contains("altDeploymentRepository=\"staging::")
				.contains("name: Upload the staged package");
	}

	@Test
	public void testLinuxStagesNothingForADeployThatBuilds() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  version:
				    runs-on: ubuntu-slim
				  linux:
				    runs-on: ubuntu-latest
				  release:
				    steps:
				    - uses: actions/download-artifact@v8
				  deploy:
				    steps:
				    - run: ./mvnw deploy
				""");

		new GitHubActionChore().updateGraalSteps(extension.choreContext());

		assertThat(workflow).content()
				.contains("          verify\n")
				.contains("uses: actions/upload-artifact@")
				.doesNotContain("staging", "staged", "maven.install.skip");
	}

	@Test
	public void testNonGraalProjectLosesSkipVariable() throws Exception {
		writeToolVersions(TEMURIN_TOOL_VERSIONS);
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Build
				      env:
				        SKIP_GRAALVM_NATIVE_IMAGE_BUILD: true
				      run: ./mvnw verify
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				permissions: {}
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Build
				      run: ./mvnw verify
				""");
	}

	@Test
	public void testInnovationProjectGetsPlatformJobs() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  version:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo version
				  linux-arm:
				    needs: version
				    runs-on: ubuntu-latest
				    steps:
				    - name: Read GraalVM version
				      id: graalvm
				      run: echo "version=1" >> "${GITHUB_OUTPUT}"
				    - uses: graalvm/setup-graalvm@abc # v1.6.7
				      with:
				        distribution: graalvm-community
				        version: ${{ steps.graalvm.outputs.version }}
				  release:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/download-artifact@abc # v8.0.1
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().doesNotContain("Read GraalVM version");
		assertThat(jobWithoutVersions(workflow, WorkflowJobs.LINUX_ARM))
				.isEqualTo(templateJobWithoutVersions(WorkflowJobs.LINUX_ARM));
	}

	@Test
	void platformJobsLeaveOutSetupMavenWrapperWithoutAWrapper()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, GRAAL_MAIN_WORKFLOW);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().doesNotContain(SETUP_MAVEN_WRAPPER);
	}

	@Test
	void platformJobsSetUpTheMavenWrapper() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		FilesSilent
				.writeString(extension.root().resolve("mvnw"), "#!/bin/sh\n");
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(
				workflow,
				GRAAL_MAIN_WORKFLOW.replace("  linux:", "  linux-arm:")
		);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(jobWithoutVersions(workflow, WorkflowJobs.LINUX_ARM))
				.contains(SETUP_MAVEN_WRAPPER)
				.isEqualTo(
						removeVersions(
								Yamls.asString(
										Template.mainWorkflow()
												.getJob(WorkflowJobs.LINUX_ARM)
												.map(Node.class::cast)
								)
						)
				);
	}

	@Test
	void setsUpTheMavenWrapperBeforeTheFirstMavenStep() throws Exception {
		FilesSilent
				.writeString(extension.root().resolve("mvnw"), "#!/bin/sh\n");
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/checkout@abc # v7.0.1
				    - name: Build
				      run: ./mvnw verify
				    - name: Analyze
				      run: ./mvnw sonar:sonar
				  other:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo hello
				""");

		new GitHubActionChore().doit(extension.choreContext());
		String once = FilesSilent.readString(workflow);
		new GitHubActionChore().doit(extension.choreContext());

		assertThat(FilesSilent.readString(workflow)).isEqualTo(once);
		assertThat(removeVersions(once)).isEqualTo(removeVersions("""
				permissions: {}
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/checkout@abc # v7.0.1
				      with:
				        persist-credentials: false
				    - name: Setup Maven wrapper
				      uses: ArloL/setup-maven-wrapper@abc # v1
				    - name: Build
				      run: ./mvnw verify
				    - name: Analyze
				      run: ./mvnw sonar:sonar
				  other:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo hello
				"""));
	}

	@Test
	void setsUpNoMavenWrapperForAWrapperWithoutAPom() throws Exception {
		FilesSilent.writeString(
				extension.root().resolve("test/mvnw"),
				"#!/bin/sh\n"
		);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  test:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: $/
				    - run: cd test && ./mvnw --version
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().doesNotContain(SETUP_MAVEN_WRAPPER);
	}

	@Test
	void setsUpNoMavenWrapperWithoutAWrapper() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  sonarcloud:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Build
				      run: ./mvnw verify
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content().doesNotContain(SETUP_MAVEN_WRAPPER);
	}

	@Test
	public void testGraalProjectWithoutGraalInWorkflowStillUpdates()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  version:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo version
				  linux-arm:
				    needs: version
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/setup-java@abc # v6.0.0
				      with:
				        distribution: temurin
				        java-version-file: .tool-versions
				  release:
				    runs-on: ubuntu-latest
				    steps:
				    - uses: actions/download-artifact@abc # v8.0.1
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(jobWithoutVersions(workflow, WorkflowJobs.LINUX_ARM))
				.isEqualTo(templateJobWithoutVersions(WorkflowJobs.LINUX_ARM));
	}

	@Test
	public void testCreatesMavenSettingsForDeploy() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent
				.writeString(workflow, DEPLOY_WITH_ALT_DEPLOYMENT_REPOSITORY);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(extension.root().resolve(".github/maven-settings.xml"))
				.content()
				.isEqualTo("""
						<?xml version="1.0" encoding="UTF-8"?>
						<settings>
						  <servers>
						    <server>
						      <id>github</id>
						      <username>${env.GITHUB_ACTOR}</username>
						      <password>${env.GITHUB_TOKEN}</password>
						    </server>
						  </servers>
						</settings>
						""");
		assertThat(workflow).content()
				.contains(
						"""
								        ./mvnw \\
								          --batch-mode \\
								          --settings .github/maven-settings.xml \\
								          -DaltDeploymentRepository="github::https://maven.pkg.github.com/${GITHUB_REPOSITORY}" \\
								          deploy
								"""
				);
	}

	@Test
	public void testNoMavenSettingsWithoutDeploy() throws Exception {
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  deploy:
				    runs-on: ubuntu-latest
				    steps:
				    - name: Publish
				      run: |
				        ./mvnw \\
				          --batch-mode \\
				          deploy
				""");

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(extension.root().resolve(".github/maven-settings.xml"))
				.doesNotExist();
		assertThat(workflow).content().doesNotContain("--settings");
	}

	@Test
	public void testAddsMissingTimeoutsToMainWorkflow() throws Exception {
		String input = """
				on:
				  push:
				jobs:
				  # builds
				  linux:
				    runs-on: 'ubuntu-latest' # pinned later
				    steps:
				    # compile
				    - run: "./mvnw verify"
				  macos:
				    runs-on: macos-latest
				    timeout-minutes: 5
				    steps:
				    - run: echo lower
				  windows:
				    runs-on: windows-latest
				    timeout-minutes: 300
				    steps:
				    - run: echo higher
				  unknown:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo unknown
				  release:
				    uses: ./.github/workflows/release.yaml
				""";
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, input);

		new GitHubActionChore().addMissingTimeouts(extension.choreContext());

		String expected = input.replace(
				"    runs-on: 'ubuntu-latest' # pinned later\n",
				"    runs-on: 'ubuntu-latest' # pinned later\n"
						+ "    timeout-minutes: " + templateTimeout("linux")
						+ "\n"
		);
		assertThat(workflow).content().isEqualTo(expected);

		new GitHubActionChore().addMissingTimeouts(extension.choreContext());

		assertThat(workflow).content().isEqualTo(expected);
	}

	@Test
	public void testAddsMissingTimeoutsToSonarCloudWorkflow() throws Exception {
		Path workflow = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  analyze:
				    runs-on: ubuntu-latest
				    steps:
				    - run: echo analyze
				  required-status-check:
				    runs-on: ubuntu-latest
				    timeout-minutes: 1
				    steps:
				    - run: echo check
				""");

		new GitHubActionChore().addMissingTimeouts(extension.choreContext());

		assertThat(workflow).content().isEqualTo("""
				jobs:
				  analyze:
				    runs-on: ubuntu-latest
				    timeout-minutes: 30
				    steps:
				    - run: echo analyze
				  required-status-check:
				    runs-on: ubuntu-latest
				    timeout-minutes: 1
				    steps:
				    - run: echo check
				""");
	}

	@Test
	public void testKeepsTimeoutsOfJobsReplacedByTheTemplate()
			throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  push:
				jobs:
				  debug:
				    runs-on: ubuntu-latest
				    timeout-minutes: 1
				    steps:
				    - run: echo debug
				  version:
				    runs-on: ubuntu-latest
				    timeout-minutes: 2
				    steps:
				    - run: echo version
				  linux:
				    needs: version
				    runs-on: ubuntu-latest
				    timeout-minutes: 90
				    steps:
				    - run: ./mvnw verify
				""");

		runChoresWithXmlPreamble();

		var main = new GitHubActionsWorkflowFile(
				FilesSilent.readString(workflow)
		);
		assertThat(
				List.of("debug", "version", "linux")
						.stream()
						.map(
								job -> Yamls
										.getKeyAsScalar(
												main.getJob(job),
												"timeout-minutes"
										)
										.orElseThrow()
										.getValue()
						)
		).containsExactly("1", "2", "90");
		assertThat(workflow).content().doesNotContain("echo version");
	}

	private static String templateTimeout(String job) {
		return Yamls
				.getKeyAsScalar(
						Template.mainWorkflow().getJob(job),
						"timeout-minutes"
				)
				.orElseThrow()
				.getValue();
	}

	@Test
	public void testMigrationsAreIdempotent() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		FilesSilent.writeString(
				extension.root().resolve(".github/workflows/main.yaml"),
				"""
						on:
						  push:
						jobs:
						  version:
						    runs-on: ubuntu-latest
						    steps:
						    - run: echo version
						  linux:
						    needs: version
						    runs-on: ubuntu-latest
						    steps:
						    - uses: actions/setup-java@abc # v6.0.0
						      with:
						        cache: maven
						        distribution: graalvm
						        java-version-file: .tool-versions
						  release:
						    runs-on: ubuntu-latest
						    steps:
						    - uses: actions/download-artifact@abc # v8.0.1
						  deploy:
						    runs-on: ubuntu-latest
						    steps:
						    - uses: actions/setup-java@abc # v6.0.0
						      with:
						        cache: maven
						        distribution: temurin
						        java-version-file: .tool-versions
						    - name: Publish
						      env:
						        GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
						      run: |
						        ./mvnw \\
						          --batch-mode \\
						          -DaltDeploymentRepository="github::https://maven.pkg.github.com/${GITHUB_REPOSITORY}" \\
						          deploy
						"""
		);
		FilesSilent.writeString(
				extension.root().resolve(".github/workflows/sonarcloud.yaml"),
				"""
						jobs:
						  sonarcloud:
						    runs-on: ubuntu-latest
						    steps:
						    - uses: actions/setup-java@abc # v6.0.0
						      with:
						        cache: maven
						        distribution: temurin
						        java-version: 21
						    - name: Build
						      run: |
						        ./mvnw \\
						          --batch-mode \\
						          -P '!graal' \\
						          verify
						"""
		);

		runChoresWithXmlPreamble();
		Map<String, String> once = fileContents();
		runChoresWithXmlPreamble();

		assertThat(once).containsKey(".github/maven-settings.xml");
		assertThat(fileContents()).isEqualTo(once);
	}

	private static final String SONAR_PLUGIN_STEP = """
			    # Only this build saves the cache SonarCloud restores
			    - name: Add Sonar plugin to the Maven cache
			      if: steps.maven-cache.outputs.cache-hit != 'true'
			      run: ./mvnw --batch-mode sonar:help
			""";

	private static final String MAVEN_MAIN_WORKFLOW = """
			permissions: {}

			jobs:
			  macos:
			    runs-on: macos-latest
			    timeout-minutes: 5
			    steps:
			    - uses: actions/cache@abc # v6.1.0
			      with:
			        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
			        path: ~/.m2/repository
			    - name: Setup Maven wrapper
			      uses: ArloL/setup-maven-wrapper@abc # v1
			    - run: ./mvnw verify
			  # x64
			  linux:
			    runs-on: ubuntu-latest # pinned later
			    timeout-minutes: 5
			    steps:
			    # shared
			    - uses: actions/cache@abc # v6.1.0
			      with:
			        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
			        path: ~/.m2/repository
			    - name: Setup Maven wrapper
			      uses: ArloL/setup-maven-wrapper@abc # v1
			    # compile
			    - run: ./mvnw verify # all
			    - run: ./mvnw --version
			""";

	private static final String MAVEN_MAIN_WORKFLOW_WITH_SONAR_PLUGIN = MAVEN_MAIN_WORKFLOW
			.replace(
					"    # shared\n    - uses: actions/cache@abc # v6.1.0\n",
					"    # shared\n    - id: maven-cache\n"
							+ "      uses: actions/cache@abc # v6.1.0\n"
			)
			.replace("    # compile\n", SONAR_PLUGIN_STEP + "    # compile\n");

	private static final String SONAR_WORKFLOW = """
			permissions: {}

			jobs:
			  analyze:
			    runs-on: ubuntu-latest
			    timeout-minutes: 5
			    steps:
			    - uses: actions/cache/restore@abc # v6.1.0
			      with:
			        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
			        path: ~/.m2/repository
			    - name: Setup Maven wrapper
			      uses: ArloL/setup-maven-wrapper@abc # v1
			    # analyze
			    - run: |
			        # Wait for the quality gate
			        ./mvnw \\
			          --batch-mode \\
			          verify \\
			          sonar:sonar
			  other:
			    runs-on: ubuntu-latest
			    timeout-minutes: 5
			    steps:
			    - name: Setup Maven wrapper
			      uses: ArloL/setup-maven-wrapper@abc # v1
			    - run: |
			        ./mvnw \\
			          --batch-mode \\
			          verify
			""";

	private static final String SONAR_WORKFLOW_WITHOUT_PREFIXES = SONAR_WORKFLOW
			.replaceFirst(
					"( +)--batch-mode .*\n",
					"$0$1-Daether.remoteRepositoryFilter.prefixes=false \\\\\n"
			);

	@Test
	void linuxBuildCachesTheSonarPlugin() throws Exception {
		assertSonarPluginMigration(
				MAVEN_MAIN_WORKFLOW,
				SONAR_WORKFLOW,
				MAVEN_MAIN_WORKFLOW_WITH_SONAR_PLUGIN,
				SONAR_WORKFLOW_WITHOUT_PREFIXES
		);
	}

	@Test
	void cachingTheSonarPluginUsesTheIdOfTheCacheStep() throws Exception {
		String cache = "    # shared\n    - ";
		assertSonarPluginMigration(
				MAVEN_MAIN_WORKFLOW.replace(cache, cache + "id: m2\n      "),
				SONAR_WORKFLOW,
				MAVEN_MAIN_WORKFLOW_WITH_SONAR_PLUGIN
						.replace("id: maven-cache", "id: m2")
						.replace("steps.maven-cache.", "steps.m2."),
				SONAR_WORKFLOW_WITHOUT_PREFIXES
		);
	}

	@Test
	void linuxBuildAlreadyResolvingTheSonarPluginStays() throws Exception {
		String main = MAVEN_MAIN_WORKFLOW.replace(
				"    - run: ./mvnw --version\n",
				"    - run: ./mvnw sonar:help\n"
		);
		assertSonarPluginMigration(
				main,
				SONAR_WORKFLOW,
				main,
				SONAR_WORKFLOW_WITHOUT_PREFIXES
		);
	}

	@Test
	void linuxBuildSavingAnotherCacheGetsNoSonarPlugin() throws Exception {
		String main = MAVEN_MAIN_WORKFLOW.replace("}}-maven-", "}}-m2-");
		assertSonarPluginMigration(
				main,
				SONAR_WORKFLOW,
				main,
				SONAR_WORKFLOW_WITHOUT_PREFIXES
		);
	}

	@Test
	void linuxBuildCachesNoSonarPluginWithoutSonar() throws Exception {
		String other = SONAR_WORKFLOW.replace("sonar:sonar", "site");
		assertSonarPluginMigration(
				MAVEN_MAIN_WORKFLOW,
				other,
				MAVEN_MAIN_WORKFLOW,
				other
		);
	}

	private void assertSonarPluginMigration(
			String main,
			String sonar,
			String expectedMain,
			String expectedSonar
	) throws Exception {
		writeMavenWrapper();
		Path mainPath = extension.root().resolve(".github/workflows/main.yaml");
		Path sonarPath = extension.root()
				.resolve(".github/workflows/sonarcloud.yaml");
		FilesSilent.writeString(mainPath, main);
		FilesSilent.writeString(sonarPath, sonar);

		for (int run = 0; run < 2; run++) {
			new GitHubActionChore().doit(extension.choreContext());

			assertThat(mainPath).content().isEqualTo(expectedMain);
			assertThat(sonarPath).content().isEqualTo(expectedSonar);
		}
	}

	@Test
	void platformJobsCacheTheSonarPluginOnlyOnLinux() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		writeMavenWrapper();
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, GRAAL_MAIN_WORKFLOW + """
				  macos:
				    runs-on: macos-latest
				    steps:
				    - run: ./mvnw verify
				""");
		FilesSilent.writeString(
				extension.root().resolve(".github/workflows/sonarcloud.yaml"),
				SONAR_WORKFLOW
		);

		new GitHubActionChore().doit(extension.choreContext());

		String once = FilesSilent.readString(workflow);
		assertThat(once).containsOnlyOnce(SONAR_PLUGIN_STEP)
				.containsOnlyOnce("- id: maven-cache\n");
		assertThat(jobWithoutVersions(workflow, WorkflowJobs.LINUX))
				.contains("sonar:help");

		// A pin Renovate bumped survives only if no job is replaced.
		String bumped = once
				.replaceAll("actions/cache@.*", "actions/cache@def # v99.0.0");
		String withoutPlugin = bumped.replace(SONAR_PLUGIN_STEP, "")
				.replace("- id: maven-cache\n      uses:", "- uses:");
		for (String input : List.of(bumped, withoutPlugin)) {
			FilesSilent.writeString(workflow, input);
			new GitHubActionChore().doit(extension.choreContext());

			assertThat(workflow).content().isEqualTo(bumped);
		}
	}

	@Test
	void platformJobsCacheNoSonarPluginWithoutSonar() throws Exception {
		writeToolVersions(GRAAL_TOOL_VERSIONS);
		writeMavenWrapper();
		Path workflow = extension.root().resolve(".github/workflows/main.yaml");
		FilesSilent.writeString(workflow, GRAAL_MAIN_WORKFLOW);

		new GitHubActionChore().doit(extension.choreContext());

		assertThat(workflow).content()
				.contains("actions/cache@")
				.doesNotContain("sonar", "maven-cache");
	}

	private void writeMavenWrapper() {
		FilesSilent
				.writeString(extension.root().resolve("mvnw"), "#!/bin/sh\n");
		FilesSilent.touch(extension.root().resolve("pom.xml"));
	}

	private void runChoresWithXmlPreamble() {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.branches(List.of("main"))
				.randomGenerator(new FakeRandomGenerator())
				.build();
		new GitHubActionChore().doit(context);
		new XmlPreambleChore().doit(extension.choreContext());
	}

	private Map<String, String> fileContents() {
		Map<String, String> contents = new TreeMap<>();
		for (String relative : extension.relativePaths()) {
			Path path = extension.root().resolve(relative);
			if (FilesSilent.isRegularFile(path)) {
				contents.put(relative, FilesSilent.readString(path));
			}
		}
		return contents;
	}

	private void writeToolVersions(String content) {
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				content
		);
	}

	private static String jobWithoutVersions(Path workflow, String job) {
		return removeVersions(
				Yamls.asString(
						new GitHubActionsWorkflowFile(
								FilesSilent.readString(workflow)
						).getJob(job).map(Node.class::cast)
				)
		);
	}

	/** The template's job as a repository without chorito's actions gets it. */
	private String templateJobWithoutVersions(String job) {
		var template = Template.mainWorkflow();
		template.removeSetupMavenWrapperUnlessWrapped(extension.choreContext());
		return removeVersions(
				Yamls.asString(template.getJob(job).map(Node.class::cast))
		);
	}

}
