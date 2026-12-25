package io.github.arlol.chorito.chores;

import static io.github.arlol.chorito.tools.GitHubActionsWorkflowFile.removeVersions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.ClassPathFiles;
import io.github.arlol.chorito.tools.FakeRandomGenerator;
import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.Template;

public class CodeQlAnalysisChoreTest {

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	@Test
	public void testWithNothing() {
		new CodeQlAnalysisChore().doit(extension.choreContext());

		assertThat(extension.relativePaths()).isEmpty();
	}

	@Test
	public void testPrivateRepositoryGetsNoWorkflow() {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> false)
				.build();
		FilesSilent.writeString(
				context.resolve(".github/dependabot.yml"),
				"version: 2\n"
		);

		new CodeQlAnalysisChore().doit(context);

		assertThat(extension.relativePaths())
				.containsExactly(".github", ".github/dependabot.yml");
	}

	@Test
	public void testEmptyGithubProject() throws Exception {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		assertTrue(FilesSilent.exists(workflow));
		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						ClassPathFiles
								.readString("codeql/actions-expected.yaml")
				)
		);
	}

	/**
	 * The shipped workflow filters on main because chorito's own does. Left
	 * unswapped in a repository on master, the analysis would never run and
	 * nothing would say so.
	 */
	@Test
	public void testMasterRepositoryGetsItsOwnBranchName() throws Exception {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.branches(List.of("master"))
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		assertThat(FilesSilent.readString(workflow)).contains("""
				  push:
				    branches:
				    - master
				  pull_request:
				    branches:
				    - master
				""").doesNotContain("- main");
	}

	/**
	 * Without its defaults, a run step with no shell of its own runs bash
	 * without pipefail, and a piped command's failure passes.
	 */
	@Test
	public void testKeepsTheTopLevelKeysTheTemplateLacks() throws Exception {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();
		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		FilesSilent.writeString(workflow, """
				on:
				  pull_request:
				permissions: {}

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				  analyze:
				    runs-on: ubuntu-latest
				""");

		new CodeQlAnalysisChore().doit(context);

		assertThat(FilesSilent.readString(workflow)).contains("""
				permissions: {}

				# a step's pipeline is red when any command in it is
				defaults:
				  run:
				    shell: bash -e -o pipefail {0}

				jobs:
				""");
	}

	@Test
	public void testJava() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		assertTrue(FilesSilent.exists(workflow));
		assertThat(removeVersions(FilesSilent.readString(workflow)))
				.isEqualTo(
						removeVersions(
								ClassPathFiles
										.readString("codeql/java-expected.yaml")
						)
				);
	}

	@Test
	public void testJavaRestoresTheCacheTheLinuxBuildSaves() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.writeString(
				extension.root().resolve(".github/workflows/main.yaml"),
				Template.mainWorkflow().asString()
		);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		assertThat(
				FilesSilent.readString(
						context.resolve(
								".github/workflows/codeql-analysis.yaml"
						)
				)
		).contains("uses: actions/cache/restore@")
				.doesNotContain("uses: actions/cache@");
	}

	@Test
	public void testAddingPermissions() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");

		FilesSilent.writeString(
				workflow,
				ClassPathFiles.readString("codeql/input.yaml")
		);

		new CodeQlAnalysisChore().doit(context);

		assertThat(removeVersions(FilesSilent.readString(workflow)))
				.isEqualTo(
						removeVersions(
								ClassPathFiles
										.readString("codeql/expected.yaml")
						)
				);
	}

	@Test
	public void testJavaScript() throws Exception {
		FilesSilent.touch(extension.root().resolve("package.json"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");

		new CodeQlAnalysisChore().doit(context);

		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						ClassPathFiles
								.readString("codeql/javascript-expected.yaml")
				)
		);
	}

	@Test
	public void testPython() throws Exception {
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");

		new CodeQlAnalysisChore().doit(context);

		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						ClassPathFiles.readString("codeql/python-expected.yaml")
				)
		);
	}

	@Test
	public void testGo() throws Exception {
		FilesSilent.touch(extension.root().resolve("go.mod"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");

		new CodeQlAnalysisChore().doit(context);

		assertThat(removeVersions(FilesSilent.readString(workflow)))
				.isEqualTo(
						removeVersions(
								ClassPathFiles
										.readString("codeql/go-expected.yaml")
						)
				);
	}

	@Test
	public void testActions() throws Exception {
		FilesSilent
				.touch(extension.root().resolve(".github/workflows/main.yaml"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		assertTrue(FilesSilent.exists(workflow));
		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						ClassPathFiles
								.readString("codeql/actions-expected.yaml")
				)
		);
	}

	@Test
	public void testGraalProjectGetsMiseAndSkipsNative() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				"java graalvm-community-25.0.2\n"
		);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		assertThat(removeVersions(FilesSilent.readString(workflow))).isEqualTo(
				removeVersions(
						ClassPathFiles.readString("codeql/graal-expected.yaml")
				)
		);
	}

	@Test
	public void testGraalProjectSkipsNativeInAutobuild() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				"java graalvm-community-25.0.2\n"
		);
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		assertThat(
				FilesSilent.readString(
						context.resolve(
								".github/workflows/codeql-analysis.yaml"
						)
				)
		).containsPattern(
				"(?s)name: Autobuild.*?SKIP_GRAALVM_NATIVE_IMAGE_BUILD: true"
						+ ".*?name: Perform CodeQL Analysis"
		);
	}

	@Test
	public void testJavaProjectHasNoSkipVariable() throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		assertThat(
				FilesSilent.readString(
						context.resolve(
								".github/workflows/codeql-analysis.yaml"
						)
				)
		).doesNotContain("SKIP_GRAALVM_NATIVE_IMAGE_BUILD");
	}

	@Test
	public void testJavaProjectWithWrapperSetsItUpBeforeTheBuild()
			throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();

		new CodeQlAnalysisChore().doit(context);

		assertThat(
				FilesSilent.readString(
						context.resolve(
								".github/workflows/codeql-analysis.yaml"
						)
				)
		).containsPattern(
				"(?s)uses: ArloL/setup-maven-wrapper@.*?name: Build with Maven"
		);
	}

	/**
	 * Autobuild runs {@code clean}, whose plugin the shared Maven cache never
	 * holds.
	 */
	@Test
	public void testJavaProjectWithWrapperBuildsWithoutAutobuild()
			throws Exception {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));

		assertThat(codeQlWorkflowAfterChore()).contains("""
				    - name: Build with Maven
				      if: matrix.language == 'java-kotlin'
				      run: |
				        set -o xtrace
				        ./mvnw \\
				          --batch-mode \\
				          -Daether.remoteRepositoryFilter.prefixes=false \\
				          -DskipTests \\
				          package
				    - name: Autobuild
				      if: matrix.language != 'java-kotlin'
				""");
	}

	@Test
	public void testGraalProjectWithWrapperSkipsNativeInMavenBuild()
			throws Exception {
		writeWrappedGraalProject();

		assertThat(codeQlWorkflowAfterChore()).contains("""
				    - name: Build with Maven
				      if: matrix.language == 'java-kotlin'
				      env:
				        SKIP_GRAALVM_NATIVE_IMAGE_BUILD: true
				      run: |
				""");
	}

	/** Only Autobuild finds a project outside the root. */
	@Test
	public void testWrapperOutsideTheRootKeepsAutobuild() throws Exception {
		FilesSilent.touch(extension.root().resolve("backend/pom.xml"));
		FilesSilent.touch(extension.root().resolve("backend/mvnw"));

		assertThat(codeQlWorkflowAfterChore())
				.contains("uses: ArloL/setup-maven-wrapper@")
				.containsPattern(
						"name: Autobuild\n +uses: github/codeql-action/autobuild@"
				)
				.doesNotContain("Build with Maven");
	}

	@Test
	public void testGitHubActionChoreLeavesTheMavenBuildAlone()
			throws Exception {
		writeWrappedGraalProject();
		String written = codeQlWorkflowAfterChore();

		new GitHubActionChore().doit(publicContext());

		assertThat(
				extension.root()
						.resolve(".github/workflows/codeql-analysis.yaml")
		).content().isEqualTo(written);
	}

	private static final String SONAR_WORKFLOW = """
			name: SonarCloud

			permissions: {}

			jobs:
			  analyze:
			    # Dependency bumps don't need an analysis
			    if: github.event_name != 'pull_request'
			    runs-on: ubuntu-latest
			    timeout-minutes: 30
			    steps:
			    # shared
			    - uses: actions/cache@abc # v6.1.0
			      with:
			        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
			        path: ~/.m2/repository
			        restore-keys: ${{ runner.os }}-${{ runner.arch }}-maven-
			    - uses: actions/cache@abc # v6.1.0
			      with:
			        key: ${{ runner.os }}-sonar
			        path: ~/.sonar/cache
			    - name: Setup Maven wrapper
			      uses: ArloL/setup-maven-wrapper@abc # v1
			    - run: |
			        # Wait for the quality gate
			        ./mvnw \\
			          --batch-mode \\
			          -Daether.remoteRepositoryFilter.prefixes=false \\
			          verify \\
			          sonar:sonar
			""";

	@Test
	public void testRestoresTheCacheTheSonarJobSaves() throws Exception {
		assertCodeQlBesideSonar(SONAR_WORKFLOW, SONAR_WORKFLOW, true);
	}

	@Test
	public void testRestoresTheCacheASetupJavaSonarJobWillSave()
			throws Exception {
		writeWrappedProject();
		String saving = codeQlWorkflowAfterChore();
		int cache = SONAR_WORKFLOW.indexOf("    # shared");
		int next = SONAR_WORKFLOW.indexOf("    - uses:", cache + 40);
		workflow("sonarcloud.yaml", SONAR_WORKFLOW.substring(0, cache) + """
				    - uses: actions/setup-java@abc # v5.0.0
				      with:
				        cache: maven
				        distribution: temurin
				        java-version: 25
				""" + SONAR_WORKFLOW.substring(next));

		for (int run = 0; run < 2; run++) {
			assertThat(codeQlWorkflowAfterBothChores())
					.isEqualTo(restoring(saving));
		}
	}

	@Test
	public void testSavesTheCacheWithoutSonar() throws Exception {
		String other = SONAR_WORKFLOW.replace("sonar:sonar", "site");
		assertCodeQlBesideSonar(other, other, false);
	}

	@Test
	public void testSavesTheCacheTheSonarJobOnlyRestores() throws Exception {
		String restoring = restoring(SONAR_WORKFLOW);
		assertCodeQlBesideSonar(restoring, restoring, false);
	}

	@Test
	public void testSavesTheCacheWhenSonarSavesAnother() throws Exception {
		String other = SONAR_WORKFLOW.replace("}}-maven-", "}}-m2-");
		assertCodeQlBesideSonar(other, other, false);
	}

	@Test
	public void testSonarOnlyRestoresTheCacheTheLinuxBuildSaves()
			throws Exception {
		workflow(
				"main.yaml",
				"""
						permissions: {}

						jobs:
						  linux:
						    runs-on: ubuntu-latest
						    timeout-minutes: 5
						    steps:
						    - uses: actions/cache@abc # v6.1.0
						      with:
						        key: ${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}
						        path: ~/.m2/repository
						"""
		);
		assertCodeQlBesideSonar(
				SONAR_WORKFLOW,
				restoring(SONAR_WORKFLOW),
				true
		);
	}

	private void assertCodeQlBesideSonar(
			String sonar,
			String expectedSonar,
			boolean restores
	) throws Exception {
		writeWrappedProject();
		String before = codeQlWorkflowAfterChore();
		Path sonarPath = workflow("sonarcloud.yaml", sonar);

		for (int run = 0; run < 2; run++) {
			assertThat(codeQlWorkflowAfterBothChores())
					.isEqualTo(restores ? restoring(before) : before);
			assertThat(sonarPath).content().isEqualTo(expectedSonar);
		}
	}

	/** Leaves the cache of the Sonar analyzers alone. */
	private static String restoring(String workflow) {
		return workflow
				.replaceFirst("actions/cache@", "actions/cache/restore@");
	}

	private String codeQlWorkflowAfterBothChores() {
		codeQlWorkflowAfterChore();
		new GitHubActionChore().doit(publicContext());
		return FilesSilent.readString(
				extension.root()
						.resolve(".github/workflows/codeql-analysis.yaml")
		);
	}

	private Path workflow(String name, String content) {
		Path path = extension.root().resolve(".github/workflows/" + name);
		FilesSilent.writeString(path, content);
		return path;
	}

	private void writeWrappedProject() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));
	}

	private void writeWrappedGraalProject() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.touch(extension.root().resolve("mvnw"));
		FilesSilent.writeString(
				extension.root().resolve(".tool-versions"),
				"java graalvm-community-25.0.2\n"
		);
	}

	private ChoreContext publicContext() {
		return extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();
	}

	private String codeQlWorkflowAfterChore() {
		ChoreContext context = publicContext();
		new CodeQlAnalysisChore().doit(context);
		return FilesSilent.readString(
				context.resolve(".github/workflows/codeql-analysis.yaml")
		);
	}

	@Test
	public void testKeepsTheRepositorysNewerActionPins() throws Exception {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.randomGenerator(new FakeRandomGenerator())
				.build();
		Path workflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		FilesSilent.writeString(workflow, """
				jobs:
				  analyze:
				    steps:
				    - uses: github/codeql-action/init@abc123 # v999.0.0
				""");

		new CodeQlAnalysisChore().doit(context);

		assertThat(FilesSilent.readString(workflow))
				.contains("github/codeql-action/init@abc123 # v999.0.0")
				.contains("github/codeql-action/analyze@abc123 # v999.0.0");
	}

}
