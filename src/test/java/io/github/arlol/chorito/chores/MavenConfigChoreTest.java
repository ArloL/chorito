package io.github.arlol.chorito.chores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.github.arlol.chorito.tools.FileSystemExtension;
import io.github.arlol.chorito.tools.FilesSilent;

public class MavenConfigChoreTest {

	private static final String RETRIES = """
			-Daether.transport.http.retryHandler.count=8
			-Daether.transport.http.retryHandler.interval=15000
			""";

	@RegisterExtension
	final FileSystemExtension extension = new FileSystemExtension();

	@Test
	public void testWithNothing() {
		doit();

		assertThat(extension.relativePaths()).isEmpty();
	}

	@Test
	public void testAddsRetriesNextToTheRootPomOnly() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.writeString(extension.root().resolve("nested/pom.xml"), """
				<project>
				<parent>
				<relativePath>..</relativePath>
				</parent>
				</project>
				""");

		doit();

		assertThat(config()).content().isEqualTo(RETRIES);
		assertThat(extension.root().resolve("nested/.mvn")).doesNotExist();
	}

	@Test
	public void testKeepsOtherOptions() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		FilesSilent.writeString(config(), "--threads=1C");

		doit();

		assertThat(config()).content().isEqualTo("--threads=1C\n" + RETRIES);
	}

	@Test
	public void testKeepsTheRepositorysOwnValue() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));
		String own = """
				-Daether.transport.http.retryHandler.interval=1000
				""";
		FilesSilent.writeString(config(), own);

		doit();

		assertThat(config()).content().isEqualTo(own + """
				-Daether.transport.http.retryHandler.count=8
				""");
	}

	@Test
	public void testSecondRunChangesNothing() {
		FilesSilent.touch(extension.root().resolve("pom.xml"));

		doit();
		doit();

		assertThat(config()).content().isEqualTo(RETRIES);
	}

	private void doit() {
		new MavenConfigChore().doit(extension.choreContext());
	}

	private Path config() {
		return extension.root().resolve(".mvn/maven.config");
	}

}
