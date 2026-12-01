package io.github.arlol.chorito.chores;

import java.nio.file.Path;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.DependabotConfigFile;
import io.github.arlol.chorito.tools.DirectoryStreams;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.MyPaths;

public class DependabotChore implements Chore {

	DependabotConfigFile dependabotConfigFile = new DependabotConfigFile();

	@Override
	public ChoreContext doit(ChoreContext context) {
		if (context.remotes()
				.stream()
				.noneMatch(s -> s.startsWith("https://github.com"))
				&& context.textFiles()
						.stream()
						.map(MyPaths::getParent)
						.noneMatch(path -> path.endsWith(".github"))) {
			return context;
		}
		Path dependabotYml = context.resolve(".github/dependabot.yml");
		if (FilesSilent.exists(dependabotYml)) {
			dependabotConfigFile = new DependabotConfigFile(
					FilesSilent.readString(dependabotYml)
			);
		} else {
			dependabotConfigFile = new DependabotConfigFile();
		}

		DirectoryStreams.rootMavenPoms(context)
				.map(path -> getRootRelativePath(context.root(), path))
				.distinct()
				.forEach(
						rootRelativePath -> dependabotConfigFile
								.addEcosystemInDirectory(
										"maven",
										rootRelativePath
								)
				);
		addEcosystemIfFileExists("Gemfile.lock", "bundler", context);
		dependabotConfigFile.addEcosystemInDirectory("github-actions", "/");
		addEcosystemIfFileNameMatches("(?i).*dockerfile", "docker", context);
		addEcosystemIfFileExists("Pipfile", "pip", context);
		addPyprojectTomlEcosystems(context);
		addEcosystemIfFileExists("package.json", "npm", context);
		addEcosystemIfFileExists("go.mod", "gomod", context);
		addEcosystemIfFileExists("build.gradle", "gradle", context);
		addEcosystemIfFileExists(".terraform.lock.hcl", "terraform", context);
		addEcosystemIfFileExists(
				"devcontainer.json",
				"devcontainers",
				context,
				MyPaths::getParent
		);

		addCompositeGitHubActions(context);

		dependabotConfigFile.changeDailyScheduleToMonthly();
		dependabotConfigFile.addCooldownIfMissing();
		dependabotConfigFile.addOpenPullRequestsLimitIfMissing();
		// The group only exists for the workflow CodeQlAnalysisChore writes.
		if (context.isPublicGitHubRepository()) {
			dependabotConfigFile.addGitHubCodeQlActionGroupIfMissing();
		}

		FilesSilent.writeString(dependabotYml, dependabotConfigFile.asString());

		return context;
	}

	/**
	 * A pyproject.toml with a uv.lock next to it needs the uv ecosystem:
	 * Dependabot's pip ecosystem bumps pyproject.toml but leaves uv.lock stale,
	 * which breaks {@code uv sync --locked}. An existing pip entry for such a
	 * directory is switched to uv, unless a Pipfile there still needs pip.
	 */
	private void addPyprojectTomlEcosystems(ChoreContext context) {
		Set<Path> textFiles = Set.copyOf(context.textFiles());
		Predicate<Path> hasUvLock = path -> textFiles
				.contains(path.resolveSibling("uv.lock"));
		addEcosystemIfFilterMatches(
				context,
				path -> path.endsWith("pyproject.toml")
						&& !hasUvLock.test(path),
				"pip",
				Function.identity()
		);
		context.textFiles()
				.stream()
				.filter(path -> path.endsWith("pyproject.toml"))
				.filter(hasUvLock)
				.forEach(path -> {
					String rootRelativePath = getRootRelativePath(
							context.root(),
							context.resolve(path)
					);
					if (!textFiles.contains(path.resolveSibling("Pipfile"))) {
						dependabotConfigFile.replaceEcosystemInDirectory(
								"pip",
								"uv",
								rootRelativePath
						);
					}
					dependabotConfigFile
							.addEcosystemInDirectory("uv", rootRelativePath);
				});
	}

	private void addCompositeGitHubActions(ChoreContext context) {
		addEcosystemIfFilterMatches(context, path -> {
			if (path.endsWith("action.yml") || path.endsWith("action.yaml")) {
				return FilesSilent.readString(path)
						.contains("using: composite");
			}
			return false;
		}, "github-actions", Function.identity());
	}

	private void addEcosystemIfFileExists(
			String fileName,
			String ecosystem,
			ChoreContext context
	) {
		addEcosystemIfFileExists(
				fileName,
				ecosystem,
				context,
				Function.identity()
		);
	}

	private void addEcosystemIfFileExists(
			String fileName,
			String ecosystem,
			ChoreContext context,
			Function<Path, Path> transformFilePathToDirectory
	) {
		addEcosystemIfFilterMatches(context, path -> {
			return path.endsWith(fileName);
		}, ecosystem, transformFilePathToDirectory);
	}

	private void addEcosystemIfFileNameMatches(
			String fileNamePattern,
			String ecosystem,
			ChoreContext context
	) {
		addEcosystemIfFileNameMatches(
				fileNamePattern,
				ecosystem,
				context,
				Function.identity()
		);
	}

	private void addEcosystemIfFileNameMatches(
			String fileNamePattern,
			String ecosystem,
			ChoreContext context,
			Function<Path, Path> transformFilePathToDirectory
	) {
		addEcosystemIfFilterMatches(context, path -> {
			return MyPaths.getFileNameAsString(path).matches(fileNamePattern);
		}, ecosystem, transformFilePathToDirectory);
	}

	private void addEcosystemIfFilterMatches(
			ChoreContext context,
			Predicate<? super Path> predicate,
			String ecosystem,
			Function<Path, Path> transformFilePathToDirectory
	) {
		context.textFiles()
				.stream()
				.filter(predicate)
				.map(context::resolve)
				.map(transformFilePathToDirectory)
				.map(path -> getRootRelativePath(context.root(), path))
				.distinct()
				.forEach(rootRelativePath -> {
					dependabotConfigFile.addEcosystemInDirectory(
							ecosystem,
							rootRelativePath
					);
				});
	}

	/**
	 * The directory as dependabot.yml names it, with forward slashes whatever
	 * the platform: on Windows a {@link Path} prints with backslashes, which
	 * Dependabot does not read and which never match the entry written
	 * elsewhere, so the chore would add a duplicate.
	 */
	private String getRootRelativePath(Path root, Path path) {
		Path relative = root.relativize(path.getParent());
		String rootRelativePath = relative.toString()
				.replace(relative.getFileSystem().getSeparator(), "/");
		if (!rootRelativePath.startsWith("/")) {
			rootRelativePath = "/" + rootRelativePath;
		}
		if (!rootRelativePath.endsWith("/")) {
			rootRelativePath += "/";
		}
		return rootRelativePath;
	}

}
