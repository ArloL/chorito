package io.github.arlol.chorito.chores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;

public class PomScmChoreTest {

	private static String INPUT = """
			<project>
			<scm>
			<connection>scm:git:https://example.com/wrong/wrong.git</connection>
			<developerConnection>scm:git:https://example.com/wrong/wrong.git</developerConnection>
			<url>https://example.com/wrong/wrong/</url>
			</scm>
			</project>
			""";
	private static String EXPECTED = """
			<project>
			<scm>
			<connection>scm:git:https://github.com/ArloL/chorito</connection>
			<developerConnection>scm:git:https://github.com/ArloL/chorito</developerConnection>
			<url>https://github.com/ArloL/chorito</url>
			</scm>
			</project>
			""";

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	@Test
	public void testWithNothing() {
		new PomScmChore().doit(extension.choreContext());

		assertThat(extension.relativePaths()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(
			strings = { "https://github.com/ArloL/chorito",
					"https://github.com/ArloL/chorito/",
					"https://github.com/ArloL/chorito.git",
					"https://github.com/ArloL/chorito.git/" }
	)
	public void testWithPom(String remote) {
		Path pom = extension.root().resolve("pom.xml");
		FilesSilent.writeString(pom, INPUT);

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of(remote))
				.build();

		new PomScmChore().doit(context);

		assertThat(pom).content().isEqualTo(EXPECTED);
	}

	@Test
	public void testRemovesTrailingSlashFromEarlierRun() {
		Path pom = extension.root().resolve("pom.xml");
		FilesSilent.writeString(pom, EXPECTED.replace("chorito<", "chorito/<"));

		ChoreContext context = extension.choreContext()
				.toBuilder()
				.remotes(List.of("https://github.com/ArloL/chorito/"))
				.build();

		new PomScmChore().doit(context);

		assertThat(pom).content().isEqualTo(EXPECTED);
	}

}
