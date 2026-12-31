package io.github.arlol.chorito.tools;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public abstract class ExistingFileUpdater {

	private static final List<String> OLD_SUFFIXES = List.of(
			"# End of chorito. Add your ignores after this line and they will be preserved.",
			"# Add custom ignores after this line to be preserved during automated updates",
			"# Add custom attributes after this line to be preserved during automated updates"
	);

	private static final String SUFFIX = "# Add custom entries after this line to be preserved during automated updates";

	/**
	 * Entries chorito used to rely on that would now hide files it manages.
	 */
	private static final Set<String> OBSOLETE_ENTRIES = Set.of(".settings");

	private ExistingFileUpdater() {
	}

	public static void update(Path target, String content) {
		content += "\n" + SUFFIX;
		if (!FilesSilent.exists(target)) {
			FilesSilent.writeString(target, content + "\n");
			return;
		}
		List<String> current = FilesSilent.readAllLines(target);
		int endOfChorito = -1;
		for (String oldSuffix : OLD_SUFFIXES) {
			endOfChorito = current.indexOf(oldSuffix);
			if (endOfChorito != -1) {
				break;
			}
		}
		if (endOfChorito == -1) {
			endOfChorito = current.indexOf(SUFFIX);
		}
		if (endOfChorito == -1) {
			String custom = customEntries(current, content);
			FilesSilent.writeString(
					target,
					content + "\n" + (custom.isEmpty() ? "" : custom + "\n")
			);
			return;
		}
		current = current.subList(endOfChorito + 1, current.size());
		current.add(0, content);
		FilesSilent.write(target, current, "\n");
	}

	private static String customEntries(List<String> current, String content) {
		Set<String> managed = content.lines()
				.map(ExistingFileUpdater::normalize)
				.filter(line -> !line.isEmpty())
				.collect(Collectors.toSet());
		return current.stream()
				.filter(line -> !managed.contains(normalize(line)))
				.filter(line -> !OBSOLETE_ENTRIES.contains(normalize(line)))
				.collect(Collectors.joining("\n"))
				.strip();
	}

	private static String normalize(String line) {
		return line.strip().replaceAll("\\s+", " ");
	}

}
