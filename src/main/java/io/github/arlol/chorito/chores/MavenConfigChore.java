package io.github.arlol.chorito.chores;

import java.nio.file.Path;
import java.util.List;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.DirectoryStreams;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.MyPaths;

/**
 * Has Maven wait out a 429 from Maven Central: each wait is one interval longer
 * than the last, so eight retries take nine minutes rather than the default 30
 * seconds.
 */
public class MavenConfigChore implements Chore {

	private static final List<String> OPTIONS = List.of(
			"-Daether.transport.http.retryHandler.count=8",
			"-Daether.transport.http.retryHandler.interval=15000"
	);

	@Override
	public ChoreContext doit(ChoreContext context) {
		DirectoryStreams.rootMavenPoms(context)
				.map(MyPaths::getParent)
				.map(pomDir -> pomDir.resolve(".mvn/maven.config"))
				.forEach(MavenConfigChore::addMissingOptions);
		return context;
	}

	private static void addMissingOptions(Path config) {
		String before = FilesSilent.exists(config)
				? FilesSilent.readString(config)
				: "";
		StringBuilder after = new StringBuilder(before);
		if (!before.isEmpty() && !before.endsWith("\n")) {
			after.append("\n");
		}
		OPTIONS.stream()
				.filter(option -> !before.contains(key(option)))
				.forEach(option -> after.append(option).append("\n"));
		if (!after.toString().strip().equals(before.strip())) {
			FilesSilent.writeString(config, after.toString());
		}
	}

	private static String key(String option) {
		return option.substring(0, option.indexOf('=') + 1);
	}

}
