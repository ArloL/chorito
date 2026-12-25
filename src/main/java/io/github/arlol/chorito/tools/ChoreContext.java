package io.github.arlol.chorito.tools;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

public class ChoreContext {

	@FunctionalInterface
	public interface BuilderRefresh {

		Builder refresh(Builder builder);

	}

	public static class Builder {

		private Path root;
		private List<Path> textFiles = List.of();
		private List<Path> files = List.of();
		private List<String> remotes = List.of();
		private List<String> branches = List.of();
		private RandomGenerator randomGenerator = new Random();
		private Clock clock = Clock.systemDefaultZone();
		private Function<String[], ProcessBuilderSilent> processBuilderFactory = ProcessBuilderSilent
				.factory();
		private Predicate<String> gitHubRepositoryIsPublic = _ -> false;
		private Function<String, Optional<String>> mavenDistributionSha256 = _ -> Optional
				.empty();
		private final BuilderRefresh builderRefresh;
		private final Consumer<Path> deleteIgnoredFiles;

		public Builder(
				Path root,
				BuilderRefresh builderRefresh,
				Consumer<Path> deleteIgnoredFiles
		) {
			this.root = root;
			this.builderRefresh = builderRefresh;
			this.deleteIgnoredFiles = deleteIgnoredFiles;
		}

		public Builder(ChoreContext choreContext) {
			this.root = choreContext.root();
			this.textFiles = choreContext.textFiles();
			this.files = choreContext.files();
			this.remotes = choreContext.remotes();
			this.branches = choreContext.branches();
			this.randomGenerator = choreContext.randomGenerator();
			this.clock = choreContext.clock();
			this.processBuilderFactory = choreContext.processBuilderFactory();
			this.gitHubRepositoryIsPublic = choreContext.gitHubRepositoryIsPublic;
			this.mavenDistributionSha256 = choreContext.mavenDistributionSha256;
			this.builderRefresh = choreContext.builderRefresh;
			this.deleteIgnoredFiles = choreContext.deleteIgnoredFiles;
		}

		public Path root() {
			return root;
		}

		public List<Path> textFiles() {
			return List.copyOf(textFiles);
		}

		public List<Path> files() {
			return List.copyOf(files);
		}

		public List<String> remotes() {
			return List.copyOf(remotes);
		}

		public List<String> branches() {
			return List.copyOf(branches);
		}

		public RandomGenerator randomGenerator() {
			return randomGenerator;
		}

		public Clock clock() {
			return clock;
		}

		public Function<String[], ProcessBuilderSilent> processBuilderFactory() {
			return processBuilderFactory;
		}

		public Predicate<String> gitHubRepositoryIsPublic() {
			return gitHubRepositoryIsPublic;
		}

		public Function<String, Optional<String>> mavenDistributionSha256() {
			return mavenDistributionSha256;
		}

		public Builder root(Path root) {
			this.root = root;
			return this;
		}

		public Builder textFiles(List<Path> textFiles) {
			this.textFiles = List.copyOf(textFiles);
			return this;
		}

		public Builder files(List<Path> files) {
			this.files = List.copyOf(files);
			return this;
		}

		public Builder remotes(List<String> remotes) {
			this.remotes = remotes.stream()
					.map(Builder::stripTrailingSlashes)
					.toList();
			return this;
		}

		private static String stripTrailingSlashes(String remote) {
			int end = remote.length();
			while (end > 0 && remote.charAt(end - 1) == '/') {
				end--;
			}
			return remote.substring(0, end);
		}

		public Builder branches(List<String> branches) {
			this.branches = List.copyOf(branches);
			return this;
		}

		public Builder randomGenerator(RandomGenerator randomGenerator) {
			this.randomGenerator = randomGenerator;
			return this;
		}

		public Builder clock(Clock clock) {
			this.clock = clock;
			return this;
		}

		public Builder processBuilderFactory(
				Function<String[], ProcessBuilderSilent> processBuilderFactory
		) {
			this.processBuilderFactory = processBuilderFactory;
			return this;
		}

		/**
		 * Answers whether the {@code owner/repo} it is given is a public
		 * repository on github.com. Defaults to never, so that nothing but
		 * {@link GitChoreContext} reaches out to the network.
		 */
		public Builder gitHubRepositoryIsPublic(
				Predicate<String> gitHubRepositoryIsPublic
		) {
			this.gitHubRepositoryIsPublic = gitHubRepositoryIsPublic;
			return this;
		}

		/**
		 * Answers the SHA-256 of a Maven version's bin.zip. Defaults to empty,
		 * for the same reason as {@link #gitHubRepositoryIsPublic(Predicate)}.
		 */
		public Builder mavenDistributionSha256(
				Function<String, Optional<String>> mavenDistributionSha256
		) {
			this.mavenDistributionSha256 = mavenDistributionSha256;
			return this;
		}

		public ChoreContext build() {
			return new ChoreContext(
					root,
					textFiles,
					files,
					remotes,
					branches,
					randomGenerator,
					clock,
					processBuilderFactory,
					gitHubRepositoryIsPublic,
					mavenDistributionSha256,
					builderRefresh,
					deleteIgnoredFiles
			);
		}

	}

	private final Path root;
	private final List<Path> textFiles;
	private final List<Path> files;
	private final List<String> remotes;
	private final List<String> branches;
	private final RandomGenerator randomGenerator;
	private final Clock clock;
	private final Function<String[], ProcessBuilderSilent> processBuilderFactory;
	private final Predicate<String> gitHubRepositoryIsPublic;
	private final Function<String, Optional<String>> mavenDistributionSha256;
	private final BuilderRefresh builderRefresh;
	private final Consumer<Path> deleteIgnoredFiles;

	public ChoreContext(
			Path root,
			List<Path> textFiles,
			List<Path> files,
			List<String> remotes,
			List<String> branches,
			RandomGenerator randomGenerator,
			Clock clock,
			Function<String[], ProcessBuilderSilent> processBuilderFactory,
			Predicate<String> gitHubRepositoryIsPublic,
			Function<String, Optional<String>> mavenDistributionSha256,
			BuilderRefresh builderRefresh,
			Consumer<Path> deleteIgnoredFilesConsumer
	) {
		this.root = root;
		this.textFiles = List.copyOf(textFiles);
		this.files = List.copyOf(files);
		this.remotes = List.copyOf(remotes);
		this.branches = List.copyOf(branches);
		this.randomGenerator = randomGenerator;
		this.clock = clock;
		this.processBuilderFactory = processBuilderFactory;
		this.gitHubRepositoryIsPublic = gitHubRepositoryIsPublic;
		this.mavenDistributionSha256 = mavenDistributionSha256;
		this.builderRefresh = builderRefresh;
		this.deleteIgnoredFiles = deleteIgnoredFilesConsumer;
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public Path root() {
		return root;
	}

	public List<Path> textFiles() {
		return List.copyOf(textFiles);
	}

	public List<Path> files() {
		return List.copyOf(files);
	}

	public List<String> remotes() {
		return List.copyOf(remotes);
	}

	/**
	 * Every branch name this checkout knows, local heads and remote-tracking
	 * branches alike, or empty when chorito is not looking at a git repository.
	 * <p>
	 * Both sources are needed because the two ways chorito runs see different
	 * halves. Under the chores workflow {@code actions/checkout} fetches a
	 * single branch at depth 1, so the local heads hold exactly the default
	 * branch and nothing else -- precisely the answer wanted. Run by hand from
	 * a feature branch of a full clone there may be no local {@code main} at
	 * all, only {@code origin/main}, and reading heads alone would report a
	 * repository with no trunk.
	 */
	public List<String> branches() {
		return List.copyOf(branches);
	}

	/**
	 * The trunk branch this repository actually uses, or empty when chorito
	 * cannot tell.
	 * <p>
	 * A chore writing a branch name into a workflow -- a trigger filter, a
	 * {@code github.ref} condition -- has to write the name the repository
	 * really has. A filter naming a branch that does not exist never matches,
	 * and a workflow that never runs reports nothing: no red check, no failed
	 * run, just silence. So empty means skip rather than guess, and a
	 * repository chorito cannot identify keeps whatever it already had.
	 * <p>
	 * {@code main} wins when both exist. That is how a repository which renamed
	 * and left the old branch lying around sheds its last reference to it.
	 */
	public Optional<String> mainBranch() {
		return Stream.of("main", "master")
				.filter(branches::contains)
				.findFirst();
	}

	/**
	 * Whether a remote points at a public repository on github.com.
	 * <p>
	 * A GitHub remote alone is not enough for the chores that ask: a private
	 * repository may be client code, which must not get an MIT licence, and
	 * cannot run code scanning. When chorito cannot tell, the answer is no -- a
	 * missing file is easier to notice and fix than a wrong licence.
	 */
	public boolean isPublicGitHubRepository() {
		return remotes.stream()
				.map(GitHubRepositories::nameOf)
				.flatMap(Optional::stream)
				.anyMatch(gitHubRepositoryIsPublic);
	}

	public RandomGenerator randomGenerator() {
		return randomGenerator;
	}

	public Optional<String> mavenDistributionSha256(String version) {
		return mavenDistributionSha256.apply(version);
	}

	public Path resolve(Path path) {
		return root().resolve(path);
	}

	public Path resolve(String path) {
		return root().resolve(path);
	}

	public Clock clock() {
		return clock;
	}

	public Function<String[], ProcessBuilderSilent> processBuilderFactory() {
		return processBuilderFactory;
	}

	public ProcessBuilderSilent newProcessBuilder(String... command) {
		return processBuilderFactory.apply(command);
	}

	public ChoreContext refresh() {
		return builderRefresh.refresh(toBuilder()).build();
	}

	public void deleteIgnoredFiles() {
		deleteIgnoredFiles.accept(root);
	}

}
