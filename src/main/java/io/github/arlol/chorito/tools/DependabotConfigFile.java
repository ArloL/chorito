package io.github.arlol.chorito.tools;

import static io.github.arlol.chorito.tools.Yamls.getKeyAsMap;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsNode;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsScalar;
import static io.github.arlol.chorito.tools.Yamls.getKeyAsSequence;
import static io.github.arlol.chorito.tools.Yamls.getYamlPath;
import static io.github.arlol.chorito.tools.Yamls.newMap;
import static io.github.arlol.chorito.tools.Yamls.newScalar;
import static io.github.arlol.chorito.tools.Yamls.newSequence;
import static io.github.arlol.chorito.tools.Yamls.newTuple;
import static io.github.arlol.chorito.tools.Yamls.nodeAsMap;
import static io.github.arlol.chorito.tools.Yamls.scalarValue;
import static io.github.arlol.chorito.tools.Yamls.setKey;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.SequenceNode;

public class DependabotConfigFile {

	private static final String PACKAGE_ECOSYSTEM = "package-ecosystem";
	private static final String GITHUB_CODEQL_ACTION = "github-codeql-action";
	private static final String OPEN_PULL_REQUESTS_LIMIT = "open-pull-requests-limit";
	private static final String DEFAULT_DAYS = "default-days";

	private final Optional<Node> root;

	public DependabotConfigFile() {
		root = Optional.of(
				newMap(
						newTuple("version", newScalar(2)),
						newTuple("updates", newSequence())
				)
		);
	}

	public DependabotConfigFile(String content) {
		root = Yamls.load(content);
	}

	public String asString() {
		return Yamls.asString(root);
	}

	private List<Node> getUpdates() {
		return getKeyAsSequence(nodeAsMap(root), "updates")
				.map(SequenceNode::getValue)
				.orElseThrow();
	}

	private Stream<MappingNode> getUpdatesAsMappingNode() {
		return getUpdates().stream().map(Yamls::nodeAsMap);
	}

	public boolean hasEcosystemWithDirectory(
			String packageEcosystem,
			String directory
	) {
		return getUpdatesAsMappingNode()
				.anyMatch(isEcosystemInDirectory(packageEcosystem, directory));
	}

	private Predicate<MappingNode> isEcosystemInDirectory(
			String packageEcosystem,
			String directory
	) {
		var directoryWithoutTrailingSlash = directory
				.substring(0, directory.length() - 1);
		return step -> scalarValue(getKeyAsNode(step, PACKAGE_ECOSYSTEM))
				.filter(packageEcosystem::equals)
				.isPresent()
				&& scalarValue(getKeyAsNode(step, "directory"))
						.filter(
								value -> directory.equals(value)
										|| directoryWithoutTrailingSlash
												.equals(value)
						)
						.isPresent();
	}

	/**
	 * Switches existing entries of {@code oldEcosystem} in {@code directory} to
	 * {@code newEcosystem}, keeping their settings. If an entry for
	 * {@code newEcosystem} already exists there, the old entries are dropped
	 * instead so the directory isn't listed twice.
	 */
	public void replaceEcosystemInDirectory(
			String oldEcosystem,
			String newEcosystem,
			String directory
	) {
		var isOld = isEcosystemInDirectory(oldEcosystem, directory);
		if (hasEcosystemWithDirectory(newEcosystem, directory)) {
			getUpdates().removeIf(node -> isOld.test(nodeAsMap(node)));
			return;
		}
		getUpdatesAsMappingNode().filter(isOld)
				.forEach(
						update -> setKey(
								update,
								PACKAGE_ECOSYSTEM,
								newScalar(newEcosystem)
						)
				);
	}

	public void addEcosystemInDirectory(String ecosystem, String directory) {
		if (hasEcosystemWithDirectory(ecosystem, directory)) {
			return;
		}

		var nodes = List.of(
				newTuple(PACKAGE_ECOSYSTEM, newScalar(ecosystem)),
				newTuple("directory", newScalar(directory)),
				newTuple(
						"schedule",
						newMap(newTuple("interval", newScalar("monthly")))
				)
		);
		getUpdates().add(newMap(nodes));
	}

	public void changeDailyScheduleToMonthly() {
		getYamlPath(root.orElseThrow(), "/updates/schedule[interval=daily]")
				.forEach(node -> {
					setKey(nodeAsMap(node), "interval", newScalar("monthly"));
				});
	}

	public void addGitHubCodeQlActionGroupIfMissing() {
		getUpdatesAsMappingNode().forEach(update -> {
			if (scalarValue(getKeyAsNode(update, PACKAGE_ECOSYSTEM))
					.filter("github-actions"::equals)
					.isEmpty()) {
				return;
			}
			var group = newMap(
					newTuple(
							"patterns",
							newSequence(newScalar("github/codeql-action*"))
					)
			);
			getKeyAsMap(update, "groups").ifPresentOrElse(groups -> {
				if (getKeyAsNode(groups, GITHUB_CODEQL_ACTION).isEmpty()) {
					setKey(groups, GITHUB_CODEQL_ACTION, group);
				}
			}, () -> {
				setKey(
						update,
						"groups",
						newMap(newTuple(GITHUB_CODEQL_ACTION, group))
				);
			});
		});
	}

	public void addOpenPullRequestsLimitIfMissing() {
		getUpdatesAsMappingNode().forEach(update -> {
			getKeyAsScalar(update, OPEN_PULL_REQUESTS_LIMIT)
					.ifPresentOrElse(limit -> {
						if (Integer.parseInt(limit.getValue()) < 10) {
							setKey(
									update,
									OPEN_PULL_REQUESTS_LIMIT,
									newScalar(10)
							);
						}
					}, () -> {
						setKey(update, OPEN_PULL_REQUESTS_LIMIT, newScalar(10));
					});
		});
	}

	public void addCooldownIfMissing() {
		getUpdatesAsMappingNode().forEach(update -> {
			getKeyAsMap(update, "cooldown").ifPresentOrElse(cooldown -> {
				getKeyAsScalar(cooldown, DEFAULT_DAYS)
						.ifPresentOrElse(defaultDays -> {
							if (Integer.parseInt(defaultDays.getValue()) < 7) {
								setKey(cooldown, DEFAULT_DAYS, newScalar(7));
							}
						}, () -> {
							setKey(cooldown, DEFAULT_DAYS, newScalar(7));
						});
			}, () -> {
				setKey(
						update,
						"cooldown",
						newMap(newTuple(DEFAULT_DAYS, newScalar(7)))
				);
			});
		});
	}

}
