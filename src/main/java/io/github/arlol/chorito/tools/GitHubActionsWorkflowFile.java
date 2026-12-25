package io.github.arlol.chorito.tools;

import static io.github.arlol.chorito.tools.Yamls.copyValue;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsMap;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsNode;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsSequence;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsTuple;
import static io.github.arlol.chorito.tools.Yamls.getYamlPath;
import static io.github.arlol.chorito.tools.Yamls.newMap;
import static io.github.arlol.chorito.tools.Yamls.newScalar;
import static io.github.arlol.chorito.tools.Yamls.newSequence;
import static io.github.arlol.chorito.tools.Yamls.newTuple;
import static io.github.arlol.chorito.tools.Yamls.nodeAsMap;
import static io.github.arlol.chorito.tools.Yamls.removeKey;
import static io.github.arlol.chorito.tools.Yamls.scalarValue;
import static io.github.arlol.chorito.tools.Yamls.setKey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;

public class GitHubActionsWorkflowFile {

	private static final String STEPS = "steps";
	private static final String PERMISSIONS = "permissions";
	private static final String TIMEOUT_MINUTES = "timeout-minutes";
	private static final String MAIN_BRANCH = "main";
	private static final String PUSH = "push";
	private static final String PULL_REQUEST = "pull_request";
	private static final String WORKFLOW_DISPATCH = "workflow_dispatch";
	private static final String TYPES = "types";
	private static final String REOPENED = "reopened";
	private static final List<String> ON_BRANCH_TRIGGERS = List
			.of(PUSH, PULL_REQUEST);
	private static final List<String> PUSH_REF_FILTERS = List
			.of("branches", "branches-ignore", "tags", "tags-ignore");
	private static final String SETUP_JAVA_ACTION = "actions/setup-java";
	private static final String JAVA_VERSION_FILE = "java-version-file";
	private static final String TOOL_VERSIONS = ".tool-versions";
	private static final String ENV = "env";
	private static final String WITH = "with";
	public static final String SETUP_MAVEN_WRAPPER = "ArloL/setup-maven-wrapper";
	private static final String CACHE_ACTION = "actions/cache";
	private static final String CACHE_RESTORE_ACTION = "actions/cache/restore";
	private static final String MAVEN_CACHE_ID = "maven-cache";
	private static final String MAVEN_REPOSITORY = "~/.m2/repository";
	/** The key every Maven cache step chorito hands out uses. */
	public static final String MAVEN_CACHE_KEY = "${{ runner.os }}-${{ runner.arch }}-maven-${{ hashFiles('**/pom.xml') }}";
	/** The last line of a build that publishes nothing. */
	public static final String VERIFY = "  verify\n";
	/** What the linux build ends with instead when deploy publishes it. */
	public static final String STAGE_PACKAGE = """
			  -Dmaven.install.skip=true \\
			  -DaltDeploymentRepository="staging::file://${PWD}/target/staging" \\
			  deploy
			""";
	public static final String UPLOAD_STAGED_PACKAGE_STEP = "Upload the staged package";
	private static final String UPLOAD_ARTIFACT_ACTION = "actions/upload-artifact";
	private static final String DOWNLOAD_ARTIFACT_ACTION = "actions/download-artifact";
	private static final String PUBLISH_STEP = "Publish to GitHub Packages Apache Maven";
	private static final String CACHE_MODE = "cache-mode";
	private static final String PUBLISH_ARG = "-DaltDeploymentRepository=\"github::https://maven.pkg.github.com/${GITHUB_REPOSITORY}\"";
	/** What a deploy script passes to publish, not to build the package. */
	private static final Set<String> PUBLISH_LINES = Set.of(
			"set -o xtrace",
			"./mvnw",
			"--batch-mode",
			"--settings .github/maven-settings.xml",
			PUBLISH_ARG,
			"deploy"
	);
	private static final Set<String> PUBLISH_ENV = Set
			.of("GITHUB_TOKEN", JavaVersions.SKIP_NATIVE_IMAGE_ENV);
	private static final Pattern USES_VERSION = Pattern
			.compile("(?m)^([ \\t-]*uses:[^@\\n]*)@[^\\n]*");
	private static final Pattern USES_PIN = Pattern.compile(
			"(?m)^([ \\t-]*uses:[ \\t]*)([^@\\s]+)@([0-9a-f]+[ \\t]*#[ \\t]*(v?\\d++(?:\\.\\d++)*+))[ \\t]*$"
	);
	/**
	 * The pins Renovate's customManagers:githubActionsVersions preset updates:
	 * a "# renovate:" comment above an env var ending in _VERSION.
	 */
	private static final Pattern TOOL_VERSION = Pattern.compile(
			"(?m)^([ \\t]*# renovate: [^\\n]*\\n[ \\t]*[A-Za-z0-9_]+_VERSION\\s*:)[^\\n]*"
	);
	/** A {@link #TOOL_VERSION} with a plain version, keyed by its depName. */
	private static final Pattern TOOL_PIN = Pattern.compile(
			"(?m)^([ \\t]*# renovate: [^\\n]*?depName=(\\S+)[^\\n]*\\n[ \\t]*[A-Za-z0-9_]+_VERSION[ \\t]*:[ \\t]*)(v?\\d++(?:\\.\\d++)*+)[ \\t]*$"
	);

	/**
	 * Runs {@code change} against every workflow of {@code context}, writing
	 * back only the ones it actually changed.
	 * <p>
	 * The chores that rewrite workflows communicate through the files
	 * themselves, each one re-reading what the last wrote. The read, the
	 * compare and the conditional write are the protocol that makes that safe
	 * -- a workflow rewritten with no change still churns the file and the
	 * commit -- and it was spelled out separately in four places. Stated once
	 * here, a chore says what it changes and nothing else.
	 * <p>
	 * Versions are ignored when deciding whether anything changed, so a
	 * workflow whose action or tool pins Renovate has bumped is not rewritten
	 * back.
	 */
	public static void updateEach(
			ChoreContext context,
			Consumer<GitHubActionsWorkflowFile> change
	) {
		DirectoryStreams.githubWorkflows(context).forEach(path -> {
			var workflow = new GitHubActionsWorkflowFile(
					FilesSilent.readString(path)
			);
			String before = workflow.asStringWithoutVersions();
			change.accept(workflow);
			if (!workflow.asStringWithoutVersions().equals(before)) {
				FilesSilent.writeString(path, workflow.asString());
			}
		});
	}

	public static String removeVersions(String input) {
		String withoutUses = USES_VERSION.matcher(input).replaceAll("$1@\n");
		return TOOL_VERSION.matcher(withoutUses).replaceAll("$1");
	}

	public static boolean pinsToolVersions(String input) {
		return TOOL_VERSION.matcher(input).find();
	}

	private Optional<Node> root;

	public GitHubActionsWorkflowFile(String content) {
		root = Yamls.load(content);
	}

	public GitHubActionsWorkflowFile copy() {
		return new GitHubActionsWorkflowFile(asString());
	}

	/**
	 * Takes every action pin and Renovate-annotated tool version
	 * {@code existing} holds at a newer version, so a template older than the
	 * repository's Renovate updates does not set it back. Action pins are keyed
	 * by repository, so {@code actions/cache/restore} takes the pin of
	 * {@code actions/cache}: one release ships both. Tool versions are keyed by
	 * their Renovate depName.
	 */
	public void keepNewerPinsFrom(GitHubActionsWorkflowFile existing) {
		Map<String, String> newest = new HashMap<>();
		Matcher pins = USES_PIN.matcher(existing.asString());
		while (pins.find()) {
			newest.merge(
					actionRepository(pins.group(2)),
					pins.group(3),
					(a, b) -> isNewer(b, a) ? b : a
			);
		}
		String kept = USES_PIN.matcher(asString()).replaceAll(pin -> {
			String theirs = newest.get(actionRepository(pin.group(2)));
			String ref = theirs != null && isNewer(theirs, pin.group(3))
					? theirs
					: pin.group(3);
			return Matcher
					.quoteReplacement(pin.group(1) + pin.group(2) + "@" + ref);
		});
		Map<String, String> newestTools = new HashMap<>();
		Matcher tools = TOOL_PIN.matcher(existing.asString());
		while (tools.find()) {
			newestTools.merge(
					tools.group(2),
					tools.group(3),
					(a, b) -> isNewer(b, a) ? b : a
			);
		}
		kept = TOOL_PIN.matcher(kept).replaceAll(pin -> {
			String theirs = newestTools.get(pin.group(2));
			String version = theirs != null && isNewer(theirs, pin.group(3))
					? theirs
					: pin.group(3);
			return Matcher.quoteReplacement(pin.group(1) + version);
		});
		root = Yamls.load(kept);
	}

	private static String actionRepository(String action) {
		String[] parts = action.split("/", 3);
		return parts.length < 2 ? action : parts[0] + "/" + parts[1];
	}

	private static boolean isNewer(String pin, String than) {
		int[] a = pinVersion(pin);
		int[] b = pinVersion(than);
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			int compared = Integer
					.compare(i < a.length ? a[i] : 0, i < b.length ? b[i] : 0);
			if (compared != 0) {
				return compared > 0;
			}
		}
		return false;
	}

	private static int[] pinVersion(String pin) {
		String version = pin.substring(pin.indexOf('#') + 1).strip();
		return Arrays.stream(version.replaceFirst("^v", "").split("\\."))
				.mapToInt(Integer::parseInt)
				.toArray();
	}

	public String asStringWithoutVersions() {
		return removeVersions(asString());
	}

	public String asString() {
		return Yamls.asString(root);
	}

	public Optional<MappingNode> getJobs() {
		return getKeyAsMap(nodeAsMap(root), "jobs");
	}

	public Optional<MappingNode> getJob(String name) {
		return getKeyAsMap(getJobs(), name);
	}

	public boolean hasJob(String name) {
		return getJob(name).isPresent();
	}

	/**
	 * Replaces the job, keeping a {@code timeout-minutes} it already has.
	 */
	public void setJob(String name, Optional<MappingNode> newJob) {
		getJob(name).ifPresent(job -> {
			var timeout = getKeyAsNode(job, TIMEOUT_MINUTES);
			copyValue(newJob).accept(job);
			timeout.ifPresent(value -> setKey(job, TIMEOUT_MINUTES, value));
		});
	}

	/**
	 * Gives every job without a {@code timeout-minutes} the one of the job of
	 * the same name in {@code template}, and answers whether it added any. A
	 * job calling a reusable workflow gets none: GitHub rejects it there.
	 */
	public boolean addMissingTimeoutsFrom(GitHubActionsWorkflowFile template) {
		boolean added = false;
		for (String name : jobNames()) {
			var job = getJob(name);
			var timeout = getKeyAsNode(template.getJob(name), TIMEOUT_MINUTES);
			if (job.isEmpty() || timeout.isEmpty()
					|| getKeyAsNode(job, "uses").isPresent()
					|| getKeyAsNode(job, TIMEOUT_MINUTES).isPresent()) {
				continue;
			}
			setKey(job.orElseThrow(), TIMEOUT_MINUTES, timeout.orElseThrow());
			sortJobKeys(job.orElseThrow());
			added = true;
		}
		return added;
	}

	public void removeJob(String name) {
		removeKey(getJobs(), name);
	}

	/**
	 * Puts {@code job} under {@code name} as the first job, or does nothing
	 * when there is already a job of that name.
	 */
	public void putJobFirst(String name, Optional<MappingNode> job) {
		if (job.isEmpty() || getJobs().isEmpty() || hasJob(name)) {
			return;
		}
		MappingNode jobs = getJobs().orElseThrow();
		List<NodeTuple> tuples = new ArrayList<>(jobs.getValue());
		tuples.addFirst(newTuple(name, job.orElseThrow()));
		jobs.setValue(tuples);
	}

	/**
	 * Puts {@code job} under {@code name}, directly after the job called
	 * {@code afterName} when it is not there yet.
	 * <p>
	 * {@link #setJob} writes into a job that already exists and is silent when
	 * it does not, which is what the chores syncing a job from the template
	 * want. Adding a platform to a repository is the other case: the job has
	 * never been there, and appending it to the end of the file would put a
	 * build job below the release that waits on it.
	 */
	public void putJobAfter(
			String name,
			Optional<MappingNode> job,
			String afterName
	) {
		if (job.isEmpty() || getJobs().isEmpty()) {
			return;
		}
		if (hasJob(name)) {
			setJob(name, job);
			return;
		}
		MappingNode jobs = getJobs().orElseThrow();
		List<NodeTuple> tuples = new ArrayList<>(jobs.getValue());
		NodeTuple added = newTuple(name, job.orElseThrow());
		int after = indexOfKey(tuples, afterName);
		if (after < 0) {
			tuples.add(added);
		} else {
			tuples.add(after + 1, added);
		}
		jobs.setValue(tuples);
	}

	/**
	 * Adds {@code needed} to what {@code jobName} waits for, directly after
	 * {@code afterName}, and does nothing when it is already listed.
	 * <p>
	 * Only a {@code needs} written as a sequence is touched. The single-job
	 * form -- {@code needs: version} on every platform job -- is a scalar, and
	 * a job waiting on exactly one other is never the one a platform gets added
	 * to.
	 */
	public void addJobNeeds(String jobName, String needed, String afterName) {
		var needs = getKeyAsSequence(getJob(jobName), "needs");
		if (needs.isEmpty()) {
			return;
		}
		List<Node> values = new ArrayList<>(needs.orElseThrow().getValue());
		if (values.stream()
				.anyMatch(
						value -> scalarValue(Optional.of(value))
								.filter(needed::equals)
								.isPresent()
				)) {
			return;
		}
		int after = indexOfScalar(values, afterName);
		// Plain, so the added entry reads like the ones around it: newScalar
		// defaults to double quotes, and `- "linux-arm"` beside `- linux` is a
		// diff that says nothing.
		Node added = newScalar(needed, ScalarStyle.PLAIN);
		if (after < 0) {
			values.add(added);
		} else {
			values.add(after + 1, added);
		}
		setKey(getJob(jobName).orElseThrow(), "needs", newSequence(values));
	}

	/**
	 * Replaces the step of {@code jobName} called {@code stepName} with
	 * {@code step}, or does nothing when that step is not there.
	 */
	public void replaceStepByName(String jobName, String stepName, Node step) {
		var job = getJob(jobName);
		var stepsNode = getKeyAsSequence(job, STEPS);
		if (stepsNode.isEmpty()) {
			return;
		}
		List<Node> steps = new ArrayList<>(stepsNode.orElseThrow().getValue());
		for (int i = 0; i < steps.size(); i++) {
			if (scalarValue(getKeyAsNode(nodeAsMap(steps.get(i)), "name"))
					.filter(stepName::equals)
					.isPresent()) {
				steps.set(i, step);
				setKey(job.orElseThrow(), STEPS, newSequence(steps));
				return;
			}
		}
	}

	private static int indexOfKey(List<NodeTuple> tuples, String key) {
		for (int i = 0; i < tuples.size(); i++) {
			if (scalarValue(Optional.of(tuples.get(i).getKeyNode()))
					.filter(key::equals)
					.isPresent()) {
				return i;
			}
		}
		return -1;
	}

	private static int indexOfScalar(List<Node> values, String value) {
		for (int i = 0; i < values.size(); i++) {
			if (scalarValue(Optional.of(values.get(i))).filter(value::equals)
					.isPresent()) {
				return i;
			}
		}
		return -1;
	}

	public Optional<MappingNode> getOn() {
		return getKeyAsMap(nodeAsMap(root), "on");
	}

	public void setOn(Optional<MappingNode> newOn) {
		getOn().ifPresent(copyValue(newOn));
	}

	/**
	 * Replaces the triggers with those of {@code other}, in whatever form it
	 * writes them, and answers whether it had any.
	 */
	public boolean copyTriggersFrom(GitHubActionsWorkflowFile other) {
		var triggers = getKeyAsNode(nodeAsMap(other.root), "on");
		triggers.ifPresent(
				on -> nodeAsMap(root).ifPresent(map -> setKey(map, "on", on))
		);
		return triggers.isPresent();
	}

	/**
	 * Adds the top-level keys of {@code other} that this workflow lacks, each
	 * after the key it follows there, so that what a repository added around
	 * the template's keys survives the template. The {@code ownedKeys} are left
	 * to the caller.
	 */
	public void addTopLevelKeysFrom(
			GitHubActionsWorkflowFile other,
			String... ownedKeys
	) {
		var map = nodeAsMap(root);
		var otherMap = nodeAsMap(other.root);
		if (map.isEmpty() || otherMap.isEmpty()) {
			return;
		}
		List<NodeTuple> tuples = new ArrayList<>(map.orElseThrow().getValue());
		int position = 0;
		for (NodeTuple tuple : otherMap.orElseThrow().getValue()) {
			String key = keyName(tuple);
			if (List.of(ownedKeys).contains(key)) {
				continue;
			}
			int index = indexOfKey(tuples, key);
			if (index < 0) {
				tuples.add(position, tuple);
				position++;
			} else {
				position = index + 1;
			}
		}
		map.orElseThrow().setValue(tuples);
	}

	public Optional<SequenceNode> getOnSchedule() {
		return getKeyAsSequence(getOn(), "schedule");
	}

	public Optional<String> getOnScheduleCron() {
		return scalarValue(
				getYamlPath(root.orElseThrow(), "/on/schedule/0/cron").stream()
						.findFirst()
		);
	}

	public void setOnScheduleCron(String newCron) {
		setKey(
				nodeAsMap(
						getYamlPath(root.orElseThrow(), "/on/schedule/0")
								.stream()
								.findFirst()
								.orElseThrow()
				),
				"cron",
				newScalar(newCron, ScalarStyle.DOUBLE_QUOTED)
		);
	}

	/**
	 * Whether {@code on.push} is present with nothing written under it.
	 * <p>
	 * A bare push is the shape chorito shipped, and the only one safe to
	 * replace wholesale. Anything under push -- branches, tags, paths -- is
	 * somebody's decision, and rebuilding the block would discard it without
	 * saying so.
	 */
	public boolean hasBarePush() {
		return getOn().flatMap(on -> getKeyAsNode(on, "push"))
				.filter(push -> !(push instanceof MappingNode))
				.isPresent();
	}

	/**
	 * Whether {@code on.push} names the branches it runs for.
	 */
	public boolean hasOnPushBranches() {
		return getOn().flatMap(on -> getKeyAsMap(on, "push"))
				.flatMap(push -> getKeyAsSequence(push, "branches"))
				.isPresent();
	}

	/**
	 * Whether {@code on.pull_request} fires for {@code reopened} and nothing
	 * else.
	 * <p>
	 * That is the other half of the shape chorito shipped, and it is not only
	 * in main.yaml. A pull request opened from a fork, or by
	 * {@code GITHUB_TOKEN}, then creates no run at all: nothing to approve, a
	 * required check that never reports, auto-merge blocked.
	 */
	public boolean hasPullRequestOnlyForReopened() {
		return getOn().flatMap(on -> getKeyAsMap(on, PULL_REQUEST))
				.flatMap(pullRequest -> getKeyAsSequence(pullRequest, TYPES))
				.map(SequenceNode::getValue)
				.filter(
						types -> types.size() == 1 && scalarValue(types.get(0))
								.filter(REOPENED::equals)
								.isPresent()
				)
				.isPresent();
	}

	/**
	 * Moves branch builds from push to pull_request: push is filtered to
	 * {@code branch}, pull_request runs for its default activity types, and
	 * workflow_dispatch covers a branch with no pull request open.
	 * <p>
	 * A push already filtering on branches or tags is somebody's decision and
	 * stays; a paths filter is kept. A missing pull_request is added filtered
	 * to {@code branch}, a missing push is not -- the workflow never built the
	 * trunk on push before. Nothing orders the triggers, so push, pull_request
	 * and workflow_dispatch are put first to keep the block readable.
	 */
	public void narrowPushToTrunk(String branch) {
		getOn().ifPresent(on -> {
			getKeyAsNode(on, PUSH).ifPresent(push -> {
				if (!(push instanceof MappingNode filters)) {
					setKey(on, PUSH, branchFilter(branch));
				} else if (filters.getValue()
						.stream()
						.map(GitHubActionsWorkflowFile::keyName)
						.noneMatch(PUSH_REF_FILTERS::contains)) {
					List<NodeTuple> tuples = new ArrayList<>(
							branchFilter(branch).getValue()
					);
					tuples.addAll(filters.getValue());
					filters.setValue(tuples);
				}
			});
			if (hasPullRequestOnlyForReopened()) {
				removeKey(getKeyAsMap(on, PULL_REQUEST), TYPES);
			}
			if (getKeyAsNode(on, PULL_REQUEST).isEmpty()) {
				setKey(on, PULL_REQUEST, branchFilter(branch));
			}
			if (getKeyAsNode(on, WORKFLOW_DISPATCH).isEmpty()) {
				setKey(
						on,
						WORKFLOW_DISPATCH,
						new ScalarNode(Tag.NULL, "", ScalarStyle.PLAIN)
				);
			}
			sortTuples(on, TRIGGER_ORDER);
		});
	}

	/**
	 * Points existing push and pull_request branch filters at {@code branch}.
	 * <p>
	 * chorito's own workflows are the templates it ships, and they say
	 * {@code main} because that is the branch chorito uses. A repository still
	 * on {@code master} needs the same file with the name swapped: a filter
	 * naming a branch that does not exist matches nothing, and the workflow
	 * then never runs at all -- no failed run to notice, just silence.
	 */
	public void renameOnBranches(String branch) {
		if (MAIN_BRANCH.equals(branch)) {
			return;
		}
		getOn().ifPresent(on -> ON_BRANCH_TRIGGERS.forEach(trigger -> {
			getKeyAsMap(on, trigger).ifPresent(triggerNode -> {
				getKeyAsSequence(triggerNode, "branches").ifPresent(
						branches -> setKey(
								triggerNode,
								"branches",
								newSequence(
										branches.getValue()
												.stream()
												.map(
														node -> renamedBranch(
																node,
																branch
														)
												)
												.toList()
								)
						)
				);
			});
		}));
	}

	private static Node renamedBranch(Node node, String branch) {
		if (node instanceof ScalarNode scalar
				&& MAIN_BRANCH.equals(scalar.getValue())) {
			return newScalar(branch, ScalarStyle.PLAIN);
		}
		return node;
	}

	private static MappingNode branchFilter(String branch) {
		// A fresh node per call: two tuples sharing one node make the emitter
		// write an anchor and an alias instead of the block twice.
		return newMap(
				newTuple(
						"branches",
						newSequence(newScalar(branch, ScalarStyle.PLAIN))
				)
		);
	}

	public Optional<MappingNode> getEnv() {
		return getKeyAsMap(nodeAsMap(root), "env");
	}

	public void setEnv(Optional<MappingNode> newEnv) {
		getEnv().ifPresent(copyValue(newEnv));
	}

	public void removeEnv(String key) {
		removeKey(getEnv(), key);
		getEnv().ifPresent(env -> {
			if (env.getValue().isEmpty()) {
				removeEnv();
			}
		});
	}

	/**
	 * The template states the permissions a job needs, not the only ones it may
	 * have. A job that grants itself more -- a release attesting its assets
	 * needs attestations and id-token on top of contents -- keeps them, so the
	 * next chores run does not quietly take away what someone added on purpose.
	 * The price is that chorito cannot withdraw a permission once a job has it.
	 */
	private static void applyPermissions(
			MappingNode job,
			Optional<MappingNode> templatePermissions
	) {
		Optional<MappingNode> permissions = getKeyAsMap(job, PERMISSIONS);
		if (permissions.isPresent()) {
			var merged = new ArrayList<>(permissions.orElseThrow().getValue());
			for (NodeTuple required : templatePermissions
					.map(MappingNode::getValue)
					.orElse(List.of())) {
				String key = scalarValue(required.getKeyNode()).orElseThrow();
				merged.removeIf(
						t -> scalarValue(t.getKeyNode()).filter(key::equals)
								.isPresent()
				);
				merged.add(required);
			}
			sortTuples(
					permissions.orElseThrow(),
					merged,
					Comparator.comparing(
							t -> scalarValue(t.getKeyNode()).orElse("")
					)
			);
			return;
		}
		var permissionsTuple = new NodeTuple(
				new ScalarNode(Tag.STR, PERMISSIONS, ScalarStyle.PLAIN),
				templatePermissions.orElseThrow()
		);
		job.getValue().add(permissionsInsertionIndex(job), permissionsTuple);
	}

	/**
	 * Permissions belong after the keys that introduce a job, so this skips
	 * over them and stops at the first other key.
	 */
	private static int permissionsInsertionIndex(MappingNode job) {
		List<String> jobIntroduction = List.of("runs-on", "if", "needs");
		int index = 0;
		for (; index < job.getValue().size(); index++) {
			String detailKey = scalarValue(
					job.getValue().get(index).getKeyNode()
			).orElseThrow();
			if (!jobIntroduction.contains(detailKey)) {
				break;
			}
		}
		return index;
	}

	public void removeEnv() {
		removeKey(nodeAsMap(root), "env");
	}

	public void removeActionFromJob(String jobName, String actionName) {
		var jobNode = getJob(jobName);
		getKeyAsSequence(jobNode, STEPS).ifPresent(stepsNode -> {
			List<Node> nodes = stepsNode.getValue().stream().filter(step -> {
				return scalarValue(getKeyAsNode(nodeAsMap(step), "uses"))
						.filter(uses -> uses.startsWith(actionName))
						.isEmpty();
			}).toList();
			setKey(jobNode.orElseThrow(), STEPS, newSequence(nodes));
		});
	}

	public void setJobMatrixKey(String job, String key, List<String> values) {
		List<Node> nodes = new ArrayList<>();
		values.stream()
				.map(value -> newScalar(value, ScalarStyle.PLAIN))
				.forEach(scalar -> nodes.add(scalar));
		setKey(
				nodeAsMap(
						getYamlPath(
								getJob(job).orElseThrow(),
								"/strategy/matrix"
						)
				).getFirst(),
				key,
				newSequence(nodes)
		);
	}

	public void actionsCheckoutWithPersistCredentials() {
		for (NodeTuple jobTuple : getJobs().map(MappingNode::getValue)
				.orElse(List.of())) {
			var jobNode = nodeAsMap(jobTuple.getValueNode());

			getKeyAsSequence(jobNode, STEPS).ifPresent(stepsNode -> {
				List<Node> steps = stepsNode.getValue().stream().map(step -> {
					var stepNode = nodeAsMap(step);
					if (scalarValue(getKeyAsNode(stepNode, "uses"))
							.filter(
									uses -> uses.startsWith("actions/checkout@")
							)
							.isPresent()) {
						var withNode = getKeyAsMap(stepNode, "with")
								.orElse(newMap());
						var persistCredentialsNode = getKeyAsNode(
								withNode,
								"persist-credentials"
						).orElse(newScalar(false));
						setKey(
								withNode,
								"persist-credentials",
								persistCredentialsNode
						);
						setKey(stepNode, "with", withNode);
					}
					return step;
				}).toList();
				setKey(jobNode, STEPS, newSequence(steps));
			});
		}
	}

	/**
	 * Replaces every setup-java step with {@code miseStep}, followed by
	 * {@code mavenCacheStep} when the step cached Maven. A step reading a
	 * version file other than {@code .tool-versions} stays: a project checked
	 * out into a subdirectory keeps its version file there, out of mise's
	 * reach. Each use gets its own copy of the nodes, as one instance in two
	 * places is emitted as an anchor.
	 */
	public void replaceSetupJavaWithMise(Node miseStep, Node mavenCacheStep) {
		for (String jobName : jobNames()) {
			var job = getJob(jobName).orElseThrow();
			var stepsNode = getKeyAsSequence(Optional.of(job), STEPS);
			if (stepsNode.isEmpty()) {
				continue;
			}
			var replaced = new ArrayList<Node>();
			boolean changed = false;
			for (Node step : stepsNode.orElseThrow().getValue()) {
				var stepNode = nodeAsMap(step);
				var with = getKeyAsMap(stepNode, WITH);
				boolean setupJava = scalarValue(getKeyAsNode(stepNode, "uses"))
						.filter(
								uses -> uses.startsWith(SETUP_JAVA_ACTION + "@")
						)
						.isPresent();
				boolean keepsOtherFile = scalarValue(
						getKeyAsNode(with, JAVA_VERSION_FILE)
				).filter(file -> !TOOL_VERSIONS.equals(file)).isPresent();
				if (!setupJava || keepsOtherFile) {
					replaced.add(step);
					continue;
				}
				changed = true;
				replaced.add(deepCopy(miseStep));
				if (scalarValue(getKeyAsNode(with, "cache"))
						.filter("maven"::equals)
						.isPresent()) {
					replaced.add(deepCopy(mavenCacheStep));
				}
			}
			if (changed) {
				setKey(job, STEPS, newSequence(replaced));
			}
		}
	}

	private static Node deepCopy(Node node) {
		Node copy;
		if (node instanceof ScalarNode scalar) {
			copy = new ScalarNode(
					scalar.getTag(),
					scalar.getValue(),
					scalar.getScalarStyle()
			);
		} else if (node instanceof SequenceNode sequence) {
			copy = new SequenceNode(
					sequence.getTag(),
					sequence.getValue().stream().map(n -> deepCopy(n)).toList(),
					sequence.getFlowStyle()
			);
		} else {
			var map = (MappingNode) node;
			copy = new MappingNode(
					map.getTag(),
					map.getValue()
							.stream()
							.map(
									t -> new NodeTuple(
											deepCopy(t.getKeyNode()),
											deepCopy(t.getValueNode())
									)
							)
							.toList(),
					map.getFlowStyle()
			);
		}
		copy.setBlockComments(node.getBlockComments());
		copy.setInLineComments(node.getInLineComments());
		copy.setEndComments(node.getEndComments());
		return copy;
	}

	public List<String> jobNames() {
		return getJobs().map(MappingNode::getValue)
				.orElse(List.of())
				.stream()
				.map(tuple -> scalarValue(tuple.getKeyNode()).orElseThrow())
				.toList();
	}

	/** Sets {@code key} on the Maven-running steps of {@code jobName}. */
	public void setEnvOnMavenSteps(String jobName, String key, String value) {
		for (Node step : steps(jobName)) {
			var stepNode = nodeAsMap(step);
			if (!runsMaven(stepNode)) {
				continue;
			}
			var env = getKeyAsMap(stepNode, ENV).orElseGet(() -> {
				var newEnv = newMap();
				setKey(stepNode, ENV, newEnv);
				return newEnv;
			});
			boolean bool = "true".equals(value) || "false".equals(value);
			setKey(
					env,
					key,
					bool ? newScalar(Boolean.parseBoolean(value))
							: newScalar(value, ScalarStyle.PLAIN)
			);
		}
	}

	public void removeEnvFromMavenSteps(String jobName, String key) {
		for (Node step : steps(jobName)) {
			var stepNode = nodeAsMap(step);
			if (!runsMaven(stepNode)) {
				continue;
			}
			var env = getKeyAsMap(stepNode, ENV);
			removeKey(env, key);
			if (env.map(e -> e.getValue().isEmpty()).orElse(false)) {
				removeKey(Optional.of(stepNode), ENV);
			}
		}
	}

	/**
	 * Takes {@code key} from the Maven-running steps of {@code existing} onto
	 * those of the same job here, with its comments, so that replacing the job
	 * does not drop it.
	 */
	public void keepMavenEnvFrom(
			GitHubActionsWorkflowFile existing,
			String key
	) {
		for (String jobName : jobNames()) {
			var theirs = existing.steps(jobName)
					.stream()
					.map(step -> nodeAsMap(step))
					.filter(GitHubActionsWorkflowFile::runsMaven)
					.flatMap(
							step -> getKeyAsTuple(getKeyAsMap(step, ENV), key)
									.stream()
					)
					.findFirst();
			if (theirs.isEmpty()) {
				continue;
			}
			for (Node step : steps(jobName)) {
				var stepNode = nodeAsMap(step);
				if (!runsMaven(stepNode)) {
					continue;
				}
				var env = getKeyAsMap(stepNode, ENV);
				removeKey(env, key);
				List<NodeTuple> tuples = new ArrayList<>(
						env.map(MappingNode::getValue).orElse(List.of())
				);
				tuples.add(theirs.orElseThrow());
				setKey(stepNode, ENV, newMap(tuples));
				sortStepKeys(stepNode);
			}
		}
	}

	private static boolean runsMaven(MappingNode step) {
		return scalarValue(getKeyAsNode(step, "run"))
				.filter(run -> run.contains("mvnw"))
				.isPresent()
				|| scalarValue(getKeyAsNode(step, "uses"))
						.filter(
								uses -> uses.startsWith(
										"github/codeql-action/autobuild@"
								)
						)
						.isPresent();
	}

	/**
	 * Has the {@code linux} job stage the package and the {@code deploy} job
	 * only upload it, with the steps of {@code template}. Changes neither job
	 * unless both have the shape chorito hands out and {@code linux} already
	 * passes its build everything {@code deploy} does.
	 */
	public void publishStagedPackage(GitHubActionsWorkflowFile template) {
		var build = onlyStepRunning(WorkflowJobs.LINUX, VERIFY);
		var publish = onlyStepRunning(WorkflowJobs.DEPLOY, PUBLISH_ARG);
		if (build.isEmpty() || publish.isEmpty()
				|| !hasStepUsing(WorkflowJobs.LINUX, UPLOAD_ARTIFACT_ACTION)
				|| !needs(WorkflowJobs.LINUX).contains(WorkflowJobs.VERSION)
				|| !deploysStagedPackage(publish.orElseThrow())
				|| !passesWhatDeployDoes(
						build.orElseThrow(),
						publish.orElseThrow()
				)) {
			return;
		}
		replaceInRun(WorkflowJobs.LINUX, VERIFY, STAGE_PACKAGE);
		var upload = getStepUsing(WorkflowJobs.LINUX, UPLOAD_ARTIFACT_ACTION)
				.orElseThrow();
		replaceStep(
				WorkflowJobs.LINUX,
				upload,
				upload,
				template.getStepByName(
						WorkflowJobs.LINUX,
						UPLOAD_STAGED_PACKAGE_STEP
				).orElseThrow()
		);
		replaceStep(
				WorkflowJobs.DEPLOY,
				publish.orElseThrow(),
				template.getStepUsing(
						WorkflowJobs.DEPLOY,
						DOWNLOAD_ARTIFACT_ACTION
				).orElseThrow(),
				template.getStepByName(WorkflowJobs.DEPLOY, PUBLISH_STEP)
						.orElseThrow()
		);
		var deploy = getJob(WorkflowJobs.DEPLOY).orElseThrow();
		setKey(
				deploy,
				CACHE_MODE,
				getKeyAsNode(template.getJob(WorkflowJobs.DEPLOY), CACHE_MODE)
						.orElseThrow()
		);
		sortTuples(deploy, JOB_KEY_ORDER);
	}

	/**
	 * Whether {@code deploy} can do without a build: it waits for the package,
	 * runs only on the pushes {@code linux} uploads it for, and no other step
	 * builds or reads {@code target}.
	 */
	private boolean deploysStagedPackage(Node publish) {
		String condition = scalarValue(
				getKeyAsNode(getJob(WorkflowJobs.DEPLOY), "if")
		).orElse("");
		return needs(WorkflowJobs.DEPLOY)
				.containsAll(List.of(WorkflowJobs.VERSION, WorkflowJobs.LINUX))
				&& condition.contains("github.event_name == 'push'")
				&& !condition.contains("||")
				&& steps(WorkflowJobs.DEPLOY).stream()
						.filter(step -> step != publish)
						.noneMatch(
								step -> runsMaven(nodeAsMap(step))
										|| Yamls.asString(Optional.of(step))
												.contains("target")
						);
	}

	private boolean passesWhatDeployDoes(Node build, Node publish) {
		var deployLines = new HashSet<>(runLines(publish));
		deployLines.removeAll(PUBLISH_LINES);
		var deployEnv = buildEnv(WorkflowJobs.DEPLOY, publish);
		deployEnv.keySet().removeAll(PUBLISH_ENV);
		return runLines(build).containsAll(deployLines)
				&& buildEnv(WorkflowJobs.LINUX, build).entrySet()
						.containsAll(deployEnv.entrySet());
	}

	private static List<String> runLines(Node step) {
		return scalarValue(getKeyAsNode(nodeAsMap(step), "run")).orElseThrow()
				.lines()
				.map(line -> line.replaceFirst("\\\\$", "").strip())
				.toList();
	}

	private Map<String, String> buildEnv(String jobName, Node step) {
		Map<String, String> values = new HashMap<>();
		for (var env : List.of(
				getKeyAsMap(getJob(jobName), ENV),
				getKeyAsMap(nodeAsMap(step), ENV)
		)) {
			env.map(MappingNode::getValue)
					.orElse(List.of())
					.forEach(
							tuple -> values.put(
									keyName(tuple),
									scalarValue(tuple.getValueNode()).orElse("")
							)
					);
		}
		return values;
	}

	/**
	 * The only step of {@code jobName} whose script contains {@code text}, if
	 * it has nothing but a name, an env and that script.
	 */
	private Optional<Node> onlyStepRunning(String jobName, String text) {
		var running = steps(jobName).stream()
				.filter(
						step -> scalarValue(
								getKeyAsNode(nodeAsMap(step), "run")
						).filter(run -> run.contains(text)).isPresent()
				)
				.toList();
		return running.size() == 1 && nodeAsMap(running.getFirst()).getValue()
				.stream()
				.allMatch(
						tuple -> Set.of("name", ENV, "run")
								.contains(keyName(tuple))
				) ? Optional.of(running.getFirst()) : Optional.empty();
	}

	private List<String> needs(String jobName) {
		var needs = getKeyAsNode(getJob(jobName), "needs");
		return Yamls.nodeAsSequence(needs)
				.map(SequenceNode::getValue)
				.orElseGet(() -> needs.stream().toList())
				.stream()
				.flatMap(need -> scalarValue(need).stream())
				.toList();
	}

	private void replaceStep(String jobName, Node step, Node... replacements) {
		List<Node> steps = new ArrayList<>(steps(jobName));
		int index = steps.indexOf(step);
		steps.remove(index);
		steps.addAll(index, List.of(replacements));
		setKey(getJob(jobName).orElseThrow(), STEPS, newSequence(steps));
	}

	/** The step of {@code jobName} whose {@code name} is {@code stepName}. */
	public Optional<Node> getStepByName(String jobName, String stepName) {
		return steps(jobName).stream()
				.filter(
						step -> scalarValue(
								getKeyAsNode(nodeAsMap(step), "name")
						).filter(stepName::equals).isPresent()
				)
				.findFirst();
	}

	public void removeStepCondition(String jobName, String stepName) {
		removeKey(nodeAsMap(getStepByName(jobName, stepName)), "if");
	}

	public void removeStepId(String jobName, String actionName) {
		removeKey(nodeAsMap(getStepUsing(jobName, actionName)), "id");
	}

	public Optional<Node> getStepUsing(String jobName, String actionName) {
		return steps(jobName).stream()
				.filter(
						step -> scalarValue(
								getKeyAsNode(nodeAsMap(step), "uses")
						).filter(uses -> uses.startsWith(actionName + "@"))
								.isPresent()
				)
				.findFirst();
	}

	public boolean hasStepUsing(String jobName, String actionName) {
		return steps(jobName).stream()
				.anyMatch(
						step -> scalarValue(
								getKeyAsNode(nodeAsMap(step), "uses")
						).filter(uses -> uses.startsWith(actionName + "@"))
								.isPresent()
				);
	}

	/**
	 * Inserts {@code step} directly above the step called {@code stepName}, or
	 * does nothing when that step is not there.
	 */
	public void insertStepBefore(String jobName, String stepName, Node step) {
		var job = getJob(jobName);
		var stepsNode = getKeyAsSequence(job, STEPS);
		if (stepsNode.isEmpty()) {
			return;
		}
		List<Node> steps = new ArrayList<>(stepsNode.orElseThrow().getValue());
		for (int i = 0; i < steps.size(); i++) {
			if (scalarValue(getKeyAsNode(nodeAsMap(steps.get(i)), "name"))
					.filter(stepName::equals)
					.isPresent()) {
				steps.add(i, step);
				setKey(job.orElseThrow(), STEPS, newSequence(steps));
				return;
			}
		}
	}

	/**
	 * Replaces {@code target} with {@code replacement} in the script of every
	 * step of {@code jobName} that runs one, keeping the style it is written
	 * in.
	 */
	public void replaceInRun(
			String jobName,
			String target,
			String replacement
	) {
		for (Node step : steps(jobName)) {
			var stepNode = nodeAsMap(step);
			Yamls.getKeyAsScalar(stepNode, "run")
					.filter(run -> run.getValue().contains(target))
					.ifPresent(
							run -> setKey(
									stepNode,
									"run",
									newScalar(
											run.getValue()
													.replace(
															target,
															replacement
													),
											run.getScalarStyle()
									)
							)
					);
		}
	}

	/**
	 * Whether the script of a step of {@code jobName} contains {@code text}.
	 */
	public boolean runs(String jobName, String text) {
		return steps(jobName).stream()
				.anyMatch(
						step -> scalarValue(
								getKeyAsNode(nodeAsMap(step), "run")
						).filter(run -> run.contains(text)).isPresent()
				);
	}

	/** Whether any value anywhere in {@code jobName} contains {@code text}. */
	public boolean jobMentions(String jobName, String text) {
		return getJob(jobName)
				.map(job -> Yamls.asString(Optional.of((Node) job)))
				.filter(job -> job.contains(text))
				.isPresent();
	}

	/**
	 * Grants {@code permissions} to {@code jobName} on top of whatever it
	 * already has.
	 */
	public void grantJobPermissions(
			String jobName,
			Map<String, String> permissions
	) {
		var job = getJob(jobName);
		if (job.isEmpty()) {
			return;
		}
		var granted = newMap(
				permissions.entrySet()
						.stream()
						.map(
								e -> newTuple(
										newScalar(
												e.getKey(),
												ScalarStyle.PLAIN
										),
										newScalar(
												e.getValue(),
												ScalarStyle.PLAIN
										)
								)
						)
						.toList()
		);
		applyPermissions(job.orElseThrow(), Optional.of(granted));
	}

	/**
	 * Takes {@code permissions} away from every job that has them.
	 * <p>
	 * The counterpart to {@link #grantJobPermissions(String, Map)}, and the one
	 * thing a template needs that granting cannot do: chorito's own workflows
	 * grant themselves permissions no other repository has earned, and the
	 * templates are those workflows.
	 *
	 * @see Template
	 */
	public void revokeJobPermissions(Set<String> permissions) {
		for (NodeTuple jobTuple : getJobs().map(MappingNode::getValue)
				.orElse(List.of())) {
			var job = nodeAsMap(jobTuple.getValueNode());
			var granted = getKeyAsMap(job, PERMISSIONS);
			if (granted.isEmpty()) {
				continue;
			}
			var kept = granted.orElseThrow()
					.getValue()
					.stream()
					.filter(
							t -> scalarValue(t.getKeyNode())
									.filter(permissions::contains)
									.isEmpty()
					)
					.toList();
			if (kept.isEmpty()) {
				removeKey(Optional.of(job), PERMISSIONS);
			} else {
				granted.orElseThrow().setValue(new ArrayList<>(kept));
			}
		}
	}

	private List<Node> steps(String jobName) {
		return getKeyAsSequence(getJob(jobName), STEPS)
				.map(SequenceNode::getValue)
				.orElse(List.of());
	}

	/**
	 * Whether the release job hands the files under {@code target/artifacts} to
	 * whatever publishes the release. That is the path the attestation names as
	 * its subject, so a release publishing from anywhere else -- the older jobs
	 * attach assets one by one from their own paths -- answers false.
	 */
	public boolean releasePublishesAssets() {
		return jobMentions(WorkflowJobs.RELEASE, "target/artifacts/");
	}

	public void removeStepByName(String jobName, String stepName) {
		removeSteps(
				jobName,
				step -> scalarValue(getKeyAsNode(nodeAsMap(step), "name"))
						.filter(stepName::equals)
						.isPresent()
		);
	}

	/**
	 * Drops the upload plumbing from {@code jobs} when the {@code release} job
	 * never downloads artifacts: a library proving it works inside a native
	 * image rather than shipping one has nothing to collect. Keying on the
	 * download rather than on what the release publishes keeps the older
	 * release jobs, which attach assets from their own paths.
	 */
	public void removeUploadsUnlessReleaseDownloads(Iterable<String> jobs) {
		if (hasStepUsing(WorkflowJobs.RELEASE, "actions/download-artifact")) {
			return;
		}
		jobs.forEach(job -> {
			removeStepByName(job, "Move artifacts");
			removeStepUsing(job, "actions/upload-artifact");
		});
	}

	/**
	 * Drops every setup-maven-wrapper step when {@code context} has no
	 * {@code mvnw}: the action fails a job with no wrapper to set up.
	 */
	public void removeSetupMavenWrapperUnlessWrapped(ChoreContext context) {
		if (hasMavenWrapper(context)) {
			return;
		}
		jobNames().forEach(job -> removeStepUsing(job, SETUP_MAVEN_WRAPPER));
	}

	/**
	 * Whether a {@code mvnw} sits next to a {@code pom.xml}. A wrapper alone is
	 * a fixture, such as the ones setup-maven-wrapper tests itself with.
	 */
	public static boolean hasMavenWrapper(ChoreContext context) {
		return context.textFiles()
				.stream()
				.filter(file -> file.endsWith("mvnw"))
				.anyMatch(
						wrapper -> FilesSilent
								.exists(wrapper.resolveSibling("pom.xml"))
				);
	}

	/**
	 * Inserts {@code step} above the first Maven step of every job that runs
	 * Maven and has no setup-maven-wrapper step yet, so the wrapper's download
	 * gets retries rather than failing the build on one hiccup.
	 */
	public void setUpMavenWrapperBeforeMaven(Node step) {
		for (String jobName : jobNames()) {
			if (hasStepUsing(jobName, SETUP_MAVEN_WRAPPER)) {
				continue;
			}
			List<Node> steps = new ArrayList<>(steps(jobName));
			for (int i = 0; i < steps.size(); i++) {
				if (runsMaven(nodeAsMap(steps.get(i)))) {
					steps.add(i, deepCopy(step));
					setKey(
							getJob(jobName).orElseThrow(),
							STEPS,
							newSequence(steps)
					);
					break;
				}
			}
		}
	}

	/** Whether {@code jobName} saves the shared Maven cache. */
	public boolean savesMavenCache(String jobName) {
		return steps(jobName).stream()
				.anyMatch(
						step -> sharesMavenCache(nodeAsMap(step), CACHE_ACTION)
				);
	}

	/**
	 * Inserts {@code step} above the first Maven step after {@code jobName}'s
	 * shared Maven cache step. It runs only when that cache will be saved.
	 */
	public void insertStepOnMavenCacheMiss(String jobName, Node step) {
		List<Node> steps = new ArrayList<>(steps(jobName));
		MappingNode cache = null;
		for (int i = 0; i < steps.size(); i++) {
			var stepNode = nodeAsMap(steps.get(i));
			if (sharesMavenCache(stepNode, CACHE_ACTION)) {
				cache = stepNode;
			} else if (cache != null && runsMaven(stepNode)) {
				var id = scalarValue(getKeyAsNode(cache, "id"));
				if (id.isEmpty()) {
					setKey(
							cache,
							"id",
							newScalar(MAVEN_CACHE_ID, ScalarStyle.PLAIN)
					);
					sortStepKeys(cache);
				}
				var inserted = nodeAsMap(deepCopy(step));
				setKey(
						inserted,
						"if",
						newScalar(
								"steps." + id.orElse(MAVEN_CACHE_ID)
										+ ".outputs.cache-hit != 'true'",
								ScalarStyle.PLAIN
						)
				);
				steps.add(i, inserted);
				setKey(
						getJob(jobName).orElseThrow(),
						STEPS,
						newSequence(steps)
				);
				return;
			}
		}
	}

	/** Drops every step caching only the Maven repository, whatever its key. */
	public void removeMavenCache(String jobName) {
		removeSteps(
				jobName,
				step -> uses(nodeAsMap(step), CACHE_ACTION)
						&& cachesOnlyMavenRepository(nodeAsMap(step))
		);
	}

	/**
	 * Swaps {@code jobName}'s shared Maven cache step for
	 * {@code actions/cache/restore} at the same ref. {@code actions/cache}
	 * saves only on a miss, so whichever job finishes first after a
	 * {@code pom.xml} change would freeze the cache at what it alone
	 * downloaded. A step with its own key or other paths keeps saving: nothing
	 * else writes it.
	 */
	public void restoreMavenCacheOnly(String jobName) {
		swapMavenCacheAction(jobName, CACHE_ACTION, CACHE_RESTORE_ACTION);
	}

	/** Reverts {@link #restoreMavenCacheOnly} on {@code jobName}. */
	public void saveMavenCache(String jobName) {
		swapMavenCacheAction(jobName, CACHE_RESTORE_ACTION, CACHE_ACTION);
	}

	private void swapMavenCacheAction(String jobName, String from, String to) {
		for (Node step : steps(jobName)) {
			var stepNode = nodeAsMap(step);
			if (!sharesMavenCache(stepNode, from)) {
				continue;
			}
			var uses = (ScalarNode) getKeyAsNode(stepNode, "uses")
					.orElseThrow();
			var swapped = newScalar(
					to + uses.getValue().substring(from.length()),
					uses.getScalarStyle()
			);
			swapped.setInLineComments(uses.getInLineComments());
			setKey(stepNode, "uses", swapped);
		}
	}

	private static boolean sharesMavenCache(MappingNode step, String action) {
		return uses(step, action) && cachesOnlyMavenRepository(step)
				&& scalarValue(getKeyAsNode(getKeyAsMap(step, WITH), "key"))
						.filter(MAVEN_CACHE_KEY::equals)
						.isPresent();
	}

	private static boolean cachesOnlyMavenRepository(MappingNode step) {
		return scalarValue(getKeyAsNode(getKeyAsMap(step, WITH), "path"))
				.map(String::strip)
				.filter(MAVEN_REPOSITORY::equals)
				.isPresent();
	}

	private static boolean uses(MappingNode step, String action) {
		return scalarValue(getKeyAsNode(step, "uses"))
				.filter(uses -> uses.startsWith(action + "@"))
				.isPresent();
	}

	public void removeStepUsing(String jobName, String actionName) {
		removeSteps(
				jobName,
				step -> scalarValue(getKeyAsNode(nodeAsMap(step), "uses"))
						.filter(uses -> uses.startsWith(actionName + "@"))
						.isPresent()
		);
	}

	private void removeSteps(String jobName, Predicate<Node> unwanted) {
		var job = getJob(jobName);
		var stepsNode = getKeyAsSequence(job, STEPS);
		if (stepsNode.isEmpty()) {
			return;
		}
		List<Node> kept = stepsNode.orElseThrow()
				.getValue()
				.stream()
				.filter(unwanted.negate())
				.toList();
		setKey(job.orElseThrow(), STEPS, newSequence(kept));
	}

	public void clearPermissions() {
		nodeAsMap(root).ifPresent(mappingNode -> {
			setKey(mappingNode, PERMISSIONS, newMap());
		});
	}

	public void singleToDoubleQuote() {
		root.ifPresent(
				node -> singleToDoubleQuote(node, new IdentityHashMap<>())
		);
	}

	/**
	 * Converts {@code node} once, however often it is reached.
	 * <p>
	 * An anchor and its aliases are one node in the tree, and the serializer
	 * writes them as an anchor and aliases again only while they stay one.
	 * Converting each place it is reached on its own would hand back a copy per
	 * place: the list comes out in full under every alias, and only the pieces
	 * that happened to come through untouched are still shared, under an anchor
	 * name made up for them.
	 * <p>
	 * A replaced node carries its anchor and comments across, or they would be
	 * lost with the node they were attached to.
	 */
	private Node singleToDoubleQuote(Node node, Map<Node, Node> converted) {
		Node done = converted.get(node);
		if (done != null) {
			return done;
		}
		Node result = switch (node) {
		case MappingNode mappingNode -> {
			converted.put(mappingNode, mappingNode);
			var value = mappingNode.getValue().stream().map(nodeTuple -> {
				return newTuple(
						nodeTuple.getKeyNode(),
						singleToDoubleQuote(nodeTuple.getValueNode(), converted)
				);
			}).toList();
			mappingNode.setValue(value);
			yield mappingNode;
		}
		case SequenceNode sequenceNode -> carryOver(
				sequenceNode,
				newSequence(
						sequenceNode.getValue()
								.stream()
								.map(
										item -> singleToDoubleQuote(
												item,
												converted
										)
								)
								.toList()
				)
		);
		case ScalarNode scalarNode -> singleToDoubleQuote(scalarNode);
		default -> node;
		};
		converted.put(node, result);
		converted.put(result, result);
		return result;
	}

	private static Node carryOver(Node from, Node to) {
		to.setAnchor(from.getAnchor());
		to.setBlockComments(from.getBlockComments());
		to.setInLineComments(from.getInLineComments());
		to.setEndComments(from.getEndComments());
		return to;
	}

	private static Node singleToDoubleQuote(ScalarNode scalarNode) {
		String value = scalarNode.getValue();
		ScalarStyle style = scalarNode.getScalarStyle();
		if (style == ScalarStyle.SINGLE_QUOTED && !value.contains("\"")) {
			style = ScalarStyle.DOUBLE_QUOTED;
		}
		if (style == ScalarStyle.DOUBLE_QUOTED && !value.equalsIgnoreCase("off")
				&& !value.equalsIgnoreCase("on") && !value.contains("*")
				&& !value.contains(":")) {
			style = ScalarStyle.PLAIN;
		}
		if (style == scalarNode.getScalarStyle()) {
			return scalarNode;
		}
		return carryOver(
				scalarNode,
				new ScalarNode(
						scalarNode.getTag(),
						true,
						value,
						style,
						scalarNode.getStartMark(),
						scalarNode.getEndMark()
				)
		);
	}

	private static final Comparator<NodeTuple> WORKFLOW_KEY_ORDER = keyOrder(
			key -> switch (key) {
			case "name" -> 10;
			case "on" -> 50;
			case PERMISSIONS -> 70;
			case "env" -> 80;
			case "jobs" -> 200;
			default -> 100;
			},
			100
	);

	private static final Comparator<NodeTuple> TRIGGER_ORDER = keyOrder(
			key -> switch (key) {
			case PUSH -> 10;
			case PULL_REQUEST -> 20;
			case WORKFLOW_DISPATCH -> 30;
			default -> 100;
			},
			100
	);

	private static final Comparator<NodeTuple> JOB_KEY_ORDER = keyOrder(
			key -> switch (key) {
			case "name" -> 10;
			case "needs" -> 15;
			case "if" -> 20;
			case "strategy" -> 30;
			case "runs-on" -> 50;
			case "environment" -> 60;
			case TIMEOUT_MINUTES -> 70;
			case PERMISSIONS -> 80;
			case "outputs" -> 90;
			case STEPS -> 2000;
			default -> 1000;
			},
			1000
	);

	private static final Comparator<NodeTuple> STEP_KEY_ORDER = keyOrder(
			key -> switch (key) {
			case "name" -> 10;
			case "id" -> 11;
			case "if" -> 12;
			case "uses" -> 20;
			case "with" -> 2000;
			case "run" -> 2000;
			default -> 1000;
			},
			1000
	);

	/**
	 * Orders tuples by the rank of their key, with {@code fallback} for the
	 * keys that are not plain scalars.
	 */
	private static Comparator<NodeTuple> keyOrder(
			ToIntFunction<String> ranking,
			int fallback
	) {
		return Comparator.comparingInt(tuple -> {
			if (tuple.getKeyNode() instanceof ScalarNode keyNode) {
				return ranking.applyAsInt(keyNode.getValue());
			}
			return fallback;
		});
	}

	public void sortKeys() {
		nodeAsMap(root).ifPresent(
				workflow -> sortTuples(workflow, WORKFLOW_KEY_ORDER)
		);
		for (NodeTuple jobTuple : getJobs().map(MappingNode::getValue)
				.orElse(List.of())) {
			sortJobKeys(nodeAsMap(jobTuple.getValueNode()));
		}
	}

	private static void sortJobKeys(MappingNode jobNode) {
		getKeyAsSequence(jobNode, STEPS).ifPresent(stepsNode -> {
			List<Node> steps = stepsNode.getValue().stream().map(step -> {
				sortStepKeys(nodeAsMap(step));
				return step;
			}).toList();
			setKey(jobNode, STEPS, newSequence(steps));
		});
		sortTuples(jobNode, JOB_KEY_ORDER);
	}

	private static void sortStepKeys(MappingNode stepNode) {
		getKeyAsMap(stepNode, "with").ifPresent(
				with -> sortTuples(
						with,
						Comparator.comparing(GitHubActionsWorkflowFile::keyName)
				)
		);
		sortTuples(stepNode, STEP_KEY_ORDER);
	}

	private static String keyName(NodeTuple tuple) {
		if (tuple.getKeyNode() instanceof ScalarNode keyNode) {
			return keyNode.getValue();
		}
		return tuple.getKeyNode().toString();
	}

	private static void sortTuples(
			MappingNode node,
			List<NodeTuple> tuples,
			Comparator<NodeTuple> order
	) {
		node.setValue(tuples.stream().sorted(order).toList());
	}

	private static void sortTuples(
			MappingNode node,
			Comparator<NodeTuple> order
	) {
		node.setValue(node.getValue().stream().sorted(order).toList());
	}

}
