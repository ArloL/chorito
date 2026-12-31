package io.github.arlol.chorito.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class GitChoreContextTest {

	@TempDir
	Path tempDir;

	@Test
	void testHasGitHubRemote() throws Exception {
		assertThat(GitChoreContext.newBuilder(".").build().remotes())
				.isNotEmpty();
	}

	@Test
	void testSkipsUntrackedIgnoredFiles() throws Exception {
		Path root = tempDir.toAbsolutePath().normalize();
		Path gitignore = root.resolve("nested/.gitignore");
		Path untracked = root.resolve("nested/untracked.txt");
		try (Git git = Git.init().setDirectory(root.toFile()).call()) {
			FilesSilent.writeString(gitignore, "package.json\n");
			FilesSilent.writeString(root.resolve("nested/package.json"), "{}");
			FilesSilent.writeString(untracked, "text");
		}

		ChoreContext context = GitChoreContext.newBuilder(root.toString())
				.build();

		assertThat(context.textFiles())
				.containsExactlyInAnyOrder(gitignore, untracked);
		assertThat(context.files())
				.containsExactlyInAnyOrder(gitignore, untracked);
	}

	@Test
	void testKeepsTrackedFilesThatMatchAnIgnoreRule() throws Exception {
		Path root = tempDir.toAbsolutePath().normalize();
		Path packageJson = root.resolve("package.json");
		try (Git git = Git.init().setDirectory(root.toFile()).call()) {
			FilesSilent.writeString(packageJson, "{}");
			git.add().addFilepattern("package.json").call();
			FilesSilent
					.writeString(root.resolve(".gitignore"), "package.json\n");
		}

		ChoreContext context = GitChoreContext.newBuilder(root.toString())
				.build();

		assertThat(context.textFiles()).contains(packageJson);
	}

}
