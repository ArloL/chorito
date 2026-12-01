package io.github.arlol.chorito.chores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.PathChoreContext;

import com.github.marschall.memoryfilesystem.MemoryFileSystemBuilder;

public class DependabotChoreTest {

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	private void doit() {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/ArloL/chorito.git"))
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> true)
				.build();
		new DependabotChore().doit(context);
	}

	@Test
	public void testWithNothing() {
		doit();

		assertThat(extension.relativePaths())
				.containsExactly(".github", ".github/dependabot.yml");
		assertThat(extension.root().resolve(".github/dependabot.yml")).content()
				.isEqualTo("""
						version: 2
						updates:
						- package-ecosystem: "github-actions"
						  directory: "/"
						  schedule:
						    interval: "monthly"
						  cooldown:
						    default-days: 7
						  open-pull-requests-limit: 10
						  groups:
						    github-codeql-action:
						      patterns:
						      - "github/codeql-action*"
						""");
	}

	@Test
	public void testPrivateRepositoryGetsNoCodeQlGroup() {
		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/example/example"))
				.gitHubRepositoryIsPublic(_ -> false)
				.build();

		new DependabotChore().doit(context);

		assertThat(extension.root().resolve(".github/dependabot.yml")).content()
				.isEqualTo("""
						version: 2
						updates:
						- package-ecosystem: "github-actions"
						  directory: "/"
						  schedule:
						    interval: "monthly"
						  cooldown:
						    default-days: 7
						  open-pull-requests-limit: 10
						""");
	}

	@Test
	public void testPackageJson() throws Exception {
		FilesSilent.touch(
				extension.root()
						.resolve("test-projects/vite-project/package.json")
		);

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "npm"
				  directory: "/test-projects/vite-project/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testTwoPackageJsons() throws Exception {
		FilesSilent.touch(extension.root().resolve("package.json"));
		FilesSilent.touch(
				extension.root()
						.resolve("test-projects/vite-project/package.json")
		);

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "npm"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				- package-ecosystem: "npm"
				  directory: "/test-projects/vite-project/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testTerraform() throws Exception {
		FilesSilent.touch(extension.root().resolve(".terraform.lock.hcl"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "terraform"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testDockerfile() throws Exception {
		FilesSilent.touch(extension.root().resolve("random.Dockerfile"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "docker"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testDockerfileLowercase() throws Exception {
		FilesSilent.touch(extension.root().resolve("random.dockerfile"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "docker"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testGoMod() throws Exception {
		FilesSilent.touch(extension.root().resolve("go.mod"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "gomod"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testGoModInSubdirectory() throws Exception {
		FilesSilent.createDirectories(extension.root().resolve("services/api"));
		FilesSilent.touch(extension.root().resolve("services/api/go.mod"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "gomod"
				  directory: "/services/api/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testKeepExistingSettings() throws Exception {
		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		FilesSilent.writeString(dependabot, """
				version: 2
				updates:
				  - package-ecosystem: "github-actions"
				    open-pull-requests-limit: 15
				    directory: "/"
				    schedule:
				      interval: "monthly"
				    cooldown:
				      default-days: 7
				""");

		doit();

		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  open-pull-requests-limit: 15
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	public void testGitHubActionsComposite() throws Exception {
		String compositeAction = """
				name: hello

				inputs:
				  name:
				    required: true
				    type: string

				runs:
				  using: composite
				  steps:
				    - shell: bash
				      run: |
				        echo "Hello ${{ inputs.name }}"
				""";
		FilesSilent.writeString(
				extension.root().resolve(".github/actions/hello/action.yml"),
				compositeAction
		);
		FilesSilent.writeString(
				extension.root().resolve(".github/actions/bye/action.yaml"),
				compositeAction
		);

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "github-actions"
				  directory: "/.github/actions/hello/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "github-actions"
				  directory: "/.github/actions/bye/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	void compositeActionDirectoryUsesForwardSlashesOnWindows()
			throws Exception {
		try (FileSystem windows = MemoryFileSystemBuilder.newWindows()
				.build()) {
			Path root = windows.getPath("C:\\a\\repo");
			FilesSilent.writeString(
					root.resolve(".github\\actions\\hello\\action.yml"),
					"runs:\n  using: composite\n"
			);

			new DependabotChore().doit(
					PathChoreContext.newBuilder(root)
							.build()
							.toBuilder()
							.remotes(
									List.of(
											"https://github.com/example/example"
									)
							)
							.build()
			);

			assertThat(root.resolve(".github\\dependabot.yml")).content()
					.contains("  directory: \"/.github/actions/hello/\"\n")
					.doesNotContain("\\");
		}
	}

	@Test
	public void testGitHubActionsNode() throws Exception {
		String nodeAction = """
				name: 'Hello World'
				description: 'Greet someone and record the time'
				inputs:
				  who-to-greet:  # id of input
				    description: 'Who to greet'
				    required: true
				    default: 'World'
				outputs:
				  time: # id of output
				    description: 'The time we greeted you'
				runs:
				  using: 'node20'
				  main: 'index.js'
				""";
		FilesSilent.writeString(
				extension.root().resolve(".github/actions/hello/actions.yml"),
				nodeAction
		);

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	public void testMavenMultiModuleProject() throws Exception {
		FilesSilent.writeString(extension.root().resolve("pom.xml"), """
				<project>
				    <modelVersion>4.0.0</modelVersion>
				    <groupId>com.example</groupId>
				    <artifactId>parent</artifactId>
				    <version>1.0-SNAPSHOT</version>
				    <packaging>pom</packaging>
				    <modules>
				        <module>module-a</module>
				    </modules>
				</project>
				""");
		FilesSilent
				.writeString(extension.root().resolve("module-a/pom.xml"), """
						<project>
						    <modelVersion>4.0.0</modelVersion>
						    <parent>
						        <groupId>com.example</groupId>
						        <artifactId>parent</artifactId>
						        <version>1.0-SNAPSHOT</version>
						        <relativePath>../pom.xml</relativePath>
						    </parent>
						    <artifactId>module-a</artifactId>
						</project>
						""");

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "maven"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	public void testMaintainSettingsWithTrailingSlash() throws Exception {
		// given
		FilesSilent.touch(extension.root().resolve("subdir/pom.xml"));
		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		FilesSilent.writeString(dependabot, """
				version: 2
				updates:
				  - package-ecosystem: "maven"
				    open-pull-requests-limit: 15
				    directory: "/subdir"
				    schedule:
				      interval: "monthly"
				""");

		// when
		doit();

		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "maven"
				  open-pull-requests-limit: 15
				  directory: "/subdir"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	public void testUpdateIntervalToMonthly() throws Exception {
		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		FilesSilent.writeString(dependabot, """
				version: 2
				updates:
				  - package-ecosystem: "github-actions"
				    open-pull-requests-limit: 1
				    directory: "/"
				    schedule:
				      interval: "daily"
				""");

		doit();

		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  open-pull-requests-limit: 10
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				""");
	}

	@Test
	public void testPyprojectToml() throws Exception {
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "pip"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testPyprojectTomlWithUvLock() throws Exception {
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));
		FilesSilent.touch(extension.root().resolve("uv.lock"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "uv"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testUvLockOnlyAppliesToItsOwnDirectory() throws Exception {
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));
		FilesSilent.touch(extension.root().resolve("app/pyproject.toml"));
		FilesSilent.touch(extension.root().resolve("app/uv.lock"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "pip"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				- package-ecosystem: "uv"
				  directory: "/app/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testExistingPipEntryBecomesUv() throws Exception {
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));
		FilesSilent.touch(extension.root().resolve("uv.lock"));
		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		FilesSilent.writeString(dependabot, """
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "pip"
				  directory: "/"
				  schedule:
				    interval: "weekly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");

		doit();

		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "uv"
				  directory: "/"
				  schedule:
				    interval: "weekly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testPipfileKeepsPipNextToUvLock() throws Exception {
		FilesSilent.touch(extension.root().resolve("Pipfile"));
		FilesSilent.touch(extension.root().resolve("pyproject.toml"));
		FilesSilent.touch(extension.root().resolve("uv.lock"));

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "pip"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				- package-ecosystem: "uv"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

	@Test
	public void testDevcontainerJson() throws Exception {
		FilesSilent.touch(
				extension.root().resolve(".devcontainer/devcontainer.json")
		);

		doit();

		Path dependabot = extension.root().resolve(".github/dependabot.yml");
		assertThat(dependabot).content().isEqualTo("""
				version: 2
				updates:
				- package-ecosystem: "github-actions"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				  groups:
				    github-codeql-action:
				      patterns:
				      - "github/codeql-action*"
				- package-ecosystem: "devcontainers"
				  directory: "/"
				  schedule:
				    interval: "monthly"
				  cooldown:
				    default-days: 7
				  open-pull-requests-limit: 10
				""");
	}

}
